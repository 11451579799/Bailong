package dev.jixue.entity;

import dev.jixue.flight.Flight;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;

/** Multi-part articulated hitbox and physics collision proxy for {@link WhiteDragon}. */
public final class DragonPart extends Entity {
    private static final EntityDataAccessor<Integer> OWNER = SynchedEntityData.defineId(DragonPart.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SLOT = SynchedEntityData.defineId(DragonPart.class,
            EntityDataSerializers.INT);

    private WhiteDragon owner;
    private int slotIndex;
    private float bodyScale;
    private EntityDimensions dimensions = EntityDimensions.scalable(Flight.PART_SPECS[0].width(),
            Flight.PART_SPECS[0].height());
    private Vec3 prevCenter = Vec3.ZERO, curCenter = Vec3.ZERO;
    private boolean centerInit;

    public DragonPart(EntityType<? extends DragonPart> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(OWNER, -1);
        b.define(SLOT, 0);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
    }

    void attach(WhiteDragon dragon, int slot) {
        owner = dragon;
        applySlot(slot);
        entityData.set(OWNER, dragon.getId());
        entityData.set(SLOT, slotIndex);
    }

    private void applySlot(int slot) {
        slotIndex = Math.clamp(slot, 0, Flight.PART_COUNT - 1);
        Flight.PartSpec s = Flight.PART_SPECS[slotIndex];
        bodyScale = owner == null ? Flight.STANDARD : owner.bodyScale();
        float scale = bodyScale * (s.weakpoint() ? Flight.HEAD_FACTOR : 1);
        dimensions = EntityDimensions.scalable(s.width() * scale, s.height() * scale);
        refreshDimensions();
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (SLOT.equals(key))
            applySlot(entityData.get(SLOT));
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return dimensions;
    }

    void syncToCenter(Vec3 center) {
        if (!centerInit || center.distanceToSqr(curCenter) > 64) {
            prevCenter = curCenter = center;
            centerInit = true;
        } else {
            prevCenter = curCenter;
            curCenter = center;
        }
        setPos(center.x, center.y - dimensions.height() * 0.5, center.z);
    }

    Vec3 center() {
        if (centerInit)
            return curCenter;
        return new Vec3(getX(), getY() + dimensions.height() * 0.5, getZ());
    }

    Vec3 moveDelta() {
        return centerInit ? curCenter.subtract(prevCenter) : Vec3.ZERO;
    }

    Flight.PartSpec spec() {
        return Flight.PART_SPECS[slotIndex];
    }

    public int slot() {
        return slotIndex;
    }

    boolean isWeakpoint() {
        return Flight.PART_SPECS[slotIndex].weakpoint();
    }

    boolean isPartOf(WhiteDragon d) {
        return owner != null && owner == d;
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide()) {
            if (owner == null || owner.isRemoved() || !owner.isAlive() || owner.level() != level()) {
                discard();
            }
            return;
        }
        if (owner == null || owner.isRemoved()) {
            int id = entityData.get(OWNER);
            if (id >= 0 && level().getEntity(id) instanceof WhiteDragon wd)
                owner = wd;
        }
        if (owner != null && owner.bodyScale() != bodyScale)
            applySlot(slotIndex);
        if (owner != null && owner.isAlive() && owner.flight != null && owner.flight.hasPose()) {
            syncToCenter(owner.flight.partCenter(owner.flight.solvedOrigin(), slotIndex));
        }
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean shouldRender(double x, double y, double z) {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSq) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isAttackable() {
        return true;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return isAlive();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE_ENTITY;
    }

    @Override
    public Entity getGraphRoot() {
        return owner != null ? owner.getGraphRoot() : this;
    }

    @Override
    public ItemStack getPickResult() {
        return owner != null ? owner.getPickResult() : null;
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (owner == null || !owner.isAlive() || isInvulnerableToBase(source))
            return false;
        Entity attacker = source.getEntity();
        if (attacker == owner || (attacker instanceof DragonPart dp && dp.isPartOf(owner)))
            return false;
        return owner.hurtPart(level, this, source, amount);
    }
}
