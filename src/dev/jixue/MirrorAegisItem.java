package dev.jixue;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Signature Relic #3: Mirror Aegis (玄霄照返镜).
 * - Crisp 10-tick Perfect Guard triggers Stagger Counter (寸劲定身), absorbing energy into Mirror Charge (0..100).
 * - Shift + Right-Click at >= 70 charge unleashes Mirror Retribution (镜界返照), a piercing 18-block lightning beam.
 * - Synergizes with Mid-Air Lightning Reversal (extended hang-time + doubled reversal damage).
 */
public final class MirrorAegisItem extends Item {
    private static final String KEY_CHARGE = "mirror_charge";
    static final int BEAM_COST = 70;

    public MirrorAegisItem(Properties props) {
        super(props.component(DataComponents.BLOCKS_ATTACKS, new BlocksAttacks(
                0.05F, 1.0F,
                List.of(new BlocksAttacks.DamageReduction(90.0F, Optional.empty(), 0.0F, 1.0F)),
                new BlocksAttacks.ItemDamageFunction(3.0F, 1.0F, 1.0F),
                Optional.empty(),
                Optional.of(SoundEvents.SHIELD_BLOCK),
                Optional.of(SoundEvents.SHIELD_BREAK))));
    }

    public static int charge(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? 0 : Math.clamp(data.copyTag().getIntOr(KEY_CHARGE, 0), 0, 100);
    }

    public static int addCharge(ItemStack stack, int delta) {
        int next = Math.clamp(charge(stack) + delta, 0, 100);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(KEY_CHARGE, next));
        return next;
    }

    @Override
    public Component getName(ItemStack stack) {
        int c = charge(stack);
        return c >= BEAM_COST
                ? Component.literal("§6玄霄照返镜 §e〔满蓄 · 潜行右键返照〕")
                : Component.literal("§b玄霄照返镜 §7〔雷蓄 " + c + "%〕");
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public ItemUseAnimation getUseAnimation(ItemStack stack) {
        return ItemUseAnimation.BLOCK;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown() && charge(stack) >= BEAM_COST) {
            if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
                fireRetributionBeam(sl, sp, stack);
            }
            return InteractionResult.SUCCESS;
        }
        player.startUsingItem(hand);
        return InteractionResult.CONSUME;
    }

    /** Called by ServerLivingEntityEvents.ALLOW_DAMAGE when a player blocks an attack with Mirror Aegis. */
    static boolean tryPerfectGuard(ServerLevel level, ServerPlayer player, DamageSource source, float amount) {
        if (!player.isUsingItem())
            return false;
        ItemStack use = player.getUseItem();
        if (!use.is(ModItems.MIRROR_AEGIS) || player.getTicksUsingItem() > 10)
            return false;
        if (amount <= 0.5F || source.getEntity() == null)
            return false;
        Vec3 toAttacker = source.getEntity().position().subtract(player.position()).horizontal();
        if (toAttacker.lengthSqr() > 1e-4
                && player.getLookAngle().horizontal().normalize().dot(toAttacker.normalize()) < 0.25)
            return false;

        int next = addCharge(use, 35);
        ModEffects.applyStormResonance(player, 90, 0);
        Vec3 clash = player.getEyePosition().add(player.getLookAngle().scale(1.2));
        level.playSound(null, clash.x, clash.y, clash.z, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 0.78F, 1.48F);
        level.playSound(null, clash.x, clash.y, clash.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.15F,
                1.75F);
        level.sendParticles(ParticleTypes.CRIT, clash.x, clash.y, clash.z, 28, 0.25, 0.25, 0.25, 0.35);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, clash.x, clash.y, clash.z, 22, 0.3, 0.3, 0.3, 0.18);
        if (source.getEntity() instanceof LivingEntity attacker && !(attacker instanceof WhiteDragon)) {
            // Stagger Counter (寸劲定身)
            attacker.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 35, 3));
            attacker.hurtServer(level, level.damageSources().playerAttack(player), Math.max(4.0F, amount * 0.65F));
            Vec3 away = attacker.position().subtract(player.position()).horizontal();
            if (away.lengthSqr() > 1e-4)
                attacker.push(away.normalize().scale(0.55).add(0, 0.18, 0));
            ModEffects.triggerFrostShatter(level, attacker, player, 6.0F);
        }
        player.sendOverlayMessage(Component.literal(next >= BEAM_COST
                ? "§6玄镜满蓄（" + next + "%） §7· §e潜行右键释放「镜界返照」！ "
                : "§b玄镜照返  §7·  §f雷蓄 §e" + next + "%"));
        return true;
    }

    private void fireRetributionBeam(ServerLevel level, ServerPlayer player, ItemStack stack) {
        addCharge(stack, -BEAM_COST);
        Vec3 start = player.getEyePosition().subtract(0, 0.15, 0);
        Vec3 look = player.getLookAngle().normalize();
        Vec3 end = start.add(look.scale(18.0));
        LightningBeam.send(level, start, end);
        level.playSound(null, start.x, start.y, start.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.65F,
                1.35F);
        level.playSound(null, start.x, start.y, start.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 0.9F,
                1.25F);
        AABB box = new AABB(start, end).inflate(2.4);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box,
                v -> v.isAlive() && v != player && !v.isSpectator())) {
            Vec3 to = e.getEyePosition().subtract(start);
            double along = to.dot(look);
            if (along < 0 || along > 18.5)
                continue;
            Vec3 closest = start.add(look.scale(along));
            if (closest.distanceToSqr(e.getEyePosition()) > 2.3 * 2.3)
                continue;
            if (e instanceof WhiteDragon wd) {
                wd.onOrbRicochetHit(level, player, 18.0F, e.getEyePosition());
            } else {
                e.hurtServer(level, level.damageSources().playerAttack(player), 16.0F);
            }
            ModEffects.triggerFrostShatter(level, e, player, 8.0F);
        }
        player.getCooldowns().addCooldown(stack, 30);
    }
}
