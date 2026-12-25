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
            case STAR, PETAL -> age == 24;
            case WAVE -> age == 22;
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

        Move local(int turn) {
            if (range > 16) {
                Move[] sky = switch (phase) {
                case 3 -> new Move[] { Move.THUNDER, Move.STAR, Move.PETAL, Move.HAIL, Move.FROST };
                case 2 -> new Move[] { Move.THUNDER, Move.STAR, Move.HAIL, Move.FROST };
                default -> new Move[] { Move.HAIL, Move.FROST, Move.WAVE, Move.TAIL };
                };
                int start = Math.floorMod(turn, sky.length);
                for (int i = 0; i < sky.length; i++) {
                    Move cand = sky[(start + i) % sky.length];
                    if (cand != last && cand.tier() <= phase)
                        return cand;
                }
                return Move.HAIL;
            }
            Move[] pattern = switch (phase) {
            case 3 -> new Move[] { Move.ECLIPSE, Move.STAR, Move.PETAL, Move.THUNDER, Move.FROST, Move.TAIL,
                    Move.WAVE, Move.LANCE };
            case 2 -> new Move[] { Move.THUNDER, Move.STAR, Move.FROST, Move.WAVE, Move.TAIL, Move.HAIL, Move.RING,
                    Move.LANCE };
            default -> new Move[] { Move.FROST, Move.HAIL, Move.WAVE, Move.TAIL, Move.RING, Move.FROST, Move.HAIL,
                    Move.DASH };
            };
            Move learned = pattern[Math.floorMod(turn, pattern.length)];
            if (suitable(learned) && !(party > 1 && turn % 3 == 1))
                return learned;
            if ((party >= 2 || blocking || phase > 1 && speed < 12) && last != Move.HAIL && turn % 3 != 0)
                return Move.HAIL;
            if (range >= 4 && range <= 10 && last != Move.RING && (incoming > 8 || turn % 3 == 1))
                return Move.RING;
            if (speed > 42 && last != Move.THUNDER && phase >= 2)
                return Move.THUNDER;
            if (speed > 42 && last != Move.HAIL)
                return Move.HAIL;
            if (last == Move.FROST)
                return range <= 11 ? Move.RING : Move.HAIL;
            return Move.FROST;
        }

        boolean suitable(Move m) {
            return m != null && m != last && m.tier() <= phase && switch (m) {
            case TAIL -> range >= 3 && range <= 15;
            case RING -> range >= 3 && range <= 13;
            case FROST -> range <= 22;
            case DASH -> range >= 4 && range <= 24;
            case HAIL -> true;
            case THUNDER, PETAL, ECLIPSE -> true;
            case STAR -> range <= 22;
            case WAVE -> range <= 18;
            case LANCE -> range >= 5 && range <= 20;
            };
        }
    }

    static final int RETURN_LOCK = 10, RETURN_BITE = 19;
    static final int SLAM = 48, FAULT_WARNING = SLAM + 6, AFTERSHOCK = SLAM + 28;
    static final double FAULT_START = 2.5, FAULT_END = 14, FAULT_WIDTH = 1.15;
    static final double BITE_RADIUS = 2.75;
    static final double FROST_EDGE = 37, FROST_REACH = 17.5;
    private static final double SIN_60 = Math.sqrt(3) * .5;

    static boolean exposed(Move move, double age) {
        return move == Move.LANCE && age >= RETURN_LOCK && age < RETURN_BITE;
    }

    static boolean inBiteLane(double dx, double dz, double x, double z) {
        double lengthSq = dx * dx + dz * dz;
        double along = x * dx + z * dz;
        double cross = x * dz - z * dx;
        return lengthSq > 0 && along >= 0 && along <= lengthSq && cross * cross <= BITE_RADIUS * BITE_RADIUS * lengthSq;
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

    /** Phase- and difficulty-scaled telegraph windup duration (crisper in P2/P3 and Ascended mode). */
    static int windupTicks(Move move, int phase, boolean ascended) {
        int base = move == Move.TAIL ? Math.max(28, move.wind - 5 * (phase - 1))
                : Math.max(16, move.wind - 4 * (phase - 1));
        return ascended ? Math.max(14, (int) Math.round(base * 0.85)) : base;
    }

    /** One chain per dragon. Recheck counters between casts without extending the chain. */
    static final class Chain {
        private int phase, openers, remaining;
        private Move current;
        private boolean assisted, extended;

        void reset() {
            phase = openers = remaining = 0;
            current = null;
            assisted = extended = false;
        }

        boolean pending() {
            return remaining > 0;
        }

        boolean assisted() {
            return assisted;
        }

        int rest() {
            if (current == null || pending())
                return 0;
            return switch (current) {
            case DASH, LANCE, TAIL, ECLIPSE -> 50 - 6 * (phase - 1);
            default -> 0;
            };
        }

        int rest(boolean ascended) {
            int base = rest();
            if (base == 0)
                return 0;
            return Math.max(20, (int) Math.round(base * (ascended ? 0.68 : 0.84)));
        }

        int gap(boolean landed) {
            if (current == null || rest() > 0)
                return 0;
            int delay = 20 - 4 * (phase - 1);
            return pending() && landed ? Math.max(8, delay - 6) : delay;
        }

        int gap(boolean landed, boolean ascended) {
            int base = gap(landed);
            if (base == 0)
                return 0;
            return Math.max(6, ascended ? base - 4 : base - 2);
        }

        /** Extends combo pressure once per opener in Ascended mode or when exploiting Frost Mark in Phase 2+. */
        void pressAdvantage(boolean ascended, boolean targetFrosted) {
            if (current == null || current == Move.ECLIPSE || extended || remaining > 0 || phase < 2)
                return;
            if ((ascended && (openers & 1) == 0) || targetFrosted) {
                remaining = 1;
                extended = true;
            }
        }

        Move next(State s, int turn, Move suggestion, boolean transition,
                boolean obstacle, boolean pillar, boolean shielding, boolean far) {
            if (transition || s.phase != phase)
                reset();
            phase = s.phase;
            assisted = false;
            Move counter = null;
            if (obstacle || pillar) {
                if (s.range < 4)
                    counter = phase == 3 && remaining == 1 ? Move.ECLIPSE : Move.WAVE;
                else
                    counter = phase >= 2 && s.last == Move.DASH ? Move.LANCE : Move.DASH;
            } else if (far) {
                counter = switch (phase) {
                case 3 -> s.last == Move.THUNDER ? Move.STAR : (s.last == Move.STAR ? Move.PETAL : Move.THUNDER);
                case 2 -> s.last == Move.THUNDER ? Move.STAR : (s.last == Move.STAR ? Move.HAIL : Move.THUNDER);
                default -> s.last == Move.HAIL ? Move.FROST : Move.HAIL;
                };
            } else if (shielding) {
                if (s.suitable(Move.TAIL) && (pending() || s.last == Move.RING))
                    counter = Move.TAIL;
                else
                    counter = s.suitable(Move.RING) ? Move.RING : Move.WAVE;
            }
            if (pending()) {
                remaining--;
                current = counter != null ? counter : follow(s);
                return current;
            }
            openers++;
            extended = false;
            if (transition && phase >= 2)
                current = phase == 2 ? Move.THUNDER : Move.STAR;
            else if (counter != null)
                current = counter;
            else if (s.suitable(suggestion) && suggestion != Move.ECLIPSE) {
                assisted = true;
                current = suggestion;
            } else if (phase == 1 && openers % 4 == 0 && s.suitable(Move.HAIL)) {
                current = Move.HAIL;
            } else {
                current = s.local(turn);
                if (current == Move.ECLIPSE)
                    current = s.suitable(Move.STAR) ? Move.STAR : Move.THUNDER;
            }
            remaining = switch (phase) {
            case 1 -> openers % 4 == 0 ? 1 : 0;
            case 2 -> 1;
            default -> current == Move.STAR ? 2 : 1;
            };
            return current;
        }

        private Move follow(State s) {
            // Alternate the arena finisher with regal aerial sorcery & dragon martial arts.
            if (phase == 3 && remaining == 0 && (openers & 1) != 0 && current != Move.ECLIPSE)
                return Move.ECLIPSE;
            if (phase == 3 && current == Move.STAR) {
                if ((openers & 1) == 0 && s.suitable(Move.LANCE))
                    return Move.LANCE;
                return s.suitable(Move.PETAL) ? Move.PETAL : Move.THUNDER;
            }
            if (phase >= 2 && s.lastHit) {
                if (s.range <= 9 && s.suitable(Move.WAVE))
                    return Move.WAVE;
                if (s.suitable(Move.THUNDER))
                    return Move.THUNDER;
                if (s.suitable(Move.FROST))
                    return Move.FROST;
            }
            if (current == Move.LANCE || current == Move.DASH) {
                if (s.suitable(Move.TAIL))
                    return Move.TAIL;
                return s.suitable(Move.RING) ? Move.RING : Move.WAVE;
            }
            if (phase == 1 && current == Move.HAIL) {
                if (s.suitable(Move.FROST))
                    return Move.FROST;
                return s.suitable(Move.WAVE) ? Move.WAVE : Move.TAIL;
            }
            if (phase >= 2 && current == Move.THUNDER) {
                if (s.suitable(Move.STAR))
                    return Move.STAR;
                return s.suitable(Move.WAVE) ? Move.WAVE : Move.FROST;
            }
            if (s.suitable(Move.TAIL))
                return Move.TAIL;
            if (s.suitable(Move.WAVE))
                return Move.WAVE;
            if (s.suitable(Move.FROST))
                return Move.FROST;
            if (s.suitable(Move.RING))
                return Move.RING;
            return Move.HAIL;
        }
    }

    static boolean ring(double radius) {
        return radius >= 3.25 && radius <= 12;
    }

    static final double SWEEP = Math.toRadians(74);

    static boolean tail(double r, double forward, double dy) {
        return r >= 3 && r <= 15 && forward >= r * Math.cos(SWEEP) && Math.abs(dy) < .65;
    }

    static double waveTick(double age) {
        return age >= 22 ? age - 22 : age;
    }

    static double wave(double step) {
        return .8 + step * .77;
    }

    static double ray(int i, boolean second) {
        return Math.PI * (i + (second ? .5 : 0)) / 3;
    }

    static double lanes(int i) {
        return i * 4.6;
    }

    static boolean crossing(double x, double z, boolean second) {
        for (int i = 0; i < 6; i++) {
            double a = ray(i, second), c = Math.cos(a), s = Math.sin(a);
            if (Math.abs(x * c - z * s) <= .91 && z * c + x * s >= 0 && z * c + x * s <= 17)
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
        return Math.toRadians(-26.0 + 52.0 * s);
    }

    private Battle() {
    }
}
