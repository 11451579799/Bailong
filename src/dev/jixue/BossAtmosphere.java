package dev.jixue;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Client-only arena atmosphere controller inspired by Elden Ring & Black Myth boss arenas:
 * - Phase-reactive horizon fog tint (glacial azure in P2, celestial storm-violet in P3)
 * - Transient lightning-flash sky/fog illumination on thunder, roar, and slam beats
 * - Zero-server-cost wind-driven blizzard particles & subtle spatial gale ambience
 */
public final class BossAtmosphere {
    private static double intensity;
    private static double phaseSmooth = 1.0;
    private static double flashLuminance;
    private static long lastNanos;
    private static int windCooldown = 40;
    private static double windAngle;

    private BossAtmosphere() {
    }

    public static void reset() {
        intensity = 0.;
        phaseSmooth = 1.;
        flashLuminance = 0.;
        lastNanos = 0L;
        windCooldown = 40;
    }

    public static void onCue(int kind) {
        double boost = switch (kind) {
        case Presentation.SLAM_ECLIPSE, Presentation.SHATTER, Presentation.PYLON_SNARE -> 0.52;
        case Presentation.PHASE3, Presentation.AFTERSHOCK, Presentation.ROAR_BLAST -> 0.40;
        case Presentation.PHASE2, Presentation.ORB_BREAK -> 0.30;
        case Presentation.PARRY -> 0.22;
        default -> 0.;
        };
        if (boost > flashLuminance)
            flashLuminance = boost;
    }

    static void tick(Minecraft mc, WhiteDragon boss, int phase, double distance) {
        if (mc.level == null || mc.player == null || mc.isPaused())
            return;
        if (boss == null && intensity < 0.001) {
            intensity = 0.;
            lastNanos = 0L;
            return;
        }
        boolean active = boss != null && boss.isAlive() && distance < 58.0;
        double targetIntensity = active ? Presentation.distanceFalloff(distance, 58.0) : 0.;
        intensity += (targetIntensity - intensity) * 0.10;
        if (active)
            phaseSmooth += (phase - phaseSmooth) * 0.08;
        if (!active || intensity < 0.04)
            return;

        // Client-only wind-driven snow flurries & Phase 3 storm motes (zero server tick cost)
        windAngle += 0.018;
        double wx = Math.cos(windAngle), wz = Math.sin(windAngle);
        int flakes = phase == 3 ? 6 : phase == 2 ? 4 : 2;
        Vec3 center = mc.player.position();
        var rng = mc.level.getRandom();
        for (int i = 0; i < flakes; i++) {
            double rx = center.x + (rng.nextDouble() - 0.5) * 26.0;
            double ry = center.y + 1.5 + rng.nextDouble() * 11.0;
            double rz = center.z + (rng.nextDouble() - 0.5) * 26.0;
            double spd = 0.08 + 0.07 * phase;
            mc.level.addParticle(ParticleTypes.SNOWFLAKE, rx, ry, rz, wx * spd, -0.04 - 0.02 * phase, wz * spd);
        }
        if (phase == 3 && rng.nextInt(3) == 0) {
            double rx = center.x + (rng.nextDouble() - 0.5) * 24.0;
            double ry = center.y + 6.0 + rng.nextDouble() * 12.0;
            double rz = center.z + (rng.nextDouble() - 0.5) * 24.0;
            mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK, rx, ry, rz, wx * 0.04, -0.02, wz * 0.04);
        }

        // Subtle periodic glacial gale ambience in Phase 2 & Phase 3
        if (phase >= 2 && --windCooldown <= 0) {
            windCooldown = phase == 3 ? 68 + rng.nextInt(38) : 95 + rng.nextInt(45);
            double ox = center.x + wx * 9.0, oy = center.y + 3.5, oz = center.z + wz * 9.0;
            float vol = (float) ((phase == 3 ? 0.22 : 0.14) * intensity);
            float pitch = phase == 3 ? 0.44F + rng.nextFloat() * 0.08F : 0.52F + rng.nextFloat() * 0.08F;
            mc.level.playLocalSound(ox, oy, oz, SoundEvents.BREEZE_SLIDE, SoundSource.AMBIENT, vol, pitch, false);
        }
    }

    /**
     * Pure fog-tint math (also verified by unit tests): blends horizon fog toward glacial azure
     * in Phase 2 and deep storm-violet in Phase 3, plus crisp lightning-flash illumination.
     */
    static float[] computeFogTint(float baseR, float baseG, float baseB, double blend, double phaseVal, double flash) {
        double p2 = Presentation.sat(phaseVal - 1.0);
        double p3 = Presentation.sat(phaseVal - 2.0);
        // Glacial indigo-blue (P2) -> celestial deep storm-violet (P3)
        double targetR = 0.09 * (1. - p3) + 0.13 * p3;
        double targetG = 0.19 * (1. - p3) + 0.11 * p3;
        double targetB = 0.30 * (1. - p3) + 0.29 * p3;
        double weight = Presentation.sat(blend * (0.14 + 0.36 * p2 + 0.16 * p3));
        double r = baseR + (targetR - baseR) * weight;
        double g = baseG + (targetG - baseG) * weight;
        double b = baseB + (targetB - baseB) * weight;
        if (flash > 0.005) {
            double f = Presentation.sat(flash);
            r = Math.min(1.0, r + (0.76 - r) * f * 0.55);
            g = Math.min(1.0, g + (0.90 - g) * f * 0.58);
            b = Math.min(1.0, b + (1.00 - b) * f * 0.62);
        }
        return new float[] { (float) r, (float) g, (float) b };
    }

    public static void applyFog(FogData data) {
        if ((intensity <= 0.01 && flashLuminance <= 0.005) || data == null || data.color == null)
            return;
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double dt = lastNanos == 0L ? 0.016 : Math.clamp((now - lastNanos) * 1e-9, 0.0, 0.10);
        lastNanos = now;
        if (!mc.isPaused() && flashLuminance > 0.) {
            flashLuminance = Math.max(0., flashLuminance - dt * 1.65);
        }
        double scale = mc.options != null ? mc.options.screenEffectScale().get() : 1.0;
        if (scale <= 0.01)
            return;
        float[] rgb = computeFogTint(data.color.x, data.color.y, data.color.z, intensity * scale, phaseSmooth,
                flashLuminance * scale);
        data.color.set(rgb[0], rgb[1], rgb[2], data.color.w);
        double mistPull = Presentation.sat((phaseSmooth - 1.0) * 0.5) * intensity * scale;
        if (mistPull > 0.02) {
            float desiredEnd = (float) (92.0 - 38.0 * mistPull);
            if (data.environmentalEnd > desiredEnd)
                data.environmentalEnd = Math.max(44.0f, desiredEnd);
        }
    }
}
