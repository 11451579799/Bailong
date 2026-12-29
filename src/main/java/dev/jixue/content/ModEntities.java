package dev.jixue.content;

import dev.jixue.Jixue;
import dev.jixue.entity.DragonPart;
import dev.jixue.entity.DragonRemains;
import dev.jixue.entity.FrostSentinel;
import dev.jixue.entity.SkyPearlEntity;
import dev.jixue.entity.StormEye;
import dev.jixue.entity.StormWispEntity;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.flight.Flight;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.world.entity.*;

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
    public static final EntityType<DragonRemains> REMAINS = entity("dragon_remains",
            EntityType.Builder.of(DragonRemains::new, MobCategory.MISC).sized(2.4F, 2.8F)
                    .noSummon().fireImmune().noLootTable().clientTrackingRange(10).updateInterval(20));
    public static final EntityType<DragonPart> PART = entity("dragon_part",
            EntityType.Builder.of(DragonPart::new, MobCategory.MISC).sized(2.0F, 2.0F)
                    .noSummon().noSave().fireImmune().noLootTable().clientTrackingRange(10).updateInterval(2));
    public static final EntityType<StormEye> STORM_EYE = entity("storm_eye",
            EntityType.Builder.of(StormEye::new, MobCategory.MISC).sized(6F, 2.4F)
                    .noSummon().noSave().fireImmune().noLootTable().clientTrackingRange(10).updateInterval(20));
    public static final EntityType<SkyPearlEntity> SKY_PEARL = entity("sky_pearl",
            EntityType.Builder.of(SkyPearlEntity::new, MobCategory.MISC).sized(0.85F, 0.85F)
                    .fireImmune().noLootTable().clientTrackingRange(8).updateInterval(1));
    public static final EntityType<FrostSentinel> SENTINEL = entity("frost_sentinel",
            EntityType.Builder.of(FrostSentinel::new, MobCategory.CREATURE).sized(1.12F, 2.88F).eyeHeight(2.45F)
                    .noLootTable().clientTrackingRange(8).updateInterval(2));
    public static final EntityType<StormWispEntity> STORM_WISP = entity("storm_wisp",
            EntityType.Builder.of(StormWispEntity::new, MobCategory.MONSTER).sized(0.95F, 0.95F).eyeHeight(0.5F)
                    .fireImmune().noLootTable().clientTrackingRange(8).updateInterval(1));

    public static void registerAttributes() {
        FabricDefaultAttributeRegistry.register(SENTINEL, FrostSentinel.attributes());
        FabricDefaultAttributeRegistry.register(DRAGON, WhiteDragon.attributes());
        FabricDefaultAttributeRegistry.register(STORM_WISP, StormWispEntity.attributes());
    }
}
