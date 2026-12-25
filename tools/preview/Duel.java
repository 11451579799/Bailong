package dev.jixue.preview;

import com.mojang.blaze3d.platform.NativeImage;
import dev.jixue.Jixue;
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
    private static final int RATE = 15;
    private static final long[] frameTimes = new long[9000];
    private static int samples;
    private static long lastFrame;

    private static Duel tracing;
    private final StringBuilder motion = new StringBuilder("tick,x,y,z,hp,collision\n");

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (tracing == null || tracing.boss == null || !tracing.boss.isAlive())
                return;
            WhiteDragon d = tracing.boss;
            tracing.motion.append(d.tickCount).append(',').append(d.getX()).append(',').append(d.getY())
                    .append(',').append(d.getZ()).append(',').append(d.getHealth()).append(',')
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
    private static final BlockPos ALTAR = new BlockPos(0, 111, 22);
    private WhiteDragon boss;
    private int nextHit;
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
        if (boss.isAlive()) {
            float ratio = boss.getHealth() / boss.getMaxHealth();
            phases |= ratio > .66f ? 1 : ratio > .33f ? 2 : 4;
        }
        if (boss.isAlive() && boss.tickCount >= nextHit) {
            boss.hurtServer(level, player.damageSources().playerAttack(player), boss.getMaxHealth() * .057f);
            nextHit += 75;
        }
        hp = boss.getHealth();
        if (!boss.isAlive() && end == 0)
            end = System.nanoTime() + 2_500_000_000L;
    }

    void record(Minecraft mc, String name) throws Exception {
        if (!name.matches("[a-zA-Z0-9_-]+") || !Boolean.getBoolean("jixue.preview.fresh"))
            throw new IllegalArgumentException("Use DUEL name in a fresh world");
        var server = mc.getSingleplayerServer();
        var video = new ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error", "-f", "rawvideo",
                "-pix_fmt", "rgba", "-s", "1280x800", "-r", "" + RATE, "-i", "-", "-an",
                "-c:v", "libx264", "-threads", "3", "-crf", "20", "-preset", "veryfast", "-pix_fmt",
                "yuv420p", "-movflags", "+faststart", "-n", name + ".mp4").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var frames = Channels.newChannel(video.getOutputStream());
                var log = new PrintWriter(name + ".csv")) {
            log.println("seconds,health,fps,frame_ms");
            server.submit(() -> {
                offer(server.getPlayerList().getPlayers().getFirst(), ALTAR);
                tracing = this;
            }).get();
            mc.submit(() -> {
                samples = 0;
                lastFrame = System.nanoTime();
            }).get();
            long start = System.nanoTime();
            int written = 0;
            while (end == 0 || System.nanoTime() < end) {
                long elapsed = System.nanoTime() - start;
                if (elapsed > 115_000_000_000L || (boss == null && elapsed > 16_000_000_000L))
                    throw new IllegalStateException("Duel timeout, hp=" + hp);
                server.submit(() -> advance(server.getPlayerList().getPlayers().getFirst())).get();
                var shot = new CompletableFuture<NativeImage>();
                mc.submit(() -> {
                    var target = mc.level.getEntity(id);
                    if (target != null && target.isAlive()) {
                        Vec3 v = target.position().subtract(mc.player.getEyePosition());
                        float yaw = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
                        float pitch = (float) -Math.toDegrees(Math.atan2(v.y, v.horizontalDistance()));
                        mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot()) * .38f);
                        mc.player.setXRot(Mth.lerp(.38f, mc.player.getXRot(), Math.clamp(pitch, -48f, 45f)));
                    }
                    log.println(elapsed / 1e9 + "," + hp + "," + mc.getFps() + "," + mc.getFrameTimeNs() / 1e6);
                    Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), shot::complete);
                }).get();
                try (var image = shot.get(6, TimeUnit.SECONDS)) {
                    if (image.getWidth() != 1280 || image.getHeight() != 800)
                        throw new IllegalStateException("Keep the preview at 1280x800");
                    var pixels = image.getPixelBytes();
                    do {
                        pixels.rewind();
                        while (pixels.hasRemaining())
                            frames.write(pixels);
                        written++;
                    } while (written <= elapsed * RATE / 1_000_000_000L);
                }
                TimeUnit.NANOSECONDS.sleep(start + written * 1_000_000_000L / RATE - System.nanoTime());
            }
        } finally {
            server.submit(() -> { tracing = null; }).get();
            mc.submit(() -> { lastFrame = 0; }).get();
            java.nio.file.Files.writeString(java.nio.file.Path.of(name + "-motion.csv"), motion);
            if (!video.waitFor(12, TimeUnit.SECONDS))
                video.destroyForcibly();
        }
        if (phases != 7 || samples == 0)
            throw new IllegalStateException("Incomplete battle or timing data");
        java.util.Arrays.sort(frameTimes, 0, samples);
        System.out.printf("DUEL_PASS frames=%d p50=%.2fms p95=%.2fms p99=%.2fms%n",
                samples, frameTimes[samples / 2] / 1e6, frameTimes[samples * 95 / 100] / 1e6,
                frameTimes[samples * 99 / 100] / 1e6);
        if (video.exitValue() != 0)
            throw new IllegalStateException("ffmpeg failed");
    }
}
