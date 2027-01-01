package dev.jixue.combat;

import static dev.jixue.combat.Battle.Move.Guard.*;
import static java.lang.Integer.MAX_VALUE;

public final class Battle {
    // At age one the second volley locks a new footprint. Reserve a full warning after that lock.
    public static final int HAIL_LOCK = 1, HAIL_LEAD = 16, HAIL_REPEAT = HAIL_LOCK + HAIL_LEAD;
    public static final int DASH_WAKE = 10, VORTEX_REPEAT = 10, BOLT_INTERVAL = 15;
    public static final int INTERCEPT_WINDUP = 26;
    public static final int FIRST_WAKE = 12, FIRST_PASS = 14, RETURN_WAKE = 28;

    public enum Move {
        // Wire ID, tier, windup, damage, duration, range, low pass, warning, lead, guard, pulse ticks in order.
        TAIL     ( 1, 1, 45, 11, 19, 3,        15,  true, Warning.SWEEP,     12, LATE, TAIL_IMPACT),
        FROST    ( 2, 1, 30,  9, 18, 0,        22, false, Warning.BREATH,    14, NONE, 0),
        DASH     ( 3, 1, 32, 12, 14, 4,        24,  true, Warning.LANE,      14, ASCENDED, 0, DASH_WAKE),
        HAIL     ( 4, 1, 36, 10, HAIL_REPEAT + 4, 0, MAX_VALUE, false, Warning.MARKS, HAIL_LEAD, NONE, 0, HAIL_REPEAT),
        RING     ( 5, 1, 34, 11, 20, 3,        23, false, Warning.VORTEX,    24, NONE, 0, VORTEX_REPEAT),
        WAVE     ( 6, 1, 34,  8, 45, 0,        22,  true, Warning.SHOCKWAVE, 12, ALWAYS, 0, SECOND_CLAW),
        STAR     ( 7, 2, 38,  9, 28, 0,        22, false, Warning.RAYS,      16, LATE, 0, SECOND_BLOOM),
        LANCE    ( 8, 2, 30, 11, 32, 5,        20,  true, Warning.LANE,      14, ASCENDED, 0, FIRST_WAKE, RETURN_BITE, RETURN_WAKE),
        THUNDER  ( 9, 2, 34,  8, 33, 0, MAX_VALUE, false, Warning.MARKS,     16, ALWAYS, 0, BOLT_INTERVAL, BOLT_INTERVAL * 2),
        PETAL    (10, 3, 40, 10, 28, 0, MAX_VALUE, false, Warning.BLOOM,     20, LATE, 0, SECOND_BLOOM),
        ECLIPSE  (11, 3, 46, 11, 82, 0, MAX_VALUE, false, Warning.STORM,     20, ALWAYS, 0, SECOND_BLOOM, SLAM, AFTERSHOCK),
        SKYFALL  (12, 2, 56, 16, 37, 0, MAX_VALUE, false, Warning.SHOCKWAVE, 56, ALWAYS, 0, SKY_IMPACT),
        CYCLONE  (13, 1, 24, 10,  8, 0, MAX_VALUE, false, Warning.VORTEX,    24, ALWAYS, 0),
        REBOUND  (14, 2, 28, 13,  8, 0, MAX_VALUE, false, Warning.MARKS,     28, ALWAYS, 0);

        public enum Warning { SWEEP, BREATH, LANE, MARKS, VORTEX, SHOCKWAVE, RAYS, BLOOM, STORM }
        public enum Threat { ICE, SOLAR_GOLD, JADE }
        enum Guard { NONE, LATE, ASCENDED, ALWAYS }

        public final int id, wind, damage, lead;
        private final boolean lowPass;
        public final Warning warning;
        private final int tier, duration, minRange, maxRange;
        private final Guard guard;
        private final int[] pulses;

        Move(int id, int tier, int wind, int damage, int duration, int minRange, int maxRange, boolean lowPass,
                Warning warning, int lead, Guard guard, int... pulses) {
            this.id = id;
            this.tier = tier;
            this.wind = wind;
            this.damage = damage;
            this.duration = duration;
            this.minRange = minRange;
            this.maxRange = maxRange;
            this.lowPass = lowPass;
            this.warning = warning;
            this.lead = lead;
            this.guard = guard;
            this.pulses = pulses;
        }

