package dev.jixue;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/** Local storm geometry, particles and sound. Leave world fog to the active renderer. */
final class BossAtmosphere {
    private static double intensity;
    private static int windCooldown = 40, thunderCooldown = 140;
    private static double windAngle;
    private static Vec3 stormCenter;
    private static double stormCover;
    private static final int MAX_STROKES = 8;
    static final int STROKE_TICKS = 8;
    record Stroke(Vec3 point, long time) {}
    private static List<Stroke> strokes = List.of();

    // SubmitNodeCollector may draw the previous frame later. Replace the
    // short list only at an impact, never mutate a submitted snapshot.
    static void strike(Vec3 point, long time) {
        var active = new ArrayList<Stroke>(MAX_STROKES);
        for (int i = Math.max(0, strokes.size() - MAX_STROKES + 1); i < strokes.size(); i++) {
            var stroke = strokes.get(i);
            if (time >= stroke.time && time - stroke.time < STROKE_TICKS)
                active.add(stroke);
        }
        active.add(new Stroke(point, time));
        strokes = List.copyOf(active);
    }

    static List<Stroke> strokes() { return strokes; }

    static Vec3 stormCenter() { return stormCenter; }
    static double stormCover() { return stormCover; }

    private BossAtmosphere() {
    }

    public static void reset() {
        intensity = stormCover = 0.;
        stormCenter = null;
        strokes = List.of();
        windAngle = 0.;
        windCooldown = 40;
        thunderCooldown = 140;
    }

    static void tick(Minecraft mc, WhiteDragon boss, int phase, double distance) {
        if (mc.level == null || mc.player == null || mc.isPaused())
            return;
        if (!strokes.isEmpty() && mc.level.getGameTime() - strokes.getLast().time >= STROKE_TICKS)
            strokes = List.of();
        if (boss == null && intensity < 0.001) {
            intensity = 0.;
            stormCenter = null;
            stormCover = 0.;
            return;
        }
        boolean active = boss != null && boss.isAlive() && !boss.lastStand() && distance < 58.0;
        boolean engaged = active && boss.isEngaged();
        boolean ascended = active && boss.isAscended();
        double targetIntensity = active
                ? Presentation.distanceFalloff(distance, 58.0) * (engaged ? (ascended ? 1.15 : 1.0) : 0.35)
                : 0.;
        intensity += (targetIntensity - intensity) * 0.10;
        if (engaged && (stormCenter == null || !boss.stormCenter().closerToCenterThan(stormCenter, .1)))
            stormCenter = Vec3.atCenterOf(boss.stormCenter());
        if (!active && (boss == null || stormCover < .02))
            stormCenter = null;
        Battle.Move move = engaged ? Battle.Move.fromCast(boss.casting()) : null;
        boolean thunder = move == Battle.Move.THUNDER;
        boolean eclipse = move == Battle.Move.ECLIPSE;
        double cover = !engaged ? 0 : eclipse || thunder ? 1 : phase == 3 ? .94 : phase == 2 ? .68 : .32;
        stormCover += (cover - stormCover) * .065;
        if (!active || intensity < 0.04 || eclipse && boss.clock() >= 27 && boss.clock() <= 36)
            return;

        // Client-only wind-driven snow flurries & engaged storm motes (zero server tick cost)
        windAngle += engaged ? 0.024 : 0.014;
        double wx = Math.cos(windAngle), wz = Math.sin(windAngle);
        int flakes = !engaged ? 1 : (phase == 3 || ascended) ? 8 : phase == 2 ? 5 : 3;
        Vec3 center = mc.player.position();
        double gale = 0;
        if (eclipse && boss.clock() < -10 && !boss.sigils(0).isEmpty()) {
            Vec3 pull = boss.castOrigin().add(boss.sigils(0).getFirst()).subtract(center).horizontal();
            double length = pull.length();
            gale = Battle.gale(boss.clock(), length) * CombatMechanics.galeStrength(boss.severedHorns())
                    * Battle.channelPower(boss.cutChannels());
            if (gale > 0) {
                wx = pull.x / length;
                wz = pull.z / length;
                flakes += 7;
            }
        }
        var rng = mc.level.getRandom();
        double spd = (engaged ? 0.12 : 0.06) + 0.07 * phase + 2.5 * gale;
        for (int i = 0; i < flakes; i++) {
            double rx = center.x + (rng.nextDouble() - 0.5) * 26.0;
            double ry = center.y + 1.5 + rng.nextDouble() * 11.0;
            double rz = center.z + (rng.nextDouble() - 0.5) * 26.0;
            mc.level.addParticle(ParticleTypes.SNOWFLAKE, rx, ry, rz, wx * spd, -.04 - .02 * phase + gale, wz * spd);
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
}
