package dev.jixue.preview;

import com.mojang.blaze3d.platform.NativeImage;
import dev.jixue.Jixue;
import dev.jixue.DuelTrace;
import dev.jixue.ModEntities;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import dev.jixue.WhiteDragon;
import java.io.PrintWriter;
import java.nio.channels.Channels;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Offline test fixture. Capture only the game render target, never the desktop. */
final class Duel {
    private static final long[] frameTimes = new long[9000];
    private static int samples;
    private static long lastFrame;

    private static Duel tracing;
    private final StringBuilder motion = new StringBuilder("tick,x,y,z,hp,cast,age,stagger,playerY,collision\n");

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (tracing == null || tracing.boss == null || !tracing.boss.isAlive())
                return;
            WhiteDragon d = tracing.boss;
            if (tracing.walls < 0 && d.tickCount > 210)
                tracing.walls = DuelTrace.lowerWalls(d, ALTAR);
            if (!tracing.aftershock && DuelTrace.aftershock(d)) {
                tracing.aftershock = true;
                System.out.println("RUINS_PASS lost lower masonry=" + (tracing.walls - DuelTrace.lowerWalls(d, ALTAR))
                        + " bridges=true seals=true");
            }
            tracing.bankCount = Math.max(tracing.bankCount, DuelTrace.banks(d,
                    server.getPlayerList().getPlayers().getFirst().blockPosition()));
            tracing.motion.append(d.tickCount).append(',').append(d.getX()).append(',').append(d.getY())
                    .append(',').append(d.getZ()).append(',').append(d.getHealth()).append(',')
                    .append(DuelTrace.move(d)).append(',')
                    .append(server.getPlayerList().getPlayers().getFirst().getY()).append(',')
                    .append(d.verticalCollision || d.horizontalCollision).append('\n');
        });
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR, Jixue.id("preview_timer"), g -> {
            if (lastFrame != 0 && samples < frameTimes.length) {
                long now = System.nanoTime();
                frameTimes[samples++] = now - lastFrame;
                lastFrame = now;
            }
        });
    }
    static final BlockPos ALTAR = new BlockPos(0, 111, 22);
    private WhiteDragon boss;
    private int nextHit, finisherDeadline, bankCount, walls = -1;
    private boolean aftershock;
    private long end;
    private float hp;
    private int phases;
    private int id = -1;

    static void offer(ServerPlayer p, BlockPos pos) {
        var level = p.level();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        if (!(level.getBlockEntity(pos) instanceof dev.jixue.ModBlocks.AltarEntity))
            throw new IllegalStateException("Missing altar at " + pos);
        level.getBlockState(pos).useItemOn(p.getMainHandItem(), level, p, InteractionHand.MAIN_HAND, hit);
    }

    private void advance(ServerPlayer player) {
        var level = player.level();
        if (boss == null) {
            var found = level.getEntities(ModEntities.DRAGON, player.getBoundingBox().inflate(100), WhiteDragon::isAlive);
            if (found.isEmpty())
                return;
            boss = found.getFirst();
            id = boss.getId();
            nextHit = boss.tickCount + 115;
        }
        if (!player.isAlive())
            throw new IllegalStateException("Preview player died");
        if (boss.isAlive() && (player.distanceToSqr(boss) > 58 * 58 || player.getY() < ALTAR.getY() - 9))
            throw new IllegalStateException("Preview left the arena at tick " + boss.tickCount);
        if (boss.isAlive()) {
            float ratio = boss.getHealth() / boss.getMaxHealth();
            phases |= ratio > .66f ? 1 : ratio > .33f ? 2 : 4;
        }
        if (boss.isAlive() && boss.tickCount >= nextHit) {
            // Observe the final combo without forcing a cast or changing the boss's AI.
            if (boss.getHealth() < boss.getMaxHealth() * .078f && !aftershock) {
                if (finisherDeadline == 0)
                    finisherDeadline = boss.tickCount + 390;
                if (boss.tickCount < finisherDeadline || DuelTrace.plunging(boss))
                    return;
            }
            DuelTrace.damage(player, boss, boss.getMaxHealth() * .050f);
            nextHit = boss.tickCount + 75;
        }
        hp = boss.getHealth();
        if (!boss.isAlive() && end == 0)
            end = System.nanoTime() + 2_500_000_000L;
    }

    enum Shot {
        DUEL(0), REVEAL(18), CIRCUIT(18), BREACH(14);

        final int seconds;
        Shot(int seconds) {
            this.seconds = seconds;
        }
    }

    private static float ease(float f) {
        float u = Math.clamp(f, 0f, 1f);
        return u * u * (3 - 2 * u);
    }

    void record(Minecraft mc, String name, Shot mode) throws Exception {
        if (!name.matches("[a-zA-Z0-9_-]+") || !Boolean.getBoolean("jixue.preview.fresh"))
            throw new IllegalArgumentException("Use a fresh preview world for recording");
        var server = mc.getSingleplayerServer();
        int rate = mode == Shot.DUEL ? 15 : 25;
        boolean measure = mode == Shot.DUEL && Boolean.getBoolean("jixue.preview.timingOnly");
        var video = measure ? null : new ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error", "-f", "rawvideo",
                "-pix_fmt", "rgba", "-s", "1280x800", "-r", "" + rate, "-i", "-", "-an",
                "-c:v", "libx264", "-threads", "3", "-crf", "20", "-preset", "veryfast", "-pix_fmt",
                "yuv420p", "-movflags", "+faststart", "-n", name + ".mp4").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var frames = measure ? null : Channels.newChannel(video.getOutputStream());
                var log = new PrintWriter(name + ".csv")) {
            log.println("seconds,health,fps,frame_ms");
            server.submit(() -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                if (mode == Shot.BREACH) {
                    DuelTrace.checkBreach(player, ALTAR, false);
                    return;
                }
                offer(player, ALTAR);
                if (!((dev.jixue.ModBlocks.AltarEntity) player.level().getBlockEntity(ALTAR)).isRitualActive())
                    throw new IllegalStateException("Altar rejected offering");
                if (mode == Shot.DUEL)
                    tracing = this;
            }).get();
            mc.submit(() -> {
                samples = 0;
                lastFrame = System.nanoTime();
            }).get();
            long start = System.nanoTime();
            int captures = 0, hits = 0;
            if (mode.seconds > 0)
                end = start + mode.seconds * 1_000_000_000L;
            int written = 0;
            while (end == 0 || System.nanoTime() < end) {
                long elapsed = System.nanoTime() - start;
                if (elapsed > 115_000_000_000L || (mode == Shot.DUEL && boss == null && elapsed > 16_000_000_000L))
                    throw new IllegalStateException("Duel timeout, hp=" + hp);
                if (mode == Shot.DUEL)
                    server.submit(() -> advance(server.getPlayerList().getPlayers().getFirst())).get(8, TimeUnit.SECONDS);
                if (mode == Shot.BREACH && hits < 2 && elapsed >= (hits == 0 ? 900_000_000L : 4_700_000_000L)) {
                    float fraction = hits++ == 0 ? .45f : .56f;
                    server.submit(() -> DuelTrace.strike(server.getPlayerList().getPlayers().getFirst(),
                            ALTAR, fraction)).get(8, TimeUnit.SECONDS);
                }
                var shot = new CompletableFuture<NativeImage>();
                mc.submit(() -> {
                    var target = mc.level.getEntity(id);
                    if (mode == Shot.CIRCUIT) {
                        // Identical lens and camera path for both forms, looking from the northwest.
                        float t = elapsed / 1e9f;
                        float rise = ease((t - 3) / 2.5f), pass = ease((t - 6) / 4);
                        float dive = ease((t - 11.5f) / 3.5f);
                        mc.player.setYRot(-20 - 7 * rise + 20 * pass - 19 * dive);
                        mc.player.setXRot(35 - 33 * rise + 10 * pass + 12 * dive);
                    } else if (mode == Shot.REVEAL) {
                        float u = ease((elapsed / 1e9f - 4.5f) / 8.0f);
                        mc.player.setYRot(6 + u * 3);
                        mc.player.setXRot(-5 - u * 23);
                    } else if (target instanceof WhiteDragon dragon && dragon.isAlive()) {
                        Vec3 camera = mc.player.getEyePosition();
                        Vec3 v = DuelTrace.focus(dragon, camera).subtract(camera);
                        float yaw = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
                        float pitch = (float) -Math.toDegrees(Math.atan2(v.y, v.horizontalDistance()));
                        mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot()) * .38f);
                        mc.player.setXRot(Mth.lerp(.38f, mc.player.getXRot(), Math.clamp(pitch, -76f, 45f)));
                    }
                    log.println(elapsed / 1e9 + "," + hp + "," + mc.getFps() + "," + mc.getFrameTimeNs() / 1e6);
                    if (!measure)
                        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), shot::complete);
                }).get();
                if (measure) {
                    // Sample the same tracking path at the same cadence. The HUD hook still times every frame.
                    written = (int) (elapsed * rate / 1_000_000_000L) + 1;
                    TimeUnit.NANOSECONDS.sleep(start + written * 1_000_000_000L / rate - System.nanoTime());
                    continue;
                }
                try (var image = shot.get(6, TimeUnit.SECONDS)) {
                    if (image.getWidth() != 1280 || image.getHeight() != 800)
                        throw new IllegalStateException("Keep the preview at 1280x800");
                    String point = null;
                    if (mode == Shot.REVEAL && captures == 0 && elapsed >= 8_600_000_000L)
                        point = "rising";
                    if (mode == Shot.CIRCUIT)
                        point = switch (captures) {
                            case 0 -> elapsed >= 7_500_000_000L ? "approach" : null;
                            case 1 -> elapsed >= 10_900_000_000L ? "turn" : null;
                            case 2 -> elapsed >= 15_700_000_000L ? "dive" : null;
                            default -> null;
                        };
                    if (point != null) {
                        image.writeToFile(java.nio.file.Path.of("screenshots", name + "-" + point + ".png"));
                        captures++;
                    }
                    var pixels = image.getPixelBytes();
                    do {
                        pixels.rewind();
                        while (pixels.hasRemaining())
                            frames.write(pixels);
                        written++;
                    } while (written <= elapsed * rate / 1_000_000_000L);
                }
                TimeUnit.NANOSECONDS.sleep(start + written * 1_000_000_000L / rate - System.nanoTime());
            }
        } finally {
            server.submit(() -> { tracing = null; }).get(8, TimeUnit.SECONDS);
            mc.submit(() -> { lastFrame = 0; }).get();
            if (mode == Shot.DUEL)
                java.nio.file.Files.writeString(java.nio.file.Path.of(name + "-motion.csv"), motion);
            if (!measure && !video.waitFor(12, TimeUnit.SECONDS))
                video.destroyForcibly();
        }
        if (!measure && video.exitValue() != 0)
            throw new IllegalStateException("ffmpeg failed");
        if (mode == Shot.BREACH)
            server.submit(() -> DuelTrace.checkBreach(server.getPlayerList().getPlayers().getFirst(),
                    ALTAR, true)).get(8, TimeUnit.SECONDS);
        if (mode == Shot.CIRCUIT)
            server.submit(() -> DuelTrace.checkForm(server.getPlayerList().getPlayers().getFirst(), ALTAR))
                    .get(8, TimeUnit.SECONDS);
        if (mode != Shot.DUEL)
            return;
        if (phases != 7 || samples == 0)
            throw new IllegalStateException("Incomplete battle or timing data");
        java.util.Arrays.sort(frameTimes, 0, samples);
        System.out.printf("DUEL_PASS ice=%d aftershock=%b frames=%d p50=%.2fms p95=%.2fms p99=%.2fms%n",
                bankCount, aftershock, samples, frameTimes[samples / 2] / 1e6, frameTimes[samples * 95 / 100] / 1e6,
                frameTimes[samples * 99 / 100] / 1e6);
    }
}
