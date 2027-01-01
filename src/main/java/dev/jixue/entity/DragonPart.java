package dev.jixue.entity;

import dev.jixue.content.ModEntities;
import dev.jixue.flight.Flight;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.PartEntity;

/** Multi-part articulated hitbox and physics collision proxy for {@link WhiteDragon}. */
public final class DragonPart extends PartEntity<WhiteDragon> {
    private final int slotIndex;
    private float bodyScale;
    private EntityDimensions dimensions;
    private Vec3 prevCenter = Vec3.ZERO, curCenter = Vec3.ZERO;
    private boolean centerInit;

    DragonPart(WhiteDragon owner, int slot) {
        super(owner);
        slotIndex = slot;
        noPhysics = true;
        setNoGravity(true);
        resize(owner.bodyScale());
    }

    // PartEntity passes the parent type to Entity. Keep typed world queries and tags distinct.
    @Override
    public EntityType<?> getType() {
        return ModEntities.PART;
    }

    @Override
    public Holder<EntityType<?>> typeHolder() {
        return BuiltInRegistries.ENTITY_TYPE.wrapAsHolder(getType());
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
    }

    private void resize(float size) {
        Flight.PartSpec s = spec();
        bodyScale = size;
        float scale = bodyScale * (s.weakpoint() ? Flight.HEAD_FACTOR : 1);
        dimensions = EntityDimensions.scalable(s.width() * scale, s.height() * scale);
        refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return dimensions;
    }

    void syncToCenter(Vec3 center) {
        float size = getParent().bodyScale();
        if (size != bodyScale)
            resize(size);
        boolean snap = !centerInit || center.distanceToSqr(curCenter) > 64;
        if (!snap)
            setOldPosAndRot();
        prevCenter = snap ? center : curCenter;
        curCenter = center;
        centerInit = true;
        setPos(center.x, center.y - dimensions.height() * 0.5, center.z);
        if (snap)
            setOldPosAndRot();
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
        return getParent() == d && isAlive();
    }

    @Override
    public boolean isAlive() {
        return centerInit && super.isAlive() && getParent().isAlive();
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
        return isAlive();
    }

    @Override
    public boolean isAttackable() {
        return isAlive();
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
        return getParent().getGraphRoot();
    }

    @Override
    public ItemStack getPickResult() {
        return getParent().getPickResult();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (!isAlive() || isInvulnerableToBase(source))
            return false;
        WhiteDragon owner = getParent();
        Entity attacker = source.getEntity();
        if (attacker == owner || (attacker instanceof DragonPart dp && dp.isPartOf(owner)))
            return false;
        return owner.hurtPart(level, this, source, amount);
    }
}