        public final String title = "move.jixue." + name().toLowerCase(java.util.Locale.ROOT);
        public boolean lowPass() { return lowPass; }
        public int duration() { return duration; }
        int tier() { return tier; }

        public boolean inRange(int range) {
            return range >= minRange && range <= maxRange;
        }

        public boolean heavy(int age) {
            return switch (this) {
            case DASH -> true;
            case LANCE -> biting(age);
            case TAIL -> age <= 12;
            case WAVE -> age <= 3 || age >= SECOND_CLAW - 5 && age <= SECOND_CLAW + 2;
            case SKYFALL -> age <= SKY_IMPACT;
            case ECLIPSE -> age >= 36 && age <= SLAM + 1;
            default -> false;
            };
        }

        public boolean impact(int age) {
            return this == SKYFALL && age == SKY_IMPACT
                    || this == WAVE && pulse(age) || this == ECLIPSE && age == SLAM;
        }

        public boolean pulse(int age) {
            for (int tick : pulses)
                if (tick == age)
                    return true;
            return false;
        }

        int warningTicks(int clock, int severed) {
            for (int tick : pulses)
                if (tick > clock && tick - clock <= (this == HAIL ? HAIL_LEAD : 12) && !CombatMechanics.missingBolt(severed, this, tick))
                    return tick - clock;
            return 0;
        }

        public int windup(int phase, boolean ascended) {
            if (this == SKYFALL || this == CYCLONE || this == REBOUND)
                return wind;
            if (this == ECLIPSE)
                return ascended ? 72 : 76;
            int base = this == TAIL ? Math.max(28, wind - 5 * (phase - 1))
                    : Math.max(16, wind - 4 * (phase - 1));
            return ascended ? Math.max(14, (int) Math.round(base * .85)) : base;
        }

        public boolean breaksGuard(int phase, boolean ascended) {
            return guard == ALWAYS || guard == LATE && phase >= 2 || guard == ASCENDED && ascended;
        }

        public Threat threat(int phase, boolean ascended, boolean safe) {
            return safe ? Threat.JADE : breaksGuard(phase, ascended) ? Threat.SOLAR_GOLD : Threat.ICE;
        }

        public static final int CAST_MASK = 15;
        private static final Move[] BY_ID = new Move[CAST_MASK + 1];
        static {
            for (Move move : values()) {
                int id = move.id;
                if (id < 1 || id > CAST_MASK || BY_ID[id] != null)
                    throw new IllegalStateException("Invalid cast ID " + id);
                BY_ID[id] = move;
            }
        }

        public static Move fromCast(int id) {
            return (id & ~CAST_MASK) == 0 ? BY_ID[id] : null;
        }
    }

    public static boolean isRush(Move move) {
        return move == Move.DASH || move == Move.LANCE;
    }

    public static boolean needsFacing(Move m) {
        return m == Move.FROST || isRush(m) || m == Move.TAIL;
    }

    public static boolean openLane(int phase, int range, int speed, boolean visible, boolean circling, boolean retreating) {
        return visible && range <= 21 && !circling && (retreating || speed <= 10 + 5 * phase);
    }

    public record State(int phase, int bossHealth, int playerHealth, int range, int party, boolean blocking,
            int speed, int incoming, Move last, boolean lastHit) {
        // Only observed movement matters. A bow, a meal and an idle player look alike.
        public boolean openLane(boolean visible, boolean circling, boolean retreating) {
            return Battle.openLane(phase, range, speed, visible, circling, retreating);
        }

        // A committed follow-up still resolves. After the whole pass, open a
        // new exchange from altitude instead of rolling into another dive.
        boolean needsSky() {
            return last != null && (last.lowPass() || last == Move.ECLIPSE);
        }

        boolean suitable(Move m) {
            return m != null && m != last && m.tier() <= phase && m.inRange(range);
        }
    }

