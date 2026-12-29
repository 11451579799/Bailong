package dev.jixue.entity;

import dev.jixue.config.BossConfig;
import dev.jixue.content.ModItems;
import dev.jixue.world.ModBlocks;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Credit follows the player across respawn and the dragon across chunk unloads. */
public final class DragonLoot {
    private final Set<UUID> contributors = new HashSet<>();

    public void credit(UUID player) { contributors.add(player); }
    public void reset() { contributors.clear(); }

    void save(ValueOutput out) {
        out.store("Contributors", UUIDUtil.CODEC.listOf(), List.copyOf(contributors));
    }

    void load(ValueInput in) {
        reset();
        in.read("Contributors", UUIDUtil.CODEC.listOf()).ifPresent(contributors::addAll);
    }

    public boolean personal(boolean enabled) {
        return enabled && contributors.size() > 1;
    }

    void award(ServerLevel level, WhiteDragon dragon, boolean broken) {
        if (!personal(BossConfig.get().perPlayerLoot())) {
            roll(dragon.getRandom(), dragon.isAscended(), broken, stack -> dragon.spawnAtLocation(level, stack));
            return;
        }
        for (UUID id : contributors) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            roll(dragon.getRandom(), dragon.isAscended(), broken, stack -> {
                if (player != null && player.isAlive() && !player.isSpectator()) {
                    player.getInventory().placeItemBackInInventory(stack, Prediction.SERVER_ONLY);
                } else {
                    // Preserve a disconnected contributor’s share without retaining a player reference.
                    var drop = dragon.spawnAtLocation(level, stack);
                    if (drop != null) {
                        drop.setTarget(id);
                        drop.setExtendedLifetime();
                    }
                }
            });
        }
    }

    private static void roll(RandomSource random, boolean asc, boolean broken, Consumer<ItemStack> give) {
        give.accept(new ItemStack(ModItems.HEART));
        give.accept(new ItemStack(ModItems.FROST_SCALE, (asc ? 7 : 5) + random.nextInt(3)));
        give.accept(new ItemStack(ModItems.THUNDER_HORN, (asc ? 2 : 1) + (broken ? 1 : 0)));
        give.accept(new ItemStack(Items.PRISMARINE_CRYSTALS, 6 + random.nextInt(5)));
        if (asc || random.nextInt(4) != 0)
            give.accept(new ItemStack(ModItems.DISC));
        if (asc)
            give.accept(new ItemStack(ModBlocks.DRAGON_TROPHY));
    }
}
