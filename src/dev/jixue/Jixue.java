package dev.jixue;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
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

    static WhiteDragon find(ServerLevel level, Vec3 pos) {
        WhiteDragon nearest = null;
        double best = 96 * 96;
        for (WhiteDragon d : level.getEntities(DRAGON, AABB.ofRadius(pos, 96, 96, 96), WhiteDragon::isAlive)) {
            double distance = d.distanceToSqr(pos);
            if (distance < best) {
                best = distance;
                nearest = d;
            }
        }
        return nearest;
    }

    static boolean call(ServerPlayer p, boolean hostile) {
        return call(p, hostile, false);
    }

    static boolean call(ServerPlayer p, boolean hostile, boolean ascended) {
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
        if (e instanceof WhiteDragon d) {
            d.face(p.getYRot() + 180);
            d.configureEncounter(ascended, null);
        }
        if (!l.getWorldBorder().isWithinBounds(e.blockPosition()) || !l.noCollision(e) ||
                !l.isInWorldBounds(e.blockPosition()))
            return fail(p, "前方空间不足，换一处开阔地。");
        if (!l.addFreshEntity(e))
            return false;
        if (hostile) {
            LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, l);
            bolt.setVisualOnly(true);
            bolt.setSilent(true);
            bolt.setPos(pos.x, pos.y - 3.5, pos.z);
            l.addFreshEntity(bolt);
            e.playSound(DragonVoice.ALOFT, 1.2F, .94F);
            l.playSound(null, pos.x, pos.y, pos.z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), e.getSoundSource(),
                    1.05F, .58F);
            l.playSound(null, pos.x, pos.y, pos.z, SoundEvents.LIGHTNING_BOLT_THUNDER, e.getSoundSource(), .78F, .72F);
            l.sendParticles(ParticleTypes.SNOWFLAKE, pos.x, pos.y + 2.5, pos.z, 84, 3.4, 2.2, 3.4, .16);
            l.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 2.8, pos.z, 44, 2.8, 1.8, 2.8, .14);
            l.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 2.2, pos.z, 36, 2.4, 1.6, 2.4, .18);
        } else {
            e.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.6F, 1.16F);
        }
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
        BossConfig.init(FabricLoader.getInstance().getConfigDir());
        ModEffects.bootstrap();
        ModBlocks.bootstrap();
        DragonVoice.bootstrap();
        ModEntities.registerAttributes();
        ModItems.registerCreativeTab();
        PayloadTypeRegistry.clientboundPlay().register(LightningBeam.TYPE, LightningBeam.CODEC);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> Tactics.stop(s));
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> {
            if (newlyGenerated)
                CloudseaSanctum.maybeGenerate(level, chunk.getPos().x(), chunk.getPos().z());
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer sp && MirrorAegisItem.tryPerfectGuard(sp.level(), sp, source, amount)));
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (hand == InteractionHand.MAIN_HAND && entity instanceof DragonPart part
                    && player instanceof ServerPlayer sp && part.getGraphRoot() instanceof WhiteDragon dragon
                    && dragon.tryMountSpine(sp, part.slot()))
                return InteractionResult.SUCCESS;
            return InteractionResult.PASS;
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, ctx, env) -> dispatcher.register(
                literal("jixue").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(literal("boss")
                                .executes(c -> call(c.getSource().getPlayerOrException(), true, false) ? 1 : 0))
                        .then(literal("ascended")
                                .executes(c -> call(c.getSource().getPlayerOrException(), true, true) ? 1 : 0))
                        .then(literal("sanctum").executes(c -> buildSanctum(c.getSource())))
                        .then(literal("reload").executes(c -> reloadConfig(c.getSource())))
                        .then(literal("maiden")
                                .executes(c -> call(c.getSource().getPlayerOrException(), false, false) ? 1 : 0))
                        .then(literal("maiden8")
                                .executes(c -> call(c.getSource().getPlayerOrException(), false, false) ? 1 : 0))
                        .then(literal("status").executes(c -> manage(c.getSource(), false)))
                        .then(literal("dismiss").executes(c -> manage(c.getSource(), true)))));
    }

    private static int buildSanctum(CommandSourceStack src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        BlockPos center = BlockPos.containing(p.position().add(look.scale(22)));
        CloudseaSanctum.build((ServerLevel) p.level(), center);
        src.sendSuccess(() -> Component.literal("§b云海霜天台 §8· §f已于 (" + center.getX() + ", " + center.getY()
                + ", " + center.getZ() + ") 凝筑完成。"), false);
        return 1;
    }

    private static int reloadConfig(CommandSourceStack src) {
        boolean ok = BossConfig.reload();
        if (ok)
            src.sendSuccess(() -> Component.literal("§b霁雪配置 §8· §f已热重载 jixue-boss.properties。"), false);
        else
            src.sendFailure(Component.literal("无法重载 jixue-boss.properties。"));
        return ok ? 1 : 0;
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
