package dev.jixue.combat;

import static dev.jixue.math.Easing.smooth;

import static java.lang.Math.*;

/**
 * Pure presentation math and cue-event protocol shared between server cues,
 * client camera trauma, HUD smoothing, and offline unit tests (no Minecraft bootstrap).
 */
public final class Presentation {
    static final int NONE = 0;
    public static final int OPENING = 1;
    public static final int PHASE2 = 2;
    public static final int PHASE3 = 3;
    public static final int ROAR_BLAST = 4;
    public static final int PARRY = 5;
    public static final int SHATTER = 6;
    public static final int CRIT_HEAD = 7;
    public static final int SLAM_WAVE = 8;
    public static final int SLAM_ECLIPSE = 9;
    public static final int AFTERSHOCK = 10;
    public static final int FLYBY_GUST = 11;
    public static final int DEATH = 12;
    public static final int CRASH = 13;
    public static final int ORB_BREAK = 14;
    public static final int EVADE = 15;
    public static final int REVERSAL_CATCH = 16;
    public static final int REVERSAL_RELEASE = 17;
    public static final int PYLON_SNARE = 18;
    public static final int EXECUTION = 19;
    public static final int DIVE_LOCK = 20;
    public static final int FALLING = 21;
    public static final int LAST_STAND = 22, FIRST_EYE = 23, BUCK = 24, DOUBLE_RETURN = 25;

    public static double punch(int kind, int frame) {
        double force = switch (kind) {
            case PARRY -> 3.4;
            case SHATTER, REVERSAL_RELEASE -> 4.4;
            case EXECUTION, FIRST_EYE, DOUBLE_RETURN -> 5.2;
            default -> 0;
        };
        return force * switch (frame) {
            case 0 -> -1.;
            case 1 -> -.52;
            case 2 -> .34;
            case 3 -> .13;
            default -> 0.;
        };
    }


    public static final int STAGGER_DURATION = 68;
    public static final int DEATH_TICKS = 240, VICTORY_TICK = 182, REST_TICK = 170;
    public static final int DRAW_TICKS = 36, RECOIL_TICKS = 9;

    // The line loads up twice and gives under tension. Backing off immediately
    // slackens it. Both time and horizontal separation must reach the end.
    public static int sinewPull(double extension, int ticks) {
        double raw = min(extension / 4., ticks / (double) DRAW_TICKS);
        if (raw >= 1) return 100;
        if (!(raw > 0)) return 0;
        double stage = floor(3 * raw), u = 3 * raw - stage;
        return (int) (100 * (stage + .18 * u + .82 * smooth(u)) / 3);
    }

    public static int sinewStage(int percent) {
        return percent >= 100 ? 3 : percent >= 66 ? 2 : percent >= 33 ? 1 : 0;
    }

    public static double sinewRecoil(double ticks) {
        return smooth(ticks / RECOIL_TICKS);
    }

    public static double horizon(double distance) {
        return smooth((distance - 88) / 56) * smooth((284 - distance) / 24);
    }

    public static double cyclone(double time) {
        return smooth((time - Battle.OPEN_EYE + 6) / 22) * smooth((Battle.SLAM + 30 - time) / 30);
    }

    // Six sparks light the sky in sequence. Leave the heartbeat before the dive dark.
    public static double leader(double time, int arm) {
        double peak = -39 + 4 * arm;
        return smooth(1 - abs(time - peak) / 4.);
    }

    public enum Response {
        NONE("", 0), OUT("hud.jixue.out", 0xFFFFB290), IN("hud.jixue.in", 0xFFFFB290),
        AWAY("hud.jixue.away", 0xFFFFB290), GALE("hud.jixue.gale", 0xFF91E9FF),
        HOLD("hud.jixue.hold", 0xFF8CF6D8), BRACE("hud.jixue.brace_wave", 0xFFFFDE99),
        SAFE("hud.jixue.safe", 0xFF8CF6D8), CENTRE("hud.jixue.centre", 0xFFFFB290),
        OUTSIDE("hud.jixue.outside", 0xFFFFB290), EXIT("hud.jixue.exit", 0xFFFFB290),
        JUMP("hud.jixue.jump_now", 0xFFFFA064), STEP("hud.jixue.step", 0xFFFFAA7D),
        CLEAR("hud.jixue.clear", 0xFF8CF6D8), SHELTER("hud.jixue.shelter", 0xFF82FFE2),
        RISE("hud.jixue.rise", 0xFF8CF6D8);

