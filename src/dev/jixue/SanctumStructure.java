package dev.jixue;

import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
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

final class SanctumStructure extends Structure {
    private static final MapCodec<SanctumStructure> CODEC = simpleCodec(SanctumStructure::new);
    private static final StructureType<SanctumStructure> TYPE = () -> CODEC;
    private static final StructurePieceType PIECE = (context, tag) -> new Terrace(tag);

    static void bootstrap() {
        var id = Jixue.id("cloudsea_sanctum");
        Registry.register(BuiltInRegistries.STRUCTURE_TYPE, id, TYPE);
        Registry.register(BuiltInRegistries.STRUCTURE_PIECE, id, PIECE);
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
        if (!BossConfig.get().sanctumGeneration || !context.couldValidBiomeExistOnTopOfChunkCenter())
            return Optional.empty();
        ChunkPos chunk = context.chunkPos();
        int y = context.chunkGenerator().getFirstFreeHeight(chunk.getMiddleBlockX(), chunk.getMiddleBlockZ(),
                Heightmap.Types.WORLD_SURFACE_WG, context.heightAccessor(), context.randomState());
        int floor = CloudseaSanctum.floorY(y, context.heightAccessor().getMaxY());
        if (floor < 0)
            return Optional.empty();
        return Optional.of(new GenerationStub(chunk.getMiddleBlockPosition(y),
                pieces -> pieces.addPiece(new Terrace(chunk.getMiddleBlockPosition(floor)))));
    }

    private static final class Terrace extends StructurePiece {
        private static final int EXTENT = 56, DEPTH = 8;

        Terrace(BlockPos center) {
            super(PIECE, 0, BoundingBox.fromCorners(center.offset(-EXTENT, -DEPTH, -EXTENT),
                    center.offset(EXTENT, 16, EXTENT)));
        }

        Terrace(CompoundTag tag) {
            super(PIECE, tag);
        }

        @Override
        protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
            // The saved bounds fully determine the terrace origin.
        }

        @Override
        public void postProcess(WorldGenLevel level, StructureManager manager, ChunkGenerator generator,
                RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos pivot) {
            var box = getBoundingBox();
            CloudseaSanctum.build(level, new BlockPos(box.getCenter().getX(), box.minY() + DEPTH,
                    box.getCenter().getZ()), clip);
        }
    }
}
