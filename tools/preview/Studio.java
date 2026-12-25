package dev.jixue.preview;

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
    private static final String WORLD = Boolean.getBoolean("jixue.preview.fresh")
            ? "Preview-" + System.currentTimeMillis() : "JixuePreview";
    private Minecraft mc;

    @Override
    public void onInitializeClient() {
        Duel.init();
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
            flows.createFreshLevel(WORLD, settings, new WorldOptions(8412L, false, false),
                    WorldPresets::createTestWorldDimensions, mc.gui.screen());
        }).get();
        while (mc.player == null || mc.level == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null)
            waitForLoad(deadline);
        Thread.sleep(750);
        var server = mc.getSingleplayerServer();
        for (String line : Files.readAllLines(Path.of("plan.txt"))) {
            if (line.startsWith("WAIT ")) {
                Thread.sleep(Integer.parseInt(line.substring(5)));
            } else if (line.equals("RELIC_TRIAL")) {
                if (!Boolean.getBoolean("jixue.preview.fresh"))
                    throw new IllegalArgumentException("RELIC_TRIAL requires --fresh");
                server.submit(() -> RelicTrial.run(server.getPlayerList().getPlayers().getFirst())).get();
            } else if (line.startsWith("DUEL ")) {
                new Duel().record(mc, line.substring(5));
                deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            } else if (line.startsWith("PIC ")) {
                String name = line.substring(4) + ".png";
                mc.submit(() -> Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1,
                        msg -> System.out.println(msg.getString()))).get();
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
