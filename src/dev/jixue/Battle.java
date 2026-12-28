package dev.jixue;

import java.util.Locale;

final class Battle {
    static final int HAIL_REPEAT = 12;

    enum Move {
        TAIL("扫冰摆尾", 45, 11),
        FROST("亢龙扫息", 30, 9), DASH("雷爪掠袭", 32, 12),
        HAIL("落雷冰霰", 36, 10), RING("盘龙雷涡", 34, 11),
        WAVE("裂冰爪震", 34, 8),
        STAR("亢宿六雷", 38, 9),
        LANCE("雷牙双噬", 30, 11),
        THUNDER("亢首召雷", 34, 8),
        PETAL("照鉴雷环", 40, 10),
        ECLIPSE("亢龙天劫", 46, 11);

        final String title;
        final int wind, damage;

        boolean lowPass() {
            return this == DASH || this == LANCE || this == WAVE || this == TAIL;
        }

        int duration() {
            return switch (this) {
            case FROST -> 18;
            case TAIL -> 19;
            case DASH -> 14;
            case HAIL -> 16;
            case RING -> 20;
            case STAR, PETAL -> 28;
            case LANCE -> 32;
            case THUNDER -> 33;
            case WAVE -> 45;
            case ECLIPSE -> AFTERSHOCK + 6;
            };
        }

        int tier() {
            return switch (this) {
            case THUNDER, STAR, LANCE -> 2;
            case ECLIPSE, PETAL -> 3;
            default -> 1;
            };
        }

        boolean pulse(int age) {
            return age == 0 || switch (this) {
            case DASH, RING -> age == 10;
            case HAIL -> age == HAIL_REPEAT;
            case LANCE -> age == 12 || age == RETURN_BITE || age == 28;
            case THUNDER -> age == 15 || age == 30;
            case STAR, PETAL -> age == SECOND_BLOOM;
            case WAVE -> age == SECOND_CLAW;
            case ECLIPSE -> age == 24 || age == SLAM || age == AFTERSHOCK;
            default -> false;
            };
        }

        Move(String title, int wind, int damage) {
            this.title = title;
            this.wind = wind;
            this.damage = damage;
        }

        private static final Move[] BY_ID = values();

        static Move fromCast(int id) {
            return id > 0 && id <= BY_ID.length ? BY_ID[id - 1] : null;
        }

