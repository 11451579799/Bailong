package dev.jixue.entity;

import dev.jixue.content.ModEffects;
import dev.jixue.network.LightningBeam;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Suspended celestial Dragon Pearl deployed by {@link SkyPearlItem}.
 * Striking it with any melee swing or projectile triggers "Orb Ricochet" (御珠折射):
 * refracting 3 homing ancient-dragon lightning chains into nearby enemies and detonating Frost Mark.
 */
public final class SkyPearlEntity extends Entity {
    private static final EntityDataAccessor<Boolean> CHARGED = SynchedEntityData.defineId(SkyPearlEntity.class,
            EntityDataSerializers.BOOLEAN);
    static final int MAX_LIFETIME_TICKS = 160;
    static final double RICOCHET_RANGE = 28.0;
    static final float RICOCHET_DAMAGE = 11.0F;

    private UUID ownerId;
    private int ageTicks;
    private boolean detonated;

    public SkyPearlEntity(EntityType<? extends SkyPearlEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
    }

    public void setOwner(UUID id) {
        ownerId = id;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CHARGED, true);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        ageTicks = in.getIntOr("Age", 0);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        out.putInt("Age", ageTicks);
    }

    @Override
    public boolean isPickable() {
        return !isRemoved() && !detonated;
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return !isRemoved() && !detonated;
    }

    @Override
    public void tick() {
        super.tick();
        ageTicks++;
        // Smooth deceleration from throw impulse into crisp mid-air hover
        Vec3 vel = getDeltaMovement();
        if (vel.lengthSqr() > 1e-4) {
            setPos(getX() + vel.x, getY() + vel.y, getZ() + vel.z);
            setDeltaMovement(vel.scale(0.80));
        }
        if (level() instanceof ServerLevel sl) {
            if (ageTicks % 3 == 0) {
                sl.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 0.45, getZ(), 2, 0.18, 0.18, 0.18, 0.01);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.45, getZ(), 2, 0.25, 0.25, 0.25,
                        0.02);
            }
            if (ageTicks >= MAX_LIFETIME_TICKS) {
                sl.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getY() + 0.45, getZ(), 12, 0.3, 0.3, 0.3, 0.05);
                discard();
            }
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (detonated || isRemoved())
            return false;
        detonated = true;
        Entity attacker = source.getEntity();
        LivingEntity shooter = attacker instanceof LivingEntity le ? le
                : (ownerId != null && level.getEntity(ownerId) instanceof LivingEntity owner ? owner : null);
        Vec3 origin = position().add(0, 0.45, 0);
        Vec3 aim = shooter != null ? shooter.getLookAngle().normalize() : new Vec3(0, 0, 1);

        // Select up to 3 prioritized targets within 28 blocks (preferring enemies near look ray)
        AABB search = getBoundingBox().inflate(RICOCHET_RANGE);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, search,
                e -> e.isAlive() && e != shooter && !e.isSpectator()
                        && (e instanceof Enemy || e instanceof WhiteDragon || e.getEffect(ModEffects.FROST_MARK) != null));
        candidates.sort(Comparator.comparingDouble(e -> {
            Vec3 to = e.getEyePosition().subtract(origin);
            double dist = to.length();
            double align = dist > 1e-3 ? to.scale(1. / dist).dot(aim) : 0.;
            return dist - align * 12.0;
        }));

        int hits = Math.min(3, candidates.size());
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS,
                1.3F, 1.72F);
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS,
                1.05F, 1.38F);
        level.sendParticles(ParticleTypes.END_ROD, origin.x, origin.y, origin.z, 26, 0.35, 0.35, 0.35, 0.16);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, origin.x, origin.y, origin.z, 34, 0.45, 0.45, 0.45, 0.22);

        if (hits == 0) {
            // Even without nearby enemies, fire 3 dramatic diverging lightning arcs along player's aim
            for (int k = -1; k <= 1; k++) {
                Vec3 dir = aim.yRot(k * 0.22F).normalize();
                LightningBeam.send(level, origin, origin.add(dir.scale(12.0)));
            }
        } else {
            boolean boosted = shooter instanceof ServerPlayer sp && sp.hasEffect(ModEffects.STORM_RESONANCE);
            float dmg = RICOCHET_DAMAGE * (boosted ? 1.30F : 1.0F);
            for (int i = 0; i < hits; i++) {
                LivingEntity target = candidates.get(i);
                Vec3 dst = target.getEyePosition();
                LightningBeam.send(level, origin, dst);
                DamageSource ds = shooter instanceof ServerPlayer sp
                        ? level.damageSources().playerAttack(sp)
                        : level.damageSources().lightningBolt();
                if (target instanceof WhiteDragon wd && shooter instanceof ServerPlayer sp) {
                    wd.onOrbRicochetHit(level, sp, dmg, dst);
                } else {
                    target.hurtServer(level, ds, dmg);
                }
                ModEffects.triggerFrostShatter(level, target, shooter, 7.0F);
            }
        }
        discard();
        return true;
    }

}
