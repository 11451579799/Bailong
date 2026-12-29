package dev.jixue.world;

import dev.jixue.Jixue;
import dev.jixue.entity.WhiteDragon;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import static dev.jixue.world.ModBlocks.LIT;
import static dev.jixue.world.ModBlocks.PYLON_ENTITY;

public final class StormPylonBlock extends CarvedBlock {
    StormPylonBlock(Properties props) {
        super(props, Shapes.or(
                box(1, 0, 1, 15, 3, 15),
                box(4, 3, 4, 12, 13, 12),
                box(3, 13, 3, 13, 15, 13),
                box(5, 15, 5, 11, 16, 11)));
        registerDefaultState(stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PylonEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> type) {
        if (type != PYLON_ENTITY)
            return null;
        if (level.isClientSide())
            return (lvl, pos, st, be) -> {
                PylonEntity pylon = (PylonEntity) be;
                if (pylon.chargeTicks > 0)
                    pylon.chargeTicks--;
            };
        return (lvl, pos, st, be) -> ((PylonEntity) be).serverTick((ServerLevel) lvl, pos, st);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp && !sp.isSpectator()
                && level.getBlockEntity(pos) instanceof PylonEntity pe) {
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos foot = pos.relative(dir, 11).below();
                if (server.isLoaded(foot) && server.getBlockEntity(foot) instanceof AltarEntity altar
                        && altar.isRitualActive()) {
                    altar.chooseEntry(server, sp, pos);
                    return InteractionResult.SUCCESS;
                }
            }
            WhiteDragon dragon = Jixue.find(server, Vec3.atCenterOf(pos));
            if (dragon != null && dragon.usePylon(server, sp, pe))
                return InteractionResult.SUCCESS;
            sp.sendOverlayMessage(pe.isCharged()
                    ? Component.translatable("altar.jixue.charged", pe.chargeTicks / 20)
                    : Component.translatable("altar.jixue.empty"));
        }
        return InteractionResult.SUCCESS;
    }
}