        static Move only(String token) {
            if (token == null || token.length() > 24)
                return null;
            try {
                return valueOf(token.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    static boolean needsFacing(Move m) {
        return m == Move.FROST || m == Move.DASH || m == Move.LANCE || m == Move.TAIL;
    }

    record State(int phase, int bossHealth, int playerHealth, int range, int party, boolean blocking,
            int speed, int incoming, Move last, boolean lastHit) {
        String instruction() {
            return """
                    Pick the next fair move for a Kang-Jin Loong inspired white frost-lightning celestial dragon boss in Minecraft.
                    Return exactly one uppercase word, no punctuation: TAIL, RING, FROST, DASH, HAIL, WAVE, STAR, LANCE, THUNDER, PETAL or ECLIPSE.
                    Favor regal aerial sorcery and dragon martial arts: THUNDER, STAR, HAIL, PETAL, sweeping FROST breath, claw slam WAVE, storm vortex RING, and TAIL sweep.
                    Use DASH and LANCE sparingly as occasional diving talon-swoop accents or obstacle breaches rather than repeating ramming charges.
                    TAIL swoops low for a 3-to-15 block tail whip across the surface (dodge by jumping or shield parry). FROST sweeps a 22-block dragon breath beam laterally (-26 to +26 deg, dodge by flanking or jumping).
                    DASH performs a rare high-speed diving talon-rake followed by a trailing lightning wake. HAIL calls delayed sky-lightning and icicle strikes onto predicted target positions (twice in phase 2+).
                    RING whips in a tight rapid whirlwind vortex blasting 3.25 to 12 blocks around the head. WAVE dives twice to slam its claws into the arena, sending two expanding shockwaves.
                    Starting in phase 2, LANCE performs an occasional double aerial thunder-rake leaving erupting lightning wake marks, STAR rotates six constellation lightning rays twice, and THUNDER drops three tracking sky-lightning pillars.
                    In phase 3, PETAL blooms inner then outer lightning rings, and ECLIPSE follows an inner/outer thunder sequence with a dive-slam shockwave and delayed lightning on six ground fractures.
                    Avoid repeating the last move. Adapt to movement and the last outcome. Current numeric snapshot:
                    """
                    + "phase=" + phase + "/3 bossPct=" + bossHealth + " targetPct=" + playerHealth + " distance="
                    + range +
                    " nearbyPlayers=" + party + " shield=" + blocking + " movementTenthsPerSecond=" + speed +
                    " recentDamageToBoss=" + incoming + " previous=" + last + " previousHit=" + lastHit;
        }

        // Only observed movement matters. A bow, a meal and an idle player look alike.
        boolean openLane(boolean visible, boolean circling, boolean retreating) {
            return visible && range <= 21 && !circling && (retreating || speed <= 10 + 5 * phase);
        }

        Move local(int turn) {
            return choose(turn, null, false, false);
        }

        // Vary priorities within a narrow band. Sustained behaviour outweighs the variation.
        Move choose(int turn, Move recent, boolean circling, boolean fleeing) {
            Move best = Move.HAIL;
            int high = Integer.MIN_VALUE;
            for (Move m : Move.BY_ID) {
                if (!suitable(m) || m == Move.ECLIPSE || needsSky() && m.lowPass())
                    continue;
                int score = switch (m) {
                case FROST -> circling ? 40 : range <= 17 ? 21 : 17;
                case TAIL -> range <= 11 ? 22 : 10;
                case RING -> incoming > 8 || range <= 6 ? 36 : speed < 12 && range >= 14 ? 17 : 11;
                case HAIL -> party > 1 || range > 16 ? 24 : 10;
                case DASH -> fleeing || playerHealth < 28 && range > 12 ? 33 : -2;
                case WAVE -> range < 6 || blocking ? 31 : phase >= 2 && range <= 13 ? 24 : 13;
                case LANCE -> incoming > 12 && range > 11 ? 28 : 6;
                case THUNDER -> speed > 42 && !circling ? 29 : 14;
                case STAR -> circling ? 32 : 18;
                case PETAL -> speed < 15 ? 23 : 15;
                default -> 0;
                };
                if (m == recent)
                    score -= 17;
                if ((m == Move.DASH || m == Move.LANCE)
                        && (last == Move.DASH || last == Move.LANCE || recent == Move.DASH || recent == Move.LANCE))
                    score -= 45;
                score += Math.floorMod(Integer.rotateLeft((turn + 31 * m.ordinal()) * 0x9e3779b9, 13), 17);
                if (turn == 0 && m == Move.FROST && range >= 6 && range <= 16)
                    score += 18;
                if (score > high) {
                    high = score;
                    best = m;
                }
            }
            return best;
        }

        // A committed follow-up still resolves. After the whole pass, open a
        // new exchange from altitude instead of rolling into another dive.
        boolean needsSky() {
            return last != null && (last.lowPass() || last == Move.ECLIPSE);
        }

        boolean suitable(Move m) {
            return m != null && m != last && m.tier() <= phase && switch (m) {
            case TAIL -> range >= 3 && range <= 15;
            case RING -> range >= 3 && range <= 23;
            case FROST -> range <= 22;
            case DASH -> range >= 4 && range <= 24;
            case HAIL -> true;
            case THUNDER, PETAL, ECLIPSE -> true;
            case STAR -> range <= 22;
            case WAVE -> range <= 22;
            case LANCE -> range >= 5 && range <= 20;
            };
        }
    }

    static final int RETURN_LOCK = 10, RETURN_BITE = 19;
    static final int SLAM = 48, FAULT_WARNING = SLAM + 6, AFTERSHOCK = SLAM + 28;
    static final double FAULT_START = 2.5, FAULT_END = 14, FAULT_WIDTH = 1.15;
    static final double INNER = 3.95, OUTER = 11.3;
    static final double RING_INNER = 3.25, RING_OUTER = 12, THUNDER_RADIUS = 2.62;
    static final double STAR_WIDTH = .91, STAR_REACH = 17, WAVE_HALF = .88;
    static final int SECOND_BLOOM = 24;
    static final double BITE_RADIUS = 2.75;
    static final double FROST_HALF = 11, FROST_SWEEP = 26, FROST_EDGE = FROST_SWEEP + FROST_HALF;
    static final double FROST_INNER = 1.5, FROST_REACH = 17.5, HAIL_RADIUS = 2.85;
    private static final double SIN_60 = Math.sqrt(3) * .5;
    static final double EYE_HEIGHT = 37.65;
    // Reaction time + three full draws, two releases and the last arrow's
    // flight to the cloud must fit after the player can actually see the pupil.
    static final int OPEN_EYE = -66, CLOSE_EYE = 34, ALL_CHANNELS = 7;
    static final double SAFE_SLOPE = FAULT_WIDTH / FAULT_START;

    static boolean eyeOpen(int clock) {
        return clock >= OPEN_EYE && clock < CLOSE_EYE;
    }

    static boolean columnOpen(double clock) {
        return clock >= SLAM && clock < AFTERSHOCK;
    }

    // A stroke feeds two opposite rays. Target the intact pair most nearly
    // aligned with the shooter (or the pylon used to ground the stroke).
    static int cutChannel(int cut, double x, double z) {
        double best = -1;
        int bit = 0;
        for (int i = 0; i < 3; i++) {
            if ((cut & 1 << i) != 0)
                continue;
            double along = Math.abs(i == 0 ? z : x * SIN_60 + (i == 1 ? z : -z) * .5);
            if (along > best) {
                bit = 1 << i;
                best = along;
            }
        }
        return cut | bit;
    }

    static boolean cutRay(int cut, int ray) {
        return (cut & 1 << (ray % 3)) != 0;
    }

    static double channelPower(int cut) {
        return (3 - Integer.bitCount(cut & ALL_CHANNELS)) / 3.;
    }

    // Shared by the moving wave, ground telegraph, HUD, and physical faults.
    // The small impact crater itself is never safe.
    static boolean shelter(int cut, double x, double z) {
        if (cut == 0 || x * x + z * z < FAULT_START * FAULT_START)
            return false;
        return (cut & 1) != 0 && Math.abs(x) <= SAFE_SLOPE * Math.abs(z)
                || (cut & 2) != 0 && Math.abs(.5 * x - SIN_60 * z) <= SAFE_SLOPE * Math.abs(SIN_60 * x + .5 * z)
                || (cut & 4) != 0 && Math.abs(.5 * x + SIN_60 * z) <= SAFE_SLOPE * Math.abs(SIN_60 * x - .5 * z);
    }

    // The eye stays calm, and the last half-second before the first strike is always free of wind.
    static double gale(double clock, double radius) {
        if (clock <= -32 || clock >= -10 || radius <= 5 || radius >= 24)
            return 0;
        return .18 * Math.sin(Math.PI * (clock + 32) / 22) * Math.min(1., (radius - 5) / 4);
    }

    static boolean exposed(Move move, double age) {
        return move == Move.LANCE && age >= RETURN_LOCK && age < RETURN_BITE;
    }

    // Only the muzzle contact widens. Spells, wakes and the lanes between sigils stay dodgeable.
    static double rushWidth(Move move, float scale) {
        return (move == Move.DASH ? 2.45 : BITE_RADIUS) + .85 * (scale - 1);
    }

    static boolean inBiteLane(double dx, double dz, double x, double z) {
        return inBiteLane(dx, dz, x, z, BITE_RADIUS);
    }

    static boolean inBiteLane(double dx, double dz, double x, double z, double radius) {
        double lengthSq = dx * dx + dz * dz;
        double along = x * dx + z * dz;
        double cross = x * dz - z * dx;
        return lengthSq > 0 && along >= 0 && along <= lengthSq && cross * cross <= radius * radius * lengthSq;
    }

    static boolean breaksReturn(Move move, int age, boolean weakpoint, float dealt) {
        return weakpoint && dealt >= 3 && exposed(move, age);
    }

    // Three diameters in world space. The lit strips end at the same flat caps as the hit area.
    static boolean faultHit(double x, double z, double dy) {
        if (dy >= .65 || dy <= -2.5)
            return false;
        x = Math.abs(x);
        z = Math.abs(z);
        return onFault(x, z) || onFault(Math.abs(x * .5 - z * SIN_60), x * SIN_60 + z * .5);
    }

    private static boolean onFault(double across, double along) {
        return across <= FAULT_WIDTH && along >= FAULT_START && along <= FAULT_END;
    }

    // The first swoop lays two marks; only the new third mark fires on the return pass.
    static int lanceWakeTick(int mark) {
        return switch (mark) {
        case 0, 1 -> 12;
        case 2 -> 28;
        default -> Integer.MAX_VALUE;
        };
    }

    static boolean lanceWakeHits(int mark, int age, double range, double height) {
        return lanceWakeTick(mark) == age && range <= 2.55 && Math.abs(height) < 4.5;
    }

    static int phase(float ratio) {
        return ratio > .66F ? 1 : ratio > .33F ? 2 : 3;
    }

    static final int STORM_INTERVAL = 480;

    static boolean lastStand(float ratio) {
        return ratio > 0 && ratio <= .14F;
    }

    /** Phase- and difficulty-scaled telegraph windup duration (crisper in P2/P3 and Ascended mode). */
    static int windupTicks(Move move, int phase, boolean ascended) {
        if (move == Move.ECLIPSE)
            return -OPEN_EYE + (ascended ? 6 : 10);
        int base = move == Move.TAIL ? Math.max(28, move.wind - 5 * (phase - 1))
                : Math.max(16, move.wind - 4 * (phase - 1));
        return ascended ? Math.max(14, (int) Math.round(base * 0.85)) : base;
    }

    enum Link { OPEN, PRESS, FENCE, STRIKE, INTERCEPT, LANDING, RETURN, FUNNEL, STORM, SWEEP, HEAVY, DUEL, LURE }

    /** Decide on contact, then check range and cover again before committing the next cast. */
    static final class Chain {
        private Move current, lastOpener, lastSpell, lastPass;
        private Link step = Link.OPEN, queued = Link.OPEN;
        private boolean assisted, punished;
        private int depth, phase, spells, passes;

        void reset() {
            current = lastOpener = lastSpell = lastPass = null;
            spells = passes = 0;
            depth = phase = 0;
            step = queued = Link.OPEN;
            assisted = punished = false;
        }

        boolean assisted() { return assisted; }
        boolean pending() { return queued != Link.OPEN; }
        Link step() { return step; }

        Move lure(int tier) {
            reset();
            phase = tier;
            depth = passes = 1;
            step = Link.LURE;
            return current = lastPass = lastOpener = Move.DASH;
        }

        // The first challenge is independent of the optional STAR -> PETAL pursuit.
        // Once committed, breaking the cast spends it just like a successful dodge.
        Move challenge() {
            reset();
            phase = 3;
            step = Link.STORM;
            depth = 1;
            return current = Move.ECLIPSE;
        }

        void holdStorm() {
            if (queued == Link.STORM)
                queued = Link.OPEN;
        }

        Move duel(State s, int beat) {
            reset();
            phase = 3;
            step = Link.DUEL;
            depth = 1;
            Move desired = switch (beat & 3) {
            case 0 -> Move.DASH;
            case 1 -> Move.TAIL;
            case 2 -> Move.LANCE;
            default -> Move.WAVE;
            };
            if (beat == 0)
                return current = Move.DASH;
            if (s.suitable(desired))
                return current = desired;
            if (s.range < 5)
                return current = s.last == Move.WAVE ? Move.TAIL : Move.WAVE;
            return current = s.last == Move.DASH ? Move.LANCE : Move.DASH;
        }

        void finish(boolean hit, boolean countered, boolean frosted, boolean escaped, boolean openLane) {
            punished = countered || step == Link.LURE && !hit;
            queued = Link.OPEN;
            if (punished || depth >= 3 || passes >= 2 || current == null
                    || step == Link.PRESS || step == Link.HEAVY || step == Link.DUEL)
                return;
            queued = switch (current) {
            case FROST -> hit && frosted ? Link.FENCE : Link.OPEN;
            case HAIL -> step == Link.FENCE
                    ? (escaped ? Link.INTERCEPT : phase >= 2 ? Link.STRIKE : Link.SWEEP)
                    : hit && phase >= 2 ? Link.STRIKE : Link.OPEN;
            case TAIL -> hit ? Link.LANDING : Link.OPEN;
            // Two claw waves count as the first two beats. Never extend a tail → wave chain.
            case WAVE -> phase >= 2 && depth == 1 && hit && !escaped ? Link.HEAVY : Link.OPEN;
            case DASH -> step == Link.INTERCEPT ? Link.OPEN : hit ? Link.SWEEP : Link.RETURN;
            case RING -> phase >= 2 && hit ? Link.STRIKE : Link.OPEN;
            case STAR -> phase == 3 && !escaped ? Link.FUNNEL : Link.OPEN;
            case PETAL -> phase == 3 && !escaped && (step == Link.FUNNEL || hit) ? Link.STORM : Link.OPEN;
            case THUNDER -> hit && depth == 1 ? Link.SWEEP : Link.OPEN;
            default -> Link.OPEN;
            };
            // A visible opponent who holds the lane after a miss can be chased once.
            // Heavy commitments and successful escapes still concede the initiative.
            if (!pending() && !hit && !escaped && openLane && depth == 1
                    && (current == Move.FROST || current == Move.RING
                        || phase >= 2 && (current == Move.TAIL || current == Move.HAIL)))
                queued = Link.PRESS;
        }

        private int followThrough() {
            int last = current.duration() - 1;
            while (last > 0 && !StrikeZone.resolves(current, last))
                last--;
            return current.duration() - 1 - last;
        }

        int rest(boolean ascended) {
            if (current == null || pending())
                return 0;
            if (step == Link.LURE && punished)
                return 48;
            if (punished)
                return 35;
            if (step == Link.DUEL)
                return current == Move.DASH ? 38 : 28;
            if (step == Link.HEAVY)
                return ascended ? 35 : 40;
            int base = switch (current) {
            case ECLIPSE -> 52;
            case DASH, LANCE, TAIL, WAVE -> 33;
            default -> depth >= 2 ? 29 : 0;
            };
            int recovery = Math.max(0, base - (ascended ? 6 : 0) - (phase - 1) * 2);
            return current == Move.TAIL ? Math.max(12, recovery - followThrough()) : recovery;
        }

        int gap(boolean ascended) {
            if (current == null || rest(ascended) > 0)
                return 0;
            if (pending())
                return 2;
            // Count the quiet frames after the last pulse towards the turn, not on top of it.
            return Math.max(3, 16 - phase * 2 - (ascended ? 3 : 0) - followThrough());
        }

        int windup(boolean ascended) {
            int base = windupTicks(current, phase, ascended);
            return switch (step) {
            case OPEN, STORM -> base;
            case LURE -> 38;
            case DUEL -> current == Move.DASH ? 36 : Math.max(base, 26);
            case PRESS -> Math.min(base, 24 - phase - (ascended ? 2 : 0));
            case FENCE, STRIKE -> Math.min(base, ascended ? 13 : 16);
            case FUNNEL -> Math.min(base, 19);
            case LANDING -> 16;
            case HEAVY -> Math.max(base, ascended ? 26 : 30);
            default -> Math.min(base, current == Move.TAIL ? 25 : 20);
            };
        }

        Move next(State s, int turn, Move suggestion, boolean transition, boolean obstacle, boolean pillar,
                boolean shielding, boolean circling, boolean fleeing) {
            if (transition || s.phase != phase)
                reset();
            phase = s.phase;
            assisted = punished = false;
            step = queued;
            if (step == Link.PRESS && !s.openLane(!obstacle, circling, fleeing))
                step = Link.OPEN;
            queued = Link.OPEN;
            Move pick = null;
            if (obstacle || pillar) {
                step = Link.OPEN;
                // A pillar or an unbreakable wall can stay in the way indefinitely.
                // Pull up between breach attempts, even when sight never returns.
                if (s.needsSky())
                    pick = phase >= 2 ? Move.THUNDER : Move.HAIL;
                else
                    pick = s.range < 4 ? Move.WAVE : Move.DASH;
            } else if (step == Link.HEAVY) {
                // Decide once, before showing the attack's regular ground markings.
                pick = shielding || s.range < 3 ? Move.THUNDER
                        : !fleeing && (circling || s.range < 7) && s.suitable(Move.TAIL) ? Move.TAIL : Move.DASH;
                if (!s.suitable(pick)) {
                    step = Link.OPEN;
                    pick = null;
                }
            } else if (shielding) {
                boolean counter = step == Link.LANDING || !s.needsSky();
                step = Link.OPEN;
                pick = counter && s.suitable(Move.WAVE) ? Move.WAVE : phase >= 2 ? Move.THUNDER : Move.HAIL;
            } else if (step != Link.OPEN) {
                pick = switch (step) {
                case PRESS -> (current == Move.RING || current == Move.HAIL) && s.range >= 5 && s.range <= 17
                        ? Move.FROST : current == Move.HAIL ? Move.THUNDER : Move.HAIL;
                case FENCE -> Move.HAIL;
                case STRIKE -> Move.THUNDER;
                case INTERCEPT -> Move.DASH;
                case LANDING -> Move.WAVE;
                case RETURN -> phase >= 2 ? Move.LANCE : Move.TAIL;
                case FUNNEL -> Move.PETAL;
                case STORM -> Move.ECLIPSE;
                case SWEEP -> s.suitable(Move.TAIL) ? Move.TAIL : Move.WAVE;
                default -> null;
                };
                if (!s.suitable(pick)) {
                    pick = null;
                    step = Link.OPEN;
                }
            }
            if (pick == null) {
                if (transition && phase >= 2)
                    pick = phase == 2 ? Move.THUNDER : Move.STAR;
                else if (spells >= 3 && s.range <= 24) {
                    // A player with no bow or pylons should still get a pass.
                    // Vary the approach, preserving a full windup and escape lane.
                    pick = s.range < 4 ? Move.WAVE
                            : s.range <= 15 && lastPass != Move.TAIL && !fleeing ? Move.TAIL
                            : s.range <= 22 && lastPass != Move.WAVE && !fleeing ? Move.WAVE
                            : phase >= 2 && lastPass == Move.DASH && s.range <= 20 ? Move.LANCE : Move.DASH;
                } else if (s.suitable(suggestion) && suggestion != Move.ECLIPSE && !(s.needsSky() && suggestion.lowPass())) {
                    assisted = true;
                    pick = suggestion;
                } else
                    pick = s.choose(turn, s.needsSky() ? lastSpell : lastOpener, circling, fleeing);
            }
            if (step == Link.OPEN) {
                lastOpener = pick;
            }
            if (pick.lowPass() || pick == Move.ECLIPSE) {
                if (passes++ == 0)
                    lastPass = pick;
                spells = 0;
            } else {
                lastSpell = pick;
                spells++;
                passes = 0;
            }
            depth = step == Link.OPEN ? 1 : depth + 1;
            return current = pick;
        }
    }

    static boolean ring(double radius) {
        return radius >= RING_INNER && radius <= RING_OUTER;
    }

    static boolean petalHit(double radiusSq, boolean outer) {
        return outer ? radiusSq > INNER * INNER && radiusSq < OUTER * OUTER : radiusSq <= INNER * INNER;
    }

    static final double SWEEP = Math.toRadians(74);

    static boolean tail(double r, double forward, double dy) {
        return r >= 3 && r <= 15 && forward >= r * Math.cos(SWEEP) && Math.abs(dy) < .65;
    }

    static final int SECOND_CLAW = 22;
    static final double WAVE_SPEED = .77;
    static final double SLAM_EDGE = wave(19) + .94;

    static double waveTick(double age) {
        return age >= SECOND_CLAW ? age - SECOND_CLAW : age;
    }

    static double wave(double step) {
        return .8 + step * WAVE_SPEED;
    }

    static double ray(int i, boolean second) {
        return Math.PI * (i + (second ? .5 : 0)) / 3;
    }

    static double lanes(int i) {
        return i * 4.6;
    }

    // The client also samples this test for the two fixed, pixelated footprints.
    private static final double[] RAY_X = new double[12], RAY_Z = new double[12];
    static {
        for (int i = 0; i < 12; i++) {
            double a = ray(i % 6, i >= 6);
            RAY_X[i] = Math.sin(a);
            RAY_Z[i] = Math.cos(a);
        }
    }

    static boolean crossing(double x, double z, boolean second) {
        for (int i = 0; i < 6; i++) {
            int idx = second ? i + 6 : i;
            double c = RAY_Z[idx], s = RAY_X[idx];
            if (Math.abs(x * c - z * s) <= STAR_WIDTH && z * c + x * s >= 0 && z * c + x * s <= STAR_REACH)
                return true;
        }
        return false;
    }

    static boolean cone(double radius, double cos) {
        return radius <= 17 && (radius < 1.0 || cos >= Math.cos(Math.toRadians(25)));
    }

    static double breathAngle(double age) {
        double u = Math.clamp(age / 17.0, 0.0, 1.0);
        double s = u * u * u * (10.0 - 15.0 * u + 6.0 * u * u);
        return Math.toRadians(FROST_SWEEP * (2 * s - 1));
    }

    private Battle() {
    }
}
