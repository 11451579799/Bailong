package dev.jixue.world;

import dev.jixue.combat.CombatMechanics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.world.ModBlocks.LIT;
import static dev.jixue.world.ModBlocks.PYLON_ENTITY;

public final class PylonEntity extends BlockEntity {
    int chargeTicks;
    private BlockPos linkedTo;

    private final Vec3 tetherTip;

    public PylonEntity(BlockPos pos, BlockState state) {
        super(PYLON_ENTITY, pos, state);
        tetherTip = Vec3.atCenterOf(pos).add(0, .8, 0);
    }

    public Vec3 tetherTip() {
        return tetherTip;
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (!level.isClientSide())
            PylonIndex.trackPylon(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        if (level != null && !level.isClientSide())
            PylonIndex.untrackPylon(level, worldPosition);
        super.setRemoved();
    }

    public boolean isCharged() {
        return chargeTicks > 0;
    }

    public int chargeTicks() {
        return chargeTicks;
    }

    public boolean isLinked() {
        return linkedTo != null;
    }

    public void charge(ServerLevel level, int ticks) {
        if (chargeTicks >= ticks)
            return;
        boolean wasOff = chargeTicks <= 0;
        chargeTicks = ticks;
        if (wasOff && getBlockState().hasProperty(LIT) && !getBlockState().getValue(LIT)) {
            level.setBlock(worldPosition, getBlockState().setValue(LIT, true), 3);
        }
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        if (!wasOff)
            return;
        Vec3 c = Vec3.atCenterOf(worldPosition);
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y + 1.1, c.z, 28, 0.35, 0.9, 0.35, 0.16);
        level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.5, c.z, 14, 0.25, 1.2, 0.25, 0.08);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.4F, 1.25F);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 0.85F, 1.35F);
    }

    public boolean linkedWith(PylonEntity other) {
        return isCharged() && other.isCharged() && worldPosition.equals(other.linkedTo)
                && other.worldPosition.equals(linkedTo);
    }

    public void linkTo(ServerLevel level, BlockPos partner) {
        linkedTo = partner.immutable();
        charge(level, CombatMechanics.PYLON_CHARGE_DURATION);
        setChanged();
    }

    public void discharge(ServerLevel level) {
        linkedTo = null;
        chargeTicks = 0;
        if (getBlockState().hasProperty(LIT) && getBlockState().getValue(LIT)) {
            level.setBlock(worldPosition, getBlockState().setValue(LIT, false), 3);
        }
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    public void fadeOut(ServerLevel level, int ticks) {
        if (chargeTicks <= 0)
            return;
        if (ticks <= 0) {
            discharge(level);
            return;
        }
        if (chargeTicks > ticks) {
            chargeTicks = ticks;
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    void serverTick(ServerLevel level, BlockPos pos, BlockState state) {
        if (chargeTicks <= 0)
            return;
        if (chargeTicks % 6 == 0) {
            Vec3 c = Vec3.atCenterOf(pos);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y + 1.1, c.z, 4, 0.22, 0.85, 0.22, 0.05);
            level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 2.2, c.z, 2, 0.12, 1.1, 0.12, 0.03);
        }
        if (--chargeTicks == 0)
            discharge(level);
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putInt("ChargeTicks", chargeTicks);
        if (linkedTo != null)
            out.putLong("LinkedPylon", linkedTo.asLong());
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        chargeTicks = in.getIntOr("ChargeTicks", 0);
        linkedTo = chargeTicks > 0 ? in.getLong("LinkedPylon").map(BlockPos::of).orElse(null) : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