        public final String text;
        public final int color;
        Response(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }

    // Distance from the camera to a conservative cylinder around one leaning
    // ice tooth. Only opaque ornaments shrink. The floor cue remains complete.
    public static double iceScale(double x, double y, double z, double width, double height, double lean) {
        double gap = max(0, max(y, -y - height));
        double radial = x * x + z * z, pad = .71 * width + abs(lean);
        if (gap >= 1.9 || radial >= (pad + 1.9) * (pad + 1.9))
            return 1;
        double edge = max(0, sqrt(radial) - pad);
        return smooth((edge * edge + gap * gap - .25) / (1.9 * 1.9 - .25));
    }

    // Use the impact clock, including the delayed dive and the tail's first contact.
    public static boolean heavyWarning(Battle.Move move, Battle.Link step, int clock) {
        int impact = clock + 12;
        return move.impact(impact) || step == Battle.Link.HEAVY
                && (move == Battle.Move.TAIL && impact == Battle.TAIL_IMPACT
                    || (move == Battle.Move.DASH || move == Battle.Move.THUNDER) && impact == 0);
    }

    // Both crests travel from the same mark. The cue follows the approaching
    // front, including inner lanes where the second jump precedes the second impact.
    public static Response clawResponse(int clock, double radius, double height) {
        if (clock >= Battle.Move.WAVE.duration() || Math.abs(height) >= .65)
            return Response.NONE;
        double arrival = (radius - Battle.wave(0)) / Battle.WAVE_SPEED;
        int last = Battle.Move.WAVE.duration() - Battle.SECOND_CLAW - 1;
        if (radius >= Battle.wave(last) + Battle.WAVE_HALF)
            return Response.NONE;
        boolean second = clock >= Battle.SECOND_CLAW || radius >= Battle.wave(Battle.SECOND_CLAW - 1) + Battle.WAVE_HALF
                || arrival - clock < -1.25;
        return waveCue(clock, second ? Battle.SECOND_CLAW : 0, arrival, Battle.WAVE_HALF);
    }

    public static Response tailResponse(int clock, double radius, double along, double height) {
        if (clock > Battle.TAIL_END || !Battle.tail(radius, along, height))
            return Response.NONE;
        double arrival = (radius - Battle.tailFront(Battle.TAIL_IMPACT)) / Battle.TAIL_SPEED;
        return jumpCue(clock - Battle.TAIL_IMPACT, arrival, Battle.TAIL_HALF / Battle.TAIL_SPEED);
    }

    public static Response skyfallResponse(int clock, double radius, double height) {
        if (clock < -Battle.Move.SKYFALL.lead || clock >= Battle.Move.SKYFALL.duration())
            return Response.NONE;
        if (clock <= Battle.SKY_IMPACT && radius <= Battle.SKY_CORE)
            return abs(height) < 12 ? Response.EXIT : Response.NONE;
        int last = Battle.Move.SKYFALL.duration() - 1 - Battle.SKY_IMPACT;
        if (abs(height) >= .65 || radius > Battle.wave(last) + Battle.SKY_WAVE_HALF)
            return Response.NONE;
        return waveCue(clock, Battle.SKY_IMPACT, (radius - Battle.wave(0)) / Battle.WAVE_SPEED, Battle.SKY_WAVE_HALF);
    }

    private static Response waveCue(int clock, int start, double arrival, double halfWidth) {
        return jumpCue(clock - start, arrival, halfWidth / Battle.WAVE_SPEED);
    }

    // Reserve five ticks to react and three to clear the front edge. The crest
    // cannot hit before spawn, even if the player is inside its initial radius.
    private static Response jumpCue(int age, double arrival, double halfDuration) {
        if (arrival - age < -1.25 || arrival - age > 14)
            return Response.NONE;
        double first = max(0, ceil(arrival - halfDuration));
        return first - age <= 8 ? Response.JUMP : Response.BRACE;
    }

