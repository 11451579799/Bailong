package dev.jixue.preview;

import dev.jixue.content.MirrorAegisItem;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.world.AltarEntity;
import dev.jixue.world.ModBlocks;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

/** Exercise the actual survival harvest and ritual paths on a disposable server. */
final class RelicTrial {
    private static final BlockPos TEST = new BlockPos(0, 111, 17);

    private static void check(boolean ok, String message) {
        if (!ok)
            throw new IllegalStateException(message);
    }

    private static void expectDrop(ServerPlayer player, BlockPos pos, ItemStack expected) {
        var level = player.level();
        var matches = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2),
                e -> ItemStack.isSameItemSameComponents(e.getItem(), expected));
        check(matches.size() == 1 && matches.getFirst().getItem().getCount() == 1, "Drop mismatch: " + expected);
        matches.getFirst().discard();
    }

    static void equipment() {
        ItemStack scale = new ItemStack(ModItems.FROST_SCALE);
        for (var item : List.of(ModItems.CLOUD_CLEAVER, ModItems.SKY_PEARL, ModItems.MIRROR_AEGIS)) {
            ItemStack stack = new ItemStack(item);
            check(stack.isDamageableItem() && stack.isEnchantable() && stack.isValidRepairItem(scale),
                    "Missing equipment components for " + item);
            check(stack.get(DataComponents.ENCHANTABLE).value() == (item == ModItems.CLOUD_CLEAVER ? 16 : 14),
                    "Wrong enchantability for " + item);
            check(stack.is(ItemTags.DURABILITY_ENCHANTABLE) && stack.is(ItemTags.VANISHING_ENCHANTABLE),
                    "Missing durability tags for " + item);
            check(stack.is(ItemTags.SHARP_WEAPON_ENCHANTABLE) == (item == ModItems.CLOUD_CLEAVER),
                    "Wrong weapon tags for " + item);
        }
        System.out.println("RELIC_PASS repair=3 enchantable=3 sword=1");
    }

    private static void guard(ServerPlayer player) {
        var level = player.level();
        var dragon = ModEntities.DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        check(dragon != null, "Could not create dragon for guard test");
        dragon.setPos(player.getEyePosition().add(player.getLookAngle().scale(4)).subtract(0, dragon.getEyeHeight(), 0));
        var shield = new ItemStack(ModItems.MIRROR_AEGIS);
        player.setItemInHand(InteractionHand.MAIN_HAND, shield);
        try {
            ModItems.MIRROR_AEGIS.use(level, player, InteractionHand.MAIN_HAND);
            boolean damaged = player.hurtServer(level, level.damageSources().mobAttack(dragon), 6);
            check(!damaged && MirrorAegisItem.charge(shield) == 35 && player.hasEffect(ModEffects.STORM_RESONANCE),
                    "Mirror Aegis did not cancel and charge on incoming damage");
        } finally {
            player.stopUsingItem();
            player.removeEffect(ModEffects.STORM_RESONANCE);
            dragon.discard();
        }
        System.out.println("RELIC_PASS mirror guard");
    }

    static void run(ServerPlayer player) {
        equipment();
        var level = player.level();
        check(!player.hasInfiniteMaterials(), "Expected survival");
        dev.jixue.entity.DuelTrace.checkSummons(player);
        guard(player);
        for (Block block : new Block[]{ModBlocks.FROST_ALTAR, ModBlocks.STORM_PYLON, ModBlocks.DRAGON_TROPHY}) {
            level.setBlockAndUpdate(TEST, block.defaultBlockState());
            if (block == ModBlocks.FROST_ALTAR) {
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.SEAL));
                Duel.offer(player, TEST);
                check(player.getMainHandItem().isEmpty(), "Offering not taken");
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            check(player.gameMode.destroyBlock(TEST), "Could not mine " + block);
            expectDrop(player, TEST, new ItemStack(block));
            if (block == ModBlocks.FROST_ALTAR)
                expectDrop(player, TEST, new ItemStack(ModItems.SEAL));
        }
        level.setBlockAndUpdate(TEST, ModBlocks.FROST_ALTAR.defaultBlockState());
        level.setBlockAndUpdate(TEST.above(11), Blocks.STONE.defaultBlockState());
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.ECLIPSE_EDICT));
        Duel.offer(player, TEST);
        var altar = (AltarEntity) level.getBlockEntity(TEST);
        var ticker = level.getBlockState(TEST).getTicker(level, ModBlocks.ALTAR_ENTITY);
        for (int i = 0; i < 100; i++)
            ticker.tick(level, TEST, level.getBlockState(TEST), altar);
        check(!altar.isRitualActive() && !level.getBlockState(TEST).getValue(ModBlocks.LIT), "Stuck ritual");
        expectDrop(player, TEST, new ItemStack(ModItems.ECLIPSE_EDICT));
        level.removeBlock(TEST.above(11), false);
        level.removeBlock(TEST, false);
        System.out.println("RELIC_PASS harvest=3 refunds=2");
    }
}
