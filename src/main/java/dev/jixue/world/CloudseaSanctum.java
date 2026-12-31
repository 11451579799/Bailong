package dev.jixue.world;

import dev.jixue.Jixue;
import dev.jixue.config.BossConfig;
import dev.jixue.content.ModItems;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Bamboo grove ruins. Keep the registered name and the four original tether sockets for existing worlds. */
public final class CloudseaSanctum {
    static final int TERRACE_RADIUS = 16;
    private static final int HEADROOM = 2 + RuinLayout.TOP;

    public static final int TOWERS = 8, LIFT = 84, PAIR_GAP = 12;
    static final int RISE_END = RuinLayout.WHEEL_CLOSE + 12;

    public static int delay(int tower) {
        return switch (tower & 3) {
        case 1 -> 0;
        case 3 -> PAIR_GAP;
        case 2 -> PAIR_GAP * 2;
        default -> PAIR_GAP * 3;
        };
    }

    public static double radius(int tower) {
        return (tower & 1) == 0 ? 45 : 38;
    }

    private CloudseaSanctum() {
    }

    static int floorY(int surface, int maxY) {
        return surface < 64 || surface > maxY - HEADROOM ? -1 : surface + 1;
    }

    // Only remember actual sanctum altars, never standalone player-placed blocks.
    private static final java.util.Map<ServerLevel, java.util.Set<BlockPos>> known = new java.util.WeakHashMap<>();
    private static final java.util.Map<ServerLevel, java.util.Set<BlockPos>> missed = new java.util.WeakHashMap<>();

    static void remember(ServerLevel level, BlockPos altar) {
        known.computeIfAbsent(level, k -> new java.util.HashSet<>()).add(altar.immutable());
    }

    public record Bearing(String key, int degrees) {}

    public static Bearing turn(double dx, double dz, float yaw) {
        double angle = Math.IEEEremainder(Math.toDegrees(Math.atan2(-dx, dz)) - yaw, 360);
        int degrees = (int) Math.round(Math.abs(angle));
        if (degrees <= 5)
            return new Bearing("nav.jixue.forward", degrees);
        if (degrees >= 170)
            return new Bearing("nav.jixue.back", degrees);
        return new Bearing(angle < 0 ? "nav.jixue.left" : "nav.jixue.right", degrees);
    }

    public record Destination(BlockPos pos, boolean confirmed) {}

    public static boolean needsRefresh(ServerLevel level, Destination dest) {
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

    public static Optional<Destination> locateNearest(ServerLevel level, BlockPos origin) {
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
        if (!BossConfig.get().sanctumGeneration() || limit < 64)
            return fallback;

        var key = ResourceKey.create(Registries.STRUCTURE, Jixue.id("cloudsea_sanctum"));
        var structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(key);
        if (structure.isEmpty())
            return fallback;
        var chunks = level.getChunkSource();
        var hit = chunks.getGenerator().findNearestMapStructure(level, HolderSet.direct(structure.get()), origin, 16, false);
        if (hit == null)
            return fallback;
        BlockPos p = hit.getFirst().atY(0);
        if (distance.applyAsDouble(p) < limit && level.getWorldBorder().isWithinBounds(p)
                && !missed.getOrDefault(level, java.util.Set.of()).contains(p)) {
            int y = chunks.getGenerator().getFirstFreeHeight(p.getX(), p.getZ(), Heightmap.Types.WORLD_SURFACE_WG,
                    level, chunks.randomState());
            return Optional.of(new Destination(p.atY(y + 2), false));
        }
        return fallback;
    }

    // Relative to the altar block. A slam may crack the pavement, never the course beneath it.
    public static boolean loadBearing(int dx, int dy, int dz, boolean impact) {
        int major = Math.max(Math.abs(dx), Math.abs(dz));
        int minor = Math.min(Math.abs(dx), Math.abs(dz));
        if (major > TERRACE_RADIUS || major + minor / 2 > TERRACE_RADIUS + 4
                || dx * dx + dz * dz > (TERRACE_RADIUS + 1) * (TERRACE_RADIUS + 1))
            return false;
        if (dy == -2 || dy == -3 || dy == -4)
            return true;
        if (dy == -1)
            return !impact || minor == 0 || major >= TERRACE_RADIUS - 1;
        return dy == 0 && major == 11 && minor == 0;
    }

    // Manual builds use the terrain under the crosshair direction. Keep elevated test stages usable.
    public static BlockPos anchor(ServerLevel level, BlockPos target) {
        int ground = BambooGrove.ground(level, target, false);
        if (level.getChunkSource().getGenerator() instanceof net.minecraft.world.level.levelgen.FlatLevelSource
                && target.getY() > ground)
            return target;
        return target.atY(Math.clamp(ground + 2, level.getMinY() + 8, level.getMaxY() - RuinLayout.TOP - 1));
    }

    public static void build(ServerLevel level, BlockPos center) {
        BlockPos gate = center.offset(FrostPass.GATE_X, 0, FrostPass.GATE_Z);
        int ground = BambooGrove.ground(level, gate, false);
        build(level, center, null, level.getChunkSource().getGenerator() instanceof net.minecraft.world.level.levelgen.FlatLevelSource
                ? center.getY() - 6 : ground);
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

    static void build(WorldGenLevel world, BlockPos center, BoundingBox clip, int gateY) {
        Placement level = new Placement(world, clip);
        BambooGrove.build(level, center);
        FrostPass.build(level, center, gateY);
        level.setBlock(center.above(), ModBlocks.FROST_ALTAR.defaultBlockState(), 3);
        if (level.contains(center.above()) && world.getBlockEntity(center.above()) instanceof AltarEntity altar)
            altar.markSanctum(clip != null);
        BlockPos chestPos = center.north(14).above();
        // Introduce the same translucent ice and cutout as the fracture ridges
        // while approaching the shrine, before the first combat terrain pass.
        for (int side = -1; side <= 1; side += 2) {
            BlockPos plinth = chestPos.offset(side * 2, 0, 0);
            level.setBlock(plinth, Blocks.PACKED_ICE.defaultBlockState(), 2);
            level.setBlock(plinth.above(), Blocks.ICE_CRYSTAL.defaultBlockState(), 2);
            level.setBlock(plinth.offset(side, 0, 0), Blocks.BRITTLE_ICE.defaultBlockState(), 2);
        }
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING,
                net.minecraft.core.Direction.SOUTH), 3);
        if (level.contains(chestPos) && world.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(2, chronicle());
            chest.setItem(6, new ItemStack(ModItems.FROST_TEMPLATE));
            chest.setItem(4, new ItemStack(ModItems.SEAL, 1));
            chest.setItem(11, new ItemStack(Items.GOLDEN_APPLE, 2));
            chest.setItem(13, new ItemStack(Items.SHIELD, 1));
            chest.setItem(15, new ItemStack(Items.AMETHYST_SHARD, 6));
            chest.setItem(22, new ItemStack(Items.SNOW_BLOCK, 8));
        }
    }
}
