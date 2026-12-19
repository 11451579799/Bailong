package dev.jixue;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;

public final class ModItems {
    private ModItems() {
    }

    public static final Item SEAL = register("seal", Rarity.RARE, true);
    public static final Item HEART = register("heart", Rarity.EPIC, false);

    private static Item register(String path, Rarity rarity, boolean hostile) {
        Identifier id = Identifier.fromNamespaceAndPath(Jixue.MOD_ID, path);
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
        Item.Properties props = new Item.Properties().setId(key).stacksTo(1).rarity(rarity);
        return Registry.register(BuiltInRegistries.ITEM, key, new RitualItem(props, hostile));
    }

    static void registerCreativeTab() {
        ResourceKey<CreativeModeTab> tools = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
                Identifier.withDefaultNamespace("tools_and_utilities"));
        CreativeModeTabEvents.modifyOutputEvent(tools).register(output -> {
            output.accept(SEAL);
            output.accept(HEART);
        });
    }

    private static final class RitualItem extends Item {
        private final boolean hostile;

        RitualItem(Properties props, boolean hostile) {
            super(props);
            this.hostile = hostile;
        }

        @Override
        public InteractionResult use(Level world, Player player, InteractionHand hand) {
            if (world instanceof ServerLevel && player instanceof ServerPlayer sp) {
                if (!Jixue.call(sp, hostile))
                    return InteractionResult.FAIL;
                sp.getItemInHand(hand).consume(1, sp);
            }
            return InteractionResult.SUCCESS;
        }
    }
}
