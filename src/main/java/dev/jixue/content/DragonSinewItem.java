package dev.jixue.content;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The harvested sinew is a reusable climbing line. Move normally, never through a wall. */
final class DragonSinewItem extends Item {
    DragonSinewItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack) || player.isPassenger())
            return InteractionResult.PASS;
        var hit = player.pick(24, 1, false);
        Vec3 start = player.getEyePosition(), path = hit.getLocation().subtract(start);
        if (hit.getType() != HitResult.Type.BLOCK || path.y <= 0 || path.lengthSqr() < 4) {
            if (player instanceof ServerPlayer sp)
                sp.sendOverlayMessage(Component.translatable("relic.jixue.aim"));
            return InteractionResult.FAIL;
        }
        if (player instanceof ServerPlayer sp) {
            var s = sp.level();
            int n = (int) Math.ceil(path.length());
            for (int i = 1; i <= n; i++) {
                Vec3 p = start.add(path.scale((double) i / n));
                s.sendParticles(ParticleTypes.END_ROD, p.x, p.y, p.z, 1, 0, 0, 0, .006);
            }
            s.playSound(null, player.blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE,
                    SoundSource.PLAYERS, 1.1F, .74F);
            sp.setDeltaMovement(path.normalize().scale(Math.min(1.32, path.length() * .21)).add(0, .23, 0));
            sp.syncVelocity = true;
            sp.resetFallDistance();
            sp.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 56, 0, false, false, true));
            sp.getCooldowns().addCooldown(stack, 120);
        }
        return InteractionResult.SUCCESS;
    }
}
