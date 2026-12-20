package dev.jixue;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import java.util.Comparator;
import static net.minecraft.commands.Commands.literal;

public final class Jixue implements ModInitializer {
    public static final String MOD_ID = "jixue";

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    // Preserve existing field references for integrations without registering a second time.
    public static final EntityType<WhiteDragon> DRAGON = ModEntities.DRAGON;
    public static final EntityType<DragonPart> PART = ModEntities.PART;
    public static final EntityType<Mob> MAIDEN = ModEntities.MAIDEN;
    static final Item SEAL = ModItems.SEAL;
    static final Item HEART = ModItems.HEART;

    private static WhiteDragon find(ServerLevel level, Vec3 pos) {
        return level.getEntities(DRAGON, d -> d.isAlive() && d.distanceToSqr(pos) < 96 * 96)
                .stream().min(Comparator.comparingDouble(d -> d.distanceToSqr(pos))).orElse(null);
    }

    static boolean call(ServerPlayer p, boolean hostile) {
        ServerLevel l = (ServerLevel) p.level();
        if (hostile && l.getDifficulty() == Difficulty.PEACEFUL)
            return fail(p, "和平难度下白龙不会应战。");
        if (hostile && find(l, p.position()) != null)
            return fail(p, "附近已有一条白龙。");
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        Entity e = hostile ? DRAGON.create(l, EntitySpawnReason.TRIGGERED)
                : Regent.createMaiden(l, EntitySpawnReason.TRIGGERED);
        if (e == null)
            return fail(p, hostile ? "白龙暂时无法应战。" : "召唤龙娘需要安装独立模组霁雪（setsu），龙珠不会消耗。");
        Vec3 pos = p.position().add(look.scale(hostile ? 15 : 3)).add(0, hostile ? 4 : 0, 0);
        e.snapTo(pos, p.getYRot() + 180, 0);
        if (e instanceof WhiteDragon d)
            d.face(p.getYRot() + 180);
        if (!l.getWorldBorder().isWithinBounds(e.blockPosition()) || !l.noCollision(e) ||
                !l.isInWorldBounds(e.blockPosition()))
            return fail(p, "前方空间不足，换一处开阔地。");
        if (!l.addFreshEntity(e))
            return false;
        e.playSound(hostile ? SoundEvents.ENDER_DRAGON_GROWL : SoundEvents.AMETHYST_BLOCK_CHIME, 1.6F, 1.16F);
        p.sendSystemMessage(
                Component.literal(hostile ? "§b霁雪 §8· §f击中龙首。留意地面的霜纹，避开蓄势区。" : "§b霁雪 §8· §f龙娘已应召。"));
        return true;
    }

    private static boolean fail(Player p, String reason) {
        p.sendSystemMessage(Component.literal("§7" + reason));
        return false;
    }

    @Override
    public void onInitialize() {
        DragonVoice.bootstrap();
        ModEntities.registerAttributes();
        ModItems.registerCreativeTab();
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> Tactics.stop(s));
        CommandRegistrationCallback.EVENT.register((dispatcher, ctx, env) -> dispatcher.register(
                literal("jixue").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(literal("boss")
                                .executes(c -> call(c.getSource().getPlayerOrException(), true) ? 1 : 0))
                        .then(literal("maiden")
                                .executes(c -> call(c.getSource().getPlayerOrException(), false) ? 1 : 0))
                        .then(literal("maiden8")
                                .executes(c -> call(c.getSource().getPlayerOrException(), false) ? 1 : 0))
                        .then(literal("status").executes(c -> manage(c.getSource(), false)))
                        .then(literal("dismiss").executes(c -> manage(c.getSource(), true)))));
    }

    private static int manage(CommandSourceStack src, boolean remove) {
        WhiteDragon d = find(src.getLevel(), src.getPosition());
        if (d == null) {
            src.sendFailure(Component.literal("96 格内没有白龙。"));
            return 0;
        }
        if (remove)
            d.discard();
        src.sendSuccess(() -> Component.literal(remove ? "白龙已归云，无掉落。" : d.description()), false);
        return 1;
    }
}
