package dev.jixue.content;

import dev.jixue.config.BossConfig;
import dev.jixue.world.CloudseaSanctum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Celestial exploration compass (寻龙星盘) pointing players toward the nearest Cloudsea Sanctum.
 */
public final class AstrolabeItem extends Item {
    public AstrolabeItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack))
            return InteractionResult.PASS;
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp))
            return InteractionResult.SUCCESS;

        sp.getCooldowns().addCooldown(stack, 20);
        active.remove(sp);
        var target = search(sl, sp);
        if (target == null)
            return InteractionResult.SUCCESS;
        BlockPos dst = target.pos();
        Vec3 from = sp.getEyePosition();
        Vec3 dir = new Vec3(dst.getX() + 0.5 - from.x, 1.8, dst.getZ() + 0.5 - from.z).normalize();
        for (int i = 1; i <= 16; i++) {
            Vec3 pt = from.add(dir.scale(i * 0.85));
            sl.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 2, 0.08, 0.08, 0.08, 0.02);
            if (i % 3 == 0)
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y, pt.z, 2, 0.12, 0.12, 0.12, 0.03);
        }
        sl.playSound(null, from.x, from.y, from.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F,
                1.32F);
        guide(sp, target);
        return InteractionResult.SUCCESS;
    }

    private static final java.util.Map<ServerPlayer, CloudseaSanctum.Destination> active =
            new java.util.WeakHashMap<>();

    private static CloudseaSanctum.Destination search(ServerLevel level, ServerPlayer player) {
        var target = CloudseaSanctum.locateNearest(level, player.blockPosition()).orElse(null);
        if (target != null)
            active.put(player, target);
        else
            player.sendOverlayMessage(Component.translatable(level.dimension() != Level.OVERWORLD
                    ? "nav.jixue.overworld"
                    : !BossConfig.get().sanctumGeneration() ? "nav.jixue.disabled"
                    : "nav.jixue.missing"));
        return target;
    }

    public static void tick(ServerLevel level) {
        if (active.isEmpty() || level.getGameTime() % 5 != 0)
            return;
        for (ServerPlayer player : level.players()) {
            var target = active.get(player);
            if (target == null)
                continue;
            if (!player.isHolding(ModItems.ASTROLABE) || !player.isAlive()
                    || level.dimension() != Level.OVERWORLD) {
                active.remove(player);
                continue;
            }
            if (CloudseaSanctum.needsRefresh(level, target)) {
                active.remove(player);
                target = search(level, player);
            }
            if (target != null)
                guide(player, target);
        }
    }

    private static void guide(ServerPlayer player, CloudseaSanctum.Destination target) {
        BlockPos p = target.pos();
        double dx = p.getX() + 0.5 - player.getX(), dz = p.getZ() + 0.5 - player.getZ();
        double distance = Math.hypot(dx, dz);
        int dy = p.getY() - player.getBlockY();
        var bearing = CloudseaSanctum.turn(dx, dz, player.getYRot());
        Component turn = Component.translatable(bearing.key(), bearing.degrees());
        if (distance < 4)
            turn = Component.translatable(!target.confirmed() ? "nav.jixue.pending" : Math.abs(dy) <= 3 ? "nav.jixue.arrived" : "nav.jixue.level");
        Component height = target.confirmed() && distance < 80 && Math.abs(dy) > 3
                ? Component.translatable(dy > 0 ? "nav.jixue.higher" : "nav.jixue.lower", Math.abs(dy)) : Component.empty();
        player.sendOverlayMessage(Component.translatable("nav.jixue.guide",
                Component.translatable(target.confirmed() ? "nav.jixue.altar" : "nav.jixue.predicted"),
                turn, Math.round(distance), height, p.getX(), p.getZ()));
    }
}
