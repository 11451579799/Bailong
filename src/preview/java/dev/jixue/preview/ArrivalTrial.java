package dev.jixue.preview;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.channels.Channels;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHudLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** One take, looking through the summoner's eyes. No production camera overrides. */
final class ArrivalTrial {
    private static volatile dev.jixue.entity.BodyTrace trace;
    private static long begin, last, worst, when;
    private static final long[] times = new long[12000];
    private static int count, ticks;
    private static final long[] tickTimes = new long[600];
    private static volatile boolean recording;
    private static final long[] starts = new long[tickTimes.length], work = new long[tickTimes.length],
            world = new long[tickTimes.length], bytes = new long[tickTimes.length];
    private static final com.sun.management.ThreadMXBean threads =
            (com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
    private static long tickStart, worldStart, worldTime, allocated;

    static void init() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Pre event) -> {
            if (!recording) return;
            tickStart = System.nanoTime();
            worldTime = 0;
            allocated = threads.getCurrentThreadAllocatedBytes();
        });
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Pre event) -> {
            if (event.getLevel().isClientSide()) return;
            if (tickStart != 0) worldStart = System.nanoTime();
        });
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel().isClientSide()) return;
            if (tickStart != 0) worldTime += System.nanoTime() - worldStart;
        });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            var server = event.getServer();
            if (recording && tickStart != 0 && ticks < tickTimes.length) {
                starts[ticks] = tickStart - begin;
                work[ticks] = System.nanoTime() - tickStart;
                world[ticks] = worldTime;
                bytes[ticks] = threads.getCurrentThreadAllocatedBytes() - allocated;
                var tracer = trace;
                if (tracer != null && ticks >= 283 && ticks < 370)
                    tracer.contacts(server.overworld(), server.getPlayerList().getPlayers().getFirst());
                // The vanilla ring holds the completed previous tick at this callback.
                long[] recent = server.getTickTimesNanos();
                if (ticks > 0) tickTimes[ticks-1] = recent[Math.floorMod(server.getTickCount()-1, recent.length)];
                tickTimes[ticks] = work[ticks];
                ticks++;
            }
            tickStart = 0;
        });
        if (Boolean.getBoolean("jixue.preview.bodyTrace"))
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
                var mc = Minecraft.getInstance();
                if (trace != null && mc.player != null)
                    for (var d : mc.level.getEntities(dev.jixue.content.ModEntities.DRAGON, mc.player.getBoundingBox().inflate(90),
                            dev.jixue.entity.WhiteDragon::isAlive))
                        trace.sample(d);
            });
        NeoForge.EVENT_BUS.addListener((RenderHudLayerEvent.Post event) -> {
            if (!event.getName().equals(VanillaHudLayers.BOSS_OVERLAY)) return;
            if (last == 0 || count == times.length)
                return;
            long now = System.nanoTime();
            if (now-last > worst) {
                worst = now-last;
                when = now-begin;
            }
            times[count++] = now-last;
            last = now;
        });
    }

    private static double ease(double t, double a, double b) {
        return Easing.smooth((t - a) / (b - a));
    }

    static void record(Minecraft mc, BlockPos altar, String name) throws Exception {
        boolean measure = Boolean.getBoolean("jixue.preview.timingOnly");
        var video = measure ? null : new ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error", "-f", "rawvideo",
                "-pix_fmt", "rgba", "-s", "1280x800", "-r", "30", "-i", "-", "-an",
                "-c:v", "libx264", "-threads", "3", "-crf", "16", "-preset", "veryfast", "-pix_fmt",
                "yuv420p", "-movflags", "+faststart", "-n", name + ".mp4").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        Path audio = Path.of("arrival.wav");
        long offset = !measure && Files.exists(audio) ? Files.size(audio) : 0;
        long epoch = System.currentTimeMillis();
        long start = System.nanoTime(), offer = -1;
        int written = 0, samples = 0;
        var body = Boolean.getBoolean("jixue.preview.bodyTrace") ? new dev.jixue.entity.BodyTrace() : null;
        mc.submit(() -> {
            trace = body;
            count = ticks = 0;
            recording = true;
            worst = 0;
            begin = last = start;
        }).get();
        // Allow the GPU two frames to complete asynchronous readback.
        var pending = new java.util.ArrayDeque<CompletableFuture<NativeImage>>();
        try (var frames = measure ? null : Channels.newChannel(video.getOutputStream())) {
            while (samples < 570 || !pending.isEmpty()) {
                if (samples < 570) {
                    TimeUnit.NANOSECONDS.sleep(start + samples * 1_000_000_000L / 30 - System.nanoTime());
                    if (offer < 0 && samples >= 39) {
                        offer = mc.submit(() -> {
                            var hit = new BlockHitResult(Vec3.atCenterOf(altar), Direction.UP, altar, false);
                            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
                            mc.player.swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, false);
                            return mc.level.getGameTime();
                        }).get();
                    }
                    var shot = measure ? null : new CompletableFuture<NativeImage>();
                    long zero = offer;
                    mc.submit(() -> {
                        double t = zero < 0 ? 0 : mc.level.getGameTime() - zero
                                + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                        double pitch = 16 - 88*ease(t,28,99) + 39*ease(t,184,221) + 4*ease(t,221,231)
                                - 7*ease(t,245,280);
                        mc.player.setXRot((float)pitch);
                        mc.player.setYRot(180);
                        mc.options.keyDown.setDown(t >= 33 && t < 55);
                        if (!measure)
                            Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), shot::complete);
                    }).get();
                    samples++;
                    if (measure)
                        continue;
                    pending.addLast(shot);
                    if (pending.size() < 3)
                        continue;
                }
                try (var image = pending.removeFirst().get(6, TimeUnit.SECONDS)) {
                    if (image.getWidth()!=1280 || image.getHeight()!=800)
                        throw new IllegalStateException("Keep preview at 1280x800");
                    var pixels = image.getPixelBytes();
                    pixels.rewind();
                    while (pixels.hasRemaining())
                        frames.write(pixels);
                    written++;
                }
            }
        } finally {
            mc.submit(() -> {
                mc.options.keyDown.setDown(false);
                recording = false;
                trace = null;
                last = 0;
            }).get();
        }
        if (!measure && video.waitFor()!=0)
            throw new IllegalStateException("Failed to encode arrival");
        if (body != null)
            body.write(name);
        mc.getSingleplayerServer().submit(() -> {}).get();
        if (measure) {
            try (var csv = Files.newBufferedWriter(Path.of(name + "-server.csv"))) {
                csv.write("epoch_ms,elapsed_ms,tick_ms,work_ms,world_ms,allocated_bytes\n");
                for (int i = 0; i < ticks; i++)
                    csv.write((epoch + starts[i] / 1_000_000) + "," + starts[i]*1e-6 + "," + tickTimes[i]*1e-6
                            + "," + work[i]*1e-6 + "," + world[i]*1e-6 + "," + bytes[i] + "\n");
            }
        }
        java.util.Arrays.sort(tickTimes,0,ticks);
        System.out.printf("SUMMON_PASS server=%d mean=%.2fms P99=%.2fms max=%.2fms%n", ticks,
                java.util.Arrays.stream(tickTimes,0,ticks).average().orElseThrow()*1e-6,
                tickTimes[ticks*99/100]*1e-6,tickTimes[ticks-1]*1e-6);
        if (measure) {
            try (var csv = Files.newBufferedWriter(Path.of(name + ".csv"))) {
                csv.write("elapsed_ms,frame_ms\n");
                long elapsed = 0;
                for (int i = 0; i < count; i++) {
                    elapsed += times[i];
                    csv.write(elapsed * 1e-6 + "," + times[i] * 1e-6 + "\n");
                }
            }
        }
        java.util.Arrays.sort(times,0,count);
        System.out.printf("SUMMON_PASS rendered=%d P99=%.2fms worst=%.2fms at %.3fs%n",
                count,times[count*99/100]*1e-6, worst*1e-6, when*1e-9);
        System.out.println("SUMMON_PASS audio=" + offset + " frames=" + written + " captured=" + samples);
    }
}