    // The first rings use the led sigil, the physical wave and the six faults use the launch centre.
    // Give the nearer exit for the outer ring. Don't tell someone beyond it to run back through it.
    static Response eclipseResponse(int clock, double x, double y, double z) {
        double r2 = x * x + z * z;
        if (clock < -Battle.Move.ECLIPSE.lead)
            return Battle.gale(clock, Math.sqrt(r2)) > 0 ? Response.GALE : Response.NONE;
        if (clock < 24) {
            if (Battle.petalHit(r2, clock >= 0))
                return clock < 0 ? Response.OUT
                        : Math.sqrt(r2) < (Battle.INNER + Battle.OUTER) / 2 ? Response.IN : Response.AWAY;
            return Battle.gale(clock, Math.sqrt(r2)) > 0 ? Response.GALE : Response.HOLD;
        }
        if (clock >= Battle.AFTERSHOCK)
            return Response.NONE;
        // A shockwave takes almost a second to reach the perimeter.
        if (clock < Battle.SLAM + 20 && r2 <= Battle.SLAM_EDGE * Battle.SLAM_EDGE && abs(y) < .65) {
            var cue = waveCue(clock, Battle.SLAM, (Math.sqrt(r2) - Battle.wave(0)) / Battle.WAVE_SPEED, Battle.SLAM_HALF);
            if (cue != Response.NONE)
                return cue;
        }
        if (clock >= Battle.FAULT_WARNING)
            return Battle.faultHit(x, z, y) ? Response.STEP : Response.CLEAR;
        return Response.NONE;
    }

    public static Response eclipseResponse(int clock, double x, double y, double z, int cut) {
        if (clock >= 29 && clock < Battle.AFTERSHOCK) {
            if (Battle.columnOpen(clock) && clock < Battle.AFTERSHOCK - 5
                    && y < CombatMechanics.BORROW_HEIGHT && CombatMechanics.UpdraftColumn.inside(x, y, z))
                return Response.RISE;
            if (Battle.shelter(cut, x, z) && x * x + z * z <= Battle.SLAM_EDGE * Battle.SLAM_EDGE)
                return Response.SHELTER;
        }
        return eclipseResponse(clock, x, y, z);
    }

    // The front travels from the tail towards the neck. Never scale the world-space skeleton.
    public static float remnant(int link, int count, double progress) {
        if (progress < .24)
            return 1;
        double u = (double) link / (count - 1);
        return (float) (1 - smooth((progress - (.74 - .50 * u)) / .09));
    }

    public static boolean nextBloom(Battle.Move move, double clock) {
        return clock >= Battle.SECOND_BLOOM - move.lead;
    }

    public static double thunderBeat(double clock) {
        return clock < 1 ? clock : clock < 16 ? clock - 15 : clock - 30;
    }

    /** Ticks until the next telegraphed hit, including follow-ups. Zero hides the prompt. */
    static int warningTicks(Battle.Move move, int clock) {
        return warningTicks(move, clock, 0);
    }

    public static int warningTicks(Battle.Move move, int clock, int severed) {
        if (move == null)
            return 0;
        if (clock < 0)
            return clock >= -move.lead ? -clock : 0;
        return move.warningTicks(clock, severed);
    }

    public static Response ringResponse(Battle.Move move, int clock, double distance) {
        if (move == Battle.Move.RING) {
            if (!Battle.ring(distance))
                return Response.SAFE;
            return distance < (Battle.RING_INNER + Battle.RING_OUTER) / 2 ? Response.CENTRE : Response.OUTSIDE;
        }
        if (!Battle.petalHit(distance * distance, clock >= 0))
            return Response.SAFE;
        if (clock < 0)
            return Response.EXIT;
        return distance < (Battle.INNER + Battle.OUTER) / 2 ? Response.CENTRE : Response.OUTSIDE;
    }

