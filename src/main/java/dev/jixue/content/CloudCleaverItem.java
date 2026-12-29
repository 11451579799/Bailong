package dev.jixue.content;

import dev.jixue.Jixue;
import dev.jixue.combat.FrostPattern;
import dev.jixue.entity.StormWispEntity;
import dev.jixue.entity.WhiteDragon;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Signature Relic #1: Cloud Cleaver (霜霄 · 断云) — Dual-Form Transforming Blade <-> Lightning Whip.
 * - Shift + Right-Click: morphs form and performs a shield-breaking Morph Slash (变形斩).
 * - Blade Form: fast strikes stack Frost Mark; Right-Click executes Blink Sever (识破缩地斩).
 * - Whip Form: 7-block sweeping dragon-spine lightning whip that pulls foes & chains Frost-Thunder Shatter.
 */
public final class CloudCleaverItem extends Item {
    private static final String KEY_WHIP = "whip";

    public CloudCleaverItem(Properties props) {
        super(props.attributes(ItemAttributeModifiers.builder()
                .add(Attributes.ATTACK_DAMAGE,
                        new AttributeModifier(Jixue.id("cloud_cleaver_dmg"), 8.5, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .add(Attributes.ATTACK_SPEED,
                        new AttributeModifier(Jixue.id("cloud_cleaver_spd"), -2.1, AttributeModifier.Operation.ADD_VALUE),
                        EquipmentSlotGroup.MAINHAND)
                .build()));
    }

    public static boolean isWhipForm(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr(KEY_WHIP, false);
    }

    private static void setWhipForm(ItemStack stack, boolean whip) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(KEY_WHIP, whip));
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable(isWhipForm(stack) ? "relic.jixue.whip" : "relic.jixue.blade");
    }

