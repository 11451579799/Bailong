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
    private static int windCooldown = 40, thunderCooldown = 140;
    private static double windAngle;

    private BossAtmosphere() {
    }

    public static void reset() {
        intensity = 0.;
        phaseSmooth = 1.;
        flashLuminance = 0.;
        lastNanos = 0L;
        windCooldown = 40;
        thunderCooldown = 140;
    }

    public static void onCue(int kind) {
        double boost = switch (kind) {
        case Presentation.SLAM_ECLIPSE, Presentation.SHATTER, Presentation.PYLON_SNARE -> 0.56;
        case Presentation.PHASE3, Presentation.AFTERSHOCK, Presentation.ROAR_BLAST -> 0.44;
        case Presentation.PHASE2, Presentation.ORB_BREAK -> 0.34;
        case Presentation.DIVE_LOCK -> 0.24;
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
        boolean engaged = active && boss.isEngaged();
        boolean ascended = active && boss.isAscended();
        double targetIntensity = active
                ? Presentation.distanceFalloff(distance, 58.0) * (engaged ? (ascended ? 1.15 : 1.0) : 0.35)
                : 0.;
        intensity += (targetIntensity - intensity) * 0.10;
        if (active)
            phaseSmooth += ((engaged ? (ascended ? Math.max(phase, 2.6) : phase) : 1.0) - phaseSmooth) * 0.08;
        if (!active || intensity < 0.04)
            return;

        // Client-only wind-driven snow flurries & engaged storm motes (zero server tick cost)
        windAngle += engaged ? 0.024 : 0.014;
        double wx = Math.cos(windAngle), wz = Math.sin(windAngle);
        int flakes = !engaged ? 1 : (phase == 3 || ascended) ? 8 : phase == 2 ? 5 : 3;
        Vec3 center = mc.player.position();
        var rng = mc.level.getRandom();
        for (int i = 0; i < flakes; i++) {
            double rx = center.x + (rng.nextDouble() - 0.5) * 26.0;
            double ry = center.y + 1.5 + rng.nextDouble() * 11.0;
            double rz = center.z + (rng.nextDouble() - 0.5) * 26.0;
            double spd = (engaged ? 0.12 : 0.06) + 0.07 * phase;
            mc.level.addParticle(ParticleTypes.SNOWFLAKE, rx, ry, rz, wx * spd, -0.04 - 0.02 * phase, wz * spd);
        }
        if (engaged && (phase == 3 || ascended || (phase == 2 && rng.nextInt(4) == 0)) && rng.nextInt(2) == 0) {
            double rx = center.x + (rng.nextDouble() - 0.5) * 24.0;
            double ry = center.y + 5.0 + rng.nextDouble() * 13.0;
            double rz = center.z + (rng.nextDouble() - 0.5) * 24.0;
            mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK, rx, ry, rz, wx * 0.06, -0.02, wz * 0.06);
        }

        // Subtle periodic glacial gale ambience & distant sky-thunder rumbles once engaged in combat
        if (engaged && --windCooldown <= 0) {
            windCooldown = (phase == 3 || ascended) ? 52 + rng.nextInt(28)
                    : phase == 2 ? 78 + rng.nextInt(36) : 115 + rng.nextInt(45);
            double ox = center.x + wx * 9.0, oy = center.y + 4.5, oz = center.z + wz * 9.0;
            float vol = (float) (((phase == 3 || ascended) ? 0.28 : phase == 2 ? 0.18 : 0.11)
                    * Math.min(1.0, intensity));
            float pitch = (phase == 3 || ascended) ? 0.42F + rng.nextFloat() * 0.08F : 0.50F + rng.nextFloat() * 0.08F;
            mc.level.playLocalSound(ox, oy, oz, SoundEvents.BREEZE_SLIDE, SoundSource.AMBIENT, vol, pitch, false);
        }
        if (engaged && (phase >= 2 || ascended) && --thunderCooldown <= 0) {
            thunderCooldown = (phase == 3 || ascended) ? 115 + rng.nextInt(70) : 160 + rng.nextInt(80);
            double ang = rng.nextDouble() * Math.PI * 2.0;
            double ox = center.x + Math.cos(ang) * 22.0, oy = center.y + 18.0, oz = center.z + Math.sin(ang) * 22.0;
            float vol = (float) (((phase == 3 || ascended) ? 0.30 : 0.20) * Math.min(1.0, intensity));
            mc.level.playLocalSound(ox, oy, oz, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.AMBIENT, vol,
                    0.46F + rng.nextFloat() * 0.12F, false);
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
        double mistPull = Presentation.sat(0.22 + (phaseSmooth - 1.0) * 0.44) * intensity * scale;
        if (mistPull > 0.02) {
            float desiredEnd = (float) (86.0 - 44.0 * mistPull);
            if (data.environmentalEnd > desiredEnd)
                data.environmentalEnd = Math.max(38.0f, desiredEnd);
        }
    }
}
