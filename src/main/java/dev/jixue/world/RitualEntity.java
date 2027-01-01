package dev.jixue.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** The server owns transitions. Clients only count down between state updates. */
abstract class RitualEntity extends BlockEntity {
    int remainingTicks;

    RitualEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    abstract void serverTick(ServerLevel level, BlockPos pos, BlockState state);

    static <T extends BlockEntity> BlockEntityTicker<T> ticker(Level level, BlockEntityType<T> type,
            BlockEntityType<? extends RitualEntity> expected) {
        if (type != expected)
            return null;
        if (level.isClientSide())
            return (world, pos, state, entity) -> {
                var timer = (RitualEntity) entity;
                if (timer.remainingTicks > 0)
                    timer.remainingTicks--;
            };
        return (world, pos, state, entity) -> ((RitualEntity) entity).serverTick((ServerLevel) world, pos, state);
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
