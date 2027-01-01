package dev.jixue.flight;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3f;

/** Sphere-vs-voxel collider and smooth bilinear heightfield used by the dragon spine solver. */
public final class FlightCollider {
    private FlightCollider() {
    }

    /** Limit cliff spikes to 2.5 blocks above the lowest sample before bilinear interpolation. */
    public static double groundHeight(double h00, double h10, double h01, double h11, double fx, double fz) {
        double cap = Math.min(Math.min(h00, h10), Math.min(h01, h11)) + 2.5;
        h00 = Math.min(h00, cap);
        h10 = Math.min(h10, cap);
        h01 = Math.min(h01, cap);
        h11 = Math.min(h11, cap);
        double hx0 = h00 + (h10 - h00) * fx;
        double hx1 = h01 + (h11 - h01) * fx;
        return hx0 + (hx1 - hx0) * fz;
    }

    interface Collider {
        /** Computes minimum push-out vector for a sphere at world (wx, wy, wz) with radius against solid world geometry. */
        boolean resolve(double wx, double wy, double wz, float radius, Vector3f out);

        /** Optional smooth terrain height at world (wx, wz) near refY (Double.NaN if unavailable). */
        default double smoothGroundY(double wx, double wz, double refY) {
            return Double.NaN;
        }
    }

    /** Fast, allocation-light voxel-shape sphere collider with smooth bilinear terrain heightfield. */
    public static final class LevelCollider implements Collider {
        private final Level level;
        // Each of the three substeps visits the same neighbouring blocks repeatedly.
        // Never carry a shape across world ticks, even for a stationary dragon.
        private final long[] keys = new long[4096];
        private final VoxelShape[] shapes = new VoxelShape[keys.length];
        // The height search also depends on the vertical band (caves, overhangs).
        // Cache misses as NaN as well, including open sky. Invalidate after terrain edits.
        private final long[] columnKeys = new long[512];
        private final double[] columnHeights = new double[columnKeys.length];
        private final boolean[] columnValid = new boolean[columnKeys.length];

        private final LevelChunk[] chunks = new LevelChunk[64];
        private final long[] surfaceKeys = new long[1024];
        // Many projections of the same ring stay inside the same horizontal
        // footprint. Bound it once per terrain snapshot, including the four
        // samples of the smoothed floor for the narrow tip.
        private final long[] footprintKeys = new long[512];
        private final int[] footprintTops = new int[footprintKeys.length];
        private final int[] surfaces = new int[surfaceKeys.length];
        private final java.util.IdentityHashMap<VoxelShape, List<AABB>> boxes = new java.util.IdentityHashMap<>();
        private boolean settling;

        public void beginTick() {
            beginTick(false);
        }

        public void beginTick(boolean settling) {
            this.settling = settling;
            java.util.Arrays.fill(chunks, null);
            java.util.Arrays.fill(surfaceKeys, Long.MIN_VALUE);
            java.util.Arrays.fill(footprintKeys, Long.MIN_VALUE);
            boxes.clear();
            java.util.Arrays.fill(shapes, null);
            java.util.Arrays.fill(columnValid, false);
        }

        // Body probes must never synchronously load a neighbouring chunk.
        private LevelChunk chunkAt(int x, int z) {
            int cx = x >> 4, cz = z >> 4, slot = (cx & 7) | ((cz & 7) << 3);
            LevelChunk chunk = chunks[slot];
            if (chunk == null || chunk.getPos().x() != cx || chunk.getPos().z() != cz)
                chunks[slot] = chunk = level.getChunkSource().getChunkNow(cx, cz);
            return chunk;
        }

        // WORLD_SURFACE includes every non-air block, including snow and overhangs.
        private int surface(int x, int z) {
            int slot = (x & 31) | ((z & 31) << 5);
            long key = ((long) x << 32) | (z & 0xffffffffL);
            if (surfaceKeys[slot] == key)
                return surfaces[slot];
            LevelChunk chunk = chunkAt(x, z);
            surfaceKeys[slot] = key;
            return surfaces[slot] = chunk == null ? level.getMinY() - 1
                    : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        }

        private int footprintTop(double x, double z, float radius) {
            double pad = Math.max(.5, radius + .02);
            int x0 = Mth.floor(x - pad), x1 = Mth.floor(x + pad);
            int z0 = Mth.floor(z - pad), z1 = Mth.floor(z + pad);
            // Width and depth occupy six bits each in the packed Y field.
            if (x1 - x0 >= 64 || z1 - z0 >= 64)
                return Integer.MAX_VALUE;
            int size = ((x1 - x0) << 6) | (z1 - z0);
            long key = BlockPos.asLong(x0, size, z0);
            int slot = (x0 * 31 + z0 * 131 + size * 17) & (footprintKeys.length - 1);
            if (footprintKeys[slot] != key) {
                int top = level.getMinY() - 1;
                for (int bx = x0; bx <= x1; bx++)
                    for (int bz = z0; bz <= z1; bz++)
                        top = Math.max(top, surface(bx, bz));
                footprintKeys[slot] = key;
                footprintTops[slot] = top;
            }
            return footprintTops[slot];
        }

