package dev.jixue.preview;

import dev.jixue.client.EffectTrial;
import dev.jixue.client.PaletteTrial;
import dev.jixue.entity.DuelTrace;
import dev.jixue.entity.StormTrial;
import dev.jixue.world.GroveTrial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** Test-only client, packaged separately from the mod. */
@Mod(value = "jixue_studio", dist = Dist.CLIENT)
public final class Studio {
    public static volatile boolean balanceSprint;
    public static final boolean TIMING = Boolean.getBoolean("jixue.preview.timingOnly");
    // Consumed on the render thread at the same HUD boundary as frame time.
    public static long presentNanos;
    private static final boolean FRESH = Boolean.getBoolean("jixue.preview.fresh");
    private static final String WORLD = FRESH
            ? "Preview-" + System.currentTimeMillis() : "JixuePreview";
    private static final java.util.Map<String, Duel.Shot> RECORDINGS = java.util.Arrays.stream(Duel.Shot.values())
            .collect(java.util.stream.Collectors.toUnmodifiableMap(Enum::name, shot -> shot));
    private Minecraft mc;

    public Studio() {
        BalanceTest balance = Integer.getInteger("jixue.balance.seconds", 0) > 0 ? new BalanceTest() : null;
        if (balance == null) {
            Duel.init();
            ArrivalTrial.init();
            PaletteTrial.init();
            EffectTrial.init();
        }
        Thread.ofPlatform().daemon().name("JixuePreview").start(() -> {
            try {
                waitForMenu();
                if (balance != null) {
                    balance.run(mc);
                    System.out.println("JIXUE_BALANCE_PASS");
                    return;
                }
                run();
                System.out.println("JIXUE_PREVIEW_PASS");
            } catch (Exception ex) {
                ex.printStackTrace();
            } finally {
                if (mc != null)
                    mc.execute(mc::stop);
            }
        });
    }

