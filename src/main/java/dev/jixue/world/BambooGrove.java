package dev.jixue.world;

import dev.jixue.world.CloudseaSanctum.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BambooLeaves;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.Heightmap;
import static java.lang.Math.*;
import static net.minecraft.world.level.block.Blocks.*;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

/** All decisions are per column, independent of chunk order. The floor datum is the top altar course. */
final class BambooGrove {
    private final Placement site;
    private final BlockPos origin;
    private final int salt;

    private BambooGrove(Placement site, BlockPos origin) {
        this.site = site;
        this.origin = origin;
        salt = origin.getX() * 1597334677 ^ origin.getZ() * 381201581;
    }

    static void build(Placement site, BlockPos center) {
        var grove = new BambooGrove(site, center);
        int left = -24, right = 24, near = -24, far = 24;
        if (site.clip() != null) {
            left = max(left, site.clip().minX() - center.getX());
            right = min(right, site.clip().maxX() - center.getX());
            near = max(near, site.clip().minZ() - center.getZ());
            far = min(far, site.clip().maxZ() - center.getZ());
        }
        if (left > right || near > far)
            return;
        for (int x = left; x <= right; x++)
            for (int z = near; z <= far; z++)
                grove.column(x, z);
        grove.moonGate();
        grove.steles();
        grove.cache();
    }

    // Do not use a leaf or bamboo canopy as the foundation height. During decoration
    // only query the current chunk, even if another worker is building the next column.
    static int ground(WorldGenLevel level, BlockPos p, boolean generating) {
        int top = level.getHeight(generating ? Heightmap.Types.WORLD_SURFACE_WG : Heightmap.Types.WORLD_SURFACE,
                p.getX(), p.getZ()) - 1;
        for (int y = top; y > level.getMinY(); y--) {
            var state = level.getBlockState(p.atY(y));
            if (!state.isAir() && !state.is(BlockTags.LEAVES) && !state.is(BlockTags.LOGS)
                    && !state.is(BAMBOO) && !state.is(BAMBOO_SAPLING) && !state.is(VINE)
                    && !state.is(MOSS_CARPET) && !state.is(SNOW) && !state.is(COCOA)
                    && (!state.canBeReplaced() || !state.getFluidState().isEmpty()))
                return y;
        }
        return level.getMinY();
    }

