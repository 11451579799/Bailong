package dev.jixue.world;

import dev.jixue.entity.DragonVoice;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import static dev.jixue.world.ModBlocks.BLESSED;

public final class DragonTrophyBlock extends CarvedBlock {
    DragonTrophyBlock(Properties props) {
        super(props, Shapes.or(
                box(1, 0, 1, 15, 2, 15),
                box(3, 2, 3, 13, 4, 13),
                box(5, 4, 5, 11, 9, 11),
                box(2, 9, 2, 14, 11, 14)));
        registerDefaultState(stateDefinition.any().setValue(BLESSED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BLESSED);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TrophyEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (level instanceof ServerLevel sl) {
            Vec3 c = Vec3.atCenterOf(pos);
            sl.playSound(null, c.x, c.y, c.z, DragonVoice.ALOFT, SoundSource.BLOCKS, 0.62F, 1.15F);
            sl.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.2, c.z, 18, 0.4, 0.4, 0.4, 0.06);
            sl.sendParticles(ParticleTypes.SNOWFLAKE, c.x, c.y + 1.0, c.z, 14, 0.5, 0.35, 0.5, 0.04);
        }
        return InteractionResult.SUCCESS;
    }
}