    public static String evadeHint(Battle.Move move, int clock) {
        return switch (move) {
            case TAIL, WAVE -> "hud.jixue.jump";
            case DASH, LANCE -> "hud.jixue.dodge";
            case FROST -> "hud.jixue.flank";
            case STAR -> "hud.jixue.rays";
            case RING -> "hud.jixue.inside";
            case CYCLONE -> "hud.jixue.land";
            case REBOUND -> "hud.jixue.return";
            case SKYFALL, HAIL, THUNDER -> "hud.jixue.leave";
            case PETAL, ECLIPSE -> clock < 0 ? "hud.jixue.outward" : clock < Battle.SECOND_BLOOM ? "hud.jixue.inward"
                    : clock < Battle.SLAM ? "hud.jixue.jump" : "hud.jixue.fault";
        };
    }

    public static int packCue(int seq, int kind) {
        return ((seq & 0x03FFFFFF) << 6) | (kind & 0x3F);
    }

    public static int cueSeq(int packed) {
        return packed >>> 6;
    }

    public static int cueKind(int packed) {
        return packed & 0x3F;
    }

    public static int cuePriority(int kind) {
        return switch (kind) {
        case FALLING, DEATH -> 5;
        case PYLON_SNARE, EXECUTION, FIRST_EYE, DOUBLE_RETURN, LAST_STAND -> 4;
        case SHATTER, OPENING, PHASE2, PHASE3, REVERSAL_RELEASE -> 3;
        case ORB_BREAK, PARRY, REVERSAL_CATCH -> 2;
        case CRIT_HEAD, FLYBY_GUST, EVADE, DIVE_LOCK -> 0;
        default -> 1;
        };
    }

    public static int hudWidth(int screenWidth, int toastWidth) {
        // Keep the normal center on wide displays. Shift just enough for the bar and side margins.
        int available = Math.max(160, screenWidth - toastWidth);
        return min(screenWidth, max(available, 2 * available - 312));
    }

    static double sat(double v) {
        return clamp(v, 0., 1.);
    }

    public static double skyCover(double storm, double ink) {
        // Even the first phase (.32) sustains a storm behind the receding ink.
        double battle = smooth(storm / .72);
        return battle + (1 - battle) * ink;
    }

    public static double distanceFalloff(double dist, double radius) {
        if (radius <= 0. || dist >= radius)
            return 0.;
        if (dist <= 0.)
            return 1.;
        double t = 1. - dist / radius;
        return t * t * (3. - 2. * t);
    }

    /** Multi-impulse damped harmonic camera trauma model (zero aim drift). */
    public static final class ShakeModel {
        private static final int MAX_SLOTS = 8;
        private static final double CUTOFF = -log(0.004);
        private final double[] amp = new double[MAX_SLOTS];
        private final double[] freq = new double[MAX_SLOTS];
        private final double[] decay = new double[MAX_SLOTS];
        private final double[] age = new double[MAX_SLOTS];
        private final double[] seed = new double[MAX_SLOTS];
        private final double[] fovPunch = new double[MAX_SLOTS];
        private final double[] rollBias = new double[MAX_SLOTS];
        private int cursor;
        private boolean active;

        public boolean active() {
            return active;
        }

        public record Sample(float yawDeg, float pitchDeg, float rollDeg, float fovDeltaDeg) {
            public static final Sample ZERO = new Sample(0f, 0f, 0f, 0f);
        }

        public void reset() {
            active = false;
            cursor = 0;
            for (int i = 0; i < MAX_SLOTS; i++) {
                amp[i] = 0.;
                fovPunch[i] = 0.;
            }
        }

        public void add(double amplitude, double frequencyHz, double decayRate, double fovKickDeg, double rollScale,
                double phaseSeed) {
            if (amplitude <= 1e-4 && abs(fovKickDeg) <= 1e-4)
                return;
            active = true;
            int idx = cursor++ & (MAX_SLOTS - 1);
            amp[idx] = clamp(amplitude, 0., 2.6);
            freq[idx] = clamp(frequencyHz, 4., 32.);
            decay[idx] = max(0.8, decayRate);
            age[idx] = 0.;
            seed[idx] = phaseSeed;
            fovPunch[idx] = clamp(fovKickDeg, -4.5, 4.5);
            rollBias[idx] = clamp(rollScale, 0., 1.8);
        }

