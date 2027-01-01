package dev.jixue.preview;

import dev.jixue.entity.BalanceLog;
import dev.jixue.entity.BalancePlayer;
import dev.jixue.world.GroveTrial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** One fresh integrated world per case. Exchange one observation and input per tick, even in sprint mode. */
final class BalanceTest {
    private volatile long clientTicks;
    private BalancePlayer player;
    private BalanceLog active;
    private int inputs;
    private boolean inputDue;
    private RuntimeException failure;

    BalanceTest() {
        NeoForge.EVENT_BUS.addListener(this::observe);
        NeoForge.EVENT_BUS.addListener(this::play);
    }

    private synchronized void observe(ServerTickEvent.Post event) {
        if (active == null) return;
        try {
            if (active.sample(event.getServer(), player.action(), inputs, player.presses())) {
                active = null;
                notifyAll();
                return;
            }
            inputDue = true;
            notifyAll();
            awaitTurn(false);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private synchronized void play(ClientTickEvent.Post event) {
        clientTicks++;
        if (active == null) return;
        try {
            awaitTurn(true);
            if (active == null) return;
            player.play(Minecraft.getInstance());
            inputs++;
            inputDue = false;
            notifyAll();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private void fail(RuntimeException e) {
        failure = e;
        active = null;
        notifyAll();
    }

    private void awaitTurn(boolean client) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (active != null && client != inputDue) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new IllegalStateException("Balance tick synchronization timeout");
            try {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    void run(Minecraft mc) throws Exception {
        int limit = Integer.getInteger("jixue.balance.seconds", 0) * 20;
        boolean fast = Boolean.getBoolean("jixue.balance.fast");
        for (String name : Files.readAllLines(Path.of("cases.txt"))) {
            if (!name.matches("[a-z]+-[a-z]+-[0-9]+"))
                throw new IllegalArgumentException(name);
            String[] arg = name.split("-");
            System.out.println("JIXUE_BALANCE_START " + name);
            Studio.openWorld(mc, name, false, true, GameType.SURVIVAL);
            var server = mc.getSingleplayerServer();
            BlockPos altar = prepare(mc, server);
            player = new BalancePlayer(arg[0], arg[1], Long.parseLong(arg[2]), altar);
            try (var log = new BalanceLog(name, limit)) {
                server.submit(() -> {
                    var p = server.getPlayerList().getPlayers().getFirst();
                    log.checkKit(p);
                    Duel.offer(p, altar);
                    if (fast) {
                        server.tickRateManager().requestGameToSprint(limit + 1500);
                        Studio.balanceSprint = true;
                    }
                    synchronized (this) {
                        inputs = 0;
                        inputDue = false;
                        active = log;
                    }
                }).get();
                synchronized (this) {
                    while (active != null) wait();
                    if (failure != null) throw failure;
                }
            } finally {
                if (Studio.balanceSprint) {
                    Studio.balanceSprint = false;
                    server.submit(() -> server.tickRateManager().stopSprinting(server.createCommandSourceStack())).get();
                }
                mc.submit(() -> {
                    player.release();
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }).get();
            }
        }
    }

    private void waitTicks(int count) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        long target = clientTicks + count;
        while (clientTicks < target) {
            if (System.nanoTime() > deadline) throw new IllegalStateException("Client stopped ticking");
            Thread.sleep(10);
        }
    }

    private static void command(MinecraftServer server, String text) throws Exception {
        server.submit(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), text)).get();
    }

    private BlockPos prepare(Minecraft mc, MinecraftServer server) throws Exception {
        command(server, "gamerule minecraft:send_command_feedback false");
        command(server, "gamerule minecraft:mob_griefing true");
        command(server, "gamerule minecraft:advance_time false");
        command(server, "gamerule minecraft:advance_weather false");
        command(server, "gamerule minecraft:spawn_mobs false");
        command(server, "weather clear");
        command(server, "time set 1000");
        command(server, "gamemode spectator @a");
        // Use the generated structure with its real surroundings. A floating
        // preview platform would turn a normal dismount into a fatal fall.
        BlockPos altar = server.submit(() -> GroveTrial.locate(server.overworld())).get();
        command(server, "tp @a " + (altar.getX() + .5) + " " + (altar.getY() + .1)
                + " " + (altar.getZ() + 3.5) + " 180 16");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!mc.submit(() -> mc.player != null && mc.player.distanceToSqr(Vec3.atCenterOf(altar)) < 64
                && mc.level.isLoaded(altar)).get()) {
            if (System.nanoTime() > deadline)
                throw new IllegalStateException("Altar chunks unavailable");
            Thread.sleep(50);
        }
        waitTicks(60);
        command(server, "clear @a");
        command(server, "gamemode survival @a");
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
            command(server, "item replace entity @p " + gear.substring(0, space) + " with " + gear.substring(space + 1));
        }
        waitTicks(16);
        return altar;
    }
}
