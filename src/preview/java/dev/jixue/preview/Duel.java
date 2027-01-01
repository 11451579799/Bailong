package dev.jixue.preview;

import static dev.jixue.math.Easing.smooth;

import com.mojang.blaze3d.platform.NativeImage;
import dev.jixue.content.ModEntities;
import dev.jixue.entity.BodyTrace;
import dev.jixue.entity.DuelTrace;
import dev.jixue.entity.InitiativeTrial;
import dev.jixue.entity.SinewTrial;
import dev.jixue.entity.WhiteDragon;
import java.io.PrintWriter;
import java.nio.channels.Channels;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHudLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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
    // Keep the unaggregated timeline; write it only after the fight to avoid measuring file I/O.
    private static final long[] frameTimes = new long[240000];
    private static final long[] presents = Studio.TIMING ? new long[frameTimes.length] : null;
    private static final int[] frameTicks = new int[frameTimes.length];
    private static volatile int currentTick;
    private static int samples;
    private static long lastFrame;

    private static Duel tracing;
    private static Duel bodyTrial;
    private BodyTrace body;
    private final StringBuilder motion = new StringBuilder("tick,x,y,z,hp,cast,age,stagger,playerY,collision,playerX,playerZ,wall,heading,aim,anchorX,anchorZ,floor,marks,reach\n");

    static void init() {
        if (Boolean.getBoolean("jixue.preview.bodyTrace"))
            NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
                var client = Minecraft.getInstance();
                if (bodyTrial != null && client.level != null
                        && client.level.getEntity(bodyTrial.id) instanceof WhiteDragon dragon && dragon.isAlive())
                    bodyTrial.body.sample(dragon);
            });
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            var server = event.getServer();
            dev.jixue.world.RiseTrial.tick(server.overworld());
            if (tracing == null || tracing.boss == null || !tracing.boss.isAlive())
                return;
            WhiteDragon d = tracing.boss;
            if (tracing.tickSamples < tracing.tickTimes.length) {
                var times = server.getTickTimesNanos();
                tracing.tickIds[tracing.tickSamples] = currentTick;
                tracing.tickTimes[tracing.tickSamples++] = times[Math.floorMod(server.getTickCount() - 1, times.length)];
                currentTick = d.tickCount;
            }
            DuelTrace.traceContact(d);
            if (DuelTrace.lastStand(d))
                tracing.duelTicks++;
            if (DuelTrace.plunging(d))
                tracing.challenge = true;
            if (!tracing.field && tracing.walls < 0 && d.tickCount > 210) {
                tracing.walls = DuelTrace.lowerWalls(d, ALTAR);
                tracing.missingRim = DuelTrace.lostRim(d, ALTAR);
            }
            if (!tracing.aftershock && DuelTrace.aftershock(d)) {
                tracing.aftershock = true;
                tracing.inspectRim = d.tickCount + 60;
                if (!tracing.field)
                    System.out.println("RUINS_PASS lost lower masonry=" + (tracing.walls - DuelTrace.lowerWalls(d, ALTAR))
                            + " bridges=true seals=true");
            }
            // Inspect the sky wheel while the guardian is alive. Retirement
            // removes all remaining masonry, which would mask a missed collapse.
            if (!tracing.field && d.tickCount == tracing.inspectRim) {
                int lost = DuelTrace.lostRim(d, ALTAR) - tracing.missingRim;
                tracing.lostRim = lost;
                DuelTrace.lowerWalls(d, ALTAR);
                if (lost >= 900)
                    System.out.println("RUINS_PASS lost sky rim=" + lost + " while alive, bridges=true seals=true");
            }
            var player = server.getPlayerList().getPlayers().getFirst();
            tracing.bankCount = Math.max(tracing.bankCount, DuelTrace.banks(d, player.blockPosition()));
            tracing.motion.append(d.tickCount).append(',').append(d.getX()).append(',').append(d.getY())
                    .append(',').append(d.getZ()).append(',').append(d.getHealth()).append(',')
                    .append(DuelTrace.move(d)).append(',')
                    .append(player.getY()).append(',').append(d.verticalCollision || d.horizontalCollision).append(',')
                    .append(player.getX()).append(',').append(player.getZ()).append(',')
                    .append(d.horizontalCollision).append(',').append(d.heading()).append(',').append(d.sync.yaw).append(',')
                    .append(d.castOrigin().x).append(',').append(d.castOrigin().z).append(',').append(d.floor()).append(',')
                    .append(d.sigils(0).size()).append(',')
                    .append(d.sigils(0).isEmpty() ? 0 : d.sigils(0).getFirst().horizontalDistance()).append('\n');
        });
        NeoForge.EVENT_BUS.addListener((RenderHudLayerEvent.Post event) -> {
            if (!event.getName().equals(VanillaHudLayers.BOSS_OVERLAY)) return;
            if (lastFrame != 0 && samples < frameTimes.length) {
                long now = System.nanoTime();
                if (Studio.TIMING) {
                    presents[samples] = Studio.presentNanos;
                    Studio.presentNanos = 0;
                }
                frameTicks[samples] = currentTick;
                frameTimes[samples++] = now - lastFrame;
                lastFrame = now;
            }
        });
    }
    static void timeEffects(Minecraft mc) throws Exception {
        mc.submit(() -> {
            samples = 0;
            lastFrame = System.nanoTime();
        }).get();
        Thread.sleep(5000);
        mc.submit(() -> {
            lastFrame = 0;
            if (samples < 30) throw new IllegalStateException("Too few effect frames");
            java.util.Arrays.sort(frameTimes, 0, samples);
            System.out.printf("EFFECT_PASS frames=%d p50=%.3f p95=%.3f p99=%.3f%n",
                    samples, frameTimes[samples/2]/1e6, frameTimes[samples*95/100]/1e6,
                    frameTimes[samples*99/100]/1e6);
        }).get();
    }

    // Benchmark the same build from one camera in ABBA order after a warm-up.
    static void rise(Minecraft mc) throws Exception {
        var server = mc.getSingleplayerServer();
        for (String pass : new String[] {"warm", "original", "staged", "staged", "original"}) {
            var run = new dev.jixue.world.RiseTrial(pass.equals("staged"), ALTAR);
            mc.submit(() -> {
                samples = 0;
                lastFrame = System.nanoTime();
            }).get();
            server.submit(() -> run.start(server.overworld())).get();
            run.finished.get(16, TimeUnit.SECONDS);
            run.report();
            mc.submit(() -> {
                lastFrame = 0;
                java.util.Arrays.sort(frameTimes, 0, samples);
                var slow = java.util.Arrays.stream(frameTimes, 0, samples).filter(t -> t > 8_333_333L).count();
                System.out.printf("RUINS_PASS %s frames=%d p95=%.3f p99=%.3f p999=%.3f max=%.3f over8ms=%d%n",
                        pass, samples, frameTimes[samples*95/100]/1e6, frameTimes[samples*99/100]/1e6,
                        frameTimes[samples*999/1000]/1e6, frameTimes[samples-1]/1e6, slow);
            }).get();
            server.submit(() -> run.clear(server.overworld())).get();
            Thread.sleep(2200);
        }
    }

    static final BlockPos ALTAR = new BlockPos(0, 111, 22);
    private final long[] tickTimes = new long[3200];
    private final int[] tickIds = new int[tickTimes.length];
    private int tickSamples;

    private void writeTimings(String name) throws java.io.IOException {
        if (samples == frameTimes.length || tickSamples == tickTimes.length)
            throw new IllegalStateException("Timing buffer full");
        try (var file = new java.io.BufferedWriter(new java.io.FileWriter(name + "-timing.csv"))) {
            file.write("tick,frame_ns,server_ns,present_ns\n");
            for (int i = 0; i < samples; ++i)
                file.write(frameTicks[i] + "," + frameTimes[i] + ",," + presents[i] + "\n");
            for (int i = 0; i < tickSamples; ++i)
                file.write(tickIds[i] + ",," + tickTimes[i] + ",\n");
        }
    }
    private WhiteDragon boss;
    private int nextHit, finisherDeadline, bankCount, walls = -1;
    private boolean aftershock, field, victory, challenge;
    private int duelTicks, maxBuried, missingRim, inspectRim = -1;
    private int lostRim = -1;
    private long end;
    private float hp;
    private int phases;
    private volatile int id = -1;

    static void offer(ServerPlayer p, BlockPos pos) {
        var level = p.level();
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        if (!(level.getBlockEntity(pos) instanceof dev.jixue.world.AltarEntity))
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
        if (boss.isAlive() && (player.distanceToSqr(boss) > 88 * 88 || player.getY() < ALTAR.getY() - 9))
            throw new IllegalStateException("Preview left the arena at tick " + boss.tickCount
                    + ", player=" + player.position() + ", boss=" + boss.position() + ", target=" + DuelTrace.focusName(boss));
        if (boss.isAlive()) {
            // The first eye hit ends the cast. Let the court trial see a full impact before countering.
            if (field || aftershock)
                DuelTrace.shootWard(player, boss);
            float ratio = boss.getHealth() / boss.getMaxHealth();
            phases |= ratio > .66f ? 1 : ratio > .33f ? 2 : 4;
        }
        if (boss.isAlive() && boss.tickCount >= nextHit) {
            // Let the field fixture finish the third pass, including the return bite.
            if (boss.getHealth() <= boss.getMaxHealth() * .10f && duelTicks < (field ? 320 : 190)) {
                if (finisherDeadline == 0)
                    finisherDeadline = boss.tickCount + 360;
                if (boss.tickCount < finisherDeadline)
                    return;
            }
            DuelTrace.damage(player, boss, boss.getMaxHealth() * .050f);
            nextHit = boss.tickCount + 75;
        }
        hp = boss.getHealth();
        if (!boss.isAlive()) {
            victory |= DuelTrace.victory(boss);
            if (boss.isRemoved() && end == 0)
                end = System.nanoTime() + 350_000_000L;
        }
    }

    enum Shot {
        DUEL(0), REVEAL(18), CIRCUIT(18), BREACH(14), FALL(14), SINEW(9), INITIATIVE(0), CHALLENGE(0), ICE(0), BLOOM(0);

        final int seconds;
        Shot(int seconds) {
            this.seconds = seconds;
        }
    }

    void record(Minecraft mc, String name, Shot mode) throws Exception {
        if (!name.matches("[a-zA-Z0-9_-]+") || !Boolean.getBoolean("jixue.preview.fresh"))
            throw new IllegalArgumentException("Use a fresh preview world for recording");
        var server = mc.getSingleplayerServer();
        int rate = mode == Shot.DUEL ? 15 : 25;
        boolean measure = mode == Shot.DUEL && Studio.TIMING;
        var sinew = mode == Shot.SINEW ? SinewTrial.start(mc) : null;
        var ice = mode == Shot.ICE || mode == Shot.BLOOM ? new dev.jixue.entity.IceTrial(mode == Shot.BLOOM) : null;
        var initiative = mode == Shot.INITIATIVE ? new InitiativeTrial(ALTAR)
                : mode == Shot.CHALLENGE ? new InitiativeTrial(null) : null;
        var video = measure ? null : new ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error", "-f", "rawvideo",
                "-pix_fmt", "rgba", "-s", "1280x800", "-r", "" + rate, "-i", "-", "-an",
                "-c:v", "libx264", "-threads", "3", "-crf", "20", "-preset", "veryfast", "-pix_fmt",
                "yuv420p", "-movflags", "+faststart", "-n", name + ".mp4").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try (var frames = measure ? null : Channels.newChannel(video.getOutputStream());
                var log = new PrintWriter(name + ".csv")) {
            log.println("seconds,health,fps,frame_ms,lowest,belly,buried,snout,skull,posture,tick");
            server.submit(() -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                if (ice != null) {
                    field = true;
                    id = ice.start(player);
                    return;
                }
                if (sinew != null || mode == Shot.FALL)
                    return;
                if (mode == Shot.BREACH) {
                    DuelTrace.checkBreach(player, ALTAR, false);
                    return;
                }
                field = mode == Shot.CHALLENGE || mode == Shot.DUEL && player.level().getBlockEntity(ALTAR) == null;
                if (!field) {
                    offer(player, ALTAR);
                    if (!((dev.jixue.world.AltarEntity) player.level().getBlockEntity(ALTAR)).isRitualActive())
                        throw new IllegalStateException("Altar rejected offering");
                }
                if (mode == Shot.DUEL) {
                    currentTick = 0;
                    tracing = this;
                }
            }).get();
            mc.submit(() -> {
                if (mode == Shot.DUEL && Boolean.getBoolean("jixue.preview.bodyTrace")) {
                    body = new BodyTrace();
                    bodyTrial = this;
                }
                samples = 0;
                Studio.presentNanos = 0;
                lastFrame = System.nanoTime();
            }).get();
            long start = System.nanoTime();
            int captures = 0, hits = 0;
            if (mode.seconds > 0)
                end = start + mode.seconds * 1_000_000_000L;
            int written = 0;
            while (end == 0 || System.nanoTime() < end) {
                long elapsed = System.nanoTime() - start;
                if (elapsed > 155_000_000_000L || (mode == Shot.DUEL && boss == null && elapsed > 16_000_000_000L))
                    throw new IllegalStateException("Duel timeout, hp=" + hp);
                if (mode == Shot.DUEL)
                    server.submit(() -> advance(server.getPlayerList().getPlayers().getFirst())).get(8, TimeUnit.SECONDS);
                if (ice != null && end == 0 && server.submit(() ->
                        ice.inspect(server.getPlayerList().getPlayers().getFirst(), elapsed)).get())
                    end = System.nanoTime() + 500_000_000L;
                if (initiative != null && end == 0
                        && server.submit(() -> initiative.inspect(server.getPlayerList().getPlayers().getFirst())).get())
                    end = System.nanoTime() + 1_000_000_000L;
                if (mode == Shot.BREACH && hits < 2 && elapsed >= (hits == 0 ? 900_000_000L : 4_700_000_000L)) {
                    float fraction = hits++ == 0 ? .45f : .56f;
                    server.submit(() -> DuelTrace.strike(server.getPlayerList().getPlayers().getFirst(),
                            ALTAR, fraction)).get(8, TimeUnit.SECONDS);
                }
                var shot = new CompletableFuture<NativeImage>();
                mc.submit(() -> {
                    var target = mc.level.getEntity(id);
                    if (initiative != null) {
                        initiative.frame(mc, elapsed);
                    } else if (sinew != null) {
                        sinew.frame(mc, elapsed);
                    } else if (mode == Shot.FALL && elapsed >= 6_000_000_000L && elapsed < 6_300_000_000L) {
                        DuelTrace.checkLanding(mc);
                    } else if (mode == Shot.CIRCUIT) {
                        // Identical lens and camera path for both forms, looking from the northwest.
                        float t = elapsed / 1e9f;
                        float rise = smooth((t - 3) / 2.5f), pass = smooth((t - 6) / 4);
                        float dive = smooth((t - 11.5f) / 3.5f);
                        mc.player.setYRot(-20 - 7 * rise + 20 * pass - 19 * dive);
                        mc.player.setXRot(35 - 33 * rise + 10 * pass + 12 * dive);
                    } else if (mode == Shot.REVEAL) {
                        float u = smooth((elapsed / 1e9f - 4.5f) / 8.0f);
                        mc.player.setYRot(6 + u * 3);
                        mc.player.setXRot(-5 - u * 23);
                    } else if (target instanceof WhiteDragon dragon) {
                        Vec3 camera = mc.player.getEyePosition();
                        Vec3 aim = ice != null ? ice.focus(dragon, camera)
                                : field && mode == Shot.DUEL ? DuelTrace.fieldFocus(dragon, camera)
                                : DuelTrace.focus(dragon, camera);
                        Vec3 v = aim.subtract(camera);
                        float yaw = (float) Math.toDegrees(Math.atan2(-v.x, v.z));
                        float pitch = (float) -Math.toDegrees(Math.atan2(v.y, v.horizontalDistance()));
                        mc.player.setYRot(mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot()) * .38f);
                        mc.player.setXRot(Mth.lerp(.38f, mc.player.getXRot(), Math.clamp(pitch, -76f, 45f)));
                    }
                    log.print(elapsed / 1e9 + "," + hp + "," + mc.getFps() + "," + mc.getFrameTimeNs() / 1e6);
                    if (target instanceof WhiteDragon d && d.isAlive())
                        maxBuried = Math.max(maxBuried, DuelTrace.clearance(log, d, ALTAR, field, mc.player.getEyePosition()));
                    else
                        log.print(",,,,,,,");
                    log.println();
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
            server.submit(() -> {
                tracing = null;
                if (ice != null)
                    ice.stop(server);
            }).get(8, TimeUnit.SECONDS);
            mc.submit(() -> {
                bodyTrial = null;
                lastFrame = 0;
                if (sinew != null)
                    mc.options.keyDown.setDown(false);
                if (initiative != null)
                    initiative.reset(mc);
            }).get();
            if (body != null)
                body.write(name);
            else if (measure)
                writeTimings(name);
            if (mode == Shot.DUEL)
                java.nio.file.Files.writeString(java.nio.file.Path.of(name + "-motion.csv"), motion);
            if (!measure && !video.waitFor(12, TimeUnit.SECONDS))
                video.destroyForcibly();
        }
        if (!measure && video.exitValue() != 0)
            throw new IllegalStateException("ffmpeg failed");
        if (sinew != null)
            sinew.verify(mc);
        if (mode == Shot.FALL)
            mc.submit(DuelTrace::verifyLanding).get();
        if (mode == Shot.BREACH)
            server.submit(() -> DuelTrace.checkBreach(server.getPlayerList().getPlayers().getFirst(),
                    ALTAR, true)).get(8, TimeUnit.SECONDS);
        if (mode == Shot.CIRCUIT)
            server.submit(() -> DuelTrace.checkForm(server.getPlayerList().getPlayers().getFirst(), ALTAR))
                    .get(8, TimeUnit.SECONDS);
        if (mode != Shot.DUEL)
            return;
        server.submit(() -> DuelTrace.fallenTerrain(server.getPlayerList().getPlayers().getFirst(), ALTAR))
                .get(8, TimeUnit.SECONDS);
        if (!field && (!aftershock || lostRim < 900))
            throw new IllegalStateException("Sky wheel check failed, challenge=" + challenge + " aftershock=" + aftershock
                    + " lost=" + lostRim);
        if (phases != 7 || samples == 0 || !victory || duelTicks == 0 || maxBuried != 0)
            throw new IllegalStateException("Battle phases=" + phases + " samples=" + samples + " victory=" + victory
                    + " melee=" + duelTicks + " buried=" + maxBuried);
        System.out.printf("DUEL_PASS challenge=%b melee=%d victory=%b buried=%d%n", challenge, duelTicks, victory, maxBuried);
        java.util.Arrays.sort(tickTimes, 0, tickSamples);
        System.out.printf("DUEL_PASS server ticks=%d p50=%.2fms p95=%.2fms p99=%.2fms%n", tickSamples,
                tickTimes[tickSamples/2]/1e6, tickTimes[tickSamples*95/100]/1e6, tickTimes[tickSamples*99/100]/1e6);
        java.util.Arrays.sort(frameTimes, 0, samples);
        System.out.printf("DUEL_PASS ice=%d aftershock=%b frames=%d p50=%.2fms p95=%.2fms p99=%.2fms max=%.2fms%n",
                bankCount, aftershock, samples, frameTimes[samples / 2] / 1e6, frameTimes[samples * 95 / 100] / 1e6,
                frameTimes[samples * 99 / 100] / 1e6, frameTimes[samples - 1] / 1e6);
    }
}
