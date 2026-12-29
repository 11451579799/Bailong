package dev.jixue.content;

import dev.jixue.Jixue;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;

/**
 * Custom frost-thunder elemental status effects powering the Frost-Thunder Shatter reaction
 * across both the White Dragon encounter and player signature relics.
 */
public final class ModEffects {
    private static final BlockParticleOption ICE_SHARD = new BlockParticleOption(ParticleTypes.BLOCK,
            Blocks.BLUE_ICE.defaultBlockState());

    public static final Holder<MobEffect> FROST_MARK = register("frost_mark",
            new JixueEffect(MobEffectCategory.HARMFUL, 0x64E6FF));

    public static final Holder<MobEffect> LEGACY = register("snow_blessing",
            new JixueEffect(MobEffectCategory.BENEFICIAL, 0xA5F7EA));

    public static final Holder<MobEffect> STORM_RESONANCE = register("storm_resonance",
            new JixueEffect(MobEffectCategory.BENEFICIAL, 0xFFE47A)
                    .addAttributeModifier(Attributes.MOVEMENT_SPEED, Jixue.id("effect.storm_resonance_speed"), 0.18,
                            AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL)
                    .addAttributeModifier(Attributes.ATTACK_DAMAGE, Jixue.id("effect.storm_resonance_dmg"), 2.5,
                            AttributeModifier.Operation.ADD_VALUE));

    private ModEffects() {
    }

    private static Holder<MobEffect> register(String name, MobEffect effect) {
        return Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, Jixue.id(name), effect);
    }

    public static void bootstrap() {
        // Class initialization registers effects prior to registry freeze.
    }

    /** Applies or stacks Frost Mark (max level III, 0..2 amplifier). */
    public static void applyFrostMark(LivingEntity target, int durationTicks, int maxAmplifier) {
        if (target == null || !target.isAlive())
            return;
        MobEffectInstance cur = target.getEffect(FROST_MARK);
        int amp = cur == null ? 0 : Math.min(maxAmplifier, cur.getAmplifier() + 1);
        target.addEffect(new MobEffectInstance(FROST_MARK, Math.max(durationTicks, cur != null ? cur.getDuration() : 0),
                amp, false, !(target instanceof net.minecraft.world.entity.player.Player), true));
    }

    public static void applyDragonFrost(LivingEntity target, Battle.Move move) {
        applyFrostMark(target, 120, 2);
        int ticks = CombatMechanics.freezingTicks(move);
        if (ticks > 0 && !target.hasEffect(LEGACY))
            target.addEffect(new MobEffectInstance(MobEffects.FREEZING, ticks));
    }

    public static void thaw(LivingEntity target) {
        if (target.hasEffect(MobEffects.FREEZING))
            target.removeEffect(MobEffects.FREEZING);
        if (target.getTicksFrozen() > 0)
            target.setTicksFrozen(0);
    }

    /** Grants Storm Resonance (雷返共鸣): boosted mobility + lightning-infused strike. */
    public static void applyStormResonance(LivingEntity entity, int durationTicks, int amplifier) {
        if (entity == null || !entity.isAlive())
            return;
        entity.addEffect(new MobEffectInstance(STORM_RESONANCE, durationTicks, amplifier, false, !(entity instanceof net.minecraft.world.entity.player.Player), true));
    }

    /**
     * Triggers the Frost-Thunder Shatter (霜雷引爆) elemental reaction if the target bears Frost Mark.
     * Consumes the mark, deals crisp shatter burst damage, and spawns ice-lightning feedback.
     *
     * @return bonus damage dealt, or 0 if target had no Frost Mark
     */
    public static float triggerFrostShatter(ServerLevel level, LivingEntity target, LivingEntity attacker,
            float baseBonus) {
        if (target == null || !target.isAlive())
            return 0F;
        MobEffectInstance mark = target.getEffect(FROST_MARK);
        if (mark == null)
            return 0F;
        float burst = CombatMechanics.frostShatterDamage(baseBonus, mark.getAmplifier() + 1);
        consumeMark(level, target, attacker, mark);
        var src = attacker != null ? level.damageSources().mobAttack(attacker) : level.damageSources().lightningBolt();
        target.hurtServer(level, src, burst);
        return burst;
    }

    public static void consumeMark(ServerLevel level, LivingEntity target, LivingEntity attacker, MobEffectInstance mark) {
        int stacks = mark.getAmplifier() + 1;
        target.removeEffect(FROST_MARK);
        if (attacker instanceof ServerPlayer p && Charms.wears(p, ModItems.THUNDER_SEAL))
            p.addEffect(new MobEffectInstance(MobEffects.SPEED, 50, 1));
        double x = target.getX(), y = target.getY() + target.getBbHeight() * 0.5, z = target.getZ();
        level.sendParticles(ICE_SHARD, x, y, z, 10 + stacks * 3, 0.45, 0.35, 0.45, 0.12);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, x, y, z, 10 + stacks * 3, 0.5, 0.4, 0.5, 0.10);
        level.sendParticles(ParticleTypes.END_ROD, x, y - .35, z, 3, 0.35, 0.18, 0.35, 0.04);
        level.playSound(null, x, y, z, BossSounds.FROST_SHATTER, target.getSoundSource(), 1F, 1F);
    }

    private static final class JixueEffect extends MobEffect {
        JixueEffect(MobEffectCategory category, int color) {
            super(category, color);
        }
    }
}
