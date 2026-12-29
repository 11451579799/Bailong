package dev.jixue.world;

import dev.jixue.content.ModEffects;
import dev.jixue.content.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.Shapes;
import static dev.jixue.world.ModBlocks.ALTAR_ENTITY;
import static dev.jixue.world.ModBlocks.BLESSED;
import static dev.jixue.world.ModBlocks.LIT;

public final class FrostAltarBlock extends CarvedBlock {
    FrostAltarBlock(Properties props) {
        super(props, Shapes.or(
                box(0, 0, 0, 16, 3, 16),
                box(2, 3, 2, 14, 10, 14),
                box(0, 10, 0, 16, 13, 16),
                box(0, 13, 0, 3, 16, 3),
                box(13, 13, 0, 16, 16, 3),
                box(0, 13, 13, 3, 16, 16),
                box(13, 13, 13, 16, 16, 16)));
        registerDefaultState(stateDefinition.any().setValue(LIT, false).setValue(BLESSED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT, BLESSED);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AltarEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
            BlockEntityType<T> type) {
        if (type != ALTAR_ENTITY)
            return null;
        if (level.isClientSide())
            return (lvl, pos, st, be) -> {
                AltarEntity altar = (AltarEntity) be;
                if (altar.ritualTicks > 0)
                    altar.ritualTicks--;
            };
        return (lvl, pos, st, be) -> ((AltarEntity) be).serverTick((ServerLevel) lvl, pos, st);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(ModItems.SEAL) && !stack.is(ModItems.ECLIPSE_EDICT))
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp
                && level.getBlockEntity(pos) instanceof AltarEntity altar) {
            return altar.startRitual(sl, sp, stack) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
            BlockHitResult hit) {
        if (level instanceof ServerLevel && player instanceof ServerPlayer sp
                && level.getBlockEntity(pos) instanceof AltarEntity altar) {
            if (state.getValue(BLESSED) && sp.getMainHandItem().isEmpty()) {
                sp.addEffect(new MobEffectInstance(ModEffects.LEGACY, 600));
                sp.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 600));
                ModEffects.thaw(sp);
                sp.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, .85F, 1.2F);
                sp.sendOverlayMessage(Component.translatable("effect.jixue.snow_blessing"));
            } else
                altar.reportRecord(sp);
        }
        return InteractionResult.SUCCESS;
    }
}
