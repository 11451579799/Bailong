package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.content.Charms;
import dev.jixue.content.ModEffects;
import dev.jixue.content.Setsu;
import dev.jixue.network.LightningBeam;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * Orbiting storm-pearl minion summoned by the Ascended Eclipse White Dragon.
 * Launches parryable frost-lightning pulses; shattering or deflecting a wisp fires a
 * backlash lightning bolt into the parent dragon (+18 stance, 10 backlash damage, +3 player HP).
 */
public final class StormWispEntity extends Monster {
    static final int MAX_LIFETIME = 440;
    static final int BACKLASH_STANCE = 18;
    static final float BACKLASH_DAMAGE = 10.0F;

    private UUID ownerId;
    private double orbitPhase;
    private int attackCooldown = 55;
    private int lifeTicks;

    public StormWispEntity(EntityType<? extends StormWispEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
        xpReward = 15;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 14.0)
                .add(Attributes.MOVEMENT_SPEED, 0.35).add(Attributes.ATTACK_DAMAGE, 6.0);
    }

    public void bindOwner(WhiteDragon dragon, double initialAngle) {
        ownerId = dragon.getUUID();
        orbitPhase = initialAngle;
    }

    @Override
    public boolean causeFallDamage(double fallDist, float mult, DamageSource src) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.putInt("Life", lifeTicks);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        lifeTicks = in.getIntOr("Life", 0);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (++lifeTicks >= MAX_LIFETIME) {
            discard();
            return;
        }
        WhiteDragon owner = findOwner(level);
        if (owner == null || !owner.isAlive() || owner.lastStand()) {
            discard();
            return;
        }
        LivingEntity target = pickTarget(level, owner);
        Vec3 anchor = target != null ? target.position() : owner.position();
        orbitPhase += 0.055;
        Vec3 desired = new Vec3(anchor.x + Math.cos(orbitPhase) * 6.8, anchor.y + 3.4 + Math.sin(orbitPhase * 1.6) * 0.9,
                anchor.z + Math.sin(orbitPhase) * 6.8);
        Vec3 delta = desired.subtract(position()).scale(0.14);
        setPos(getX() + delta.x, getY() + delta.y, getZ() + delta.z);
        if (lifeTicks % 4 == 0) {
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getEyeY(), getZ(), 2, 0.2, 0.2, 0.2, 0.03);
            level.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 1, 0.12, 0.12, 0.12, 0.01);
        }
        if (target == null)
            return;
        // The player must be able to aim at the eye, dodge the rings and use
        // the opening. Resume with a fresh warning, staggered across wisps.
        if (owner.underDome() || Battle.Move.fromCast(owner.casting()) == Battle.Move.ECLIPSE || owner.staggerTicks() > 0) {
            attackCooldown = Math.max(attackCooldown, 24 + Math.floorMod(getId() * 11, 23));
            return;
        }
        if (--attackCooldown == 14) {
            // Telegraph pulse so player can time Shield / Mirror Aegis deflect
            level.playSound(null, getX(), getY(), getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE,
                    0.95F, 1.55F);
            level.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 10, 0.25, 0.25, 0.25, 0.08);
        } else if (attackCooldown <= 0) {
            attackCooldown = 68;
            Vec3 from = position().add(0, 0.5, 0);
            Vec3 to = target.getEyePosition();
            LightningBeam.send(level, from, to);
            if (target instanceof ServerPlayer sp && Charms.parry(sp, this, 10)) {
                // Deflecting the wisp's beam instantly shatters the wisp into dragon backlash!
                level.playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.ANVIL_LAND,
                        SoundSource.PLAYERS, 0.85F, 1.52F);
                dispel(level, sp);
            } else {
                target.hurtServer(level, level.damageSources().mobAttack(this), 6.0F);
                ModEffects.applyFrostMark(target, 100, 1);
            }
        }
    }

    private LivingEntity pickTarget(ServerLevel level, WhiteDragon owner) {
        LivingEntity ownerTarget = owner.currentTarget(level);
        if (ownerTarget != null && ownerTarget.isAlive() && ownerTarget.distanceToSqr(this) < 48 * 48)
            return ownerTarget;
        List<LivingEntity> list = level.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(42),
                e -> e.isAlive() && !e.isSpectator() && e.isAttackable()
                        && !(e instanceof WhiteDragon) && !(e instanceof StormWispEntity)
                        && !(e instanceof ArmorStand) && !Setsu.isMaiden(e)
                        && !(e instanceof Player p && (p.isCreative() || p.isSpectator())));
        LivingEntity best = null;
        double lowest = Double.POSITIVE_INFINITY;
        for (LivingEntity candidate : list) {
            double score = CombatMechanics.targetPriorityScore(distanceToSqr(candidate),
                    false, false, candidate instanceof Player, candidate.getMaxHealth());
            if (best == null || Double.compare(score, lowest) < 0) {
                lowest = score;
                best = candidate;
            }
        }
        return best;
    }

    @Override
    public void die(DamageSource source) {
        if (level() instanceof ServerLevel sl) {
            Entity attacker = source.getEntity();
            triggerBacklash(sl, attacker instanceof ServerPlayer sp ? sp : null);
        }
        super.die(source);
    }

    public void dispel(ServerLevel level, ServerPlayer player) {
        triggerBacklash(level, player);
        discard();
    }

    private void triggerBacklash(ServerLevel level, ServerPlayer player) {
        WhiteDragon owner = findOwner(level);
        Vec3 from = position().add(0, 0.5, 0);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, from.x, from.y, from.z, 32, 0.5, 0.5, 0.5, 0.20);
        level.sendParticles(ParticleTypes.END_ROD, from.x, from.y, from.z, 20, 0.4, 0.4, 0.4, 0.14);
        level.playSound(null, from.x, from.y, from.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.HOSTILE, 0.9F,
                1.45F);
        if (owner != null && owner.isAlive()) {
            LightningBeam.send(level, from, owner.getEyePosition());
            owner.onWispBacklash(level, player, BACKLASH_DAMAGE, BACKLASH_STANCE);
        }
        if (player != null && player.isAlive()) {
            player.heal(3.0F);
            ModEffects.applyStormResonance(player, 80, 0);
        }
    }

    private WhiteDragon findOwner(ServerLevel level) {
        if (ownerId != null && level.getEntity(ownerId) instanceof WhiteDragon wd)
            return wd;
        return null;
    }
}
