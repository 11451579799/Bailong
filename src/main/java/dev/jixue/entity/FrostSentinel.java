package dev.jixue.entity;

import dev.jixue.combat.CombatMechanics;
import dev.jixue.content.BossSounds;
import dev.jixue.content.Charms;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModItems;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.WindEye;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

public final class FrostSentinel extends PathfinderMob {
    private static final EntityDataAccessor<Integer> POSE = SynchedEntityData.defineId(
            FrostSentinel.class, EntityDataSerializers.INT);
    public static final int SWEEP = 21, SLAM = 32, STUN = 48;
    private BlockPos gate;
    private int rest;
    private boolean heavy;
    private Player focus;
    private int lastAttack, poseChanged;

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == POSE) {
            int beat = poseTick();
            // A parry cancels the slam. Leaving stun must not replay its impact.
            if (beat != 0) lastAttack = beat == STUN ? 0 : beat;
            poseChanged = tickCount;
        }
    }

    public int lastAttack() { return lastAttack; }
    public float poseAge(float partial) { return tickCount - poseChanged + partial; }
    public static int windup(boolean slam) { return slam ? SLAM : SWEEP; }

    public FrostSentinel(EntityType<? extends FrostSentinel> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 96).add(Attributes.ARMOR, 9)
                .add(Attributes.KNOCKBACK_RESISTANCE, .9).add(Attributes.MOVEMENT_SPEED, .28);
    }

    public void guard(BlockPos pos) { gate = pos; }
    public int poseTick() { return entityData.get(POSE); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        super.defineSynchedData(data);
        data.define(POSE, 0);
    }

    @Override protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (gate != null)
            out.putLong("Gate", gate.asLong());
    }

    @Override protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        gate = in.getLong("Gate").map(BlockPos::of).orElse(null);
    }

    @Override protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (rest > 0) {
            if (--rest == 0)
                entityData.set(POSE, 0);
            return;
        }
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            focus = null;
            if (poseTick() != 0) entityData.set(POSE, 0);
            return;
        }
        int beat = Math.abs(poseTick());
        if (beat > 0) {
            if (focus != null) {
                if (beat <= CombatMechanics.sentinelAimLock(heavy) || !focus.isAlive() || focus.level() != level
                        || focus.isCreative() || focus.isSpectator())
                    focus = null;
                else if (hasLineOfSight(focus))
                    face(focus.position().subtract(position()), 5);
            }
            if (beat == 1)
                strike(level);
            else
                entityData.set(POSE, heavy ? 1 - beat : beat - 1);
            return;
        }
        var target = level.getNearestPlayer(getX(), getY(), getZ(), 15, true);
        if (target == null || !hasLineOfSight(target)) {
            if (gate != null && tickCount % 40 == 0 && !gate.closerToCenterThan(position(), 8))
                getNavigation().moveTo(gate.getX() + .5, gate.getY() + 1, gate.getZ() + 5.5, 1);
            return;
        }
        Vec3 delta = target.position().subtract(position());
        face(delta, 180);
        if (delta.lengthSqr() > 4.2 * 4.2) {
            if (tickCount % 6 == 0)
                getNavigation().moveTo(target, 1);
            return;
        }
        getNavigation().stop();
        focus = target;
        entityData.set(POSE, (heavy ? -1 : 1) * windup(heavy));
        playSound(heavy ? SoundEvents.ANVIL_USE : SoundEvents.BREEZE_SLIDE, .9F, heavy ? .68F : 1.2F);
    }

    private void face(Vec3 delta, float limit) {
        float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
        setYRot(getYRot() + Math.clamp(Mth.wrapDegrees(yaw - getYRot()), -limit, limit));
        setYBodyRot(getYRot());
    }

    private void strike(ServerLevel level) {
        Vec3 facing = Vec3.directionFromRotation(0, getYRot());
        boolean stopped = false;
        var targets = level.getEntitiesOfClass(ServerPlayer.class, getBoundingBox().inflate(6, 1, 6), p -> {
            Vec3 offset = p.position().subtract(position());
            return !p.isCreative() && !p.isSpectator() && p.isAlive() && hasLineOfSight(p)
                    && CombatMechanics.sentinelArc(offset.length(), facing.dot(offset.horizontal().normalize()), heavy);
        });
        if (heavy)
            for (var p : targets)
                if (Charms.parry(p, this, 8)) {
                    stopped = true;
                    ModEffects.applyStormResonance(p, STUN, 0);
                    level.playSound(null, p.blockPosition(), BossSounds.PARRY_CLANG, SoundSource.PLAYERS, 1.3F, 1F);
                    level.sendParticles(ParticleTypes.CRIT, p.getX(), p.getY()+1, p.getZ(), 12, .3, .22, .3, .16);
                }
        if (!stopped) {
            impactParticles(level, facing);
            playSound(heavy ? SoundEvents.ANVIL_LAND : SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, .76F);
            for (var p : targets) {
                if (heavy) {
                    if (ModEffects.triggerFrostShatter(level, p, this, 13) == 0)
                        p.hurtServer(level, damageSources().mobAttack(this), 12);
                } else if (p.hurtServer(level, damageSources().mobAttack(this),
                        p.hasEffect(ModEffects.LEGACY) ? 5 : 7))
                    ModEffects.applyFrostMark(p, 180, 2);
            }
        }
        rest = stopped ? STUN : CombatMechanics.sentinelRecovery(heavy);
        entityData.set(POSE, stopped ? STUN : 0);
        heavy = !heavy;
    }

    private void impactParticles(ServerLevel level, Vec3 facing) {
        Vec3 hit = position().add(facing.scale(heavy ? 2.1 : 1.6));
        if (!heavy) {
            level.sendParticles(ParticleTypes.SWEEP_ATTACK, hit.x, hit.y + 1, hit.z, 1, 0, 0, 0, 0);
            return;
        }
        level.sendParticles(ParticleTypes.SNOWFLAKE, hit.x, hit.y + .25, hit.z, 10, .65, .14, .65, .06);
        for (int i = -1; i <= 1; i++) {
            Vec3 point = hit.add(facing.z * i * .8, 0, -facing.x * i * .8);
            BlockPos floor = BlockPos.containing(point.add(0, -.1, 0));
            var state = level.getBlockState(floor);
            if (state.isAir() || !state.getFluidState().isEmpty()) continue;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state),
                    point.x, point.y + .12, point.z, 9, .28, .08, .28, .13);
        }
    }

    @Override public void die(DamageSource source) {
        if (level() instanceof ServerLevel level && gate != null
                && level.getBlockState(gate).is(Blocks.CHISELED_POLISHED_BLACKSTONE)) {
            level.setBlock(gate, ModBlocks.WIND_EYE.defaultBlockState().setValue(WindEye.GATE, true), 3);
            level.sendParticles(ParticleTypes.GUST, gate.getX() + .5, gate.getY() + 1.5, gate.getZ() + .5,
                    8, .5, 1.1, .5, .08);
            spawnAtLocation(level, new ItemStack(ModItems.FROST_SCALE, 2));
            spawnAtLocation(level, new ItemStack(ModItems.FROST_TEMPLATE));
        }
        super.die(source);
    }
}