    public static final int RETURN_LOCK = 10, RETURN_BITE = 19;
    public static final int SLAM = 48, FAULT_WARNING = SLAM + 6, AFTERSHOCK = SLAM + 28;
    public static final double FAULT_START = 2.5, FAULT_END = 14, FAULT_WIDTH = 1.15;
    public static final double INNER = 3.95, OUTER = 11.3;
    public static final double RING_INNER = 3.25, RING_OUTER = 12, THUNDER_RADIUS = 2.62;
    public static final double STAR_WIDTH = .91, STAR_REACH = 17, WAVE_HALF = .88;
    public static final int SECOND_BLOOM = 24;
    static final double BITE_RADIUS = 2.75;
    public static final double FROST_HALF = 11, FROST_SWEEP = 26, FROST_EDGE = FROST_SWEEP + FROST_HALF;
    public static final double FROST_INNER = 1.5, FROST_REACH = 17.5, HAIL_RADIUS = 2.85;
    private static final double SIN_60 = Math.sqrt(3) * .5;
    public static final double EYE_HEIGHT = 37.65;
    // Reaction time + three full draws, two releases and the last arrow's
    // flight to the cloud must fit after the player can actually see the pupil.
    public static final int OPEN_EYE = -66, CLOSE_EYE = 34, ALL_CHANNELS = 7;
    public static final double SAFE_SLOPE = FAULT_WIDTH / FAULT_START;

    public static boolean eyeOpen(int clock) {
        return clock >= OPEN_EYE && clock < CLOSE_EYE;
    }

    public static boolean columnOpen(double clock) {
        return clock >= SLAM && clock < AFTERSHOCK;
    }

