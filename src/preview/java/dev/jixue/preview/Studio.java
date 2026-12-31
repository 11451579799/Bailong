package dev.jixue.preview;

import dev.jixue.client.PaletteTrial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** Test-only client, packaged separately from the mod. */
public final class Studio implements ClientModInitializer {
    public static volatile boolean balanceSprint;
    private static final String WORLD = Boolean.getBoolean("jixue.preview.fresh")
            ? "Preview-" + System.currentTimeMillis() : "JixuePreview";
    private Minecraft mc;

    @Override
    public void onInitializeClient() {
        if (Boolean.getBoolean("fabric.client.gametest"))
            return;
        Duel.init();
        ArrivalTrial.init();
        PaletteTrial.init();
        dev.jixue.client.EffectTrial.init();
        Thread.ofPlatform().daemon().name("JixuePreview").start(() -> {
            try {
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

    private void run() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
        while ((mc = Minecraft.getInstance()) == null || !mc.isGameLoadFinished() || mc.gui == null
                || mc.gui.overlay() != null || mc.gui.screen() == null)
            waitForLoad(deadline);
        var plan = Files.readAllLines(Path.of("plan.txt"));
        boolean terrain = plan.contains("GROVE_TRIAL");
        if (terrain && !Boolean.getBoolean("jixue.preview.fresh"))
            throw new IllegalArgumentException("GROVE_TRIAL requires --fresh");
        mc.submit(() -> {
            mc.options.pauseOnLostFocus = false;
            var flows = mc.createWorldOpenFlows();
            if (Files.exists(Path.of("saves", WORLD, "level.dat"))) {
                System.out.println("JIXUE_WORLD_REUSE");
                flows.openWorld(WORLD, mc::stop);
                return;
            }
            var data = new WorldDataConfiguration(new DataPackConfig(List.of("vanilla"), List.of()),
                    WorldDataConfiguration.DEFAULT.enabledFeatures());
            var settings = new LevelSettings(WORLD, GameType.CREATIVE,
                    new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false), true, data);
            flows.createFreshLevel(WORLD, settings, new WorldOptions(8412L, terrain, false),
                    terrain ? WorldPresets::createNormalWorldDimensions : WorldPresets::createTestWorldDimensions, mc.gui.screen());
        }).get();
        while (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null)
            waitForLoad(deadline);
        Thread.sleep(750);
        var server = mc.getSingleplayerServer();
        int firstEye = 0;
        net.minecraft.core.BlockPos grove = null;
        for (String line : plan) {
            if (line.equals("GROVE_TRIAL")) {
                grove = server.submit(() -> dev.jixue.world.GroveTrial.locate(server.overworld())).get();
            } else if (line.equals("GROVE IMPACT") && terrain) {
                dev.jixue.entity.BodyTrace.checkImpact(mc);
            } else if (line.startsWith("GROVE ")) {
                var anchor = java.util.Objects.requireNonNull(grove);
                server.submit(() -> {
                    var player = server.getPlayerList().getPlayers().getFirst();
                    if (line.equals("GROVE OFFER"))
                        Duel.offer(player, anchor);
                    else if (line.equals("GROVE DORMANT"))
                        dev.jixue.world.GroveTrial.dormant(player.level(), anchor);
                    else if (line.equals("GROVE CHECK"))
                        dev.jixue.world.GroveTrial.check(player.level(), anchor);
                    else
                        server.getCommands().performPrefixedCommand(server.createCommandSourceStack()
                                .withPosition(net.minecraft.world.phys.Vec3.atBottomCenterOf(anchor)), line.substring(6));
                }).get();
            } else if (line.startsWith("PALETTE ")) {
                PaletteTrial.run(mc, line.substring(8));
            } else if (line.equals("EFFECT_TIMING")) {
                Duel.timeEffects(mc);
            } else if (line.startsWith("EFFECTS ")) {
                dev.jixue.client.EffectTrial.enabled = line.equals("EFFECTS ON");
                dev.jixue.client.EffectTrial.backdrop = line.equals("EFFECTS BACKDROP");
            } else if (line.startsWith("WAIT ")) {
                Thread.sleep(Integer.parseInt(line.substring(5)));
            } else if (line.startsWith("STAGE ")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalArgumentException("STAGE requires --fresh");
                server.submit(() -> dev.jixue.entity.StormTrial.stage(server.overworld(), Duel.ALTAR, line.substring(6))).get();
            } else if (line.startsWith("ASCENT ")) {
                ArrivalTrial.record(mc, java.util.Objects.requireNonNull(grove), line.substring(7));
            } else if (line.startsWith("MIX ")) {
                mc.submit(() -> dev.jixue.entity.StormTrial.mix(mc, line.substring(4))).get();
            } else if (line.equals("RISE_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalArgumentException("RISE_TRIAL requires --fresh");
                Duel.rise(mc);
            } else if (line.equals("EQUIPMENT_TRIAL")) {
                server.submit(RelicTrial::equipment).get();
            } else if (line.startsWith("CAMERA ")) {
                var camera = net.minecraft.client.CameraType.valueOf(line.substring(7));
                mc.submit(() -> mc.options.setCameraType(camera)).get();
            } else if (line.equals("TOGGLE_HUD")) {
                mc.submit(() -> mc.gui.hud.toggle()).get();
            } else if (line.startsWith("RUINS ")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("RUINS requires --fresh");
                server.submit(() -> dev.jixue.entity.DuelTrace.checkRuins(server.overworld(), Duel.ALTAR,
                        line.substring(6))).get();
            } else if (line.equals("EYE_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalArgumentException("EYE_TRIAL requires --fresh");
                var player = server.getPlayerList().getPlayers().getFirst();
                server.submit(() -> dev.jixue.entity.DuelTrace.breakStance(player, Duel.ALTAR)).get();
                Thread.sleep(1800);
                firstEye = server.submit(() -> dev.jixue.entity.DuelTrace.strikeEye(player, Duel.ALTAR, true)).get();
            } else if (line.equals("HORN_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalArgumentException("HORN_TRIAL requires --fresh");
                var player = server.getPlayerList().getPlayers().getFirst();
                if (firstEye == 0)
                    throw new IllegalArgumentException("HORN_TRIAL follows EYE_TRIAL");
                // A moving skull can expose a different cheek on the next swing. Track the
                // actual side chosen by the terrain/reach test, not a fixed number per fall.
                int left = firstEye > 0 ? 1 : 0, right = 1 - left;
                for (int hit = 2; hit <= 6; hit++) {
                    if (hit == 4) {
                        Thread.sleep(1100);
                        server.submit(() -> dev.jixue.entity.DuelTrace.breakStance(player, Duel.ALTAR)).get();
                        Thread.sleep(1550);
                    } else {
                        Thread.sleep(600);
                    }
                    boolean first = hit == 4;
                    int side = server.submit(() -> dev.jixue.entity.DuelTrace.strikeEye(player, Duel.ALTAR, first)).get();
                    if (right == 3 || side > 0 && left < 3)
                        left++;
                    else
                        right++;
                    int expected = (left == 3 ? 1 : 0) | (right == 3 ? 2 : 0);
                    server.submit(() -> dev.jixue.entity.DuelTrace.checkHorns(player, Duel.ALTAR, expected)).get();
                }
                firstEye = 0;
            } else if (line.equals("AIR_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("AIR_TRIAL requires --fresh");
                dev.jixue.entity.DuelTrace.air(server.getPlayerList().getPlayers().getFirst(), Duel.ALTAR);
            } else if (line.equals("RAVINE_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("RAVINE_TRIAL requires --fresh");
                dev.jixue.entity.DuelTrace.ravine(mc, server.getPlayerList().getPlayers().getFirst(), Duel.ALTAR);
            } else if (line.equals("RIM_TRIAL") || line.equals("CHIN_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("Court trials require --fresh");
                var p = server.getPlayerList().getPlayers().getFirst();
                boolean rim = line.equals("RIM_TRIAL");
                server.submit(() -> dev.jixue.entity.DuelTrace.courtFall(p, Duel.ALTAR, rim)).get();
                Thread.sleep(13200);
                server.submit(() -> dev.jixue.entity.DuelTrace.fallenTerrain(p, Duel.ALTAR)).get();
            } else if (line.equals("FALL_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("FALL_TRIAL requires --fresh");
                var p = server.getPlayerList().getPlayers().getFirst();
                server.submit(() -> dev.jixue.entity.DuelTrace.strike(p, Duel.ALTAR, 4f)).get();
                Thread.sleep(13300);
                server.submit(() -> dev.jixue.entity.DuelTrace.fallenTerrain(p, Duel.ALTAR)).get();
            } else if (line.equals("PRESSURE_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("PRESSURE_TRIAL requires --fresh");
                dev.jixue.entity.DuelTrace.testPressure(server, server.getPlayerList().getPlayers().getFirst(), Duel.ALTAR);
            } else if (line.equals("RIDE_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalStateException("RIDE_TRIAL requires --fresh");
                var p = server.getPlayerList().getPlayers().getFirst();
                dev.jixue.entity.DuelTrace.testClimb(server, p, Duel.ALTAR);
            } else if (line.equals("RELIC_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalArgumentException("RELIC_TRIAL requires --fresh");
                server.submit(() -> RelicTrial.run(server.getPlayerList().getPlayers().getFirst())).get();
            } else if (line.startsWith("CHALLENGE ") || line.startsWith("INITIATIVE ") || line.startsWith("DUEL ") || line.startsWith("REVEAL ") || line.startsWith("SINEW ")
                    || line.startsWith("CIRCUIT ") || line.startsWith("BREACH ") || line.startsWith("FALL ")
                    || line.startsWith("ICE ") || line.startsWith("BLOOM ")) {
                int split = line.indexOf(' ');
                new Duel().record(mc, line.substring(split + 1), Duel.Shot.valueOf(line.substring(0, split)));
            } else if (line.startsWith("PIC ")) {
                String name = line.substring(4) + ".png";
                mc.submit(() -> Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1,
                        msg -> System.out.println(msg.getString()))).get();
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                while (!Files.isRegularFile(Path.of("screenshots", name)))
                    waitForLoad(deadline);
            } else {
                server.submit(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack(), line)).get();
            }
        }
        Thread.sleep(500);
    }

    private static void waitForLoad(long deadline) throws Exception {
        if (System.nanoTime() > deadline)
            throw new IllegalStateException("Timed out loading preview or capturing frame");
        Thread.sleep(200);
    }
}
