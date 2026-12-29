package dev.jixue.content;

import dev.jixue.entity.SkyPearlEntity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Signature Relic #2: Sky Pearl (九霄御雷珠).
 * - Short Right-Click (< 10 ticks): deploys a hovering {@link SkyPearlEntity} ahead;
 *   striking or shooting the pearl refracts 3 homing lightning chains (Ultrakill Coin x Dragon Pearl).
 * - Hold Right-Click (>= 10 ticks): erupts a real swirling Updraft Gale launching the player 10 blocks skyward.
 */
public final class SkyPearlItem extends Item {
    public SkyPearlItem(Properties props) {
        super(props);
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BOW;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack))
            return InteractionResult.PASS;
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remainingTicks) {
        if (!(level instanceof ServerLevel sl) || !(entity instanceof ServerPlayer sp))
            return false;
        int held = getUseDuration(stack, entity) - remainingTicks;
        if (held >= 10) {
            // Updraft Gale (乘风升龙): launch skyward for aerial lightning reversal / plunge crits
            Vec3 pos = sp.position();
            sp.resetFallDistance();
            sp.setDeltaMovement(sp.getDeltaMovement().x * 1.15, 1.08, sp.getDeltaMovement().z * 1.15);
            sp.syncVelocity = true;
            sp.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 65, 0, false, false, true));
            ModEffects.applyStormResonance(sp, 90, 0);
            sl.playSound(null, pos.x, pos.y, pos.z, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS,
                    1.2F, 0.78F);
            sl.playSound(null, pos.x, pos.y, pos.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.9F,
                    1.35F);
            for (int y = 0; y <= 8; y++) {
                double ang = y * 0.9;
                sl.sendParticles(ParticleTypes.SNOWFLAKE, pos.x + Math.cos(ang) * 1.3, pos.y + y * 0.7,
                        pos.z + Math.sin(ang) * 1.3, 4, 0.25, 0.2, 0.25, 0.06);
                if (y % 2 == 0)
                    sl.sendParticles(ParticleTypes.SMALL_GUST, pos.x, pos.y + y * 0.8, pos.z, 2, 0.7, 0.2, 0.7, 0.04);
            }
            stack.hurtAndBreak(1, sp, sp.getUsedItemHand());
            sp.getCooldowns().addCooldown(stack, 80);
            return true;
        }
        // Quick tap: toss a hovering SkyPearlEntity to strike/shoot for 3-target lightning ricochet
        SkyPearlEntity pearl = ModEntities.SKY_PEARL.create(sl, EntitySpawnReason.TRIGGERED);
        if (pearl != null) {
            Vec3 eye = sp.getEyePosition();
            Vec3 look = sp.getLookAngle().normalize();
            Vec3 spawn = eye.add(look.scale(1.6)).subtract(0, 0.2, 0);
            pearl.setPos(spawn.x, spawn.y, spawn.z);
            pearl.setDeltaMovement(look.scale(1.05).add(0, 0.14, 0));
            pearl.setOwner(sp.getUUID());
            sl.addFreshEntity(pearl);
            sl.playSound(null, eye.x, eye.y, eye.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.1F, 1.45F);
            sl.sendParticles(ParticleTypes.END_ROD, spawn.x, spawn.y + 0.3, spawn.z, 10, 0.25, 0.25, 0.25, 0.06);
            stack.hurtAndBreak(1, sp, sp.getUsedItemHand());
            sp.getCooldowns().addCooldown(stack, 28);
            return true;
        }
        return false;
    }
}
