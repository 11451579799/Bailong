package dev.jixue.content;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

/** First used in a running world, after both mods have registered their entities. */
public final class Setsu {
    private static final EntityType<?> MAIDEN = BuiltInRegistries.ENTITY_TYPE
            .getOptional(Identifier.fromNamespaceAndPath("setsu", "maiden")).orElse(null);

    public static Mob createMaiden(ServerLevel level) {
        return MAIDEN != null && MAIDEN.create(level, EntitySpawnReason.TRIGGERED) instanceof Mob maiden
                ? maiden : null;
    }

    public static boolean isMaiden(Entity entity) {
        return entity.getType() == MAIDEN;
    }

    private Setsu() {}
}
