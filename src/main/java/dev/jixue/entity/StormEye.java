package dev.jixue.entity;

import dev.jixue.combat.Battle;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** One stationary hit volume for the luminous pupil, only during an open eclipse. */
public final class StormEye extends Entity {
    WhiteDragon dragon;

    public StormEye(EntityType<? extends StormEye> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {}
    @Override protected void readAdditionalSaveData(ValueInput data) {}
    @Override protected void addAdditionalSaveData(ValueOutput data) {}
    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean canBeHitByProjectile() { return !isRemoved(); }
    @Override public boolean isIgnoringBlockTriggers() { return true; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE_ENTITY; }

    @Override public void tick() {
        super.tick();
        if (!level().isClientSide() && (dragon == null || !dragon.isAlive() || dragon.level() != level()
                || dragon.casting() != Battle.Move.ECLIPSE.ordinal() + 1 || !Battle.eyeOpen(dragon.clock())))
            discard();
    }

    @Override public boolean hurtServer(ServerLevel s, DamageSource source, float amount) {
        if (dragon == null || amount <= 0 || !(source.getEntity() instanceof ServerPlayer player)
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || source.getDirectEntity() != player && !source.is(DamageTypeTags.IS_PROJECTILE))
            return false;
        return dragon.pierceEye(s, this, player, player.getEyePosition(), source.is(DamageTypeTags.IS_PROJECTILE));
    }
}
