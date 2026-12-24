package dev.jixue;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Procedural Eastern sky-terrace landmark: "Cloudsea Sanctum" (云海霜天台).
 * Generates cleanly atop snowy mountain peaks & ice biomes with a central Frost Altar,
 * 4 cardinal Storm Pylons (ready for Locking Lightning Tether play), and a pre-battle cache.
 */
public final class CloudseaSanctum {
    static final int REGION_CHUNKS = 36;
    static final int TERRACE_RADIUS = 16;

    private CloudseaSanctum() {
    }

    /** Deterministic sanctum center chunk inside a 36x36-chunk region (pure math, testable offline). */
    static long sanctumChunk(long seed, int regionX, int regionZ) {
        long h = seed ^ (regionX * 341873128712L) ^ (regionZ * 132897987541L) ^ 0x4A49585545L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h ^= (h >>> 31);
        int localX = 6 + (int) Math.floorMod(h, REGION_CHUNKS - 12);
        int localZ = 6 + (int) Math.floorMod(h >>> 16, REGION_CHUNKS - 12);
        int cx = regionX * REGION_CHUNKS + localX;
        int cz = regionZ * REGION_CHUNKS + localZ;
        return (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
    }

    static int chunkX(long packed) {
        return (int) (packed >> 32);
    }

    static int chunkZ(long packed) {
        return (int) packed;
    }

    static boolean isColdSanctumBiome(Holder<Biome> biome) {
        return biome.is(Biomes.FROZEN_PEAKS) || biome.is(Biomes.JAGGED_PEAKS) || biome.is(Biomes.SNOWY_SLOPES)
                || biome.is(Biomes.ICE_SPIKES) || biome.is(Biomes.SNOWY_PLAINS) || biome.is(Biomes.GROVE)
                || biome.is(BiomeTags.IS_MOUNTAIN);
    }

    /** Called when a chunk finishes generating; builds the Cloudsea Sanctum if this chunk is its region anchor. */
    static void maybeGenerate(ServerLevel level, int cx, int cz) {
        if (!BossConfig.get().sanctumGeneration || level.dimension() != ServerLevel.OVERWORLD)
            return;
        int rx = Math.floorDiv(cx, REGION_CHUNKS);
        int rz = Math.floorDiv(cz, REGION_CHUNKS);
        long anchor = sanctumChunk(level.getSeed(), rx, rz);
        if (chunkX(anchor) != cx || chunkZ(anchor) != cz)
            return;
        int wx = (cx << 4) + 8;
        int wz = (cz << 4) + 8;
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
        if (surfaceY < 68 || surfaceY > level.getMaxY() - 36)
            return;
        BlockPos probe = new BlockPos(wx, surfaceY, wz);
        if (!isColdSanctumBiome(level.getBiome(probe)))
            return;
        build(level, new BlockPos(wx, Math.max(surfaceY + 2, 86), wz));
    }

    /** Locates the nearest candidate Cloudsea Sanctum anchor within ~1600 blocks for the Astrolabe. */
    public static Optional<BlockPos> locateNearest(ServerLevel level, BlockPos origin) {
        int baseRx = Math.floorDiv(origin.getX() >> 4, REGION_CHUNKS);
        int baseRz = Math.floorDiv(origin.getZ() >> 4, REGION_CHUNKS);
        BlockPos best = null;
        double bestDistSq = Double.POSITIVE_INFINITY;
        for (int drx = -2; drx <= 2; drx++) {
            for (int drz = -2; drz <= 2; drz++) {
                long anchor = sanctumChunk(level.getSeed(), baseRx + drx, baseRz + drz);
                int wx = (chunkX(anchor) << 4) + 8;
                int wz = (chunkZ(anchor) << 4) + 8;
                double d2 = origin.distToCenterSqr(wx + 0.5, origin.getY(), wz + 0.5);
                if (d2 >= bestDistSq)
                    continue;
                Holder<Biome> biome = level.getUncachedBiome(wx >> 2, 110 >> 2, wz >> 2);
                if (isColdSanctumBiome(biome)) {
                    bestDistSq = d2;
                    best = new BlockPos(wx, 110, wz);
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** Builds the octagonal Eastern Cloudsea Sanctum centered at {@code center} (floor level). */
    public static void build(ServerLevel level, BlockPos center) {
        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockState slate = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState tiles = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState ice = Blocks.PACKED_ICE.defaultBlockState();
        BlockState blueIce = Blocks.BLUE_ICE.defaultBlockState();
        BlockState quartz = Blocks.QUARTZ_PILLAR.defaultBlockState();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState snow = Blocks.SNOW_BLOCK.defaultBlockState();

        // 1. Octagonal terrace floor + open airspace clearance + tapered underside foundation
        for (int dx = -TERRACE_RADIUS; dx <= TERRACE_RADIUS; dx++) {
            for (int dz = -TERRACE_RADIUS; dz <= TERRACE_RADIUS; dz++) {
                int ax = Math.abs(dx), az = Math.abs(dz);
                int oct = Math.max(ax, az) + Math.min(ax, az) / 2;
                if (oct > TERRACE_RADIUS + 4)
                    continue;
                int r2 = dx * dx + dz * dz;
                if (r2 > (TERRACE_RADIUS + 1) * (TERRACE_RADIUS + 1))
                    continue;

                // Clear sky dome above terrace for unobstructed aerial dragon combat
                for (int dy = 1; dy <= 16; dy++) {
                    p.set(cx + dx, cy + dy, cz + dz);
                    if (level.isInsideBuildHeight(p.getY()) && !level.getBlockState(p).isAir())
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                }

                // Celestial astrolabe floor inlay
                boolean rim = r2 >= (TERRACE_RADIUS - 1) * (TERRACE_RADIUS - 1);
                boolean ring = Math.abs(Math.sqrt(r2) - 8.5) < 0.65;
                boolean axisLine = (ax == 0 || az == 0 || ax == az) && r2 >= 9 && r2 <= 169;
                BlockState top = rim ? slate
                        : (ax == 0 && az == 0) ? lantern
                                : ring ? blueIce
                                        : axisLine ? ice
                                                : ((dx + dz) & 1) == 0 ? tiles : slate;
                level.setBlock(p.set(cx + dx, cy, cz + dz), top, 2);

                // Tapered icicle-deepslate underside
                int depth = Math.max(1, (int) ((TERRACE_RADIUS - Math.sqrt(r2)) * 0.45) + 1);
                for (int dy = 1; dy <= depth; dy++) {
                    BlockState under = dy == depth ? ice : tiles;
                    level.setBlock(p.set(cx + dx, cy - dy, cz + dz), under, 2);
                }
            }
        }

        // 2. Central elevated Frost Altar dais
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 2) {
                    level.setBlock(p.set(cx + dx, cy, cz + dz),
                            (dx == 0 && dz == 0) ? blueIce : snow, 2);
                }
            }
        }
        level.setBlock(new BlockPos(cx, cy + 1, cz), ModBlocks.FROST_ALTAR.defaultBlockState(), 3);

        // 3. Four cardinal Storm Pylons (distance 11) — immediately usable for Locking Lightning Tethers!
        int[][] cardinals = { { 11, 0 }, { -11, 0 }, { 0, 11 }, { 0, -11 } };
        for (int[] c : cardinals) {
            int px = cx + c[0], pz = cz + c[1];
            level.setBlock(new BlockPos(px, cy + 1, pz), quartz, 2);
            level.setBlock(new BlockPos(px, cy + 2, pz), ModBlocks.STORM_PYLON.defaultBlockState(), 3);
            // Flanking low lantern plinths
            int sx = c[0] == 0 ? 1 : 0, sz = c[1] == 0 ? 1 : 0;
            level.setBlock(new BlockPos(px + sx, cy + 1, pz + sz), ice, 2);
            level.setBlock(new BlockPos(px - sx, cy + 1, pz - sz), ice, 2);
        }

        // 4. Four diagonal decorative frost-jade lantern pillars on the outer perimeter
        int[][] diags = { { 10, 10 }, { -10, 10 }, { 10, -10 }, { -10, -10 } };
        for (int[] d : diags) {
            int px = cx + d[0], pz = cz + d[1];
            level.setBlock(new BlockPos(px, cy + 1, pz), slate, 2);
            level.setBlock(new BlockPos(px, cy + 2, pz), quartz, 2);
            level.setBlock(new BlockPos(px, cy + 3, pz), lantern, 2);
            level.setBlock(new BlockPos(px, cy + 4, pz), Blocks.BLUE_ICE.defaultBlockState(), 2);
        }

        // 5. Pre-battle supply chest with lore & starter materials at north rim
        BlockPos chestPos = new BlockPos(cx, cy + 1, cz - 14);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(4, new ItemStack(ModItems.SEAL, 1));
            chest.setItem(11, new ItemStack(Items.GOLDEN_APPLE, 2));
            chest.setItem(13, new ItemStack(Items.SHIELD, 1));
            chest.setItem(15, new ItemStack(Items.AMETHYST_SHARD, 6));
            chest.setItem(22, new ItemStack(Items.SNOW_BLOCK, 8));
        }
    }
}
