package dev.jixue;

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

        var targetOpt = CloudseaSanctum.locateNearest(sl, sp.blockPosition());
        sp.getCooldowns().addCooldown(stack, 40);
        if (targetOpt.isEmpty()) {
            sp.sendOverlayMessage(Component.literal("§7星盘微颤，附近千里未觅得雪峰云海霜天台。"));
            return InteractionResult.FAIL;
        }
        BlockPos dst = targetOpt.get();
        Vec3 from = sp.getEyePosition();
        Vec3 dir = new Vec3(dst.getX() + 0.5 - from.x, 1.8, dst.getZ() + 0.5 - from.z).normalize();
        double horiz = Math.hypot(dst.getX() + 0.5 - from.x, dst.getZ() + 0.5 - from.z);
        for (int i = 1; i <= 16; i++) {
            Vec3 pt = from.add(dir.scale(i * 0.85));
            sl.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 2, 0.08, 0.08, 0.08, 0.02);
            if (i % 3 == 0)
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pt.x, pt.y, pt.z, 2, 0.12, 0.12, 0.12, 0.03);
        }
        sl.playSound(null, from.x, from.y, from.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 1.0F,
                1.32F);
        sp.sendOverlayMessage(Component.literal("§b寻龙星盘  §7·  §f云海霜天台方位已显（距此约 §e"
                + Math.round(horiz) + " §f格）"));
        return InteractionResult.SUCCESS;
    }
}