    private void waitForMenu() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while ((mc = Minecraft.getInstance()) == null || !mc.isGameLoadFinished() || mc.gui == null
                || mc.gui.overlay() != null || mc.gui.screen() == null)
            waitForLoad(deadline);
    }

    private void run() throws Exception {
        var plan = Files.readAllLines(Path.of("plan.txt"));
        boolean terrain = plan.contains("GROVE_TRIAL");
        if (!FRESH)
            for (String line : plan)
                if (line.endsWith("_TRIAL") || line.startsWith("STAGE ") || line.startsWith("RUINS "))
                    throw new IllegalArgumentException(line + " requires --fresh");
        openWorld(mc, WORLD, !FRESH, terrain, GameType.CREATIVE);
        var server = mc.getSingleplayerServer();
        int firstEye = 0;
        net.minecraft.core.BlockPos grove = null;
        for (String line : plan) {
            int split = line.indexOf(' ');
            String command = split < 0 ? line : line.substring(0, split);
            String arg = line.substring(split + 1);
            if (line.equals("GROVE_TRIAL")) {
                grove = server.submit(() -> GroveTrial.locate(server.overworld())).get();
            } else if (line.equals("GROVE IMPACT") && terrain) {
                dev.jixue.entity.BodyTrace.checkImpact(mc);
            } else if (line.startsWith("GROVE ")) {
                var anchor = Objects.requireNonNull(grove);
                server.submit(() -> {
                    var player = server.getPlayerList().getPlayers().getFirst();
                    if (line.equals("GROVE OFFER"))
                        Duel.offer(player, anchor);
                    else if (line.equals("GROVE DORMANT"))
                        GroveTrial.dormant(player.level(), anchor);
                    else if (line.equals("GROVE CHECK"))
                        GroveTrial.check(player.level(), anchor);
                    else
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack()
                                .withPosition(net.minecraft.world.phys.Vec3.atBottomCenterOf(anchor)), arg);
                }).get();
            } else if (line.startsWith("PALETTE ")) {
                PaletteTrial.run(mc, arg);
            } else if (line.equals("EFFECT_TIMING")) {
                Duel.timeEffects(mc);
            } else if (line.startsWith("EFFECTS ")) {
                EffectTrial.enabled = line.equals("EFFECTS ON");
                EffectTrial.backdrop = line.equals("EFFECTS BACKDROP");
            } else if (line.startsWith("WAIT ")) {
                Thread.sleep(Integer.parseInt(arg));
            } else if (line.startsWith("STAGE ")) {
                server.submit(() -> StormTrial.stage(server.overworld(), Duel.ALTAR, arg)).get();
            } else if (line.startsWith("ASCENT ")) {
                ArrivalTrial.record(mc, Objects.requireNonNull(grove), arg);
            } else if (line.startsWith("MIX ")) {
                mc.submit(() -> StormTrial.mix(mc, arg)).get();
            } else if (line.equals("RISE_TRIAL")) {
                Duel.rise(mc);
            } else if (line.equals("EQUIPMENT_TRIAL")) {
                server.submit(RelicTrial::equipment).get();
            } else if (line.startsWith("CAMERA ")) {
                var camera = net.minecraft.client.CameraType.valueOf(arg);
                mc.submit(() -> mc.options.setCameraType(camera)).get();
            } else if (line.equals("TOGGLE_HUD")) {
                mc.submit(() -> mc.gui.hud.toggle()).get();
            } else if (line.startsWith("RUINS ")) {
                server.submit(() -> DuelTrace.checkRuins(server.overworld(), Duel.ALTAR,
                        arg)).get();
            } else if (line.equals("EYE_TRIAL")) {
                var player = server.getPlayerList().getPlayers().getFirst();
                server.submit(() -> DuelTrace.breakStance(player, Duel.ALTAR)).get();
                Thread.sleep(1800);
                firstEye = server.submit(() -> DuelTrace.strikeEye(player, Duel.ALTAR, true)).get();
            } else if (line.equals("HORN_TRIAL")) {
                var player = server.getPlayerList().getPlayers().getFirst();
                if (firstEye == 0)
                    throw new IllegalArgumentException("HORN_TRIAL follows EYE_TRIAL");
                // A moving skull can expose a different cheek on the next swing. Track the
                // actual side chosen by the terrain/reach test, not a fixed number per fall.
                int left = firstEye > 0 ? 1 : 0, right = 1 - left;
                for (int hit = 2; hit <= 6; hit++) {
                    if (hit == 4) {
                        Thread.sleep(1100);
                        server.submit(() -> DuelTrace.breakStance(player, Duel.ALTAR)).get();
                        Thread.sleep(1550);
                    } else {
                        Thread.sleep(600);
                    }
                    boolean first = hit == 4;
                    int side = server.submit(() -> DuelTrace.strikeEye(player, Duel.ALTAR, first)).get();
                    if (right == 3 || side > 0 && left < 3)
                        left++;
                    else
                        right++;
                    int expected = (left == 3 ? 1 : 0) | (right == 3 ? 2 : 0);
                    server.submit(() -> DuelTrace.checkHorns(player, Duel.ALTAR, expected)).get();
                }
                firstEye = 0;
            } else if (line.equals("AIR_TRIAL")) {
                DuelTrace.air(server.getPlayerList().getPlayers().getFirst(), Duel.ALTAR);
            } else if (line.equals("RAVINE_TRIAL")) {
                DuelTrace.ravine(mc, server.getPlayerList().getPlayers().getFirst(), Duel.ALTAR);
            } else if (line.equals("RIM_TRIAL") || line.equals("CHIN_TRIAL") || line.equals("BAMBOO_FALL_TRIAL")
                    || line.equals("FALL_TRIAL")) {
                var p = server.getPlayerList().getPlayers().getFirst();
                boolean fall = line.equals("FALL_TRIAL");
                server.submit(() -> {
                    if (fall)
                        DuelTrace.strike(p, Duel.ALTAR, 4f);
                    else
                        DuelTrace.courtFall(p, Duel.ALTAR, line);
                }).get();
                Thread.sleep(fall ? 13300 : 13200);
                server.submit(() -> DuelTrace.fallenTerrain(p, Duel.ALTAR)).get();
            } else if (line.equals("PRESSURE_TRIAL")) {
                DuelTrace.testPressure(server, server.getPlayerList().getPlayers().getFirst(), Duel.ALTAR);
            } else if (line.equals("RIDE_TRIAL")) {
                var p = server.getPlayerList().getPlayers().getFirst();
                DuelTrace.testClimb(server, p, Duel.ALTAR);
            } else if (line.equals("RELIC_TRIAL")) {
                server.submit(() -> RelicTrial.run(server.getPlayerList().getPlayers().getFirst())).get();
            } else if (split > 0 && RECORDINGS.containsKey(command)) {
                new Duel().record(mc, arg, RECORDINGS.get(command));
            } else if (line.startsWith("PIC ")) {
                String name = arg + ".png";
                mc.submit(() -> Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1,
                        msg -> System.out.println(msg.getString()))).get();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                while (!Files.isRegularFile(Path.of("screenshots", name)))
                    waitForLoad(deadline);
            } else {
                server.submit(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack(), line)).get();
            }
        }
        Thread.sleep(500);
    }

    static void openWorld(Minecraft mc, String name, boolean reuse, boolean terrain, GameType mode) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        mc.submit(() -> {
            mc.options.pauseOnLostFocus = false;
            var flows = mc.createWorldOpenFlows();
            if (reuse && Files.exists(Path.of("saves", name, "level.dat"))) {
                System.out.println("JIXUE_WORLD_REUSE");
                flows.openWorld(name, mc::stop);
                return;
            }
            var data = new WorldDataConfiguration(new DataPackConfig(List.of("vanilla"), List.of()),
                    WorldDataConfiguration.DEFAULT.enabledFeatures());
            var settings = new LevelSettings(name, mode,
                    new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), true, data);
            flows.createFreshLevel(name, settings, new WorldOptions(8412L, terrain, false),
                    terrain ? WorldPresets::createNormalWorldDimensions : WorldPresets::createTestWorldDimensions, mc.gui.screen());
        }).get();
        while (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null)
            waitForLoad(deadline);
        Thread.sleep(750);
    }

    private static void waitForLoad(long deadline) throws Exception {
        if (System.nanoTime() > deadline)
            throw new IllegalStateException("Timed out loading preview or capturing frame");
        Thread.sleep(200);
    }
}
