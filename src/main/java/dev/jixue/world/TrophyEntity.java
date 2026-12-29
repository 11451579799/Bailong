package dev.jixue.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import static dev.jixue.world.ModBlocks.TROPHY_ENTITY;

public final class TrophyEntity extends BlockEntity {
    public TrophyEntity(BlockPos pos, BlockState state) {
        super(TROPHY_ENTITY, pos, state);
    }
}