    static void grade(Placement site, BlockPos surface, int ground, Block top) {
        var world = site.world();
        // WORLD_SURFACE_WG stops at the terrain even after vegetation has been placed.
        // Above the local grade remove foliage and stems only, never shave the tops off overhangs.
        int y = surface.getY();
        for (int j = min(world.getMaxY(), max(ground, y) + 42); j > y; j--) {
            BlockPos p = surface.atY(j);
            var state = world.getBlockState(p);
            if (!state.isAir() && (j <= ground || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)
                    || state.is(BAMBOO) || state.is(BAMBOO_SAPLING) || state.is(VINE) || state.is(COCOA)
                    || state.is(MOSS_CARPET) || state.canBeReplaced()))
                site.setBlock(p, AIR.defaultBlockState(), 2);
        }
        int base = max(world.getMinY(), max(y - 18, min(ground, y - 3)));
        for (int j = base; j < y; j++)
            site.setBlock(surface.atY(j), (j == y - 1 && (top == GRASS_BLOCK || top == MOSS_BLOCK)
                    ? DIRT : j < y - 2 ? STONE : TUFF).defaultBlockState(), 2);
        site.setBlock(surface, top.defaultBlockState(), 2);
    }

    private int roll(int x, int z, int layer) {
        int n = salt ^ x * 0x1f1f1f1f ^ z * 0x45d9f3b ^ layer * 0x9e3779b9;
        n = (n ^ n >>> 16) * 0x7feb352d;
        n = (n ^ n >>> 15) * 0x846ca68b;
        return (n ^ n >>> 16) & 255;
    }

    private void put(int x, int y, int z, Block b) {
        put(x, y, z, b.defaultBlockState());
    }

    private void put(int x, int y, int z, BlockState state) {
        site.setBlock(origin.offset(x, y, z), state, 2);
    }

    private static Block rock(int n) {
        return n < 88 ? TUFF : n < 149 ? ANDESITE : n < 196 ? STONE : n < 228 ? MOSSY_COBBLESTONE : COBBLESTONE;
    }

    private static Block brick(int n) {
        return n < 72 ? MOSSY_STONE_BRICKS : n < 134 ? CRACKED_STONE_BRICKS : n < 190 ? STONE_BRICKS
                : n < 230 ? TUFF_BRICKS : POLISHED_TUFF;
    }

    // A broken octagon inscribed in two shallow steps. The axial sockets and bridge seals
    // must be reachable even where the surrounding jungle rises towards the hill.
    static int course(int x, int z) {
        int a = max(abs(x), abs(z)), b = min(abs(x), abs(z));
        if (a <= 3 && a + b <= 4)
            return 0;
        if (a <= 6 && a + b <= 9 || b <= 1 && a >= 10 && a <= 12)
            return -1;
        return -2;
    }

    private void column(int x, int z) {
        int ax = abs(x), az = abs(z), a = max(ax, az), b = min(ax, az);
        double r = hypot(x, z);
        double bank = sin(.51*x + .16*z) + .66*cos(.7*z - .21*x) + .45*sin(.82*x + .6*z);
        boolean lane = a >= 13 && a <= 23 && b <= (a <= 17 ? 2 : 1);
        boolean pad = abs(ax - 15) <= 1 && abs(az - 15) <= 1;
        double pathEdge = max(0, b - 1) + max(0, a - 22);
        if (r > 18 + bank && pathEdge >= 4 && !pad)
            return;
        BlockPos base = origin.offset(x, 0, z);
        int ground = ground(site.world(), base, site.clip() != null);
        int n = roll(x, z, 1), m = roll(x, z, 2), d = roll(x, z, 3);
        int h = course(x, z);
        // Never extend a flat causeway over a drop. Missing deck blocks will be supplied by
        // the rising court. On uphill approaches feather the cut out to both sides of the socket.
        int delta = ground - origin.getY();
        double mix = clamp((r - 9 + .64 * bank) / 8.5, 0, 1);
        if (a <= 12 && b <= 2 || ax <= 2 && z >= -14 && z <= -12)
            mix = 0;
        if (delta > h && a > 12)
            mix *= clamp(pathEdge / 4., 0, 1);
        if (delta < -18 && site.clip() == null)
            mix = 0; // Airborne command-built stages have no nearby hillside.
        if (delta < -18 && mix > .65 && !lane && !pad)
            return;
        h += (int)round(mix * (max(-18, delta) - h));
        if (lane && a <= 15)
            h = max(h, 11-a);
        boolean route = b <= 1 && a <= 15 || lane;
        boolean ring = a <= 8 && a + b <= 11;
        boolean wet = bank + (n - 128) / 140. > .22;
        boolean paved = ring || route && a < 18 && n > 35 * (a - 11) + 24*b;
        Block top = paved ? brick(n) : wet ? MOSS_BLOCK : m < 36 ? COARSE_DIRT : GRASS_BLOCK;
        if (a <= 3 && a + b <= 4) {
            top = a == 0 || a + b == 4 ? CHISELED_TUFF_BRICKS : a == 1 ? POLISHED_TUFF : brick(n);
            if (a == b && a == 2)
                top = DARK_PRISMARINE;
        } else if (a <= 6 && a + b <= 9) {
            if (a == 6 || a + b == 9)
                top = n < 62 ? MOSSY_STONE_BRICKS : TUFF_BRICKS;
            else if (a == b || a == 5 && b == 3)
                top = m < 185 ? DARK_PRISMARINE : MOSSY_STONE_BRICKS;
        } else if (ring) {
            if (wet && b > 1 || n < 28)
                top = MOSS_BLOCK;
            else if (a == 8 && m < 149)
                top = POLISHED_TUFF;
        }
        if (b == 0 && a > 0 && a <= 11)
            top = a == 3 || a == 6 || a == 10 ? ModBlocks.JADE_SEAL : m < 48 ? CHISELED_TUFF_BRICKS : DARK_PRISMARINE;
        if (pad) {
            h = delta < -18 ? -2 : delta;
            top = ax == 15 && az == 15 ? ModBlocks.WIND_EYE : ax == 15 || az == 15 ? CHISELED_TUFF_BRICKS : brick(n);
        }
        // Weathering comes in contiguous patches. Let a few spurs bury the diagonal courses.
        double crag = max(max(mound(x,z,-7,-8,4.4,4,3.7), mound(x,z,7,-6,4,4.7,3.2)),
                max(mound(x,z,-9,6,4.1,3.9,2.8), mound(x,z,8,9,4.9,3.6,2.2)));
        crag = max(crag, max(mound(x,z,-5,10,2.2,3.4,2.3), mound(x,z,5,-12,3.1,4,2.4)));
        int raise = b <= 2 || pad ? 0 : (int) floor(max(0, crag + .42*bank + m/310.));
        // The broken eastern arc rests on a continuous spur.
        if (z == -5 && x >= 5 && x <= 8) {
            h = -2;
            raise = 2;
        }
        if (raise > 0) {
            h += raise;
            top = wet && n < 174 ? MOSS_BLOCK : rock(d);
        }
        grade(site, base.above(h), ground, top);
        if (pad || lane && b == 0 || a == 0)
            return;
        if (raise == 0 && b <= 1 && (a == 4 || a == 7 || a == 9)) {
            var toward = ax > az ? x < 0 ? Direction.EAST : Direction.WEST : z < 0 ? Direction.SOUTH : Direction.NORTH;
            if (a == 9)
                toward = toward.getOpposite();
            put(x, h + 1, z, (n < 135 ? MOSSY_STONE_BRICK_STAIRS : TUFF_BRICK_STAIRS)
                    .defaultBlockState().setValue(HORIZONTAL_FACING, toward));
        } else if (b == 0) {
            if (a == 1 && (x == -1 || z == -1))
                put(x, h + 1, z, SNOW);
        } else if (a <= 3 && a + b <= 4) {
            if (a == b && a == 2)
                put(x, h + 1, z, n < 128 ? POLISHED_TUFF_SLAB : MOSSY_STONE_BRICK_SLAB);
            else if (a == 1 && n < 100)
                put(x, h + 1, z, SNOW);
            else if (m < 70)
                put(x, h + 1, z, MOSS_CARPET);
        } else if (!route && !ring && raise == 0 && r > 10.8 + bank && b > 2
                && (abs(ax-15) > 2 || abs(az-15) > 2) && n < 61 + 34 * bank && grass(top)) {
            bamboo(site, base.above(h), 7 + d % 10);
        } else if (raise > 0 && n < 50 || !route && a >= 5 && a <= 10 && m < 26) {
            put(x,h+1,z, n < 96 ? TUFF_SLAB : MOSSY_STONE_BRICK_SLAB);
        } else if (grass(top) && !route && d < 104) {
            put(x,h+1,z, m < 9 ? FLOWERING_AZALEA : m < 30 ? AZALEA : m < 116 ? FERN : SHORT_GRASS);
        } else if (wet && !route && d < 208 || wet && d < 54) {
            put(x,h+1,z,MOSS_CARPET);
        } else if (d > 210 && !route && a > 4) {
            put(x,h+1,z,LEAF_LITTER.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.from2DDataValue(n & 3)));
        }
    }

    // A neighbouring chunk can extend a tree into an already decorated chunk. Prune that
    // last overhang once on first load. Do not fetch missing chunks.
    static boolean finishCanopy(net.minecraft.server.level.ServerLevel level, BlockPos altar) {
        int cx = altar.getX() >> 4, cz = altar.getZ() >> 4;
        for (int x = cx-1; x <= cx+1; x++)
            for (int z = cz-1; z <= cz+1; z++)
                if (level.getChunkSource().getChunkNow(x,z) == null)
                    return false;
        var p = new BlockPos.MutableBlockPos();
        for (int x = -14; x <= 14; x++)
            for (int z = -14; z <= 14; z++) {
                if (x*x + z*z > 196)
                    continue;
                var chunk = level.getChunkSource().getChunkNow((altar.getX()+x)>>4, (altar.getZ()+z)>>4);
                for (int y = 36; y > 0; y--) {
                    p.setWithOffset(altar, x, y, z);
                    var state = chunk.getBlockState(p);
                    if (state.is(OAK_LOG) || state.is(JUNGLE_LOG)
                            || (state.is(OAK_LEAVES) || state.is(JUNGLE_LEAVES)) && !state.getValue(PERSISTENT))
                        level.setBlock(p, AIR.defaultBlockState(), 2);
                }
            }
        return true;
    }

    // Only light surviving inscriptions. No terrain reconstruction or ticking entities.
    static void afterVictory(net.minecraft.server.level.ServerLevel level, BlockPos altar) {
        for (var dir : Direction.Plane.HORIZONTAL) {
            illuminate(level, altar.relative(dir, 3).below());
            illuminate(level, altar.relative(dir, 6).below(2));
            illuminate(level, altar.relative(dir, 10).below(2));
            illuminate(level, altar.relative(dir, 11));
        }
        illuminate(level, altar.offset(0, 7, -7));
        illuminate(level, altar.offset(-5, 2, -7));
        illuminate(level, altar.offset(5, 2, -7));
    }

    private static void illuminate(net.minecraft.server.level.ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos))
            return;
        var state = level.getBlockState(pos);
        if (state.is(ModBlocks.JADE_SEAL) && !state.getValue(LIT))
            level.setBlock(pos, state.setValue(LIT, true), 2);
    }

    private static boolean grass(Block b) {
        return b == MOSS_BLOCK || b == GRASS_BLOCK || b == COARSE_DIRT;
    }

    private static double mound(int x, int z, int cx, int cz, double rx, double rz, double height) {
        double dx = (x - cx) / rx, dz = (z - cz) / rz;
        return height * (1 - dx*dx - dz*dz);
    }

    static void bamboo(Placement site, BlockPos base, int height) {
        site.setBlock(base, PODZOL.defaultBlockState(), 2);
        BlockState stem = BAMBOO.defaultBlockState().setValue(AGE_1, 1);
        for (int i = 1; i <= height; i++) {
            var leaves = i >= height - 1 ? BambooLeaves.LARGE : i == height - 2 ? BambooLeaves.SMALL : BambooLeaves.NONE;
            site.setBlock(base.above(i), stem.setValue(BAMBOO_LEAVES, leaves).setValue(STAGE, i == height ? 1 : 0), 2);
        }
    }

    // Interrupted moon window. The heavier western arc still carries its old bronze keystone.
    private void moonGate() {
        for (int x = -6; x <= 6; x++)
            for (int y = -1; y <= 9; y++) {
                double radius = hypot(x, y - 3);
                if (radius < 4.45 || radius > 6.16 || abs(x) < 3 && y < 3 || x >= 2 && y >= 6)
                    continue;
                int n = roll(x,y,7);
                Block core = y == 3 || x == 0 && y == 8 ? ModBlocks.JADE_SEAL
                        : radius > 5.6 ? TUFF_BRICKS : radius < 4.96 ? POLISHED_TUFF : brick(n);
                put(x,y,-8,core);
                if (radius > 5.15 && radius <= 6.05 && (y > 0 || abs(x) >= 5))
                    put(x,y,-9,n < 66 ? MOSSY_STONE_BRICKS : TUFF_BRICKS);
                if (abs(x) == 5 && y == 3 || x == 0 && y == 8) {
                    put(x,y,-7, ModBlocks.JADE_SEAL);
                    put(x,y+1,-7,POLISHED_TUFF_SLAB);
                    put(x,y-1,-7, TUFF_BRICK_STAIRS.defaultBlockState()
                            .setValue(HALF,Half.TOP).setValue(HORIZONTAL_FACING, Direction.NORTH));
                }
            }
        for (int x = -6; x <= 1; x++) {
            int y = (int)floor(sqrt(38 - x*x)) + 4;
            if (x < 0)
                put(x,y,-8, x == -4 ? FLOWERING_AZALEA_LEAVES.defaultBlockState().setValue(PERSISTENT,true)
                        : MOSS_CARPET.defaultBlockState());
            if (x == -4 || x == -2 || x == 1)
                vine(x, y - 1, -7, x == -4 ? 5 : x == -2 ? 3 : 2);
        }
        put(5,6,-8,MOSSY_STONE_BRICK_SLAB);
        put(4,6,-8,MOSS_CARPET);
        vine(4,5,-7,3);
        // Fallen voussoirs in the right bank.
        for (int i = 0; i < 4; i++) {
            put(5+i,1,-5, i == 2 ? CHISELED_TUFF_BRICKS : brick(roll(i,0,8)));
            put(5+i,2,-5,i == 2 ? TUFF_BRICK_SLAB : MOSS_CARPET);
        }
    }

    private void vine(int x, int y, int z, int length) {
        for (int i = 0; i < length; i++)
            put(x,y-i,z,VINE.defaultBlockState().setValue(NORTH, true));
    }

    private void steles() {
        for (var dir : Direction.Plane.HORIZONTAL) {
            var p = origin.relative(dir,11);
            site.setBlock(p, TUFF_BRICKS.defaultBlockState(), 2);
            site.setBlock(p.above(), ModBlocks.JADE_SEAL.defaultBlockState(), 2);
            site.setBlock(p.above(2), ModBlocks.STORM_PYLON.defaultBlockState(), 3);
            for (int side : new int[]{-1,1})
                site.setBlock(p.relative(dir.getClockWise(), side), MOSSY_STONE_BRICK_SLAB.defaultBlockState(), 2);
        }
        // Deliberately uneven breaks. Keep the pylon faces open and their lightning paths clear.
        tablet(-4,-6,5);
        tablet(4,-5,3);
        tablet(-7,4,4);
        tablet(8,4,2);
        tablet(4,8,4);
        tablet(-10,-3,3);
        tablet(3,-12,5);
        tablet(-4,7,2);
        // A toppled shaft disappears into the west bank.
        for (int z = 4; z <= 7; z++) {
            put(-8,-1,z,TUFF);
            put(-8,0,z,z == 6 ? ModBlocks.JADE_SEAL : POLISHED_TUFF);
            put(-8,1,z,z == 4 ? MOSSY_STONE_BRICK_SLAB : MOSS_CARPET);
        }
    }

    private void tablet(int x, int z, int height) {
        for (int y = -2; y <= 0; y++)
            put(x,y,z,y == 0 ? CHISELED_TUFF_BRICKS : TUFF_BRICKS);
        for (int y = 1; y < height; y++)
            put(x,y,z,y == 1 || y == 3 ? ModBlocks.JADE_SEAL : POLISHED_TUFF);
        put(x,height,z,ModBlocks.BROKEN_STELE);
        int side = x > 0 ? 1 : -1;
        put(x+side,-1,z,MOSSY_STONE_BRICKS);
        put(x+side,0,z,MOSSY_STONE_BRICK_SLAB);
        if (height >= 4) {
            put(x+side,0,z, MOSSY_STONE_BRICKS);
            put(x+side,1,z, TUFF_BRICK_STAIRS.defaultBlockState()
                    .setValue(HORIZONTAL_FACING,side > 0 ? Direction.WEST : Direction.EAST));
            vine(x,height-1,z+1,2);
        }
    }

    private void cache() {
        for (int x = -1; x <= 1; x++) {
            for (int y = -2; y <= 0; y++)
                put(x,y,-14, brick(roll(x,y,11)));
            put(x,1,-14,x == 0 ? AIR : CHISELED_TUFF_BRICKS);
            put(x,2,-14,x == 0 ? AIR : MOSSY_STONE_BRICK_SLAB);
        }
        put(0,-1,-13,MOSSY_STONE_BRICKS);
        put(0,-1,-12,TUFF_BRICKS);
        put(0,0,-13,MOSSY_STONE_BRICK_SLAB);
    }
}
