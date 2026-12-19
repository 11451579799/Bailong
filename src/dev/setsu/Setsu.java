package dev.setsu;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.commands.*;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.*;
import net.minecraft.resources.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.Vec3;
import static net.minecraft.commands.Commands.literal;

public final class Setsu implements ModInitializer {
    static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("setsu", path);
    }

    private static final ResourceKey<EntityType<?>> KEY = ResourceKey.create(Registries.ENTITY_TYPE, id("maiden"));
    public static final EntityType<Maiden> TYPE = Registry.register(BuiltInRegistries.ENTITY_TYPE, KEY,
            EntityType.Builder.of(Maiden::new, MobCategory.MISC).sized(.74f, 2f).eyeHeight(1.73f)
                .noLootTable().fireImmune().clientTrackingRange(6).updateInterval(2).build(KEY));

    @Override public void onInitialize() {
        FabricDefaultAttributeRegistry.register(TYPE, Mob.createMobAttributes());
        CommandRegistrationCallback.EVENT.register((dispatcher,ctx,env) ->
            dispatcher.register(literal("setsu")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .executes(c -> {
                    var p = c.getSource().getPlayerOrException();
                    var level = p.level();
                    var e = TYPE.create(level, EntitySpawnReason.COMMAND);
                    if (e==null) return 0;
                    Vec3 pos = p.position().add(Vec3.directionFromRotation(0,p.getYRot()).scale(2.7));
                    e.snapTo(pos,p.getYRot()+180,0);
                    if (!level.getWorldBorder().isWithinBounds(e.blockPosition()) || !level.noCollision(e)) {
                        c.getSource().sendFailure(net.minecraft.network.chat.Component.literal("前方空间不足。"));
                        return 0;
                    }
                    return level.addFreshEntity(e) ? 1 : 0;
                })));
    }
}