    // A stroke feeds two opposite rays. Target the intact pair most nearly
    // aligned with the shooter (or the pylon used to ground the stroke).
    public static int cutChannel(int cut, double x, double z) {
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

    public static boolean cutRay(int cut, int ray) {
        return (cut & 1 << (ray % 3)) != 0;
    }

    public static double channelPower(int cut) {
        return (3 - Integer.bitCount(cut & ALL_CHANNELS)) / 3.;
    }

    // Shared by the moving wave, ground telegraph, HUD, and physical faults.
    // The small impact crater itself is never safe.
    public static boolean shelter(int cut, double x, double z) {
        if (cut == 0 || x * x + z * z < FAULT_START * FAULT_START)
            return false;
        return (cut & 1) != 0 && Math.abs(x) <= SAFE_SLOPE * Math.abs(z)
                || (cut & 2) != 0 && Math.abs(.5 * x - SIN_60 * z) <= SAFE_SLOPE * Math.abs(SIN_60 * x + .5 * z)
                || (cut & 4) != 0 && Math.abs(.5 * x + SIN_60 * z) <= SAFE_SLOPE * Math.abs(SIN_60 * x - .5 * z);
    }

    // The eye stays calm, and the last half-second before the first strike is always free of wind.
    public static double gale(double clock, double radius) {
        if (clock <= -32 || clock >= -10 || radius <= 5 || radius >= 24)
            return 0;
        return .18 * Math.sin(Math.PI * (clock + 32) / 22) * Math.min(1., (radius - 5) / 4);
    }

    public static boolean exposed(Move move, double age) {
        return move == Move.LANCE && age >= RETURN_LOCK && age < RETURN_BITE;
    }

    // Only the muzzle contact widens. Spells, wakes and the lanes between sigils stay dodgeable.
    public static double rushWidth(Move move, float scale) {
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

    public static boolean breaksReturn(Move move, int age, boolean weakpoint, float dealt) {
        return weakpoint && dealt >= 3 && exposed(move, age);
    }

    // Three diameters in world space. The lit strips end at the same flat caps as the hit area.
    public static boolean faultHit(double x, double z, double dy) {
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
    public static boolean biting(int age) { return age < FIRST_PASS || age >= RETURN_BITE; }

    public static int lanceWakeTick(int mark) {
        return switch (mark) {
        case 0, 1 -> FIRST_WAKE;
        case 2 -> RETURN_WAKE;
        default -> Integer.MAX_VALUE;
        };
    }

    public static boolean lanceWakeHits(int mark, int age, double range, double height) {
        return lanceWakeTick(mark) == age && range <= 2.55 && Math.abs(height) < 4.5;
    }

    public static int phase(float ratio) {
        return ratio > .66F ? 1 : ratio > .33F ? 2 : 3;
    }

    public static final int STORM_INTERVAL = 480;

    public static final float WARD_FRACTION = .14F;
    public static final float DUEL_RESERVE = .04F;

    public static final double SKY_CORE = 4, SKY_WAVE_HALF = 1.15;
    public static final int SKY_IMPACT = 16, DOME_WIND = 150, DOME_RAIN = 70;
    public static final int DOME_TICKS = DOME_WIND + DOME_RAIN;

    public static float wardHealth(float hp, float max, boolean duel, int duelBeat) {
        if (!duel)
            return Math.max(hp, max * WARD_FRACTION);
        return duelBeat == 0 ? Math.max(hp, max * DUEL_RESERVE) : hp;
    }

    public static int nextPhase(int current, float ratio) {
        return Math.min(current + 1, phase(ratio));
    }

    public static boolean lastStand(float ratio) {
        return ratio > 0 && ratio <= WARD_FRACTION;
    }

    public enum Opening {
        NONE(1), MINOR(1.25F), MAJOR(1.5F), BREAK(0);

        public final float pressure;
        Opening(float pressure) { this.pressure = pressure; }
        public boolean boarding() { return this == MAJOR || this == BREAK; }
    }

    public enum Link { OPEN, PRESS, FENCE, STRIKE, INTERCEPT, LANDING, RETURN, FUNNEL, STORM, SWEEP, HEAVY, DUEL, LURE }

    /** Decide on contact, then check range and cover again before committing the next cast. */
    public static final class Chain {
        public final CombatDirector director = new CombatDirector();
        private Move current, lastPass, scripted;
        private boolean ascended, respite, taughtLure, precise;
        private Opening opening = Opening.NONE;

        public void script(Move opener) { scripted = opener; }
        public void difficulty(boolean ascended) { this.ascended = ascended; }
        private Link step = Link.OPEN, queued = Link.OPEN;
        private boolean punished, lastHit;
        private int depth, phase, spells, passes;

        public void reset() {
            director.reset();
            resetLinks();
        }

        public void resetLinks() {
            current = lastPass = null;
            spells = passes = 0;
            depth = phase = 0;
            step = queued = Link.OPEN;
            respite = punished = lastHit = precise = false;
            opening = Opening.NONE;
        }

        boolean pending() { return queued != Link.OPEN; }
        boolean canRecover() { return current != null && !pending(); }
        boolean spentCombo() { return respite && !director.passiveOrbit(); }
        public Link step() { return step; }
        public Opening opening() { return opening; }
        public boolean taughtLure() { return taughtLure; }
        public void taughtLure(boolean value) { taughtLure = value; }

        public Move lure(int tier) {
            resetLinks();
            phase = tier;
            depth = passes = 1;
            step = Link.LURE;
            return current = lastPass = Move.DASH;
        }

        // The first challenge is independent of the optional STAR -> PETAL pursuit.
        // Once committed, breaking the cast spends it just like a successful dodge.
        public Move challenge() {
            resetLinks();
            phase = 3;
            step = Link.STORM;
            depth = 1;
            return current = Move.ECLIPSE;
        }

        void holdStorm() {
            if (queued == Link.STORM)
                queued = Link.OPEN;
        }

        public Move special(Move move, int tier) {
            resetLinks();
            phase = tier;
            depth = 1;
            return current = move;
        }

        public Move duel(State s, int beat) {
            resetLinks();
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
            finish(hit, countered, frosted, escaped, openLane, false);
        }

        void finish(boolean hit, boolean countered, boolean frosted, boolean escaped, boolean openLane,
                boolean evaded) {
            precise = !hit && evaded;
            resolve(hit, countered, frosted, escaped, openLane);
            lastHit = hit;
            opening = Opening.NONE;
            if (current == null)
                return;
            respite = director.finish(current, hit, punished, ascended);
            if (respite)
                queued = Link.OPEN;
            if (pending())
                return;
            if (punished || step == Link.DUEL && precise)
                opening = Opening.MAJOR;
            else if (precise || !hit && (step == Link.HEAVY || current == Move.ECLIPSE || current == Move.SKYFALL))
                opening = Opening.MINOR;
        }

        private void resolve(boolean hit, boolean countered, boolean frosted, boolean escaped, boolean openLane) {
            boolean lesson = step == Link.LURE && !hit && !taughtLure;
            taughtLure |= lesson;
            punished = countered || lesson;
            queued = Link.OPEN;
            if (punished || precise || step == Link.LURE && !hit || depth >= 3 || passes >= 2 || current == null
                    || step == Link.PRESS || step == Link.HEAVY || step == Link.DUEL)
                return;
            queued = switch (current) {
            case FROST -> hit && frosted ? Link.FENCE : Link.OPEN;
            case HAIL -> step == Link.FENCE
                    ? (escaped ? Link.INTERCEPT : phase >= 2 ? Link.STRIKE : Link.SWEEP)
                    : phase >= 2 && depth == 1 && director.passiveOrbit() ? Link.INTERCEPT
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
            // A follow-up spell counts towards the same limit as an opener.
            if (spells >= 3 && queued != Link.INTERCEPT && queued != Link.STORM && queued != Link.SWEEP)
                queued = Link.OPEN;
        }

        private int followThrough() {
            int last = current.duration() - 1;
            while (last > 0 && !StrikeZone.resolves(current, last))
                last--;
            return current.duration() - 1 - last;
        }

        int rest(boolean ascended) {
            if (!canRecover())
                return 0;
            if (opening == Opening.MAJOR)
                return step == Link.LURE ? 48 : ascended ? 40 : 44;
            if (opening == Opening.MINOR)
                return step == Link.HEAVY || current == Move.ECLIPSE || current == Move.SKYFALL
                        ? (ascended ? 36 : 40) : (ascended ? 32 : 36);
            if (step == Link.DUEL)
                return current == Move.DASH ? 26 : 14;
            if (respite || step == Link.HEAVY || current == Move.SKYFALL)
                return lastHit ? (ascended ? 35 : 40) : (ascended ? 18 : 22);
            if (step == Link.PRESS)
                return ascended ? 19 : 22;
            if (!current.lowPass() && depth < 2)
                return 0;
            return Math.max(16, 22 - (ascended ? 4 : 0) - (phase - 1) * 2);
        }

        int gap(boolean ascended) {
            if (current == null || rest(ascended) > 0)
                return 0;
            if (pending())
                return ascended && phase == 3 ? 1 : 2;
            // Count the quiet frames after the last pulse towards the turn, not on top of it.
            return Math.max(3, 16 - phase * 2 - (ascended ? 3 : 0) - followThrough());
        }

        public int windup(boolean ascended) {
            int base = current.windup(phase, ascended);
            return switch (step) {
            case OPEN, STORM -> base;
            case LURE -> 38;
            // The sweep needs time to carry the hips around before the tip releases.
            case DUEL -> current == Move.DASH ? 32 : current == Move.TAIL ? 30 : Math.clamp(base, 18, 23);
            case PRESS -> Math.min(base, 24 - phase - (ascended ? 2 : 0));
            case FENCE -> Math.min(base, ascended ? HAIL_LEAD : HAIL_LEAD + 2);
            case STRIKE -> Math.min(base, ascended ? 13 : 16);
            case FUNNEL -> Math.min(base, 19);
            case LANDING -> 16;
            case HEAVY -> Math.max(base, ascended ? 26 : 30);
            case INTERCEPT -> ascended ? 23 : INTERCEPT_WINDUP;
            default -> Math.min(base, current == Move.TAIL ? 25 : 20);
            };
        }

        public Move next(State s, int turn, Move suggestion, boolean transition, boolean obstacle, boolean pillar,
                boolean shielding, boolean circling, boolean fleeing) {
            if (suggestion == null)
                suggestion = scripted;
            if (transition || s.phase != phase)
                resetLinks();
            phase = s.phase;
            respite = punished = lastHit = precise = false;
            opening = Opening.NONE;
            step = queued;
            if (step == Link.PRESS && !s.openLane(!obstacle, circling, fleeing)
                    || step == Link.INTERCEPT && depth == 1 && !director.passiveOrbit())
                step = Link.OPEN;
            queued = Link.OPEN;
            Move pick = null;
            if (spells >= 3 && s.range <= 24 && step != Link.INTERCEPT && step != Link.STORM && step != Link.SWEEP) {
                step = Link.OPEN;
                pick = s.range < 4 ? Move.WAVE
                        : s.range <= 15 && lastPass != Move.TAIL && !fleeing ? Move.TAIL
                        : s.range <= 22 && lastPass != Move.WAVE && !fleeing ? Move.WAVE
                        : phase >= 2 && lastPass == Move.DASH && s.range <= 20 ? Move.LANCE : Move.DASH;
            } else if (obstacle || pillar) {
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
            } else if (shielding && (step != Link.OPEN || s.last == null)) {
                boolean counter = step == Link.LANDING || !s.needsSky();
                step = Link.OPEN;
                Move answer = counter && s.suitable(Move.WAVE) ? Move.WAVE : phase >= 2 ? Move.THUNDER : Move.HAIL;
                if (s.suitable(answer))
                    pick = answer;
            } else if (step != Link.OPEN) {
                pick = switch (step) {
                case PRESS -> (current == Move.RING || current == Move.HAIL) && s.range >= 5 && s.range <= 17
                        ? Move.FROST : current == Move.HAIL ? phase >= 2 ? Move.THUNDER : Move.DASH : Move.HAIL;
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
                    pick = phase == 2 ? Move.SKYFALL : Move.STAR;
                else if (s.suitable(suggestion) && suggestion != Move.ECLIPSE && !(s.needsSky() && suggestion.lowPass())) {
                    pick = suggestion;
                } else if (phase >= 2 && !shielding && Move.DASH.inRange(s.range) && s.suitable(Move.HAIL)
                        && director.canIntercept()) {
                    pick = Move.HAIL;
                } else
                    pick = director.choose(s, turn, circling, fleeing, ascended);
            }
            if (pick.lowPass() || pick == Move.ECLIPSE) {
                if (passes++ == 0)
                    lastPass = pick;
                spells = 0;
            } else {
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

    public static final double SWEEP = Math.toRadians(74);
    public static final double TAIL_HALF = 1.05, TAIL_SPEED = 2, SLAM_HALF = .94;
    public static final int TAIL_IMPACT = 4, TAIL_END = TAIL_IMPACT + 6;

    public static double tailFront(double age) {
        return Math.clamp(3 + TAIL_SPEED * (age - TAIL_IMPACT), 3, 15);
    }

    static boolean tail(double r, double forward, double dy) {
        return r >= 3 && r <= 15 && forward >= r * Math.cos(SWEEP) && Math.abs(dy) < .65;
    }

    public static final int SECOND_CLAW = 22;
    static final double WAVE_SPEED = .77;
    public static final double SLAM_EDGE = wave(19) + SLAM_HALF;

    public static double waveTick(double age) {
        return age >= SECOND_CLAW ? age - SECOND_CLAW : age;
    }

    public static double wave(double step) {
        return .8 + step * WAVE_SPEED;
    }

    public static double ray(int i, boolean second) {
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

    public static boolean crossing(double x, double z, boolean second) {
        for (int i = 0; i < 6; i++) {
            int idx = second ? i + 6 : i;
            double c = RAY_Z[idx], s = RAY_X[idx];
            if (Math.abs(x * c - z * s) <= STAR_WIDTH && z * c + x * s >= 0 && z * c + x * s <= STAR_REACH)
                return true;
        }
        return false;
    }

    public static double breathAngle(double age) {
        double u = Math.clamp(age / 17.0, 0.0, 1.0);
        double s = u * u * u * (10.0 - 15.0 * u + 6.0 * u * u);
        return Math.toRadians(FROST_SWEEP * (2 * s - 1));
    }

    private Battle() {
    }
}