        // Radius zero is a global cue. Only accepted impulses advance the phase seed.
        private void impulse(double distance, double radius, double strength, double hz, double damping,
                double zoom, double roll) {
            double gain = radius == 0 ? 1 : distanceFalloff(distance, radius);
            if (gain > .01)
                add(strength * gain, hz, damping, zoom * gain, roll, (cursor + 1) * 2.371);
        }

        public void triggerCue(int kind, double distance) {
            switch (kind) {
            case ROAR_BLAST -> impulse(distance, 64, 1.55, 9.5, 2.0, 2.8, 1.25);
            case SLAM_ECLIPSE -> impulse(distance, 64, 2.40, 15.0, 3.3, 3.6, 1.45);
            case DOUBLE_RETURN, LAST_STAND -> impulse(distance, 0, 2.40, 15.0, 3.3, 3.6, 1.45);
            case AFTERSHOCK -> impulse(distance, 54, 1.50, 18.0, 4.2, 1.7, 1.15);
            case SLAM_WAVE -> impulse(distance, 54, 1.45, 14.0, 4.0, 1.8, 1.05);
            case CRASH -> impulse(distance, 54, 1.65, 13.0, 3.5, 2.0, 1.20);
            case PARRY -> impulse(distance, 34, 0.96, 24.0, 8.5, 0, 1.45);
            case SHATTER -> impulse(distance, 54, 1.80, 14.0, 3.2, 0, 1.30);
            case ORB_BREAK -> impulse(distance, 54, 1.15, 18.0, 5.2, -2.1, 1.10);
            case REVERSAL_CATCH -> impulse(distance, 34, 0.75, 26.0, 9.0, -2.8, 1.30);
            case REVERSAL_RELEASE -> impulse(distance, 54, 1.95, 17.0, 3.8, 0, 1.35);
            case PYLON_SNARE -> impulse(distance, 64, 2.00, 13.0, 3.0, -2.8, 1.25);
            case EXECUTION -> impulse(distance, 64, 2.30, 15.0, 2.8, 0, 1.50);
            case CRIT_HEAD -> impulse(distance, 34, 0.45, 22.0, 9.5, -0.9, 0.85);
            case FLYBY_GUST -> impulse(distance, 34, 0.78, 8.5, 4.0, 1.4, 0.90);
            case DIVE_LOCK -> impulse(distance, 54, 0.62, 11.5, 5.5, -1.8, 0.80);
            case EVADE -> impulse(distance, 34, 0.26, 16.0, 10.0, 1.1, 0.65);
            case FALLING -> impulse(distance, 64, 1.70, 8.0, 1.5, 2.4, 1.0);
            }
        }

        public void advance(double dtSec) {
            if (!active || dtSec <= 0.)
                return;
            dtSec = min(dtSec, 0.15);
            active = false;
            for (int i = 0; i < MAX_SLOTS; i++) {
                if (amp[i] <= 1e-4 && abs(fovPunch[i]) <= 1e-4)
                    continue;
                age[i] += dtSec;
                // exp(-decay * age) < 0.004, without a second exponential per active slot.
                if (decay[i] * age[i] > CUTOFF) {
                    amp[i] = 0.;
                    fovPunch[i] = 0.;
                } else {
                    active = true;
                }
            }
        }

        public Sample sample(double screenEffectScale, double fovEffectScale) {
            double sScale = sat(screenEffectScale);
            double fScale = sat(fovEffectScale);
            if (!active || (sScale <= 1e-4 && fScale <= 1e-4))
                return Sample.ZERO;
            double yaw = 0., pitch = 0., roll = 0., fov = 0.;
            for (int i = 0; i < MAX_SLOTS; i++) {
                double a = amp[i];
                double fp = fovPunch[i];
                if (a <= 1e-4 && abs(fp) <= 1e-4)
                    continue;
                double t = age[i];
                double env = exp(-decay[i] * t);
                double w = freq[i] * 2. * PI;
                double ph = seed[i];
                if (a > 1e-4) {
                    // Harmonic multi-axis shake: crisp initial impact decaying smoothly to zero.
                    double k = a * env;
                    yaw += k * (0.72 * sin(w * t + ph) + 0.28 * cos(w * 1.63 * t + ph * 1.7));
                    pitch += k * (0.85 * cos(w * 1.12 * t + ph * 0.7) + 0.25 * sin(w * 2.07 * t));
                    roll += k * rollBias[i] * (0.65 * sin(w * 0.87 * t + ph * 2.1));
                }
                if (abs(fp) > 1e-4) {
                    // Fast punch in, smooth spring return: t * exp(-k * t) normalized to peak 1 at t = 1/k.
                    double fk = max(5.5, decay[i] * 2.1);
                    double pulse = fk * t * exp(1. - fk * t);
                    fov += fp * pulse;
                }
            }
            float y = (float) clamp(yaw * sScale, -3.2, 3.2);
            float p = (float) clamp(pitch * sScale, -2.8, 2.8);
            float r = (float) clamp(roll * sScale, -2.6, 2.6);
            float f = (float) clamp(fov * fScale * sScale, -4.5, 4.5);
            return new Sample(y, p, r, f);
        }
    }

