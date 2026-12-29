package dev.jixue;

import dev.jixue.combat.FrostPattern;
import dev.jixue.config.BossConfig;
import dev.jixue.content.AstrolabeItem;
import dev.jixue.content.BossSounds;
import dev.jixue.content.Charms;
import dev.jixue.content.MirrorAegisItem;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.content.Setsu;
import dev.jixue.entity.DragonPart;
import dev.jixue.entity.DragonVoice;
import dev.jixue.entity.StrikeEffects;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.network.CombatFrame;
import dev.jixue.network.LightningBeam;
import dev.jixue.network.RideSignal;
import dev.jixue.network.StormSignal;
import dev.jixue.world.CloudseaSanctum;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.RuinCourt;
import dev.jixue.world.SanctumStructure;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static net.minecraft.commands.Commands.literal;

public final class Jixue implements ModInitializer {
    public static final String MOD_ID = "jixue";

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    public static WhiteDragon find(ServerLevel level, Vec3 pos) {
        WhiteDragon nearest = null;
        double best = 96 * 96;
        for (WhiteDragon d : level.getEntities(ModEntities.DRAGON, AABB.ofRadius(pos, 96, 96, 96), WhiteDragon::isAlive)) {
            double distance = d.distanceToSqr(pos);
            if (distance < best) {
                best = distance;
                nearest = d;
            }
        }
        return nearest;
    }

    public static boolean summonDragon(ServerPlayer player, boolean ascended) {
        ServerLevel level = player.level();
        if (level.getDifficulty() == Difficulty.PEACEFUL)
            return fail(player, "command.jixue.peaceful");
        if (find(level, player.position()) != null)
            return fail(player, "command.jixue.nearby");
        WhiteDragon dragon = ModEntities.DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        if (dragon == null)
            return fail(player, "command.jixue.failed");
        Vec3 pos = player.position().add(Vec3.directionFromRotation(0, player.getYRot()).scale(15)).add(0, 4, 0);
        dragon.snapTo(pos, player.getYRot() + 180, 0);
        dragon.face(player.getYRot() + 180);
        dragon.configureEncounter(ascended, null);
        if (!place(player, dragon))
            return false;
        StrikeEffects.skyBolt(level, pos.add(0, -3.5, 0));
        dragon.playSound(DragonVoice.ALOFT, 1.2F, .94F);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(),
                dragon.getSoundSource(), 1.05F, .58F);
        level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.LIGHTNING_BOLT_THUNDER,
                dragon.getSoundSource(), .78F, .72F);
        level.sendParticles(ParticleTypes.SNOWFLAKE, pos.x, pos.y + 2.5, pos.z, 84, 3.4, 2.2, 3.4, .16);
        level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 2.8, pos.z, 44, 2.8, 1.8, 2.8, .14);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 2.2, pos.z, 36, 2.4, 1.6, 2.4, .18);
        player.sendSystemMessage(Component.translatable("command.jixue.summon"));
        return true;
    }

    public static boolean summonMaiden(ServerPlayer player) {
        Mob maiden = Setsu.createMaiden(player.level());
        if (maiden == null)
            return fail(player, "command.jixue.setsu");
        Vec3 pos = player.position().add(Vec3.directionFromRotation(0, player.getYRot()).scale(3));
        maiden.snapTo(pos, player.getYRot() + 180, 0);
        if (!place(player, maiden))
            return false;
        maiden.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.6F, 1.16F);
        player.sendSystemMessage(Component.translatable("command.jixue.maiden"));
        return true;
    }

    private static boolean place(ServerPlayer player, Mob mob) {
        ServerLevel level = player.level();
        if (!level.getWorldBorder().isWithinBounds(mob.blockPosition()) || !level.isInWorldBounds(mob.blockPosition())
                || !level.noCollision(mob))
            return fail(player, "command.jixue.space");
        return level.addFreshEntity(mob);
    }

    private static boolean fail(Player p, String reason) {
        p.sendSystemMessage(Component.translatable(reason).withStyle(net.minecraft.ChatFormatting.GRAY));
        return false;
    }

    @Override
    public void onInitialize() {
        BossConfig.init(FabricLoader.getInstance().getConfigDir());
        ModEffects.bootstrap();
        ModBlocks.bootstrap();
        DragonVoice.bootstrap();
        BossSounds.bootstrap();
        ModEntities.registerAttributes();
        ModItems.registerCreativeTab();
        PayloadTypeRegistry.clientboundPlay().register(StormSignal.TYPE, StormSignal.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RideSignal.TYPE, RideSignal.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(CombatFrame.TYPE, CombatFrame.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(LightningBeam.TYPE, LightningBeam.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FrostPattern.TYPE, FrostPattern.CODEC);
        SanctumStructure.bootstrap();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(AstrolabeItem::tick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(RuinCourt::tick);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_LEVEL_TICK.register(Charms::tick);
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
                                .executes(c -> summonDragon(c.getSource().getPlayerOrException(), false) ? 1 : 0))
                        .then(literal("ascended")
                                .executes(c -> summonDragon(c.getSource().getPlayerOrException(), true) ? 1 : 0))
                        .then(literal("sanctum").executes(c -> buildSanctum(c.getSource())))
                        .then(literal("reload").executes(c -> reloadConfig(c.getSource())))
                        .then(literal("maiden")
                                .executes(c -> summonMaiden(c.getSource().getPlayerOrException()) ? 1 : 0))
                        .then(literal("status").executes(c -> manage(c.getSource(), false)))
                        .then(literal("dismiss").executes(c -> manage(c.getSource(), true)))));
    }

    private static int buildSanctum(CommandSourceStack src) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = src.getPlayerOrException();
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        BlockPos center = CloudseaSanctum.anchor(p.level(), BlockPos.containing(p.position().add(look.scale(22))));
        CloudseaSanctum.build((ServerLevel) p.level(), center);
        src.sendSuccess(() -> Component.translatable("command.jixue.sanctum",
                center.getX(), center.getY(), center.getZ()), false);
        return 1;
    }

    private static int reloadConfig(CommandSourceStack src) {
        boolean ok = BossConfig.reload();
        if (ok)
            src.sendSuccess(() -> Component.translatable("command.jixue.reload"), false);
        else
            src.sendFailure(Component.translatable("command.jixue.reload_failed"));
        return ok ? 1 : 0;
    }

    private static int manage(CommandSourceStack src, boolean remove) {
        WhiteDragon d = find(src.getLevel(), src.getPosition());
        if (d == null) {
            src.sendFailure(Component.translatable("command.jixue.absent"));
            return 0;
        }
        if (remove)
            d.discard();
        src.sendSuccess(() -> remove ? Component.translatable("command.jixue.dismissed") : d.description(), false);
        return 1;
    }
}