        private VoxelShape shapeAt(int x, int y, int z) {
            int h = (x * 73856093 ^ y * 19349663 ^ z * 83492791) & (keys.length - 1);
            long key = BlockPos.asLong(x, y, z);
            if (shapes[h] != null && keys[h] == key)
                return shapes[h];
            LevelChunk chunk = chunkAt(x, z);
            VoxelShape shape = Shapes.empty();
            if (chunk != null) {
                BlockState st = chunk.getBlockState(probe.set(x, y, z));
                if (!st.isAir())
                    shape = st.getCollisionShape(level, probe);
            }
            keys[h] = key;
            return shapes[h] = shape;
        }

        private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        private final double[] pushDists = new double[6];
        // Face order breaks ties in favour of a vertical escape.
        private static final Direction[] EXITS = {
                Direction.UP, Direction.DOWN, Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH
        };
        private double curX, curY, curZ;
        private float curR;

        private final float scale;

        public LevelCollider(Level level, float scale) {
            this.level = level;
            this.scale = scale;
        }

        private double columnTop(int bx, int bz, double refY) {
            int band = Mth.floor(refY);
            int slot = (bx * 73856093 ^ band * 19349663 ^ bz * 83492791) & (columnKeys.length - 1);
            long key = BlockPos.asLong(bx, band, bz);
            if (columnValid[slot] && columnKeys[slot] == key)
                return columnHeights[slot];

            int top = Math.min(surface(bx, bz), band + 3);
            int bot = Math.max(level.getMinY(), band - 10);
            double height = Double.NaN;
            for (int y = top; y >= bot; y--) {
                VoxelShape shape = shapeAt(bx, y, bz);
                if (!shape.isEmpty() && !yieldingStem(bx, y, bz, shape)) {
                    height = y + shape.max(Direction.Axis.Y);
                    break;
                }
            }
            columnKeys[slot] = key;
            columnValid[slot] = true;
            return columnHeights[slot] = height;
        }

        @Override
        public double smoothGroundY(double wx, double wz, double refY) {
            return worldGround(wx * scale, wz * scale, refY * scale) / scale;
        }

        private double worldGround(double wx, double wz, double refY) {
            double gx = wx - 0.5, gz = wz - 0.5;
            int x0 = Mth.floor(gx), z0 = Mth.floor(gz);
            double fx = gx - x0, fz = gz - z0;
            double h00 = columnTop(x0, z0, refY);
            double h10 = columnTop(x0 + 1, z0, refY);
            double h01 = columnTop(x0, z0 + 1, refY);
            double h11 = columnTop(x0 + 1, z0 + 1, refY);
            double validSum = 0;
            int validCnt = 0;
            if (!Double.isNaN(h00)) {
                validSum += h00;
                validCnt++;
            }
            if (!Double.isNaN(h10)) {
                validSum += h10;
                validCnt++;
            }
            if (!Double.isNaN(h01)) {
                validSum += h01;
                validCnt++;
            }
            if (!Double.isNaN(h11)) {
                validSum += h11;
                validCnt++;
            }
            if (validCnt == 0)
                return Double.NaN;
            double avg = validSum / validCnt;
            if (Double.isNaN(h00))
                h00 = avg;
            if (Double.isNaN(h10))
                h10 = avg;
            if (Double.isNaN(h01))
                h01 = avg;
            if (Double.isNaN(h11))
                h11 = avg;
            return groundHeight(h00, h10, h01, h11, fx, fz);
        }

        private boolean isSolidBlock(int x, int y, int z) {
            if (y < level.getMinY() || y >= level.getMaxY())
                return false;
            return !shapeAt(x, y, z).isEmpty();
        }

        // On a permanent landing a bamboo tip cannot carry the weight of a whole coil.
        // Keep its column out of the height field and slide the centreline around the stalk.
        private boolean yieldingStem(int x, int y, int z, VoxelShape shape) {
            return settling && shape != Shapes.block()
                    && chunkAt(x, z).getBlockState(probe.set(x, y, z)).is(Blocks.BAMBOO);
        }

        private boolean slidePastStem(int x, int y, int z) {
            if (curY < y || curY >= y + 1)
                return false;
            // Leave the central joint outside the occupied cell while the outer scales brush past.
            double dx = curX - x - .5, dz = curZ - z - .5;
            double d2 = dx * dx + dz * dz;
            if (d2 >= .5)
                return false;
            if (d2 < 1e-10) {
                curX = x + 1.01;
            } else {
                double push = Math.sqrt(.5 / d2) - 1;
                curX += dx * push;
                curZ += dz * push;
            }
            return true;
        }

