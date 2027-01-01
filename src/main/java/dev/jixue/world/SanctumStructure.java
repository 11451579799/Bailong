package dev.jixue.world;

import com.mojang.serialization.MapCodec;
import dev.jixue.Jixue;
import dev.jixue.config.BossConfig;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.neoforge.registries.RegisterEvent;

public final class SanctumStructure extends Structure {
    private static final MapCodec<SanctumStructure> CODEC = simpleCodec(SanctumStructure::new);
    private static final StructureType<SanctumStructure> TYPE = () -> CODEC;
    private static final StructurePieceType PIECE = (context, tag) -> new Terrace(tag);

    public static void register(RegisterEvent event) {
        var id = Jixue.id("cloudsea_sanctum");
        event.register(Registries.STRUCTURE_TYPE, id, () -> TYPE);
        event.register(Registries.STRUCTURE_PIECE, id, () -> PIECE);
    }

    private SanctumStructure(StructureSettings settings) {
        super(settings);
    }

    @Override
    public StructureType<?> type() {
        return TYPE;
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        if (!BossConfig.get().sanctumGeneration() || !context.couldValidBiomeExistOnTopOfChunkCenter())
            return Optional.empty();
        ChunkPos chunk = context.chunkPos();
        int y = context.chunkGenerator().getFirstFreeHeight(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ(),
                Heightmap.Types.WORLD_SURFACE_WG, context.heightAccessor(), context.randomState());
        int floor = CloudseaSanctum.floorY(y, context.heightAccessor().getMaxY());
        if (floor < 0)
            return Optional.empty();
        // Sample terrain before vegetation. Reject water, cliffs and deep ravines instead of cutting a cylinder.
        var center = chunk.getMiddleBlockPosition(floor);
        for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var edge = center.relative(dir, 12);
            int h = ground(context, edge);
            if (h < context.chunkGenerator().getSeaLevel() || Math.abs(h - y) > 6)
                return Optional.empty();
        }
        int gate = ground(context, center.offset(FrostPass.GATE_X, 0, FrostPass.GATE_Z));
        if (gate < context.chunkGenerator().getSeaLevel() || Math.abs(gate - y) > 14)
            return Optional.empty();
        return Optional.of(new GenerationStub(chunk.getMiddleBlockPosition(y),
                pieces -> pieces.addPiece(new Terrace(center, gate - 1))));
    }

    private static int ground(GenerationContext context, BlockPos p) {
        return context.chunkGenerator().getFirstFreeHeight(p.getX(), p.getZ(), Heightmap.Types.OCEAN_FLOOR_WG,
                context.heightAccessor(), context.randomState());
    }

    private static final class Terrace extends StructurePiece {
        private static final int DEPTH = 26;
        private final int floor, gate;

        Terrace(BlockPos center, int gate) {
            super(PIECE, 0, BoundingBox.fromCorners(center.offset(-25, -DEPTH, -25),
                    center.offset(25, 42, 54)));
            floor = center.getY();
            this.gate = gate;
        }

        Terrace(CompoundTag tag) {
            super(PIECE, tag);
            floor = tag.getIntOr("Floor", getBoundingBox().minY() + 8);
            gate = tag.getIntOr("Gate", floor - 6);
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
            tag.putInt("Floor", floor);
            tag.putInt("Gate", gate);
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator,
                RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos pivot) {
            var box = getBoundingBox();
            CloudseaSanctum.build(level, new BlockPos(box.getCenter().getX(), floor,
                    box.minZ() + box.getXSpan() / 2), clip, gate);
        }
    }
}
