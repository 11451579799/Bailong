package dev.jixue.entity;

import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.config.BossConfig;
import dev.jixue.content.BossSounds;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.entity.StrikeEffects.BLUE_ICE_SHARD;

/** Per-target defense, pressure damage and elemental consequences of an authoritative contact. */
final class StrikeResolution {
    private final WhiteDragon dragon;
    private final CombatMechanics.ExchangeTracker exchanges;
    private final AttackCycle attack;

    StrikeResolution(WhiteDragon dragon, CombatMechanics.ExchangeTracker exchanges, AttackCycle attack) {
        this.dragon = dragon;
        this.exchanges = exchanges;
        this.attack = attack;
    }

    void jumpEvade(ServerLevel s, ServerPlayer p) {
        exchanges.protectMovement(p.getUUID(), dragon.tickCount);
        if (!exchanges.tryJumpEvade(p.getUUID(), dragon.tickCount))
            return;
        p.addEffect(new MobEffectInstance(MobEffects.SPEED, 32, 0, false, false, true));
        dragon.soundAt(s, p.position(), SoundEvents.BREEZE_SLIDE, .78F, 1.55F);
        s.sendParticles(ParticleTypes.SMALL_GUST, p.getX(), p.getY() + .15, p.getZ(), 2, .25, .08, .25,
                .02);
        s.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + .25, p.getZ(), 10, .35, .15, .35,
                .07);
        dragon.emitCue(Presentation.EVADE, p.position());
    }

    boolean hurt(ServerLevel s, LivingEntity f, Move cast, boolean disrupted, boolean guardBroken) {
        float baseDmg = BossConfig.get().scaledDamage(cast.damage + 1.5F + (dragon.visualPhase() - 1) * 2.0F, dragon.isAscended());
        float damage = baseDmg * (disrupted ? CombatMechanics.PEARL_DISRUPTED_DAMAGE_SCALE : 1.0F);
        if (guardBroken)
            damage *= .52F;
        DamageSource source = dragon.damageSources().mobAttack(dragon);
        boolean pressured = f instanceof ServerPlayer && !guardBroken && !disrupted && !f.isBlocking();
        boolean consuming = false;
        float bonus = 0F;
        if (pressured) {
            ItemUseAnimation use = f.getUseItem().getUseAnimation();
            consuming = use == ItemUseAnimation.EAT || use == ItemUseAnimation.DRINK;
            float afterArmor = CombatRules.getDamageAfterAbsorb(f, damage, source,
                    f.getArmorValue(), (float) f.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            float protectedDamage = CombatRules.getDamageAfterMagicAbsorb(afterArmor,
                    EnchantmentHelper.getDamageProtection(s, f, source));
            bonus = CombatMechanics.pressureBonus(damage, protectedDamage,
                    CombatMechanics.elementalPierceFloor(cast, dragon.visualPhase(), dragon.isAscended(), false),
                    consuming, exchanges.underPressure(f.getUUID(), dragon.tickCount), (float) BossConfig.get().damageScale());
        }
        // Resolve one hit: a second hurtServer here would be swallowed by vanilla invulnerability.
        var mark = CombatMechanics.shattersMark(cast) ? f.getEffect(ModEffects.FROST_MARK) : null;
        float total = damage + bonus;
        if (mark != null)
            total += CombatMechanics.frostShatterDamage(dragon.isAscended() ? 6.5F : 5F, mark.getAmplifier() + 1);
        if (CombatMechanics.freezingTicks(cast) > 0 && f.hasEffect(ModEffects.LEGACY))
            total *= .65F;
        if (!f.hurtServer(s, source, total))
            return false;
        if (mark != null)
            ModEffects.consumeMark(s, f, dragon, mark);
        if (f instanceof ServerPlayer p) {
            if (pressured)
                exchanges.struck(p.getUUID(), dragon.tickCount);
            if (consuming && bonus > 0)
                p.sendOverlayMessage(Component.translatable("combat.jixue.heal"));
        }
        return true;
    }

    boolean catchLightning(ServerLevel s, ServerPlayer p, Move cast, boolean borrowed, boolean targeted) {
        boolean holdingMirror = p.getMainHandItem().is(ModItems.MIRROR_AEGIS)
                || p.getOffhandItem().is(ModItems.MIRROR_AEGIS);
        boolean catching = borrowed || p.isSwinging() || p.getUseItem().is(ModItems.MIRROR_AEGIS);
        if (!CombatMechanics.canCatchLightningReversal(cast, p.onGround(), catching)
                || !exchanges.startReversal(p.getUUID(), holdingMirror, p.getCurrentSwing()))
            return false;
        exchanges.reversal(p.getUUID()).borrowed = borrowed;
        exchanges.protectMovement(p.getUUID(), dragon.tickCount);
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, borrowed ? 110 : holdingMirror ? 38 : 26, 0, false, false,
                true));
        ModEffects.applyStormResonance(p, 80, 0);
        p.setDeltaMovement(p.getDeltaMovement().x, Math.max(p.getDeltaMovement().y, 0.20),
                p.getDeltaMovement().z);
        p.syncVelocity = true;
        dragon.soundAt(s, p.position(), BossSounds.REVERSAL_CATCH, 1F, 1F);
        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY(), p.getZ(), 32, 0.45, 0.55, 0.45,
                0.18);
        if (!borrowed && targeted) {
            attack.credit(p.getId());
            attack.counter();
        }
        dragon.emitCue(Presentation.REVERSAL_CATCH, p.getEyePosition());
        p.sendOverlayMessage(Component.translatable(borrowed ? "combat.jixue.borrow"
                : "combat.jixue.catch"));
        return true;
    }

    boolean breakGuard(ServerLevel s, ServerPlayer p, Move cast) {
        if (!p.isBlocking() || !CombatMechanics.breaksPassiveShield(cast, dragon.visualPhase(), dragon.isAscended()))
            return false;
        ItemStack held = p.getUseItem();
        if (!held.isEmpty())
            p.getCooldowns().addCooldown(held,
                    CombatMechanics.guardBreakCooldownTicks(cast, dragon.visualPhase(), dragon.isAscended()));
        p.stopUsingItem();
        dragon.soundAt(s, p.position(), SoundEvents.SHIELD_BREAK.value(), 1.05F, 0.85F);
        dragon.soundAt(s, p.position(), WhiteDragon.ICE_CRACK, 1.10F, 1.15F);
        s.sendParticles(BLUE_ICE_SHARD, p.getX(), p.getEyeY(), p.getZ(), 18, 0.35, 0.35, 0.35, 0.16);
        p.sendOverlayMessage(Component.translatable("combat.jixue.guard"));
        return true;
    }

    void applyElements(ServerLevel s, LivingEntity f, Move cast) {
        if (CombatMechanics.isFrostAspect(cast)) {
            ModEffects.applyDragonFrost(f, cast);
        } else if (CombatMechanics.shattersMark(cast)) {
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, f.getX(), f.getEyeY(), f.getZ(), 16, .4, .5, .4,
                    .08);
        }
    }

    static void knockBackTarget(LivingEntity f, Vec3 gap, Move cast, int age) {
        // Vanilla already applies knockback. Keep the target in reach of the next exchange.
        boolean slam = cast == Move.TAIL || cast == Move.WAVE || cast == Move.ECLIPSE && age == Battle.SLAM;
        if (gap.lengthSqr() > 1e-4) {
            if (cast == Move.TAIL) {
                f.push(gap.normalize().scale(.23).add(0, .54, 0));
                f.resetFallDistance();
            } else
                f.push(gap.normalize().scale(slam ? .40 : .20).add(0, slam ? .16 : .08, 0));
            if (f instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
    }
}