        private boolean pushBox(double x0, double y0, double z0, double x1, double y1, double z1) {
            double cx = Math.clamp(curX, x0, x1), cy = Math.clamp(curY, y0, y1), cz = Math.clamp(curZ, z0, z1);
            double dx = curX - cx, dy = curY - cy, dz = curZ - cz;
            double d2 = dx * dx + dy * dy + dz * dz;
            double rr = (double) curR * curR;
            if (d2 >= rr)
                return false;
            if (d2 > 1e-10) {
                double d = Math.sqrt(d2);
                double pen = curR - d;
                curX += dx / d * pen;
                curY += dy / d * pen;
                curZ += dz / d * pen;
            } else {
                int bx = Mth.floor((x0 + x1) * 0.5), by = Mth.floor((y0 + y1) * 0.5), bz = Mth.floor((z0 + z1) * 0.5);
                pushDists[0] = (y1 - curY) + curR;
                pushDists[1] = (curY - y0) + curR;
                pushDists[2] = (curX - x0) + curR;
                pushDists[3] = (x1 - curX) + curR;
                pushDists[4] = (curZ - z0) + curR;
                pushDists[5] = (z1 - curZ) + curR;
                int best = -1;
                double bestScore = Double.MAX_VALUE;
                for (int k = 0; k < EXITS.length; k++) {
                    // Occupancy can only increase the score. Avoid probing a
                    // neighbour once even its open face cannot win.
                    double bias = k == 0 ? -.25 : 0;
                    if (pushDists[k] + bias >= bestScore)
                        continue;
                    Direction exit = EXITS[k];
                    boolean blocked = isSolidBlock(bx + exit.getStepX(), by + exit.getStepY(), bz + exit.getStepZ());
                    double score = pushDists[k] + (blocked ? 10.0 : 0.0) + bias;
                    if (score < bestScore) {
                        bestScore = score;
                        best = k;
                    }
                }
                switch (best) {
                case 0 -> curY = y1 + curR;
                case 1 -> curY = y0 - curR;
                case 2 -> curX = x0 - curR;
                case 3 -> curX = x1 + curR;
                case 4 -> curZ = z0 - curR;
                default -> curZ = z1 + curR;
                }
            }
            return true;
        }

        @Override
        public boolean resolve(double wx, double wy, double wz, float radius, Vector3f out) {
            out.zero();
            wx *= scale;
            wy *= scale;
            wz *= scale;
            radius *= scale;
            if (wy < level.getMinY() - 4 || wy > level.getMaxY() + 4)
                return false;
            // Allow tall collision shapes (walls and fences) above the block.
            if (wy - radius > footprintTop(wx, wz, radius) + 2.0)
                return false;
            curX = wx;
            curY = wy;
            curZ = wz;
            curR = radius;
            boolean hitAny = false;
            // Gentle bilinear terrain floor clearance first (no multi-block instant snap)
            double gy = worldGround(wx, wz, wy);
            if (!Double.isNaN(gy) && curY < gy + radius && gy - curY < 4.0) {
                curY = gy + radius;
                hitAny = true;
            }
            for (int pass = 0; pass < 2; pass++) {
                boolean hitPass = false;
                int x0 = Mth.floor(curX - radius - 0.02), x1 = Mth.floor(curX + radius + 0.02);
                int y0 = Mth.floor(curY - radius - 0.02), y1 = Mth.floor(curY + radius + 0.02);
                int z0 = Mth.floor(curZ - radius - 0.02), z1 = Mth.floor(curZ + radius + 0.02);
                // Trim empty sky while preserving x/y/z contact order on uneven terrain.
                for (int bx = x0; bx <= x1; bx++) {
                    int top = level.getMinY() - 1;
                    for (int bz = z0; bz <= z1 && top < y1; bz++)
                        top = Math.max(top, surface(bx, bz));
                    int last = Math.min(top, y1);
                    for (int by = Math.max(y0, level.getMinY()); by <= last; by++) {
                        for (int bz = z0; bz <= z1; bz++) {
                            VoxelShape shape = shapeAt(bx, by, bz);
                            if (shape.isEmpty())
                                continue;
                            if (shape == Shapes.block()) {
                                hitPass |= pushBox(bx, by, bz, bx + 1.0, by + 1.0, bz + 1.0);
                            } else if (yieldingStem(bx, by, bz, shape)) {
                                hitPass |= slidePastStem(bx, by, bz);
                            } else {
                                var parts = boxes.get(shape);
                                if (parts == null)
                                    boxes.put(shape, parts = shape.toAabbs());
                                for (int i = 0; i < parts.size(); i++) {
                                    AABB b = parts.get(i);
                                    hitPass |= pushBox(bx + b.minX, by + b.minY, bz + b.minZ,
                                            bx + b.maxX, by + b.maxY, bz + b.maxZ);
                                }
                            }
                        }
                    }
                }
                if (!hitPass)
                    break;
                hitAny = true;
            }
            if (!hitAny)
                return false;
            out.set((float) (curX - wx), (float) (curY - wy), (float) (curZ - wz));
            // Bound single-substep pushout to prevent frame teleports if deeply embedded
            out.div(scale);
            float maxPush = 0.45f;
            if (out.lengthSquared() > maxPush * maxPush)
                out.normalize(maxPush);
            return out.lengthSquared() > 1e-8f;
        }
    }
}
