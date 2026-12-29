package dev.jixue.client;

import dev.jixue.combat.Presentation;
import dev.jixue.config.BossConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Client-side damped camera trauma & impact FOV punch controller, plus short-lived
 * world-space cue history (for 3D parry rings, stagger bursts, and crash shockwaves).
 */
public final class CameraImpulse {
    private static final Presentation.ShakeModel MODEL = new Presentation.ShakeModel();
    private static Presentation.ShakeModel.Sample current = Presentation.ShakeModel.Sample.ZERO;
    private static long lastNanos;
    private static int punchFrame = 4, strike, rideTicks;
    private static double force, ride;
    private static float kick, rideFov;
    static double edge;
    static int edgeColor;

    static void mount(boolean active) { rideTicks = active ? 16 : 0; }
    static void tickRide() { if (rideTicks > 0) rideTicks--; }

    // Recent one-shot 3D impact markers synced from WhiteDragon cues
    static volatile Vec3 parryPos = Vec3.ZERO;
    static volatile double parryAgeSec = 99.;
    static volatile Vec3 shatterPos = Vec3.ZERO;
    static volatile double shatterAgeSec = 99.;
    static volatile Vec3 crashPos = Vec3.ZERO;
    static volatile double crashAgeSec = 99.;
    static volatile Vec3 orbBreakPos = Vec3.ZERO;
    static volatile double orbBreakAgeSec = 99.;

    private CameraImpulse() {
    }

    public static void reset() {
        MODEL.reset();
        rideTicks = 0;
        punchFrame = 4;
        kick = rideFov = 0;
        edge = ride = 0;
        current = Presentation.ShakeModel.Sample.ZERO;
        lastNanos = 0L;
        parryAgeSec = 99.;
        shatterAgeSec = 99.;
        crashAgeSec = 99.;
        orbBreakAgeSec = 99.;
    }

    public static void onCue(int kind, Vec3 cueWorldPos) {
        Minecraft mc = Minecraft.getInstance();
        double dist = 0.;
        if (mc.player != null && cueWorldPos != null)
            dist = mc.player.position().distanceTo(cueWorldPos);
        MODEL.triggerCue(kind, dist);
        if (Presentation.punch(kind, 0) != 0) {
            strike = kind;
            punchFrame = 0;
            force = Presentation.distanceFalloff(dist, 42.);
            edgeColor = kind == Presentation.SHATTER || kind == Presentation.PARRY ? 0x94efff : 0xffb42b;
        }
        if (cueWorldPos != null) {
            if (kind == Presentation.PARRY) {
                parryPos = cueWorldPos;
                parryAgeSec = 0.;
            } else if (kind == Presentation.SHATTER || kind == Presentation.PYLON_SNARE) {
                shatterPos = cueWorldPos;
                shatterAgeSec = 0.;
            } else if (kind == Presentation.CRASH) {
                crashPos = cueWorldPos;
                crashAgeSec = 0.;
            } else if (kind == Presentation.ORB_BREAK) {
                orbBreakPos = cueWorldPos;
                orbBreakAgeSec = 0.;
            }
        }
    }

    public static void addDirect(double amplitude, double frequencyHz, double decayRate, double fovKickDeg,
            double rollScale) {
        MODEL.add(amplitude, frequencyHz, decayRate, fovKickDeg, rollScale, System.nanoTime() * 1e-7);
    }

    public static void advanceFrame() {
        if (punchFrame >= 4) {
            kick = 0;
            edge = 0;
        }
        if (punchFrame >= 4 && rideTicks == 0 && ride == 0 && !MODEL.active() && parryAgeSec >= 0.48 && shatterAgeSec >= 0.78
                && crashAgeSec >= 0.68 && orbBreakAgeSec >= 0.68) {
            current = Presentation.ShakeModel.Sample.ZERO;
            lastNanos = 0L;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) {
            lastNanos = System.nanoTime();
            return;
        }
        long now = System.nanoTime();
        double dt = lastNanos == 0L ? 0.016 : Math.clamp((now - lastNanos) * 1e-9, 0.0, 0.10);
        lastNanos = now;
        MODEL.advance(dt);
        if (parryAgeSec < 2.0)
            parryAgeSec += dt;
        if (shatterAgeSec < 2.5)
            shatterAgeSec += dt;
        if (crashAgeSec < 2.0)
            crashAgeSec += dt;
        if (orbBreakAgeSec < 2.0)
            orbBreakAgeSec += dt;
        double screenScale = (mc.options != null ? mc.options.screenEffectScale().get() : 1.0)
                * BossConfig.get().shakeIntensity();
        double fovScale = mc.options != null ? mc.options.fovEffectScale().get() : 1.0;
        current = MODEL.sample(screenScale, fovScale);
        ride += ((rideTicks > 0 ? 1 : 0) - ride) * (1 - Math.exp(-dt * 12));
        if (ride < .001 && rideTicks == 0)
            ride = 0;
        rideFov = (float) (ride * 6 * fovScale);
        if (punchFrame < 4) {
            double impulse = Presentation.punch(strike, punchFrame++) * force * screenScale;
            kick = (float) (impulse * fovScale);
            edge = Math.min(.84, Math.abs(impulse) * .17);
        }
    }

    public static float yawDeg() {
        return current.yawDeg();
    }

    public static float pitchDeg() {
        return current.pitchDeg() - (float) (ride * 3.25);
    }

    public static float rollDeg() {
        return current.rollDeg();
    }

    public static float fovDelta() {
        return Math.clamp(current.fovDeltaDeg() + kick, -7f, 7f) + rideFov;
    }
}