    @Override
    public void hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.hurtEnemy(stack, target, attacker);
        if (!(attacker.level() instanceof ServerLevel sl))
            return;
        stack.hurtAndBreak(1, attacker, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        if (!isWhipForm(stack)) {
            // Blade Form: rapidly build Frost Mark stacks
            ModEffects.applyFrostMark(target, 140, 2);
            sl.sendParticles(ParticleTypes.SNOWFLAKE, target.getX(), target.getEyeY(), target.getZ(), 8, 0.35, 0.35,
                    0.35, 0.06);
        } else {
            // Whip Form: wide 7-block lightning lash detonating Frost Mark across nearby foes
            whipSweep(sl, attacker, 7.0, 7.5F, true);
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack))
            return InteractionResult.PASS;
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp))
            return InteractionResult.SUCCESS;

        if (sp.isShiftKeyDown()) {
            // Morph + Morph Slash (变形斩)
            boolean nextWhip = !isWhipForm(stack);
            setWhipForm(stack, nextWhip);
            sp.getCooldowns().addCooldown(stack, 18);
            sp.sendOverlayMessage(Component.translatable(nextWhip
                    ? "relic.jixue.to_whip"
                    : "relic.jixue.to_blade"));
            sl.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS,
                    1.15F, nextWhip ? 0.82F : 1.42F);
            sl.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS,
                    1.05F, nextWhip ? 0.65F : 1.15F);
            whipSweep(sl, sp, 5.2, 9.0F, nextWhip);
            return InteractionResult.SUCCESS;
        }

        if (!isWhipForm(stack)) {
            // Blade Active: Blink Sever (识破缩地斩)
            blinkSever(sl, sp);
            sp.getCooldowns().addCooldown(stack, 44);
        } else {
            // Whip Active: Dragon Spine Lightning Arc (九天雷鞭)
            whipSweep(sl, sp, 7.8, 11.5F, true);
            sp.getCooldowns().addCooldown(stack, 52);
        }
        return InteractionResult.SUCCESS;
    }

    private void blinkSever(ServerLevel level, ServerPlayer player) {
        Vec3 start = player.position();
        Vec3 look = player.getLookAngle().horizontal();
        if (look.lengthSqr() < 1e-4)
            look = Vec3.directionFromRotation(0, player.getYRot());
        else
            look = look.normalize();
        // Step forward safely up to 6.5 blocks without clipping solid walls
        Vec3 dest = start;
        for (int step = 1; step <= 13; step++) {
            Vec3 cand = start.add(look.scale(step * 0.5));
            if (level.noCollision(player, player.getBoundingBox().move(cand.subtract(start))))
                dest = cand;
            else
                break;
        }
        player.teleportTo(dest.x, dest.y, dest.z);
        player.resetFallDistance();
        player.setDeltaMovement(look.scale(0.32).add(0, 0.14, 0));
        player.syncVelocity = true;

        level.playSound(null, dest.x, dest.y, dest.z, SoundEvents.BREEZE_SLIDE, SoundSource.PLAYERS, 1.25F, 1.48F);
        level.playSound(null, dest.x, dest.y, dest.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.1F, 1.32F);
        for (int i = 0; i <= 10; i++) {
            Vec3 pt = start.lerp(dest, i / 10.0).add(0, 1.0, 0);
            level.sendParticles(ParticleTypes.SNOWFLAKE, pt.x, pt.y, pt.z, 3, 0.22, 0.25, 0.22, 0.04);
            level.sendParticles(ParticleTypes.END_ROD, pt.x, pt.y, pt.z, 1, 0.12, 0.15, 0.12, 0.02);
        }

        AABB pathBox = new AABB(start, dest).inflate(2.2, 1.6, 2.2);
        boolean boosted = player.hasEffect(ModEffects.STORM_RESONANCE);
        float dmg = boosted ? 13.0F : 10.0F;
        List<LivingEntity> victims = level.getEntitiesOfClass(LivingEntity.class, pathBox,
                e -> e.isAlive() && e != player && !e.isSpectator());
        for (LivingEntity e : victims) {
            e.hurtServer(level, level.damageSources().playerAttack(player), dmg);
            float burst = ModEffects.triggerFrostShatter(level, e, player, 7.5F);
            if (burst == 0F)
                ModEffects.applyFrostMark(e, 140, 2);
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, e.getX(), e.getEyeY(), e.getZ(), 1, 0, 0, 0, 0);
        }
    }

    private void whipSweep(ServerLevel level, LivingEntity user, double reach, float damage, boolean detonateFrost) {
        Vec3 origin = user.getEyePosition();
        Vec3 fwd = user.getLookAngle().normalize();
        if (detonateFrost)
            new FrostPattern(FrostPattern.Shape.WHIP, origin, reach, true, fwd, 0).send(level);
        else
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, origin.x, origin.y, origin.z, 1, 0, 0, 0, 0);
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS,
                0.75F, 1.32F);
        AABB area = user.getBoundingBox().inflate(reach);
        boolean boosted = user.hasEffect(ModEffects.STORM_RESONANCE);
        float finalDmg = boosted ? damage * 1.25F : damage;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, area,
                v -> v.isAlive() && v != user && !v.isSpectator())) {
            Vec3 to = e.getEyePosition().subtract(origin);
            double d = to.length();
            if (d > reach || d < 1e-4)
                continue;
            if (to.scale(1. / d).dot(fwd) < 0.35)
                continue;
            var src = user instanceof ServerPlayer sp ? level.damageSources().playerAttack(sp)
                    : level.damageSources().mobAttack(user);
            if (detonateFrost && e instanceof StormWispEntity wisp && user instanceof ServerPlayer player) {
                wisp.dispel(level, player);
                continue;
            }
            e.hurtServer(level, src, finalDmg);
            // Whip gently pulls regular foes inward toward optimal combo distance
            if (!(e instanceof WhiteDragon)) {
                Vec3 pull = origin.subtract(e.position()).horizontal();
                if (pull.lengthSqr() > 4.0)
                    e.push(pull.normalize().scale(0.35).add(0, 0.12, 0));
            }
            if (detonateFrost)
                ModEffects.triggerFrostShatter(level, e, user, 8.0F);
        }
    }
}