    /** Elden Ring / Black Myth stylized Boss HUD & ceremonial banner state model. */
    public static final class HudModel {
        public double hpRatio = 1., trailRatio = 1., trailHoldSec;
        public double smoothStance, stanceFlashSec;
        public double comboDamage, comboTimerSec;
        double flashAlpha, flashAgeSec, flashDurationSec;
        public int flashRgb;
        double hitConfirmSec, hitConfirmDurationSec;
        public int hitConfirmRgb;
        public boolean hitConfirmMajor;
        public double vignetteAlpha;
        public String bannerTitle = "", bannerSub = "";
        public int bannerAccent = 0x7AFDEC;
        double bannerAgeSec = 99., bannerDurationSec = 0.;
        public boolean bannerVictory;
        private double lastHp = -1., lastMaxHp;

        public void reset() {
            hpRatio = trailRatio = 1.;
            trailHoldSec = 0.;
            smoothStance = 0.;
            stanceFlashSec = 0.;
            comboDamage = comboTimerSec = 0.;
            flashAlpha = flashAgeSec = flashDurationSec = 0.;
            hitConfirmSec = 0.;
            hitConfirmDurationSec = 0.;
            hitConfirmMajor = false;
            vignetteAlpha = 0.;
            bannerAgeSec = 99.;
            bannerDurationSec = 0.;
            bannerVictory = false;
            lastHp = -1.;
        }

        public boolean hasEffects() {
            return bannerAgeSec < bannerDurationSec || flashAgeSec < flashDurationSec
                    || hitConfirmSec > 0. || vignetteAlpha > 0.005;
        }

        public void syncHealth(double hp, double maxHp, double dtSec) {
            if (maxHp <= 0.)
                return;
            double ratio = sat(hp / maxHp);
            if (lastHp < 0. || maxHp != lastMaxHp) {
                lastMaxHp = maxHp;
                lastHp = hp;
                hpRatio = trailRatio = ratio;
                comboDamage = comboTimerSec = trailHoldSec = 0.;
                return;
            }
            double delta = lastHp - hp;
            if (delta > 0.05) {
                comboDamage = comboTimerSec > 0. ? comboDamage + delta : delta;
                comboTimerSec = 1.85;
                trailHoldSec = 0.42;
                // Subtle crosshair hit-confirm pip (overridden with radiant gold on head crit / parry)
                if (hitConfirmSec <= 0.02 || !hitConfirmMajor)
                    triggerHitConfirm(delta >= 12. ? 0xFFE58A : 0xD8F6FF, delta >= 12., 0.19);
            } else if (hp > lastHp + 0.05) {
                trailRatio = max(trailRatio, ratio);
            }
            lastHp = hp;
            hpRatio = ratio;
            if (trailRatio < hpRatio) {
                trailRatio = hpRatio;
                trailHoldSec = 0.;
            } else if (trailHoldSec > 0.) {
                trailHoldSec = max(0., trailHoldSec - dtSec);
            } else {
                double drain = max(0.18, (trailRatio - hpRatio) * 3.4);
                trailRatio = max(hpRatio, trailRatio - drain * dtSec);
            }
            if (comboTimerSec > 0.) {
                comboTimerSec = max(0., comboTimerSec - dtSec);
                if (comboTimerSec == 0.)
                    comboDamage = 0.;
            }
        }

