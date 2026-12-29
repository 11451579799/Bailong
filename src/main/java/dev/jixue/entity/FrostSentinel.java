package dev.jixue.entity;

import dev.jixue.combat.CombatMechanics;
import dev.jixue.content.BossSounds;
import dev.jixue.content.Charms;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModItems;
import dev.jixue.network.LightningBeam;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.WindEye;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
    private int lastAttack, poseChanged;

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == POSE) {
            int beat = poseTick();
            if (beat != 0 && beat != STUN) lastAttack = beat;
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
        return createMobAttributes().add(Attributes.MAX_HEALTH, 68).add(Attributes.ARMOR, 6)
                .add(Attributes.KNOCKBACK_RESISTANCE, .9).add(Attributes.MOVEMENT_SPEED, .23);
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
        if (level.getDifficulty() == Difficulty.PEACEFUL)
            return;
        int beat = Math.abs(poseTick());
        if (beat > 0) {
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
        setYRot((float)Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        setYBodyRot(getYRot());
        if (delta.lengthSqr() > 4.6 * 4.6) {
            if (tickCount % 10 == 0)
                getNavigation().moveTo(target, 1);
            return;
        }
        getNavigation().stop();
        entityData.set(POSE, (heavy ? -1 : 1) * windup(heavy));
        playSound(heavy ? SoundEvents.ANVIL_USE : SoundEvents.BREEZE_SLIDE, .9F, heavy ? .68F : 1.2F);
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
                    level.sendParticles(ParticleTypes.CRIT, p.getX(), p.getEyeY(), p.getZ(), 32, .35, .4, .35, .25);
                }
        if (!stopped) {
            playSound(heavy ? SoundEvents.ANVIL_LAND : SoundEvents.PLAYER_ATTACK_SWEEP, 1.2F, .76F);
            for (var p : targets) {
                if (heavy) {
                    LightningBeam.send(level, getEyePosition(), p.getEyePosition());
                    if (ModEffects.triggerFrostShatter(level, p, this, 13) == 0)
                        p.hurtServer(level, damageSources().mobAttack(this), 10);
                } else if (p.hurtServer(level, damageSources().mobAttack(this),
                        p.hasEffect(ModEffects.LEGACY) ? 4 : 6))
                    ModEffects.applyFrostMark(p, 180, 2);
            }
        }
        rest = stopped ? STUN : heavy ? 42 : 24;
        entityData.set(POSE, stopped ? STUN : 0);
        heavy = !heavy;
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
