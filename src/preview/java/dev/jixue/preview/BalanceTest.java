package dev.jixue.preview;

import dev.jixue.entity.BalanceLog;
import dev.jixue.entity.BalancePlayer;
import dev.jixue.world.GroveTrial;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;

/** One fresh, offline integrated game per case. Fabric advances both sides of the connection. */
public final class BalanceTest implements FabricClientGameTest {
    private volatile BalanceLog active;
    private volatile String action;
    private volatile int inputs, presses;
    private volatile RuntimeException failure;

    private void observe(MinecraftServer server) {
        var log = active;
        if (log == null)
            return;
        try {
            if (log.sample(server, action, inputs, presses))
                active = null;
        } catch (RuntimeException e) {
            failure = e;
            active = null;
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        int limit = Integer.getInteger("jixue.balance.seconds", 0) * 20;
        boolean fast = Boolean.getBoolean("jixue.balance.fast");
        if (limit <= 0 || !Boolean.getBoolean("fabric.client.gametest"))
            throw new IllegalStateException("Run with tools/balance.py");
        ServerTickEvents.END_SERVER_TICK.register(this::observe);
        try {
            for (String name : Files.readAllLines(Path.of("cases.txt"))) {
                if (!name.matches("[a-z]+-[a-z]+-[0-9]+"))
                    throw new IllegalArgumentException(name);
                String[] arg = name.split("-");
                System.out.println("JIXUE_BALANCE_START " + name);
                try (var world = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(settings -> {
                    settings.setSeed("8412");
                    settings.setGenerateStructures(true);
                    settings.setDifficulty(Difficulty.NORMAL);
                    settings.setAllowCommands(true);
                }).create()) {
                    BlockPos altar = prepare(context, world);
                    var player = new BalancePlayer(arg[0], arg[1], Long.parseLong(arg[2]), altar);
                    var server = world.getServer();
                    try (var log = new BalanceLog(name, limit)) {
                        server.runOnServer(s -> {
                            var p = s.getPlayerList().getPlayers().getFirst();
                            log.checkKit(p);
                            Duel.offer(p, altar);
                            action = "wait";
                            inputs = 0;
                            presses = 0;
                            active = log;
                            if (fast) {
                                s.tickRateManager().requestGameToSprint(limit + 1500);
                                Studio.balanceSprint = true;
                            }
                        });
                        while (active != null) {
                            context.waitTick();
                            if (active == null)
                                break;
                            player.play(context);
                            action = player.action();
                            presses = player.presses();
                            inputs++;
                        }
                        if (failure != null)
                            throw failure;
                    } finally {
                        active = null;
                        if (Studio.balanceSprint) {
                            Studio.balanceSprint = false;
                            server.runOnServer(s -> s.tickRateManager().stopSprinting(s.createCommandSourceStack()));
                        }
                        player.release(context);
                    }
                }
            }
            System.out.println("JIXUE_BALANCE_PASS");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static BlockPos prepare(ClientGameTestContext context, TestSingleplayerContext world) {
        var server = world.getServer();
        world.getConnection().waitForChunksDownload();
        server.runCommand("gamerule minecraft:send_command_feedback false");
        server.runCommand("gamerule minecraft:mob_griefing true");
        server.runCommand("gamerule minecraft:advance_time false");
        server.runCommand("gamerule minecraft:advance_weather false");
        server.runCommand("gamerule minecraft:spawn_mobs false");
        server.runCommand("weather clear");
        server.runCommand("time set 1000");
        server.runCommand("gamemode spectator @a");
        // Use the generated structure with its real surroundings. A floating
        // preview platform would turn a normal dismount into a fatal fall.
        BlockPos altar = server.computeOnServer(s -> GroveTrial.locate(s.overworld()));
        server.runCommand("tp @a " + (altar.getX() + .5) + " " + (altar.getY() + .1)
                + " " + (altar.getZ() + 3.5) + " 180 16");
        world.getConnection().waitForChunksDownload();
        context.waitTicks(60);
        server.runCommand("clear @a");
        server.runCommand("gamemode survival @a");
        for (String gear : new String[]{
                "armor.head diamond_helmet[enchantments={protection:4}]",
                "armor.chest diamond_chestplate[enchantments={protection:4}]",
                "armor.legs diamond_leggings[enchantments={protection:4}]",
                "armor.feet diamond_boots[enchantments={protection:4,feather_falling:4}]",
                "hotbar.0 jixue:seal", "hotbar.1 bow[enchantments={power:5}]",
                "hotbar.2 diamond_sword[enchantments={sharpness:5}]", "hotbar.3 shield",
                "hotbar.4 golden_apple 8", "hotbar.5 cooked_beef 16",
                "inventory.0 arrow 64", "inventory.1 arrow 64", "inventory.2 arrow 64"}) {
            int space = gear.indexOf(' ');
            server.runCommand("item replace entity @p " + gear.substring(0, space) + " with " + gear.substring(space + 1));
        }
        context.waitTicks(16);
        return altar;
    }
}
