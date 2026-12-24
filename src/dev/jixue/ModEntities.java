package dev.jixue;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;

public final class ModEntities {
    private ModEntities() {
    }

    private static <T extends Entity> EntityType<T> entity(String path, EntityType.Builder<T> builder) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE,
                Identifier.fromNamespaceAndPath(Jixue.MOD_ID, path));
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
    }

    public static final EntityType<WhiteDragon> DRAGON = entity("white_dragon",
            EntityType.Builder.of(WhiteDragon::new, MobCategory.MONSTER).sized(1.95F * Flight.SIZE, 2.25F * Flight.SIZE)
                    .eyeHeight(1.68F * Flight.SIZE).fireImmune().noLootTable().clientTrackingRange(10)
                    .updateInterval(1));
    public static final EntityType<DragonPart> PART = entity("dragon_part",
            EntityType.Builder.of(DragonPart::new, MobCategory.MISC).sized(2.0F, 2.0F)
                    .noSummon().noSave().fireImmune().noLootTable().clientTrackingRange(10).updateInterval(2));
    // Save compatibility only. All new summons go through the independent mod's registry entry.
    public static final EntityType<Mob> MAIDEN = entity("maiden",
            EntityType.Builder.<Mob>of(Regent::loadLegacy, MobCategory.MISC).sized(.74F, 2F).eyeHeight(1.73F)
                    .noSummon().fireImmune().noLootTable().clientTrackingRange(6).updateInterval(2));
    public static final EntityType<SkyPearlEntity> SKY_PEARL = entity("sky_pearl",
            EntityType.Builder.of(SkyPearlEntity::new, MobCategory.MISC).sized(0.85F, 0.85F)
                    .fireImmune().noLootTable().clientTrackingRange(8).updateInterval(1));
    public static final EntityType<StormWispEntity> STORM_WISP = entity("storm_wisp",
            EntityType.Builder.of(StormWispEntity::new, MobCategory.MONSTER).sized(0.95F, 0.95F).eyeHeight(0.5F)
                    .fireImmune().noLootTable().clientTrackingRange(8).updateInterval(1));

    static void registerAttributes() {
        FabricDefaultAttributeRegistry.register(DRAGON, WhiteDragon.attributes());
        FabricDefaultAttributeRegistry.register(MAIDEN, Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40).add(Attributes.KNOCKBACK_RESISTANCE, 1));
        FabricDefaultAttributeRegistry.register(STORM_WISP, StormWispEntity.attributes());
    }
}