        public void syncStance(int stance, int staggerTicks, double dtSec) {
            double target = staggerTicks > 0 ? sat((double) staggerTicks / STAGGER_DURATION) : sat(stance / 100.);
            double rate = staggerTicks > 0 ? 18. : 11.;
            smoothStance += (target - smoothStance) * (1. - exp(-rate * dtSec));
            if (stanceFlashSec > 0.)
                stanceFlashSec = max(0., stanceFlashSec - dtSec);
        }

        public void advanceEffects(double dtSec, int phase, boolean roaring, boolean activeBoss) {
            if (flashAgeSec < flashDurationSec) {
                flashAgeSec += dtSec;
            } else {
                flashAlpha = 0.;
            }
            if (hitConfirmSec > 0.)
                hitConfirmSec = max(0., hitConfirmSec - dtSec);
            if (bannerAgeSec < bannerDurationSec)
                bannerAgeSec += dtSec;
            double targetVig = !activeBoss ? 0.
                    : roaring ? 0.48
                            : phase == 3 ? 0.30 : phase == 2 ? 0.16 : 0.07;
            vignetteAlpha += (targetVig - vignetteAlpha) * (1. - exp(-4.2 * dtSec));
        }

        void triggerCue(int kind, boolean jade) {
            triggerCue(kind, jade, false);
        }

        public void triggerCue(int kind, boolean jade, boolean ascended) {
            int frost = ascended ? 0xDCA2FF : jade ? 0x7AFDEC : 0xB9A0FF;
            switch (kind) {
            case OPENING -> showBanner(ascended ? "hud.jixue.ascension" : "hud.jixue.opening",
                    ascended ? "hud.jixue.edict" : "hud.jixue.snow", frost, 3.2, false);
            case PHASE2 -> {
                showBanner("hud.jixue.winter", "hud.jixue.frozen", 0x62C8FF, 2.8, false);
                triggerFlash(0x70D8FF, 0.24, 0.34);
            }
            case PHASE3 -> {
                showBanner("hud.jixue.eternal", "hud.jixue.gate", 0xC69CFF, 3.1, false);
                triggerFlash(0xB88CFF, 0.32, 0.42);
            }
            case ROAR_BLAST -> {
                vignetteAlpha = max(vignetteAlpha, 0.46);
                triggerFlash(frost, 0.24, 0.36);
            }
            case DIVE_LOCK -> {
                vignetteAlpha = max(vignetteAlpha, 0.36);
                triggerFlash(ascended ? 0xD89CFF : 0x70E8FF, 0.20, 0.28);
            }
            case PARRY -> {
                stanceFlashSec = 0.45;
                triggerFlash(0xFFE07A, 0.30, 0.22);
                triggerHitConfirm(0xFFE884, true, 0.28);
            }
            case SHATTER -> {
                stanceFlashSec = 0.85;
                triggerFlash(0xFFF0A8, 0.38, 0.38);
                triggerHitConfirm(0xFFF6B8, true, 0.34);
            }
            case ORB_BREAK -> {
                stanceFlashSec = 0.55;
                triggerFlash(0x7CF4FF, 0.28, 0.28);
                triggerHitConfirm(0x88F8FF, true, 0.30);
            }
            case REVERSAL_CATCH -> {
                triggerFlash(0xFFE678, 0.26, 0.24);
                triggerHitConfirm(0xFFF090, true, 0.30);
            }
            case REVERSAL_RELEASE -> {
                stanceFlashSec = 0.75;
                triggerFlash(0xFFF29C, 0.40, 0.36);
                triggerHitConfirm(0xFFF6B0, true, 0.36);
            }
            case PYLON_SNARE -> {
                stanceFlashSec = 0.80;
                triggerFlash(0x78F2FF, 0.36, 0.40);
                showBanner("hud.jixue.snare", "hud.jixue.bound", 0x7CF6FF, 1.8, false);
            }
            case EXECUTION -> {
                stanceFlashSec = 0.95;
                triggerFlash(0xFFF3A8, 0.44, 0.46);
                triggerHitConfirm(0xFFF8B8, true, 0.42);
                showBanner("hud.jixue.sever", "hud.jixue.shattered", 0xFFE27A, 1.9, false);
            }
            case CRIT_HEAD -> triggerHitConfirm(0xFFE584, true, 0.24);
            case EVADE -> triggerFlash(0x98F2FF, 0.16, 0.18);
            case SLAM_ECLIPSE, DOUBLE_RETURN -> triggerFlash(0xC0F4FF, 0.28, 0.30);
            case LAST_STAND -> {
                showBanner("hud.jixue.fourth", "hud.jixue.silence", 0xFFE2AA, 2.8, false);
                triggerFlash(0xFFE2AA, .15, .38);
            }
            case FALLING -> triggerFlash(0xFFF5D0, 0.30, 0.50);
            case DEATH -> showBanner("hud.jixue.victory", "hud.jixue.peace", 0xF5D57C, 4.0, true);
            default -> {}
            }
        }

