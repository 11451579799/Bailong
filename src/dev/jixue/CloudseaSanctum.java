package dev.jixue;

import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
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
    static final int TERRACE_RADIUS = 16;
    // The altar sits three blocks above the sampled surface.
    private static final int HEADROOM = 3 + RuinLayout.TOP;

    static final int TOWERS = 8, LIFT = 84, PAIR_GAP = 12;
    static final int RISE_END = RuinLayout.WHEEL_CLOSE + 12;

    static int delay(int tower) {
        return switch (tower & 3) {
        case 1 -> 0;
        case 3 -> PAIR_GAP;
        case 2 -> PAIR_GAP * 2;
        default -> PAIR_GAP * 3;
        };
    }

    static double radius(int tower) {
        return (tower & 1) == 0 ? 45 : 38;
    }

    private CloudseaSanctum() {
    }

    static int floorY(int surface, int maxY) {
        return surface < 68 || surface > maxY - HEADROOM ? -1 : Math.max(surface + 2, 86);
    }

    // Only remember actual sanctum altars, never standalone player-placed blocks.
    private static final java.util.Map<ServerLevel, java.util.Set<BlockPos>> known = new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerLevel, java.util.Set<BlockPos>> missed = new java.util.WeakHashMap<>();

    static void remember(ServerLevel level, BlockPos altar) {
        known.computeIfAbsent(level, k -> new java.util.HashSet<>()).add(altar.immutable());
    }

    record Bearing(String key, int degrees) {}

    static Bearing turn(double dx, double dz, float yaw) {
        double angle = Math.IEEEremainder(Math.toDegrees(Math.atan2(-dx, dz)) - yaw, 360);
        int degrees = (int) Math.round(Math.abs(angle));
        if (degrees <= 5)
            return new Bearing("nav.jixue.forward", degrees);
        if (degrees >= 170)
            return new Bearing("nav.jixue.back", degrees);
        return new Bearing(angle < 0 ? "nav.jixue.left" : "nav.jixue.right", degrees);
    }

    record Destination(BlockPos pos, boolean confirmed) {}

    static boolean needsRefresh(ServerLevel level, Destination dest) {
        BlockPos pos = dest.pos();
        if (!level.isLoaded(pos))
            return false;
        if (dest.confirmed())
            return !level.getBlockState(pos).is(ModBlocks.FROST_ALTAR);
        // Loaded altars may not have had their first block entity tick yet.
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null)
            return false;
        for (BlockPos block : chunk.getBlockEntitiesPos()) {
            if (block.getX() == pos.getX() && block.getZ() == pos.getZ()
                    && level.getBlockState(block).is(ModBlocks.FROST_ALTAR)) {
                remember(level, block);
                return true;
            }
        }
        missed.computeIfAbsent(level, k -> new java.util.HashSet<>()).add(pos.atY(0));
        return true;
    }

    static Optional<Destination> locateNearest(ServerLevel level, BlockPos origin) {
        if (level.dimension() != ServerLevel.OVERWORLD)
            return Optional.empty();
        var sites = known.computeIfAbsent(level, k -> new java.util.HashSet<>());
        sites.removeIf(p -> level.isLoaded(p) && !level.getBlockState(p).is(ModBlocks.FROST_ALTAR));
        java.util.function.ToDoubleFunction<BlockPos> distance = p ->
                Math.hypot(p.getX() - origin.getX(), p.getZ() - origin.getZ());
        var nearest = java.util.Comparator.comparingDouble(distance);
        BlockPos best = sites.stream().min(nearest).orElse(null);
        double limit = best == null ? Double.POSITIVE_INFINITY : distance.applyAsDouble(best);
        var fallback = Optional.ofNullable(best).map(p -> new Destination(p, true));
        if (!BossConfig.get().sanctumGeneration || limit < 64)
            return fallback;

        var key = ResourceKey.create(Registries.STRUCTURE, Jixue.id("cloudsea_sanctum"));
        var structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(key);
        if (structure.isEmpty())
            return fallback;
        var chunks = level.getChunkSource();
        var hit = chunks.getGenerator().findNearestMapStructure(level, HolderSet.direct(structure.get()), origin, 8, false);
        if (hit == null)
            return fallback;
        BlockPos p = hit.getFirst().atY(0);
        if (distance.applyAsDouble(p) < limit && level.getWorldBorder().isWithinBounds(p)
                && !missed.getOrDefault(level, java.util.Set.of()).contains(p)) {
            int y = chunks.getGenerator().getFirstFreeHeight(p.getX(), p.getZ(), Heightmap.Types.WORLD_SURFACE_WG,
                    level, chunks.randomState());
            return Optional.of(new Destination(p.atY(Math.max(y + 3, 87)), false));
        }
        return fallback;
    }

    // Relative to the altar block. A slam may crack the pavement, never the course beneath it.
    static boolean loadBearing(int dx, int dy, int dz, boolean impact) {
        int major = Math.max(Math.abs(dx), Math.abs(dz));
        int minor = Math.min(Math.abs(dx), Math.abs(dz));
        if (major > TERRACE_RADIUS || major + minor / 2 > TERRACE_RADIUS + 4
                || dx * dx + dz * dz > (TERRACE_RADIUS + 1) * (TERRACE_RADIUS + 1))
            return false;
        if (dy == -2)
            return true;
        if (dy == -1)
            return !impact || minor == 0 || major >= TERRACE_RADIUS - 1;
        return dy == 0 && major == 11 && minor == 0;
    }

    /** Builds the octagonal Eastern Cloudsea Sanctum centered at {@code center} (floor level). */
    public static void build(ServerLevel level, BlockPos center) {
        build(level, center, null);
        remember(level, center.above());
    }

    // Vanilla processes a structure once per intersecting chunk, possibly on different workers.
    record Placement(WorldGenLevel world, BoundingBox clip) {
        boolean contains(BlockPos pos) {
            return clip == null || clip.isInside(pos);
        }

        void setBlock(BlockPos pos, BlockState state, int flags) {
            if (contains(pos))
                world.setBlock(pos, state, flags);
        }
    }

    static ItemStack chronicle() {
        var pages = java.util.stream.IntStream.rangeClosed(1, 5)
                .mapToObj(i -> Filterable.<Component>passThrough(Component.translatable("book.jixue.page." + i))).toList();
        var title = Component.translatable("book.jixue.title");
        var book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(title.getString()),
                Component.translatable("book.jixue.author").getString(), 0, pages, true));
        book.set(DataComponents.CUSTOM_NAME, title);
        return book;
    }

    static void build(WorldGenLevel world, BlockPos center, BoundingBox clip) {
        Placement level = new Placement(world, clip);
        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockState slate = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState tiles = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState jade = Blocks.COPPER_BLOCK.waxed().oxidized().defaultBlockState();
        BlockState bronze = Blocks.CUT_COPPER.waxed().exposed().defaultBlockState();
        BlockState marble = Blocks.SMOOTH_QUARTZ.defaultBlockState();
        BlockState pillar = Blocks.QUARTZ_PILLAR.defaultBlockState();
        BlockState lantern = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState cap = Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState();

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
                    if (level.contains(p) && world.isInsideBuildHeight(p.getY()) && !world.getBlockState(p).isAir())
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                }

                // Four hooked jade clouds surround the moon. Reserve the straight runs for real
                // tether anchors; the bronze inlay beyond each anchor leads out to its bridge seal.
                int major = Math.max(ax, az), minor = Math.min(ax, az);
                int edge = Math.max(major, (major + minor + 8) / 2);
                boolean channel = minor == 0 && major >= 3 && major <= 11;
                boolean cloud = major + minor == 12 && minor >= 3
                        || major == 8 && minor == 2 || major == 9 && minor == 2;
                BlockState top = channel ? (major == 6 || major == 10 ? lantern : jade)
                        : minor == 0 && major > 11 ? bronze
                        : edge >= 16 ? tiles : edge == 15 ? slate
                        : r2 <= 6 ? jade : r2 <= 19 ? marble : r2 <= 28 ? bronze
                        : cloud ? jade : major == 7 && minor == 3 ? bronze
                        : r2 >= 115 && r2 < 139 ? marble
                        : r2 >= 139 && r2 < 164 && (minor == 1 || major - minor <= 1) ? bronze
                        : r2 < 115 ? tiles : slate;
                level.setBlock(p.set(cx + dx, cy, cz + dz), top, 2);

                // Tapered icicle-deepslate underside
                int depth = Math.max(1, (int) ((TERRACE_RADIUS - Math.sqrt(r2)) * 0.45) + 1);
                for (int dy = 1; dy <= depth; dy++) {
                    BlockState under = dy == depth ? Blocks.PACKED_ICE.defaultBlockState() : tiles;
                    level.setBlock(p.set(cx + dx, cy - dy, cz + dz), under, 2);
                }
            }
        }

        level.setBlock(center.above(), ModBlocks.FROST_ALTAR.defaultBlockState(), 3);
        if (level.contains(center.above()) && world.getBlockEntity(center.above()) instanceof ModBlocks.AltarEntity altar)
            altar.markSanctum();
        // Low altar shoulders and staggered perimeter parapets leave the running lanes clear.
        for (int hand : new int[]{-1, 1}) {
            for (int side : new int[]{-1, 1}) {
                level.setBlock(center.offset(2 * hand, 1, 2 * side),
                        Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState(), 2);
                for (int i = 4; i <= 8; i++) {
                    int sideLen = i == 8 ? 14 : 15;
                    level.setBlock(center.offset(sideLen * hand, 1, i * side), cap, 2);
                    level.setBlock(center.offset(i * side, 1, sideLen * hand), cap, 2);
                }
                // Four eroded, stepped watchtowers on the diagonals.
                BlockPos foot = center.offset(10 * hand, 0, 10 * side);
                int height = hand == side ? 7 : 4;
                for (int y = 1; y <= height; y++)
                    level.setBlock(foot.above(y), y == height ? lantern : y == height - 1 ? bronze
                            : y == 1 ? tiles : pillar, 2);
                for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    level.setBlock(foot.relative(dir).above(), slate, 2);
                    level.setBlock(foot.relative(dir).above(2), cap, 2);
                    level.setBlock(foot.relative(dir).above(height + 1), cap, 2);
                    if (height > 4)
                        level.setBlock(foot.relative(dir).above(height - 1),
                                Blocks.DARK_PRISMARINE_SLAB.defaultBlockState(), 2);
                }
                level.setBlock(foot.above(height + 1), tiles, 2);
                level.setBlock(foot.above(height + 2), jade, 2);
                level.setBlock(foot.above(height + 3), Blocks.LIGHTNING_ROD.waxed().exposed().defaultBlockState(), 3);
            }
        }
        for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos foot = center.relative(dir, 11);
            level.setBlock(foot.above(), Blocks.CHISELED_QUARTZ_BLOCK.defaultBlockState(), 2);
            level.setBlock(foot.above(2), ModBlocks.STORM_PYLON.defaultBlockState(), 3);
            for (int side : new int[]{-1, 1})
                level.setBlock(foot.relative(dir.getClockWise(), side).above(), cap, 2);
        }
        // Deep eaves, split corbels, a bronze lattice and a raised central seal.
        BlockState eave = Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState();
        BlockState grate = Blocks.COPPER_GRATE.waxed().oxidized().defaultBlockState();
        BlockState hanging = Blocks.LANTERN.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HANGING, true);
        for (int side : new int[]{-1, 1}) {
            BlockPos foot = center.offset(side * 4, 0, 14);
            for (int y = 1; y <= 7; y++)
                level.setBlock(foot.above(y), y == 1 ? tiles : y == 2 || y == 6 ? bronze : y == 7 ? jade : pillar, 2);
            for (int z : new int[]{-1, 1}) {
                level.setBlock(foot.offset(0, 1, z), slate, 2);
                level.setBlock(foot.offset(0, 2, z), cap, 2);
                level.setBlock(foot.offset(0, 6, z), jade, 2);
                for (int j = -1; j <= 1; j++)
                    level.setBlock(foot.offset(j, 7, z), j == 0 ? bronze : Blocks.DARK_PRISMARINE.defaultBlockState(), 2);
                level.setBlock(center.offset(0, 7, 14 + z), Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState(), 2);
                level.setBlock(center.offset(0, 6, 14 + z), bronze, 2);
            }
            level.setBlock(foot.offset(side, 6, 0), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 2);
            level.setBlock(foot.offset(side, 7, 0), tiles, 2);
            level.setBlock(foot.offset(2 * side, 8, 0), bronze, 2);
            for (int y = 7; y >= 6; y--)
                level.setBlock(foot.offset(2 * side, y, 0), Blocks.COPPER_CHAIN.waxed().exposed().defaultBlockState(), 2);
            level.setBlock(foot.offset(2 * side, 5, 0), hanging, 3);
        }
        for (int x = -7; x <= 7; x++) {
            int ax = Math.abs(x);
            int h = ax >= 6 ? 10 : 9;
            if (ax < 4) {
                level.setBlock(center.offset(x, 6, 14), x == 0 ? lantern : tiles, 2);
                level.setBlock(center.offset(x, 7, 14), x == 0 ? bronze : grate, 2);
            }
            level.setBlock(center.offset(x, h - 1, 14), jade, 2);
            level.setBlock(center.offset(x, h, 14), tiles, 2);
            for (int z : new int[]{-1, 1}) {
                level.setBlock(center.offset(x, h - 1, 14 + z), Blocks.DARK_PRISMARINE.defaultBlockState(), 2);
                if (z < 0 || ax <= 5)
                    level.setBlock(center.offset(x, h - 1, 14 + z * 2), eave, 2);
                level.setBlock(center.offset(x, h, 14 + z), cap, 2);
            }
            // Shallow concave ridge with hooked copper finials at both ends.
            level.setBlock(center.offset(x, h + 1, 14), ax == 7 || x == 0 ? bronze : jade, 2);
            if (ax == 7) {
                int end = Integer.signum(x) * 8;
                level.setBlock(center.offset(end, h + 1, 14), bronze, 2);
                level.setBlock(center.offset(end, h + 2, 14), jade, 2);
                level.setBlock(center.offset(end, h + 3, 14), cap, 2);
            } else if (x == 0) {
                level.setBlock(center.offset(x, h + 2, 14), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 2);
                level.setBlock(center.offset(x, h + 3, 14), eave, 2);
            } else
                level.setBlock(center.offset(x, h + 2, 14), Blocks.SNOW.defaultBlockState(), 3);
        }

        // Snow on the quiet rim only. Recessed entrance steps preserve both sight lines to the seal.
        for (int hand : new int[]{-1, 1}) {
            for (int i = 4; i <= 7; i++) {
                level.setBlock(center.offset(14 * hand, 1, i), Blocks.SNOW.defaultBlockState(), 3);
                level.setBlock(center.offset(i * hand, 1, 13), Blocks.SNOW.defaultBlockState(), 3);
                level.setBlock(center.offset(i * hand, 1, -14), Blocks.SNOW.defaultBlockState(), 3);
            }
            for (int z : new int[]{-14, 14}) {
                BlockPos plinth = center.offset(4 * hand, 1, z);
                level.setBlock(plinth.offset(0, 0, z > 0 ? -1 : 1), cap, 2);
                if (z < 0) {
                    level.setBlock(plinth, tiles, 2);
                    level.setBlock(plinth.above(), lantern, 2);
                    level.setBlock(plinth.above(2), cap, 2);
                }
            }
        }
        for (int x = -3; x <= 3; x++) {
            level.setBlock(center.offset(x, 0, -15), marble, 2);
            level.setBlock(center.offset(x, 0, -16), tiles, 2);
            level.setBlock(center.offset(x, 0, -17), cap, 2);
        }

        // 5. Pre-battle supply chest with lore & starter materials at north rim
        BlockPos chestPos = new BlockPos(cx, cy + 1, cz - 14);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        if (level.contains(chestPos) && world.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(2, chronicle());
            chest.setItem(6, new ItemStack(ModItems.FROST_TEMPLATE));
            chest.setItem(4, new ItemStack(ModItems.SEAL, 1));
            chest.setItem(11, new ItemStack(Items.GOLDEN_APPLE, 2));
            chest.setItem(13, new ItemStack(Items.SHIELD, 1));
            chest.setItem(15, new ItemStack(Items.AMETHYST_SHARD, 6));
            chest.setItem(22, new ItemStack(Items.SNOW_BLOCK, 8));
        }
        FrostPass.build(level, center);
    }
}
