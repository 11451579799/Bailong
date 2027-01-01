package dev.jixue.content;

import dev.jixue.entity.DragonVoice;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.SanctumStructure;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;

public final class ModContent {
    private ModContent() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(ModContent::registerEntries);
        modBus.addListener(ModEntities::registerAttributes);
        modBus.addListener(ModItems::addSpawnEgg);
    }

    // Each holder class registers its constants on first use, during its own registry event.
    private static void registerEntries(RegisterEvent event) {
        var key = event.getRegistryKey();
        if (key == Registries.SOUND_EVENT) {
            DragonVoice.bootstrap();
            BossSounds.bootstrap();
        } else if (key == Registries.MOB_EFFECT) {
            ModEffects.bootstrap();
        } else if (key == Registries.BLOCK) {
            ModBlocks.bootstrap();
        } else if (key == Registries.ENTITY_TYPE) {
            ModEntities.bootstrap();
        } else if (key == Registries.ITEM) {
            ModBlocks.registerItems();
            ModItems.bootstrap();
        } else if (key == Registries.BLOCK_ENTITY_TYPE) {
            ModBlocks.registerBlockEntities();
        } else if (key == Registries.CREATIVE_MODE_TAB) {
            ModItems.registerCreativeTab();
        } else if (key == Registries.STRUCTURE_TYPE || key == Registries.STRUCTURE_PIECE) {
            SanctumStructure.register(event);
        }
    }
}
