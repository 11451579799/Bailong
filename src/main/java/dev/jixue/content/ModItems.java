package dev.jixue.content;

import dev.jixue.Jixue;
import dev.jixue.world.ModBlocks;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.dispenser.DispenseBehaviorIds;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;

/**
 * Central item registry and exclusive Creative Mode Tab for Jixue: White Dragon.
 */
public final class ModItems {
    private ModItems() {
    }

    // Core ritual & exploration items
    public static final Item SEAL = register("seal", p -> new RitualItem(p.stacksTo(1).rarity(Rarity.RARE), true));
    public static final Item HEART = register("heart", p -> new RitualItem(p.stacksTo(1).rarity(Rarity.EPIC), false));
    public static final Item ECLIPSE_EDICT = register("eclipse_edict",
            p -> new Item(p.stacksTo(1).rarity(Rarity.EPIC)));
    public static final Item ASTROLABE = register("astrolabe",
            p -> new AstrolabeItem(p.stacksTo(1).rarity(Rarity.RARE)));

    // Boss loot crafting materials
    public static final Item DISC = disc("frost_thunder");
    // Command-only stereo pressing. Keep out of creative tabs and loot.
    public static final Item DISC_HIFI = disc("frost_thunder_hifi");
    public static final Item SENTINEL_EGG = register("frost_sentinel_spawn_egg",
            p -> new SpawnEggItem(p.spawns(ModEntities.SENTINEL).dispensed(DispenseBehaviorIds.SPAWN_EGG)));
    public static final Item FROST_SCALE = register("frost_scale", p -> new Item(p.rarity(Rarity.RARE)));
    public static final Item THUNDER_HORN = register("thunder_horn", p -> new Item(p.rarity(Rarity.EPIC)));
    public static final Item DRAGON_SINEW = register("dragon_sinew",
            p -> new DragonSinewItem(p.stacksTo(1).rarity(Rarity.EPIC).fireResistant()));

    public static final Item FROST_TEMPLATE = register("frost_smithing_template", p -> new Item(p.rarity(Rarity.RARE)));
    public static final Item PARRY_JADE = charm("parry_jade");
    public static final Item GALE_PLUME = charm("gale_plume");
    public static final Item THUNDER_SEAL = charm("thunder_seal");

    private static Item disc(String song) {
        return register("music_disc_" + song, p -> new Item(p.stacksTo(1).rarity(Rarity.RARE)
                .jukeboxPlayable(ResourceKey.create(Registries.JUKEBOX_SONG, Jixue.id(song)))));
    }

    private static Item charm(String id) {
        return register(id, p -> new Item(p.stacksTo(1).rarity(Rarity.RARE)));
    }

    public static final Item CLOUD_CLEAVER = register("cloud_cleaver", p -> new CloudCleaverItem(relic(p, 2400, 16)));
    public static final Item SKY_PEARL = register("sky_pearl", p -> new SkyPearlItem(relic(p, 960, 14)));
    public static final Item MIRROR_AEGIS = register("mirror_aegis", p -> new MirrorAegisItem(relic(p, 1200, 14)));

    private static Item.Properties relic(Item.Properties p, int durability, int enchantability) {
        return p.stacksTo(1).durability(durability).repairable(FROST_SCALE).enchantable(enchantability)
                .rarity(Rarity.EPIC).fireResistant();
    }

    public static final ResourceKey<CreativeModeTab> TAB_KEY = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            Jixue.id("jixue"));

    private static Item register(String path, java.util.function.Function<Item.Properties, Item> ctor) {
        Identifier id = Jixue.id(path);
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id);
        return Registry.register(BuiltInRegistries.ITEM, key, ctor.apply(new Item.Properties().setId(key)));
    }

    public static void registerCreativeTab() {
        CreativeModeTab tab = FabricCreativeModeTab.builder()
                .title(Component.translatable("itemGroup.jixue"))
                .icon(() -> new ItemStack(SEAL))
                .build();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, TAB_KEY, tab);
        var eggs = ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("spawn_eggs"));
        CreativeModeTabEvents.modifyOutputEvent(eggs).register(output -> output.accept(SENTINEL_EGG));
        CreativeModeTabEvents.modifyOutputEvent(TAB_KEY).register(output -> {
            for (var item : new net.minecraft.world.level.ItemLike[] {
                    ASTROLABE, SEAL, ECLIPSE_EDICT, ModBlocks.FROST_ALTAR, ModBlocks.STORM_PYLON,
                    ModBlocks.DRAGON_TROPHY, SENTINEL_EGG, FROST_SCALE, FROST_TEMPLATE, PARRY_JADE,
                    GALE_PLUME, THUNDER_SEAL, DISC, THUNDER_HORN, DRAGON_SINEW, HEART,
                    CLOUD_CLEAVER, SKY_PEARL, MIRROR_AEGIS })
                output.accept(item);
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
                ItemStack stack = sp.getItemInHand(hand);
                boolean summoned = hostile ? Jixue.summonDragon(sp, false) : Jixue.summonMaiden(sp);
                if (!summoned)
                    return InteractionResult.FAIL;
                sp.getCooldowns().addCooldown(stack, 20);
                stack.consume(1, sp);
            }
            return InteractionResult.SUCCESS;
        }
    }
}