        void showBanner(String title, String sub, int accent, double durationSec, boolean victory) {
            bannerTitle = title;
            bannerSub = sub;
            bannerAccent = accent;
            bannerDurationSec = durationSec;
            bannerAgeSec = 0.;
            bannerVictory = victory;
        }

        void triggerFlash(int rgb, double peakAlpha, double durationSec) {
            flashRgb = rgb;
            flashAlpha = peakAlpha;
            flashDurationSec = durationSec;
            flashAgeSec = 0.;
        }

        void triggerHitConfirm(int rgb, boolean major, double durationSec) {
            hitConfirmRgb = rgb;
            hitConfirmMajor = major;
            hitConfirmDurationSec = durationSec;
            hitConfirmSec = durationSec;
        }

        public double hitConfirmAlpha() {
            if (hitConfirmDurationSec <= 0. || hitConfirmSec <= 0.)
                return 0.;
            double t = hitConfirmSec / hitConfirmDurationSec;
            return t * t;
        }

        public double currentFlashAlpha() {
            if (flashDurationSec <= 0. || flashAgeSec >= flashDurationSec)
                return 0.;
            double t = flashAgeSec / flashDurationSec;
            return flashAlpha * (1. - t) * (1. - t);
        }

        public double bannerAlpha() {
            if (bannerDurationSec <= 0. || bannerAgeSec >= bannerDurationSec)
                return 0.;
            double in = smooth(bannerAgeSec / 0.42);
            double out = smooth((bannerDurationSec - bannerAgeSec) / 0.65);
            return in * out;
        }

        public double bannerLineExpand() {
            if (bannerDurationSec <= 0. || bannerAgeSec >= bannerDurationSec)
                return 0.;
            double t = sat(bannerAgeSec / 0.52);
            double a = 1. - t;
            return 1. - a * a * a;
        }
    }

    /**
     * Pure spatial-readability helper computing whether a lunging aerial dragon lies outside
     * the player's front field of view, returning normalized screen-plane direction (sx, sy).
     */
    public record ThreatArrow(boolean visible, double sx, double sy, boolean urgent) {
        static final ThreatArrow HIDDEN = new ThreatArrow(false, 0., 0., false);
    }

    public static ThreatArrow offscreenThreat(double fwdX, double fwdY, double fwdZ,
            double rightX, double rightY, double rightZ,
            double upX, double upY, double upZ,
            double toX, double toY, double toZ, boolean urgent) {
        double len = sqrt(toX * toX + toY * toY + toZ * toZ);
        if (len < 1e-4)
            return ThreatArrow.HIDDEN;
        double dx = toX / len, dy = toY / len, dz = toZ / len;
        double dotFwd = dx * fwdX + dy * fwdY + dz * fwdZ;
        // Hide once the dragon is comfortably inside the forward viewing cone (~44 deg half-angle).
        if (dotFwd > 0.72)
            return ThreatArrow.HIDDEN;
        double px = dx * rightX + dy * rightY + dz * rightZ;
        double py = -(dx * upX + dy * upY + dz * upZ);
        double plen = hypot(px, py);
        if (plen < 1e-4) {
            px = 0.;
            py = 1.;
        } else {
            px /= plen;
            py /= plen;
        }
        return new ThreatArrow(true, px, py, urgent);
    }

    private Presentation() {
    }
}
