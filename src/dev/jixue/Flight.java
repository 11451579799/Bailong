package dev.jixue;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import dev.jixue.Battle.Move;

/** Client spine & motion solver. Three fixed substeps per game tick. Rendering only interpolates snapshots. */
final class Flight {
    static final int PARTS, LINKS, N;
    static final int[] attach, segment;
    static final float[] length, arc;
    static final float[] BODY_RAD, WORLD_RAD, INV_MASS;
    private static final int[] MIN_SEP;
    private static final int CHUNK_SIZE = 8;
    private static final int CHUNKS;
    private static final float[] CHUNK_MAX_RAD;
    private static final MotionTrack tracks;
    private static final Quaternionf NEUTRAL_HEAD;
    private static final Vector3f[] localPivot;
    private static final Vector3f[] shoulder = new Vector3f[4];
    private static final Quaternionf[] palmInverse = new Quaternionf[4];
    private static final Vector3f[] beard;
    static final Vector3f SEAL, SEAL_X, SEAL_Y, SEAL_Z;
    static final Vector3f[][] HORNS = new Vector3f[2][5], LOCKS = new Vector3f[2][12], WHISKERS = new Vector3f[2][7];
    private static final float[] pearlClearance;
    static final int HEAD, PEARL, TRAIN, TIP;
    private static final Vector3f SKULL_FORWARD, SKULL_UP;
    static final float SIZE = 1.85f, ITEM_SCALE = 5.82f * SIZE;
    static final float RENDER_Y_OFFSET = 1.68f * SIZE;
    static final float SUB_DT = 1f / 3f; // 60Hz simulation step in 20Hz tick units
    static final int ROARING = 3;
    static final float HEAD_SIZE, CROWN_HEIGHT;

    // The authored rig solves in its own units. Convert once at the world and mesh boundaries.
    static final float STANDARD = 1.25f, ASCENDED = 1.55f, HEAD_FACTOR = 1.08f;
    final float scale;

    Flight() {
        this(1);
    }

    Flight(float scale) {
        this.scale = scale;
    }

    static float encounterScale(boolean ascended) {
        return ascended ? ASCENDED : STANDARD;
    }

    record Pose(Vector3f[] p, Quaternionf[] r, float scale) {
        Pose(Vector3f[] p, Quaternionf[] r) {
            this(p, r, 1f);
        }

        float meshScale(int part) {
            return Flight.meshScale(scale, part);
        }
    }

    private static float meshScale(float scale, int part) {
        if (scale == 1)
            return 1;
        if (part == HEAD || part == 0 || part == PEARL)
            return scale * HEAD_FACTOR;
        if (part <= 6 || part >= TRAIN && part <= TIP)
            return scale * 1.16f;
        return part < 23 ? scale * 1.04f : scale;
    }

    /** Deferred draws own a read-only snapshot. Only the solver reuses mutable JOML objects. */
    static final class RenderPose {
        private static final int STRIDE = 7;
        private final float[] data = new float[PARTS * STRIDE];
        private float[] silk;

        float[] silk() {
            return silk;
        }

        Vector3f bend(int part, Vector3f point) {
            if (silk != null && part >= 3 && part <= 6)
                SilkFlow.deform(silk, part, SilkFlow.weight(part, point), point);
            return point;
        }
        private final float scale;

        private RenderPose(Pose source) {
            scale = source.scale;
            for (int i = 0, k = 0; i < PARTS; i++, k += STRIDE) {
                Vector3f p = source.p[i];
                Quaternionf r = source.r[i];
                data[k] = p.x;
                data[k + 1] = p.y;
                data[k + 2] = p.z;
                data[k + 3] = r.x;
                data[k + 4] = r.y;
                data[k + 5] = r.z;
                data[k + 6] = r.w;
            }
        }

        private RenderPose(float scale) {
            this.scale = scale;
        }

        // One immutable snapshot per corpse. It replaces the running solver
        // and keeps the same bends for late joiners and after a world reload.
        String encode() {
            var bytes = java.nio.ByteBuffer.allocate(data.length * Float.BYTES);
            bytes.asFloatBuffer().put(data);
            return java.util.Base64.getEncoder().encodeToString(bytes.array());
        }

        static RenderPose decode(String encoded, float scale) {
            if (encoded.length() != 4 * ((PARTS * STRIDE * Float.BYTES + 2) / 3))
                return null;
            byte[] bytes;
            try {
                bytes = java.util.Base64.getDecoder().decode(encoded);
            } catch (IllegalArgumentException badData) {
                return null;
            }
            if (bytes.length != PARTS * STRIDE * Float.BYTES)
                return null;
            var result = new RenderPose(scale);
            java.nio.ByteBuffer.wrap(bytes).asFloatBuffer().get(result.data);
            for (int i = 0; i < result.data.length; i += STRIDE) {
                float norm = 0;
                for (int j = 0; j < STRIDE; j++) {
                    float value = result.data[i + j];
                    if (!Float.isFinite(value) || Math.abs(value) > 256)
                        return null;
                    if (j >= 3)
                        norm += value * value;
                }
                if (Math.abs(norm - 1f) > .01f)
                    return null;
            }
            return result;
        }

        RenderPose relativeTo(Vec3 offset) {
            RenderPose shifted = new RenderPose(scale);
            System.arraycopy(data, 0, shifted.data, 0, data.length);
            shifted.silk = silk;
            for (int k = 0; k < data.length; k += STRIDE) {
                shifted.data[k] -= (float) offset.x;
                shifted.data[k + 1] -= (float) offset.y;
                shifted.data[k + 2] -= (float) offset.z;
            }
            return shifted;
        }

        // Only the extracted client frame is touched. Rotate all skull children
        // around the same socket, then taper the transform along the front rings.
        void react(float kick, float arch) {
            Vector3f pivot = joint(this, HEAD, HEAD);
            Vector3f forward = skullForward(this), up = skullUp(this);
            Vector3f axis = forward.cross(up, new Vector3f()).normalize();
            Quaternionf turn = new Quaternionf(), rot = new Quaternionf();
            Vector3f point = new Vector3f();
            for (int i = 0, k = 0; i < PARTS; i++, k += STRIDE) {
                int ring = i <= 6 || i == HEAD ? 0 : attach[i];
                if (ring >= 34)
                    continue;
                float weight = (float) Presentation.smooth(1 - ring / 14.);
                float archWeight = (float) Math.sin(Math.PI * ring / 34.);
                float hit = kick * weight;
                turn.rotationAxis(hit * .19f, axis).rotateY(.095f * hit);
                point.set(x(i), y(i), z(i)).sub(pivot).rotate(turn).add(pivot)
                        .fma(.53f * hit * scale, up).fma(-.61f * hit * scale, forward);
                data[k] = point.x;
                data[k + 1] = point.y + archWeight * archWeight * arch * scale;
                data[k + 2] = point.z;
                rotation(i, rot).premul(turn);
                data[k + 3] = rot.x;
                data[k + 4] = rot.y;
                data[k + 5] = rot.z;
                data[k + 6] = rot.w;
            }
        }

        RenderPose settle(RenderPose rest, float t) {
            if (t <= 0) return this;
            if (t >= 1) return rest;
            RenderPose blend = new RenderPose(scale);
            Quaternionf a = new Quaternionf(), b = new Quaternionf();
            for (int i = 0, k = 0; i < PARTS; i++, k += STRIDE) {
                for (int j = k; j < k + 3; j++)
                    blend.data[j] = data[j] + (rest.data[j] - data[j]) * t;
                rotation(i, a).slerp(rest.rotation(i, b), t);
                blend.data[k + 3] = a.x;
                blend.data[k + 4] = a.y;
                blend.data[k + 5] = a.z;
                blend.data[k + 6] = a.w;
            }
            return blend;
        }

        float scale() { return scale; }
        float meshScale(int part) { return Flight.meshScale(scale, part); }
        float x(int part) { return data[part * STRIDE]; }
        float y(int part) { return data[part * STRIDE + 1]; }
        float z(int part) { return data[part * STRIDE + 2]; }

        Quaternionf rotation(int part, Quaternionf out) {
            int k = part * STRIDE + 3;
            return out.set(data[k], data[k + 1], data[k + 2], data[k + 3]);
        }

        Quaternionf rotation(int part) { return rotation(part, new Quaternionf()); }
        Vector3f position(int part) { return new Vector3f(x(part), y(part), z(part)); }

        // Only the camera that is actually inside a coil needs room.
        // Do not mutate the shared pose or rebuild one vector per mesh.
        void clearView(float[] weights, double eyeX, double eyeY, double eyeZ, boolean riding) {
            var point = new Vector3f();
            var rot = new Quaternionf();
            for (int link = 0; link < LINKS; link++) {
                int part = segment[link];
                point.set(localPivot[part]).rotate(rotation(part, rot)).mul(meshScale(part))
                        .add(x(part), y(part), z(part));
                double dx = point.x - eyeX, dy = point.y - eyeY, dz = point.z - eyeZ;
                double r = WORLD_RAD[link] * scale + (riding ? .25 : link <= 5 ? .45 : 1.45);
                double d2 = dx * dx + dy * dy + dz * dz;
                double blend = riding ? 1.1 : 1.5;
                weights[link] = d2 >= (r + blend) * (r + blend) ? 1
                        : (float) Presentation.smooth((Math.sqrt(d2) - r) / blend);
            }
        }
    }

    record PartSpec(String name, int link, float width, float height, float damageScale, float stanceScale,
            boolean weakpoint) {
        PartSpec resized(float ratio) {
            return new PartSpec(name, link, width * ratio, height * ratio, damageScale, stanceScale, weakpoint);
        }
    }

    // 16 parts along the 46.2-block spine (2x Ender Dragon's 8 parts):
    // weakpoints at snout & skull take 100% damage/stance; neck/chest/body/tail taper cleanly.
    private static PartSpec[] partSpecs(float headRatio, float[] girth) {
        PartSpec[] parts = {
                new PartSpec("snout", -1, 2.45f, 2.15f, 1.00f, 1.00f, true),
                new PartSpec("skull", -2, 2.95f, 2.65f, 1.00f, 1.00f, true),
                new PartSpec("neck1", 4, 2.40f, 2.30f, 0.75f, 0.75f, false),
                new PartSpec("neck2", 9, 2.55f, 2.40f, 0.65f, 0.65f, false),
                new PartSpec("chest", 15, 2.80f, 2.60f, 0.60f, 0.55f, false),
                new PartSpec("forebody", 21, 2.60f, 2.45f, 0.55f, 0.50f, false),
                new PartSpec("midbody1", 27, 2.60f, 2.45f, 0.50f, 0.45f, false),
                new PartSpec("midbody2", 33, 2.55f, 2.40f, 0.50f, 0.45f, false),
                new PartSpec("midbody3", 39, 2.45f, 2.30f, 0.45f, 0.40f, false),
                new PartSpec("waist", 45, 2.35f, 2.20f, 0.45f, 0.40f, false),
                new PartSpec("pelvis", 51, 2.45f, 2.30f, 0.45f, 0.40f, false),
                new PartSpec("tail1", 57, 2.25f, 2.05f, 0.40f, 0.35f, false),
                new PartSpec("tail2", 63, 2.20f, 1.95f, 0.35f, 0.30f, false),
                new PartSpec("tail3", 69, 2.15f, 1.90f, 0.35f, 0.30f, false),
                new PartSpec("tail4", 75, 2.10f, 1.85f, 0.35f, 0.30f, false),
                new PartSpec("tail_tip", 81, 2.05f, 1.80f, 0.35f, 0.30f, false)
        };
        for (int i = 0; i < parts.length; i++) {
            int link = parts[i].link();
            parts[i] = parts[i].resized(link < 0 ? headRatio : girth[link]);
        }
        return parts;
    }

    static final PartSpec[] PART_SPECS;
    static final int PART_COUNT;

    record RenderFrame(RenderPose pose, float ox, float oy, float oz, float smoothYaw, float smoothClock) {
    }

    /** Exact analytical C2 critically-damped spring (smooth acceleration & deceleration, zero overshoot). */
    static final class Spring1D {
        float val, vel;

        void reset(float v) {
            val = v;
            vel = 0f;
        }

        float step(float target, float omega, float dt) {
            if (dt <= 0f)
                return val;
            float exp = (float) Math.exp(-omega * dt);
            float x = val - target;
            float temp = (vel + omega * x) * dt;
            vel = (vel - omega * temp) * exp;
            val = target + (x + temp) * exp;
            return val;
        }

        float stepAngle(float targetDeg, float omega, float dt) {
            float err = (float) Math.IEEEremainder(targetDeg - val, 360.0);
            return step(val + err, omega, dt);
        }

        // Exact underdamped response for load-bearing motion. Keep network
        // interpolation and the action envelopes on the critical response.
        float elastic(float target, float omega, float damping, float dt) {
            if (dt <= 0f)
                return val;
            if (damping >= .999f)
                return step(target, omega, dt);
            float decay = damping * omega;
            float frequency = omega * (float) Math.sqrt(1f - damping * damping);
            float exp = (float) Math.exp(-decay * dt);
            float c = (float) Math.cos(frequency * dt), s = (float) Math.sin(frequency * dt);
            float x = val - target, v = vel;
            val = target + exp * (x * c + (v + decay * x) * s / frequency);
            vel = exp * (v * c - (decay * v + omega * omega * x) * s / frequency);
            return val;
        }
    }

    /** Double-precision 3D critically-damped spring for jitter-free world coordinates up to +/-30M. */
    static final class Spring3D {
        double x, y, z, vx, vy, vz;

        void reset(Vec3 p) {
            x = p.x;
            y = p.y;
            z = p.z;
            vx = vy = vz = 0.0;
        }

        Vec3 pos() {
            return new Vec3(x, y, z);
        }

        void step(Vec3 target, double omega, double dt) {
            if (dt <= 0.0)
                return;
            double exp = Math.exp(-omega * dt);
            double dx = x - target.x, dy = y - target.y, dz = z - target.z;
            double tx = (vx + omega * dx) * dt, ty = (vy + omega * dy) * dt, tz = (vz + omega * dz) * dt;
            vx = (vx - omega * tx) * exp;
            vy = (vy - omega * ty) * exp;
            vz = (vz - omega * tz) * exp;
            x = target.x + (dx + tx) * exp;
            y = target.y + (dy + ty) * exp;
            z = target.z + (dz + tz) * exp;
        }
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
    static final class LevelCollider implements Collider {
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
        private final int[] surfaces = new int[surfaceKeys.length];
        private final java.util.IdentityHashMap<VoxelShape, List<AABB>> boxes = new java.util.IdentityHashMap<>();

        void beginTick() {
            java.util.Arrays.fill(chunks, null);
            java.util.Arrays.fill(surfaceKeys, Long.MIN_VALUE);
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
        private double curX, curY, curZ;
        private float curR;
        private boolean hitAny;

        private final float scale;

        LevelCollider(Level level, float scale) {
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
                if (!shape.isEmpty()) {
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
            // Clamp extreme single-column cliff spikes (> 2.5 blocks) so walls don't ramp the ground field
            double base = Math.min(Math.min(h00, h10), Math.min(h01, h11));
            h00 = Math.min(h00, base + 2.5);
            h10 = Math.min(h10, base + 2.5);
            h01 = Math.min(h01, base + 2.5);
            h11 = Math.min(h11, base + 2.5);
            double hx0 = h00 + (h10 - h00) * fx;
            double hx1 = h01 + (h11 - h01) * fx;
            return hx0 + (hx1 - hx0) * fz;
        }

        private boolean isSolidBlock(int x, int y, int z) {
            if (y < level.getMinY() || y >= level.getMaxY())
                return false;
            return !shapeAt(x, y, z).isEmpty();
        }

        private void pushBox(double x0, double y0, double z0, double x1, double y1, double z1) {
            double cx = Math.clamp(curX, x0, x1), cy = Math.clamp(curY, y0, y1), cz = Math.clamp(curZ, z0, z1);
            double dx = curX - cx, dy = curY - cy, dz = curZ - cz;
            double d2 = dx * dx + dy * dy + dz * dz;
            double rr = (double) curR * curR;
            if (d2 >= rr)
                return;
            hitAny = true;
            if (d2 > 1e-10) {
                double d = Math.sqrt(d2);
                double pen = curR - d;
                curX += dx / d * pen;
                curY += dy / d * pen;
                curZ += dz / d * pen;
            } else {
                int bx = Mth.floor((x0 + x1) * 0.5), by = Mth.floor((y0 + y1) * 0.5), bz = Mth.floor((z0 + z1) * 0.5);
                double[] dists = {
                        (y1 - curY) + curR,
                        (curY - y0) + curR,
                        (curX - x0) + curR,
                        (x1 - curX) + curR,
                        (curZ - z0) + curR,
                        (z1 - curZ) + curR
                };
                boolean[] open = {
                        !isSolidBlock(bx, by + 1, bz),
                        !isSolidBlock(bx, by - 1, bz),
                        !isSolidBlock(bx - 1, by, bz),
                        !isSolidBlock(bx + 1, by, bz),
                        !isSolidBlock(bx, by, bz - 1),
                        !isSolidBlock(bx, by, bz + 1)
                };
                int best = -1;
                double bestScore = Double.MAX_VALUE;
                for (int k = 0; k < 6; k++) {
                    double score = dists[k] + (open[k] ? 0.0 : 10.0) + (k == 0 ? -0.25 : 0.0);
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
            curX = wx;
            curY = wy;
            curZ = wz;
            curR = radius;
            hitAny = false;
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
                            boolean prev = hitAny;
                            hitAny = false;
                            if (shape == Shapes.block()) {
                                pushBox(bx, by, bz, bx + 1.0, by + 1.0, bz + 1.0);
                            } else {
                                var parts = boxes.get(shape);
                                if (parts == null)
                                    boxes.put(shape, parts = shape.toAabbs());
                                for (int i = 0; i < parts.size(); i++) {
                                    AABB b = parts.get(i);
                                    pushBox(bx + b.minX, by + b.minY, bz + b.minZ,
                                            bx + b.maxX, by + b.maxY, bz + b.maxZ);
                                }
                            }
                            if (hitAny)
                                hitPass = true;
                            hitAny = hitAny || prev;
                        }
                    }
                }
                if (!hitPass)
                    break;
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

    static Vector3f read(DataInputStream in) throws IOException {
        return new Vector3f(in.readFloat(), in.readFloat(), in.readFloat());
    }

    static {
        try (var in = new DataInputStream(new BufferedInputStream(Flight.class.getResourceAsStream("flight.bin")))) {
            PARTS = in.readInt();
            LINKS = in.readInt();
            N = in.readInt();
            if (PARTS < 24 || PARTS > 200 || LINKS != 88 || N != 100)
                throw new IOException("Invalid flight rig");
            attach = new int[PARTS];
            for (int i = 0; i < PARTS; i++)
                attach[i] = in.readInt();
            segment = new int[LINKS];
            for (int i = 0; i < LINKS; i++)
                segment[i] = in.readInt();
            length = new float[LINKS];
            arc = new float[LINKS];
            var last = read(in).mul(SIZE);
            for (int i = 1; i < LINKS; i++) {
                var p = read(in).mul(SIZE);
                length[i] = last.distance(p);
                arc[i] = arc[i - 1] + length[i];
                last = p;
            }
            // The same cross sections that place the scales in Blender size the
            // collision spheres and the 16 independently damageable parts.
            if (in.readInt() != 0x464f524d)
                throw new IOException("Missing FORM profile in flight.bin");
            float headRatio = in.readFloat();
            if (!(headRatio > 0 && headRatio <= 2))
                throw new IOException("Invalid head size");
            HEAD_SIZE = SIZE * headRatio;
            float[] girth = new float[LINKS];
            BODY_RAD = new float[LINKS];
            WORLD_RAD = new float[LINKS];
            INV_MASS = new float[LINKS];
            MIN_SEP = new int[LINKS];
            for (int i = 0; i < LINKS; i++) {
                float r = in.readFloat() * SIZE;
                girth[i] = in.readFloat();
                if (!(r > 0 && r <= 4 && girth[i] > 0 && girth[i] <= 2))
                    throw new IOException("Invalid ring " + i);
                BODY_RAD[i] = i == 0 ? 0.85f * HEAD_SIZE : (i >= LINKS - 3 ? Math.max(r, 0.28f * SIZE) : r);
                WORLD_RAD[i] = i == 0 ? 0.88f * HEAD_SIZE : Math.max(0.44f * SIZE, r + 0.20f * SIZE);
            }
            PART_SPECS = partSpecs(headRatio, girth);
            PART_COUNT = PART_SPECS.length;
            CHUNKS = (LINKS + CHUNK_SIZE - 1) / CHUNK_SIZE;
            CHUNK_MAX_RAD = new float[CHUNKS];
            for (int c = 0; c < CHUNKS; c++) {
                float cm = 0f;
                int end = Math.min(LINKS, (c + 1) * CHUNK_SIZE);
                for (int k = c * CHUNK_SIZE; k < end; k++)
                    if (BODY_RAD[k] > cm)
                        cm = BODY_RAD[k];
                CHUNK_MAX_RAD[c] = cm;
            }
            INV_MASS[0] = 0f;
            for (int i = 1; i < LINKS; i++) {
                float rel = BODY_RAD[1] / Math.max(0.15f, BODY_RAD[i]);
                INV_MASS[i] = Math.clamp((float) Math.pow(rel, 1.25), 0.65f, 2.25f);
            }
            for (int i = 0; i < LINKS; i++) {
                int sep = LINKS;
                for (int j = i + 6; j < LINKS; j++) {
                    float minDist = selfMinDist(i, j);
                    if (arc[j] - arc[i] >= minDist * 1.32f) {
                        sep = j;
                        break;
                    }
                }
                MIN_SEP[i] = sep;
            }
            tracks = new MotionTrack(in, N, LINKS, PARTS, SIZE);
            localPivot = new Vector3f[PARTS];
            for (int i = 0; i < PARTS; i++)
                localPivot[i] = tracks.bindPivot(i);
            HEAD = in.readInt();
            int sockets = in.readInt();
            if (HEAD != PARTS - 1 || sockets != 7)
                throw new IOException("Invalid head rig");
            var neutral = tracks.new Cursor();
            neutral.idle(0);
            NEUTRAL_HEAD = neutral.rotationInto(segment[0], new Quaternionf()).conjugate()
                    .mul(neutral.rotationInto(HEAD, new Quaternionf()));
            SKULL_FORWARD = read(in);
            SKULL_UP = read(in);
            localPivot[HEAD] = read(in).mul(SIZE);
            for (int i = 0; i < sockets; i++)
                localPivot[in.readInt()] = read(in).mul(SIZE);
            float antlerLength = in.readFloat();
            if (!(antlerLength > 0 && antlerLength <= 2))
                throw new IOException("Invalid antler length");
            CROWN_HEIGHT = 1.35f * HEAD_SIZE * antlerLength;
            if (in.readInt() != 0x50415753)
                throw new IOException("Missing paw frames");
            for (int leg = 0; leg < 4; leg++) {
                localPivot[8 + 4 * leg] = read(in).mul(SIZE);
                palmInverse[leg] = new Quaternionf().setFromNormalized(
                        new Matrix3f(read(in), read(in), read(in))).normalize().conjugate();
            }
            PEARL = HEAD - 1;
            TIP = PEARL - 1;
            TRAIN = TIP - 3;
            if (TRAIN != segment[LINKS - 1] + 1)
                throw new IOException("Invalid tail layout");
            localPivot[PEARL] = read(in).mul(SIZE);
            int guards = in.readInt();
            if (guards < 1 || guards > 64)
                throw new IOException("Invalid chin guard count");
            beard = new Vector3f[guards];
            pearlClearance = new float[guards];
            for (int i = 0; i < guards; i++) {
                beard[i] = read(in).mul(SIZE);
                pearlClearance[i] = in.readFloat() * SIZE;
            }
            if (in.readInt() != 0x5441494c)
                throw new IOException("Missing tail sockets");
            Vector3f root = read(in).mul(SIZE);
            for (int i = TRAIN; i < TIP; i++)
                localPivot[i] = root;
            localPivot[TIP] = read(in).mul(SIZE);
            if (in.readInt() != 0x4c454753)
                throw new IOException("Missing limb sockets");
            for (int leg = 0; leg < 4; leg++) {
                shoulder[leg] = read(in).mul(SIZE);
                localPivot[9 + 4 * leg] = read(in).mul(SIZE);
                localPivot[10 + 4 * leg] = read(in).mul(SIZE);
            }
            if (in.readInt() != 0x43554553)
                throw new IOException("Missing crown sockets");
            SEAL = read(in).mul(SIZE);
            SEAL_X = read(in);
            SEAL_Y = read(in);
            SEAL_Z = read(in);
            for (int side = 0; side < 2; side++) {
                for (var row : new Vector3f[][] { HORNS[side], LOCKS[side], WHISKERS[side] })
                    for (int j = 0; j < row.length; j++)
                        row[j] = read(in).mul(SIZE);
            }
            if (in.read() != -1)
                throw new IOException("Extra data after crown sockets");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static float selfMinDist(int i, int j) {
        return (BODY_RAD[i] + BODY_RAD[j]) * 1.14f + 0.10f;
    }

    private final Vec3[] trace = new Vec3[640];
    private int count, first, measured;
    private float travelLength;
    private Vec3 last, lastStepOrigin, oldOrigin, poseOrigin, lastSubRawPos;
    private float lastStepHeading, lastSubRawYaw;
    private final Vector3f smoothVel = new Vector3f();
    private final Vector3f prevSmoothVel = new Vector3f();
    private final Vector3f smoothAccel = new Vector3f();
    private Vector3f[] now, linkVel;
    private Quaternionf[] bend;
    private Vector3f lastNeckExit = new Vector3f(0, 0, -1), lastHeadFwd = new Vector3f(0, 0, 1),
            lastHeadUp = new Vector3f(0, 1, 0);
    private final Vector3f lastHeadPush = new Vector3f();
    private AABB cachedBounds = new AABB(0, 0, 0, 0, 0, 0);
    private Vec3 solvedRoot = Vec3.ZERO;
    private int serverSimulatedTick = Integer.MIN_VALUE;
    private Vec3 lastServerPos = Vec3.ZERO;
    private final float[] cMinX = new float[CHUNKS], cMaxX = new float[CHUNKS], cMinY = new float[CHUNKS],
            cMaxY = new float[CHUNKS], cMinZ = new float[CHUNKS], cMaxZ = new float[CHUNKS];
    private final Vector3f[] bufNextA = newVecArr(), bufNextB = newVecArr();
    private final Vector3f[] bufQuiet = newVecArr(), bufWhip = newVecArr(), bufRest = newVecArr(),
            bufDirs = new Vector3f[LINKS], bufDirPool = newVecArr(), bufSamples = newVecArr(), bufRaw = newVecArr();
    private final boolean[] bufCollided = new boolean[LINKS];
    private final float[] minChordSq = new float[LINKS];
    private final Vector3f sStepDir = new Vector3f(), sTHat = new Vector3f(), sVel = new Vector3f(),
            sVPar = new Vector3f(), sVPerp = new Vector3f(), sPred = new Vector3f(), sDelta = new Vector3f(),
            sDir = new Vector3f(), sCand = new Vector3f(), sRawVel = new Vector3f(), sDiffTmp = new Vector3f();

    private static Vector3f[] newVecArr() {
        return vectors(LINKS);
    }

    private static Vector3f[] vectors(int size) {
        Vector3f[] a = new Vector3f[size];
        java.util.Arrays.setAll(a, i -> new Vector3f());
        return a;
    }

    private static Quaternionf[] rotations(int size) {
        Quaternionf[] a = new Quaternionf[size];
        java.util.Arrays.setAll(a, i -> new Quaternionf());
        return a;
    }

    // Private to the client solver. Never return these arrays as a rendered pose.
    private static final class RingBuffers {
        final Vector3f[] tangents = newVecArr();
        final Quaternionf[] turns = rotations(LINKS);
        final Quaternionf[] smoothed = rotations(LINKS);
        final Quaternionf[] rings = rotations(LINKS);
    }

    private RingBuffers ringBuffers;

    // World-space tangents persist through braking. Speed drives the swim and
    // bank, never the choice between a flying spine and a folded idle mesh.
    private final Vector3f[] course = newVecArr();
    private final float[] sweepFrom = new float[LINKS];
    private boolean sweepRecovering;
    // Sample slightly ahead on bends so the chest rounds a corner instead of
    // folding over it. Restore the physical segment scale in the guide.
    private static final float TRAIL_SCALE = .89f;
    private final Spring1D followSpring = new Spring1D();
    private final Vector3f courseTarget = new Vector3f(), sweepDir = new Vector3f();
    private final Spring1D driveSpring = new Spring1D();
    private final Spring1D yawSpring = new Spring1D();
    private final Spring1D bankSpring = new Spring1D();
    private final Spring1D pitchSpring = new Spring1D();
    private final Spring1D castSpring = new Spring1D();
    private final Spring1D foreLoad = new Spring1D(), hindLoad = new Spring1D();
    private final Spring1D limbTuckSpring = new Spring1D();
    private final Spring1D jawSpring = new Spring1D();
    private final Spring1D lookSpring = new Spring1D(), nodSpring = new Spring1D(), tiltSpring = new Spring1D();
    private float aimYaw;
    private final BodyFlow body = new BodyFlow();
    private Vec3 watchedEye;
    private final Spring1D windSpring = new Spring1D();
    private final Spring1D staggerSpring = new Spring1D();
    private final Spring1D roarSpring = new Spring1D();
    private final Spring1D ceremonySpring = new Spring1D();
    private final Spring1D[] strides = { new Spring1D(), new Spring1D(), new Spring1D(), new Spring1D() };
    private final float[] tailFlex = new float[LINKS];
    private float tailArc, tailRate;
    private float headClearance = 10f, flinchAge = 10f, flinchSign = 1f;
    private int lastHurtTime;
    private static final int PEARL_PALM = 16;
    private final Vector3f pearlFollow = new Vector3f();
    private boolean pearlReady;
    private final Vector3f pearlLag = new Vector3f();
    private final Spring1D pearlX = new Spring1D(), pearlY = new Spring1D(), pearlZ = new Spring1D();
    private final Vector3f[] lastRingUp = new Vector3f[LINKS];
    {
        for (int i = 0; i < LINKS; i++)
            lastRingUp[i] = new Vector3f(0, 1, 0);
    }
    private float flutterPhase;
    private Quaternionf maneFollow;
    private final Quaternionf[] fanFollow = new Quaternionf[TIP - TRAIN + 1];

    // Damped absolute orientation, converted back to a small world-space
    // offset. Clamp angular lag even after a sharp about-face.
    private static Quaternionf follow(Quaternionf previous, Quaternionf target, float rate, float maxAngle, float dt,
            Quaternionf out) {
        previous.slerp(target, 1f - (float) Math.exp(-rate * dt)).normalize();
        float angle = 2f * (float) Math.acos(Math.min(1f, Math.abs(previous.dot(target))));
        if (angle > maxAngle)
            previous.slerp(target, 1f - maxAngle / angle).normalize();
        return out.set(previous).div(target).normalize();
    }

    private final Spring3D visualRoot = new Spring3D();
    private final Spring1D visualYaw = new Spring1D();

    private SilkFlow silkFlow;

    private final class Shot {
        final float[] silk = new float[SilkFlow.SIZE];
        final Vector3f[] centers = vectors(PARTS);
        final Vector3f[] velocity = vectors(PARTS);
        final Vector3f[] tangent = vectors(PARTS);
        Vector3f[] midOffset;
        boolean refit;
        final Quaternionf[] rotations = rotations(PARTS);
        double vx, vy, vz;
        Vec3 origin;
        float yaw, clock;

        void capture(Vec3 origin, float yaw, float clock, Pose pose, Shot previous) {
            refit = false;
            this.origin = origin;
            this.yaw = yaw;
            this.clock = clock;
            vx = previous == null ? 0 : origin.x - previous.origin.x;
            vy = previous == null ? 0 : origin.y - previous.origin.y;
            vz = previous == null ? 0 : origin.z - previous.origin.z;
            for (int i = 0; i < PARTS; i++) {
                rotations[i].set(pose.r[i]);
                centers[i].set(localPivot[i]).rotate(rotations[i]).add(pose.p[i]);
            }
            if (silkFlow == null)
                silkFlow = new SilkFlow();
            if (previous != null)
                silkFlow.advance(previous.rotations, rotations, smoothAccel, smoothVel);
            silkFlow.snapshot(silk);
            fitFold(centers);
            for (int i = 0; i < PARTS; i++) {
                if (previous == null)
                    velocity[i].zero();
                else
                    velocity[i].set(centers[i]).sub(previous.centers[i]);
                // Use a single shared slope at both ends of adjacent Hermite spans.
                // Only the current tick's interior knots can use lookahead.
                tangent[i].set(velocity[i]);
            }
        }
    }

    private SpineImpact impact, fadingImpact;

    void impact(int event) {
        SpineImpact reuse = fadingImpact;
        fadingImpact = impact;
        impact = reuse == null ? new SpineImpact() : reuse;
        impact.begin(simulatedTick, event);
    }

    private final Shot[] shots = new Shot[4];
    private int simulatedTick = Integer.MIN_VALUE;
    private float sampledPartial = -1;
    private RenderFrame lastRenderResult;
    private Pose interpolationScratch;

    private final Spring1D cadence = new Spring1D();
    private float swimPhase, quietPhase, lastSwimMul = 1f;

    float lastSwimSpeedMul() {
        return lastSwimMul;
    }

    private float localClock = -500f, prevLocalClock = -500f, windTotal = 40f;
    private int lastCastId;
    private float transitionAge, launchAge;
    private final Vector3f[] entryDir = new Vector3f[LINKS];
    private float floor = -1e4f;
    private float flightPlane = Float.NEGATIVE_INFINITY;
    private boolean duel;
    private int collapseTicks;
    private float[] fallTurns;
    private String appliedLanding = "";
    private float[] restingDrop;
    private static final int[] CONTACT_LINKS = { 0, 9, 20, 32, 45, 58, 71, 83 };
    private int nextContact, contactTick;
    private List<Touchdown> landings = List.of();

    record Touchdown(int tick, int link, Vec3 ground, Vec3 side, float radius) {}

    List<Touchdown> landings() {
        return landings;
    }

    // Contact is measured from the solved spine, once per tick on each side.
    // Skip a section suspended across a gap instead of throwing snow in the air.
    Touchdown touchdown(Collider ground) {
        if (collapseTicks <= 0 || collapseTicks > 112 || nextContact >= CONTACT_LINKS.length
                || collapseTicks < contactTick || now == null || ground == null)
            return null;
        int link = CONTACT_LINKS[nextContact];
        Vec3 point = worldLink(solvedRoot, link);
        double y = ground.smoothGroundY(point.x / scale, point.z / scale, point.y / scale) * scale;
        float radius = WORLD_RAD[link] * scale;
        double gap = point.y - radius - y;
        if (!Double.isFinite(y) || gap < -.45 || gap > .72) {
            if (collapseTicks >= Math.max(28, contactTick + 7)) {
                nextContact++;
                contactTick = collapseTicks + 3;
            }
            return null;
        }
        Vec3 along = worldLink(solvedRoot, link + 3).subtract(worldLink(solvedRoot, link - 3));
        Vec3 side = new Vec3(along.z, 0, -along.x).normalize();
        Touchdown hit = new Touchdown(collapseTicks, link, new Vec3(point.x, y, point.z), side, radius);
        nextContact++;
        contactTick = collapseTicks + (link < 20 ? 5 : 6);
        // Rendering may still be using the last snapshot.
        var events = new ArrayList<>(landings);
        events.add(hit);
        landings = List.copyOf(events);
        return hit;
    }

    void support(float worldY) {
        flightPlane = worldY / scale;
    }

    void duel(boolean active) {
        duel = active;
    }

    void collapse(int ticks) {
        if (ticks == 0 && collapseTicks == 0)
            return;
        collapseTicks = ticks;
        if (ticks == 0) {
            fallTurns = null;
            appliedLanding = "";
            restingDrop = null;
            landings = List.of();
            nextContact = contactTick = 0;
        } else if (restingDrop == null) {
            restingDrop = new float[LINKS];
        }
    }

    // The client runs three solver steps per tick and can see a different
    // bend at the instant of death. Agree on the fall direction before impact.
    String landingData() {
        if (fallTurns == null)
            return "";
        var bytes = java.nio.ByteBuffer.allocate(LINKS * Float.BYTES);
        bytes.asFloatBuffer().put(fallTurns);
        return java.util.Base64.getEncoder().encodeToString(bytes.array());
    }

    void applyLanding(String data) {
        if (data.isEmpty() || data.equals(appliedLanding))
            return;
        appliedLanding = data;
        if (data.length() != 4 * ((LINKS * Float.BYTES + 2) / 3))
            return;
        try {
            byte[] bytes = java.util.Base64.getDecoder().decode(data);
            if (bytes.length != LINKS * Float.BYTES)
                return;
            float[] turns = new float[LINKS];
            java.nio.ByteBuffer.wrap(bytes).asFloatBuffer().get(turns);
            for (float turn : turns)
                if (!Float.isFinite(turn))
                    return;
            fallTurns = turns;
        } catch (IllegalArgumentException ignored) {
            // Keep the locally computed direction when loading damaged data.
        }
    }

    static float courtYaw(Vec3 offset, float heading) {
        if (offset.horizontalDistanceSqr() < 4)
            return heading;
        float tangent = (float) Math.toDegrees(Math.atan2(offset.z, offset.x));
        return Math.abs(Math.IEEEremainder(tangent - heading, 360)) <= 90 ? tangent : tangent + 180;
    }

    // Integrate the measured links rather than spacing them by index. The
    // waist stays inside the four turrets and the last turn clears the head.
    void courtCourse(Vec3 offset, float yaw, Vec3 witness) {
        fallTurns = new float[LINKS];
        double x = offset.x, z = offset.z, turn = Math.toRadians(yaw);
        double hand = x * Math.cos(turn) + z * Math.sin(turn) > 0 ? -1 : 1;
        double distance = witness.horizontalDistance();
        for (int i = 1; i < LINKS; i++) {
            double radius = Math.hypot(x, z);
            double target = 10.2 + 2.1 * smooth((arc[i] / arc[LINKS - 1] - .68f) / .32f);
            if (radius > 1) {
                // Start the bend before reaching the winning player. Make
                // room on their side without pushing the far side off court.
                if (distance > 5 && distance < 17) {
                    double aheadX = x + Math.sin(turn) * 3, aheadZ = z - Math.cos(turn) * 3;
                    double facing = (witness.x * aheadX + witness.z * aheadZ)
                            / (distance * Math.max(1, Math.hypot(aheadX, aheadZ)));
                    double ease = smooth((float) ((facing - .25) / .67));
                    double lane = distance < 9 ? Math.max(target, Math.min(12.4, distance + 4.4))
                            : Math.min(target, Math.max(6.3, distance - 4.7));
                    target += (lane - target) * ease;
                }
                double out = Math.clamp(.29 * (target - radius), -.85, 1.15);
                double wanted = Math.atan2(out * x - hand * z, -out * z - hand * x);
                turn += Math.clamp(Math.IEEEremainder(wanted - turn, 2 * Math.PI), -.16, .16);
            }
            fallTurns[i] = (float) turn;
            x += length[i] * scale * Math.sin(turn);
            z -= length[i] * scale * Math.cos(turn);
        }
    }

    // Preserve the heading of each bend as weight transfers to the ground. A
    // vertical dive has no reliable horizontal tangent, so carry the preceding
    // bend through that section instead of folding the neck back on itself.
    private void landingCourse(Vector3f[] joints, float yaw) {
        fallTurns = new float[LINKS];
        float turn = -yaw;
        for (int i = 1; i < LINKS; i++) {
            int a = Math.max(0, i - 4), b = Math.min(LINKS - 1, i + 4);
            float x = joints[b].x - joints[a].x, z = joints[b].z - joints[a].z;
            if (x * x + z * z > .025f * (b - a) * (b - a)) {
                float diff = (float) Math.IEEEremainder(Math.atan2(x, -z) - turn, 2 * Math.PI);
                turn += Math.clamp(diff, -.105f, .105f);
            }
            fallTurns[i] = turn;
        }
    }
    private LevelCollider cachedCollider;
    private Level cachedLevel;
    private WhiteDragon serverDragon;
    private Pose old, pose;
    private Pose[] poseRing;
    private int poseRingIdx;
    private Vector3f[] velOld, velNew;

    private static float smooth(float a) {
        a = Math.clamp(a, 0f, 1f);
        return a * a * (3f - 2f * a);
    }

    static float chestWeight(int i) {
        return smooth((i - 10f) / 6f) * smooth((35f - i) / 7f);
    }

    static float waistWeight(int i) {
        return smooth((i - 26f) / 6f) * smooth((52f - i) / 6f);
    }

    private static float smoother(float a) {
        a = Math.clamp(a, 0f, 1f);
        return a * a * a * (a * (a * 6f - 15f) + 10f);
    }

    private static float easeIn(float a) {
        a = Math.clamp(a, 0f, 1f);
        return a * a;
    }

    private static float pulseBell(float t, float peak, float rise, float fall) {
        if (t < peak - rise || t > peak + fall)
            return 0f;
        if (t <= peak)
            return easeIn(1f - (peak - t) / Math.max(0.01f, rise));
        return (float) Math.pow(1f - (t - peak) / Math.max(0.01f, fall), 1.8);
    }

    private static float tuckWindow(float clock, float start, float peak, float end) {
        return smoother((clock - start) / (peak - start)) * smoother((end - clock) / (end - peak));
    }

    // Shared with the flight controller. Hold the compressed bow for the last
    // six ticks and spring free over the first three ticks of the lunge.
    static float coil(float clock) {
        return smoother((clock + 14f) / 8f) * smoother(1f - clock / 3f);
    }

    private static float clawBeat(float time) {
        // Lead the hit by the shoulder spring's response time.
        return smoother((time + 13f) / 7f) * smoother((-time - 1f) / 3f)
                - .38f * smoother((time + 4f) / 3f) * smoother((6f - time) / 6f);
    }

    private static float bite(float time) {
        return .61f * tuckWindow(time, -3f, 1.5f, 9f) + .12f * tuckWindow(time, 8f, 11f, 15f);
    }

    // Underdamped lateral inertia, integrated identically at 20 and 60 Hz.
    // The tail crosses its rest line once the turn or strike stops driving it.
    private void swingTail(float load, float dt) {
        float d = tailArc - load;
        float e = (float) Math.exp(-.095f * dt), c = (float) Math.cos(.31f * dt), s = (float) Math.sin(.31f * dt);
        tailArc = load + e * (d * c + (tailRate + .095f * d) * s / .31f);
        tailRate = e * (tailRate * c - (.095f * tailRate + (.31f * .31f + .095f * .095f) * d) * s / .31f);
    }

    void hurtTime(int ticks) {
        if (ticks > lastHurtTime && flinchAge >= 8f) {
            flinchAge = 0f;
            flinchSign = -flinchSign;
        }
        lastHurtTime = ticks;
    }

    private static Vector3f diff(Vector3f a, Vector3f b) {
        return new Vector3f(a).sub(b);
    }

    // Keep the skull at ring 01 and its seven child joints at their authored
    // sockets even between substeps, when independent position lerps would slip.
    private static void bindHead(Vector3f[] p, Quaternionf[] r, Vector3f tmp) {
        int neck = segment[0];
        p[HEAD].set(localPivot[HEAD]).rotate(r[neck]).add(p[neck])
                .sub(tmp.set(localPivot[HEAD]).rotate(r[HEAD]));
        for (int i = 0; i <= 6; i++) {
            p[i].set(localPivot[i]).rotate(r[HEAD]).add(p[HEAD])
                    .sub(tmp.set(localPivot[i]).rotate(r[i]));
        }
    }

    // Re-seat the train after interpolation too. Its tip shares the
    // moving knot on the central shaft, not the centre of the last ring.
    private static void bindTrain(Vector3f[] p, Quaternionf[] r, Vector3f tmp) {
        for (int i = TRAIN; i <= TIP; i++) {
            int parent = i == TIP ? TRAIN : segment[LINKS - 1];
            p[i].set(localPivot[i]).rotate(r[parent]).add(p[parent])
                    .sub(tmp.set(localPivot[i]).rotate(r[i]));
        }
    }

    static Vector3f pearlPivot() {
        return new Vector3f(localPivot[PEARL]);
    }

    static org.joml.Vector3fc pivotRef(int part) {
        return localPivot[part];
    }

    static Vector3f pearlPivotRef() {
        return localPivot[PEARL];
    }

    static Vector3f joint(RenderPose pose, int parent, int joint) {
        return new Vector3f(localPivot[joint]).rotate(pose.rotation(parent)).mul(pose.meshScale(parent))
                .add(pose.x(parent), pose.y(parent), pose.z(parent));
    }

    static Vector3f skullForward(RenderPose pose) {
        return new Vector3f(SKULL_FORWARD).rotate(pose.rotation(HEAD)).normalize();
    }

    static Vector3f skullUp(RenderPose pose) {
        return new Vector3f(SKULL_UP).rotate(pose.rotation(HEAD)).normalize();
    }

    // long.py: 23 units from HINGE, midway between the palate (6.5°)
    // and the animated chin (6.5° + 12.7° before it opens).
    static Vector3f breathOrigin(RenderPose pose) {
        float reach = 23 * 1.114f * .164f * 5.82f / 16 * HEAD_SIZE * pose.meshScale(HEAD);
        var upper = new Vector3f(SKULL_FORWARD).mul(.99357f).fma(-.11320f, SKULL_UP).rotate(pose.rotation(HEAD));
        var lower = new Vector3f(SKULL_FORWARD).mul(.94438f).fma(-.32887f, SKULL_UP).rotate(pose.rotation(0));
        return joint(pose, HEAD, 0).fma(.5f * reach, upper.add(lower));
    }

    static Vector3f joint(Pose pose, int parent, int joint) {
        return new Vector3f(localPivot[joint]).rotate(pose.r[parent]).mul(pose.meshScale(parent)).add(pose.p[parent]);
    }

    static Vector3f skullForward(Pose pose) {
        return new Vector3f(SKULL_FORWARD).rotate(pose.r[HEAD]).normalize();
    }

    static Vector3f skullUp(Pose pose) {
        return new Vector3f(SKULL_UP).rotate(pose.r[HEAD]).normalize();
    }

    private static Vector3f v(Vec3 a) {
        return new Vector3f((float) a.x, (float) a.y, (float) a.z);
    }

    // Reach with the nearer forelimb. Rotate the elbow and shoulder, preserving all bone lengths.
    private void bracePalm(Vector3f[] p, Quaternionf[] r, double x, double y, double z) {
        if (footing == null || brace <= 0)
            return;
        Vector3f target = new Vector3f((float) (footing.x - x), (float) (footing.y - y) + .56f,
                (float) (footing.z - z));
        Vector3f foot = new Vector3f(), hinge = new Vector3f(), goal = new Vector3f();
        if (plantedLeg < 0) {
            float a = foot.set(localPivot[8]).rotate(r[8]).add(p[8]).distanceSquared(target);
            float b = foot.set(localPivot[16]).rotate(r[16]).add(p[16]).distanceSquared(target);
            plantedLeg = a < b ? 0 : 2;
        }
        int root = 7 + 4 * plantedLeg, palm = root + 1;
        Quaternionf delta = new Quaternionf();
        for (int step = 0; step < 6; step++) {
            boolean elbow = (step & 1) == 0;
            int joint = elbow ? root + 2 : root;
            hinge.set(elbow ? localPivot[joint] : shoulder[plantedLeg]).rotate(r[joint]).add(p[joint]);
            foot.set(localPivot[palm]).rotate(r[palm]).add(p[palm]).sub(hinge);
            goal.set(target).sub(hinge);
            if (foot.lengthSquared() < 1e-5f || goal.lengthSquared() < 1e-5f)
                break;
            float angle = Math.min(foot.angle(goal), elbow ? .23f : .28f);
            foot.cross(goal);
            if (foot.lengthSquared() < 1e-6f)
                continue;
            delta.rotationAxis(angle * brace, foot.normalize());
            for (int part = elbow ? palm : root; part <= root + 3; part++)
                rotatePartAround(p, r, part, hinge, delta);
        }
    }

    private static void rotatePartAround(Vector3f[] pos, Quaternionf[] rot, int idx, Vector3f pivot, Quaternionf q) {
        pos[idx].sub(pivot).rotate(q).add(pivot);
        rot[idx].premul(q).normalize();
    }

    // Flex at the palm socket. The talons keep their spread as the forearm
    // banks. Fade out horizon compensation as the flight path goes vertical.
    // Probe the moving line in its own frame. The forehead, jaw and
    // pearl keep their pose. Only a whisker close to the halo yields.
    static void clearWhiskers(Vector3f[] p, Quaternionf[] r, Vector3f bead) {
        float margin = 10.65f * .164f * ITEM_SCALE / 16;
        Vector3f ray = new Vector3f(), toward = new Vector3f(), near = new Vector3f(), axis = new Vector3f();
        for (int side = 0; side < 2; side++) {
            int i = 5 + side;
            Vector3f base = localPivot[i];
            Vector3f local = diff(bead, p[i]).rotate(new Quaternionf(r[i]).conjugate());
            float best = margin * margin;
            Vector3f a = base;
            for (Vector3f b : WHISKERS[side]) {
                ray.set(b).sub(a);
                float t = Math.clamp(toward.set(local).sub(a).dot(ray) / ray.lengthSquared(), 0f, 1f);
                float d = ray.mul(t).add(a).distanceSquared(local);
                if (d < best) {
                    best = d;
                    near.set(ray);
                }
                a = b;
            }
            if (best >= margin * margin)
                continue;
            ray.set(near).sub(base);
            toward.set(local).sub(base).cross(ray, axis);
            if (axis.lengthSquared() < 1e-9f || ray.lengthSquared() < 1e-6f)
                continue;
            float angle = Math.min(.28f, 1.12f * (margin - (float) Math.sqrt(best)) / ray.length());
            Vector3f fixed = new Vector3f(base).rotate(r[i]).add(p[i]);
            r[i].rotateAxis(angle, axis.normalize()).normalize();
            p[i].set(fixed).sub(ray.set(base).rotate(r[i]));
        }
    }

    private static void flexPalm(Vector3f[] p, Quaternionf[] r, int leg, Vector3f back, Vector3f lateral,
            float side, float pitch, float weight,
            Vector3f sUp, Vector3f sSky, Vector3f sZ, Vector3f sCenter, Vector3f sTmp,
            Matrix3f sMat, Quaternionf sPose) {
        int i = 8 + 4 * leg;
        if (weight <= 0)
            return;
        sUp.set(lateral).cross(back).normalize();
        float level = 1f - smooth((Math.abs(back.y) - .72f) / .23f);
        sSky.set(0, 1, 0).fma(-back.y, back);
        if (sSky.lengthSquared() > 1e-5f && sSky.dot(sUp) > 0)
            sUp.lerp(sSky.normalize(), .88f * level * smooth(sUp.y / .5f)).normalize();
        sZ.set(back).cross(sUp).normalize();
        float slope = (float) Math.asin(Math.clamp(back.y, -1f, 1f));
        // During ascent cant the palm medially instead of pitching the
        // hooked ends past the wrist. Ease into the last few degrees.
        float flex = pitch - .94f * level * slope;
        if (flex > .74f)
            flex = .74f + .105f * (float) Math.tanh((flex - .74f) / .105f);
        float cant = .26f + .70f * smooth((-slope + .115f) / .54f);
        // In a nose-down dive, turn the three digits toward the keel.
        // Roll about the knuckle line only as far as the wrist can follow.
        float dive = (leg & 1) == 0 ? smooth((back.y - .27f) / .49f) : 0f;
        sMat.set(back, sUp, sZ);
        sPose.setFromNormalized(sMat).rotateX(side * cant).rotateY(-.082f * side).rotateZ(flex);
        if (dive > 0f) {
            float y = sPose.transformPositiveY(sTmp).y;
            float zTilt = -side * sPose.transformPositiveZ(sTmp).y;
            float roll = Math.min(.84f * dive, Math.max(0f, (float) (Math.atan2(zTilt, y)
                    + Math.acos(Math.min(1., .49 / Math.hypot(y, zTilt))))));
            sPose.rotateX(-side * roll).rotateY(-side * .31f * dive);
        }
        sPose.mul(palmInverse[leg]).normalize();
        sCenter.set(localPivot[i]).rotate(r[i]).add(p[i]);
        r[i].slerp(sPose, weight).normalize();
        p[i].set(sCenter).sub(sTmp.set(localPivot[i]).rotate(r[i]));
    }

    private void remember(Vec3 p, Vector3f headFwd) {
        if (count >= 2) {
            Vec3 prevBack = trace[(first + 1) % trace.length].subtract(trace[first]);
            double pb2 = prevBack.lengthSqr();
            if (pb2 > 1e-6) {
                double pbDot = (prevBack.x * headFwd.x + prevBack.y * headFwd.y + prevBack.z * headFwd.z)
                        / Math.sqrt(pb2);
                if (pbDot > 0.70) {
                    count = 1;
                    travelLength = 0;
                    trace[first] = p;
                    return;
                }
            }
        }
        if (count > 0) {
            Vec3 mv = p.subtract(trace[first]);
            double d2 = mv.lengthSqr();
            if (d2 < .0004)
                return;
            double mvLen = Math.sqrt(d2);
            double mvDot = (mv.x * headFwd.x + mv.y * headFwd.y + mv.z * headFwd.z) / mvLen;
            if (mvDot < -0.18) {
                // Only wipe the breadcrumb history on genuine major reversal/teleport, never transient side-slip.
                if ((mvDot < -0.78 && mvLen > 0.65) || d2 > 49.0) {
                    count = 1;
                    travelLength = 0;
                    trace[first] = p;
                }
                return;
            }
            travelLength = Math.min(arc[LINKS - 1], travelLength + (float) mvLen);
            if (d2 > 0.12 && d2 < 64.0) {
                int steps = Math.min(8, (int) Math.ceil(mvLen / 0.22));
                Vec3 prevP = trace[first];
                for (int s = 1; s < steps; s++) {
                    double f = (double) s / steps;
                    first = (first + trace.length - 1) % trace.length;
                    trace[first] = prevP.lerp(p, f);
                    count = Math.min(count + 1, trace.length);
                }
            }
        }
        first = (first + trace.length - 1) % trace.length;
        trace[first] = p;
        count = Math.min(count + 1, trace.length);
    }

    // Smooth arc-length resampled path tangents with 5-tap binomial smoothing.
    private Vector3f[] path() {
        var dirs = bufDirs;
        java.util.Arrays.fill(dirs, null);
        measured = 0;
        if (count < 2)
            return dirs;
        var samples = bufSamples;
        Vec3 base = trace[first];
        samples[0].zero();
        int maxValid = 0;
        int j = 1;
        double start = 0;
        for (int i = 1; i < LINKS && j < count; i++) {
            double target = arc[i] * TRAIL_SCALE;
            while (j < count) {
                var a = trace[(first + j - 1) % trace.length];
                var b = trace[(first + j) % trace.length];
                double len = a.distanceTo(b);
                if (len < 1e-6) {
                    j++;
                    continue;
                }
                if (start + len < target) {
                    start += len;
                    j++;
                    continue;
                }
                double frac = Math.clamp((target - start) / len, 0.0, 1.0);
                samples[i].set(
                        (float) (a.x - base.x + (b.x - a.x) * frac),
                        (float) (a.y - base.y + (b.y - a.y) * frac),
                        (float) (a.z - base.z + (b.z - a.z) * frac));
                maxValid = i;
                if (target <= travelLength)
                    measured = i;
                break;
            }
        }
        if (maxValid < 1)
            return dirs;
        var raw = bufRaw;
        for (int i = 1; i <= maxValid; i++) {
            Vector3f a = samples[Math.max(0, i - 1)];
            Vector3f b = samples[Math.min(maxValid, i + 1)];
            Vector3f d = sDiffTmp.set(b).sub(a);
            if (d.lengthSquared() < 1e-8f)
                d.set(samples[i]).sub(samples[i - 1]);
            if (d.lengthSquared() > 1e-8f)
                raw[i].set(d).normalize();
            else
                raw[i].set(0, 0, 1);
        }
        final float[] w = { 1f, 4f, 6f, 4f, 1f };
        for (int i = 1; i <= maxValid; i++) {
            Vector3f acc = sDiffTmp.zero();
            for (int k = -2; k <= 2; k++) {
                int idx = Math.clamp(i + k, 1, maxValid);
                acc.fma(w[k + 2], raw[idx]);
            }
            if (acc.lengthSquared() > 1e-8f)
                dirs[i] = bufDirPool[i].set(acc).normalize();
        }
        return dirs;
    }

    /** Fair the route over the length of the animal. A tight reversal at the
     * muzzle must not be copied as a hairpin at every joint behind it. */
    private void guideCourse(Vector3f back, Vector3f[] path, int tracked, float speed, float dt) {
        course[0].set(back);
        float flowing = smooth((speed - .04f) / .34f);
        float k = 1f - (float) Math.exp(-dt * (.55f + flowing * .85f));
        float propagate = 1f - (float) Math.exp(-dt * (1.3f + flowing * .45f));
        for (int i = 1; i < LINKS; i++) {
            float u = arc[i] / arc[LINKS - 1];
            Vector3f old = course[i], want = courseTarget;
            if (i <= tracked) {
                // Smooth over physical distance, not the number of frames.
                want.set(path[i]).mul(2f).add(path[Math.max(1, i - 6)]).add(path[Math.min(i + 6, tracked)]);
                // The rear clears terrain on a shallower glide than the head.
                want.y *= (.68f + .32f * flowing) * (1f - .52f * smooth((u - .14f) / .55f));
                if (i < 14) {
                    float align = smooth((.35f - want.dot(back)) / .72f) * (1f - smooth((i - 3f) / 11f));
                    want.lerp(back, align);
                }
                if (want.lengthSquared() < 1e-5f)
                    want.set(path[i]);
                want.normalize();
            } else if (now == null) {
                want.set(back).rotateY(.32f * (float) Math.sin(6.28f * u));
            } else {
                want.set(course[i - 1]);
                // During takeoff the untravelled portion has no altitude
                // history. Let the climb flatten gradually beyond the trail
                // instead of projecting a steep ascent all the way to earth.
                if (want.y < 0f) {
                    want.y *= 1f - .085f * smooth((-want.y - .08f) / .4f);
                    want.normalize();
                }
            }
            if (now == null)
                old.set(want);
            else {
                float blend = i <= tracked ? k : propagate;
                if (old.dot(want) < -.75f) {
                    // No normalized interpolation through zero on a reversal.
                    float side = old.z * want.x - old.x * want.z;
                    if (Math.abs(old.y) > .92f)
                        old.rotateX(.095f * dt);
                    else
                        old.rotateY(Math.copySign(.095f * dt, side));
                } else
                    old.lerp(want, blend).normalize();
            }
        }
    }

    // Once the tail passes the strike line, its actual arc becomes the new
    // trail. Replaying the old trail backwards would whip it across the arena twice.
    private void carrySweep(Vec3 origin) {
        first = 0;
        count = LINKS;
        trace[0] = origin;
        for (int i = 1; i < LINKS; i++) {
            course[i].set(now[i]).sub(now[i - 1]).normalize();
            trace[i] = trace[i - 1].add(course[i].x * length[i] * TRAIL_SCALE,
                    course[i].y * length[i] * TRAIL_SCALE, course[i].z * length[i] * TRAIL_SCALE);
        }
        sweepRecovering = true;
        travelLength = arc[LINKS - 1];
    }

    /** Throw a wide, mostly horizontal C around the marked sector. Unroll the
     * initial heading along arc length so the tip never takes a shortcut across
     * the chest when its target crosses 180 degrees. */
    private void sweepCourse(int i, float u, float clk, Vector3f dir, float yaw) {
        float load = smoother((clk + 36f - 5f * u) / (27f - 4f * u));
        float release = smoother((32f - clk - 5f * (1f - u)) / 23f);
        float weight = load * smooth((u - .012f) / .105f);
        if (weight <= 0f || release <= 0f)
            return;
        float through = smoother((clk + 10f - 3f * u) / 13f);
        float start = .91f + .39f * through, shoulder = 1.27f + .47f * through;
        float waist = 3.39f + 1.06f * through, tip = 4.07f + .82f * through;
        float target = u < .25f ? start + (shoulder - start) * u * 4
                : u < .65f ? shoulder + (waist - shoulder) * (u - .25f) / .40f
                        : waist + (tip - waist) * (u - .65f) / .35f;
        float a = sweepFrom[i] + weight * (target - sweepFrom[i]);
        float pitch = .09f * (float) Math.cos(6.28f * u) - .165f * smooth((u - .35f) / .5f);
        sweepDir.set((float) Math.sin(a), pitch, -(float) Math.cos(a)).rotateY(-yaw).normalize();
        float blend = release * smooth(weight / .26f);
        dir.lerp(sweepDir, blend);
        if (dir.lengthSquared() < 1e-6f)
            dir.set(sweepDir);
        dir.normalize();
    }

    float smoothClock(float partial) {
        return prevLocalClock + (localClock - prevLocalClock) * Math.clamp(partial, 0f, 1f);
    }

    private int tier = 1;
    private boolean contact, engaged, ascended;
    private final Spring1D engagement = new Spring1D();
    private final Spring1D moveYawSpring = new Spring1D();
    private final Spring1D combatSpring = new Spring1D();
    private float restLid, previousLid;

    float lid(float partial) {
        return previousLid + (restLid - previousLid) * Math.clamp(partial, 0f, 1f);
    }

    float combatLevel() {
        return combatSpring.val;
    }

    static void lidTransform(float amount, org.joml.Matrix4f out) {
        // Project the shell onto the plane through the authored upper lashes
        // along skull up. Preserve the width and the spacing of the two eyes.
        float k = 1 - Math.clamp(amount, .01f, 1f);
        float x = SKULL_UP.x, y = SKULL_UP.y, z = SKULL_UP.z;
        float h = k * 32.81726f * .164f * ITEM_SCALE / 16;
        out.set(1 - k * x * x, -k * x * y, -k * x * z, 0,
                -k * y * x, 1 - k * y * y, -k * y * z, 0,
                -k * z * x, -k * z * y, 1 - k * z * z, 0,
                h * x, h * y, h * z, 1);
    }

    void expression(int phase, boolean struck) {
        expression(phase, struck, false, false);
    }

    void expression(int phase, boolean struck, boolean engaged, boolean ascended) {
        tier = phase;
        contact = struck;
        this.engaged = engaged;
        this.ascended = ascended;
    }

    private Vec3 footing;
    private float riteClock;
    private boolean mutedThunder;
    private int plantedLeg = -1;
    private float brace;

    private int descent = -1;
    private float descentYaw;

    private void updateContext(WhiteDragon d) {
        int arrival = d.arrivalAge();
        // Hand off the actual curved spine to the same travelling transition
        // used for interrupted attacks. The head can bank before the waist.
        if (descent >= Descent.ROAR && arrival < 0 && now != null) {
            captureCourse();
            step.releaseAge = 0;
        }
        descent = arrival;
        descentYaw = d.heading();
        mutedThunder = (d.severedHorns() & CombatMechanics.TEMPEST) != 0;
        BlockPos anchor = d.footing();
        if (anchor.equals(BlockPos.ZERO)) {
            footing = null;
            plantedLeg = -1;
        } else {
            footing = Vec3.atBottomCenterOf(anchor.above()).scale(1.0 / scale);
            brace = smoother((43 - d.clock()) / 14f) * smoother((d.clock() - 13) / 10f);
        }
        expression(d.visualPhase(), d.contact() > 0, d.isEngaged(), d.isAscended());
        floor = (float) ((d.floor() - d.getY()) / scale - RENDER_Y_OFFSET);
        support(d.support());
        duel(d.lastStand());
        collapse(d.deathTime);
        if (d.deathTime > 0)
            applyLanding(d.landingData());
        hurtTime(d.hurtTime);
        Level lvl = d.level();
        if (lvl != cachedLevel) {
            cachedLevel = lvl;
            cachedCollider = lvl == null ? null : new LevelCollider(lvl, scale);
        }
    }

    void stepServer(WhiteDragon d) {
        updateContext(d);
        serverDragon = d;
        try {
            stepServerOnly(d.position(), d.heading(), d.tickCount, d.casting(), d.clock(), cachedCollider, d.posture(),
                    d.aim(), d.watchedEye());
        } finally {
            serverDragon = null;
        }
    }

    // Continue the falling spine without clearing terrain or assembling the
    // render mesh each tick. Only the final, grounded pose needs its limbs.
    Touchdown settleServer(WhiteDragon d) {
        updateContext(d);
        stepServerOnly(d.position(), d.heading(), d.tickCount, 0, -500, cachedCollider, 2, d.heading(), null);
        return touchdown(cachedCollider);
    }

    RenderPose restPose() {
        step.compose(poseOrigin, 1f, cachedCollider);
        Pose result = new Pose(vectors(PARTS), rotations(PARTS), scale);
        for (int i = 0; i < PARTS; i++) {
            result.p[i].set(pose.p[i]).mul(scale);
            result.r[i].set(pose.r[i]);
        }
        fitFrame(result, new Vector3f());
        return new RenderPose(result);
    }

    /** Single server substep, without render mesh assembly. */
    void stepServerOnly(Vec3 origin, float heading, int tick, int cast, int clock, Collider collider, int posture,
            float aim, Vec3 eye) {
        if (now != null && serverSimulatedTick == tick)
            return;
        if (collider instanceof LevelCollider level)
            level.beginTick();
        watchedEye = eye == null ? null : eye.scale(1.0 / scale);
        aimYaw = aim;
        riteClock = posture == ROARING ? clock : 0;
        if (cast == 0)
            clock = -500;
        origin = origin.scale(1.0 / scale);
        boolean reset = now == null || tick != serverSimulatedTick + 1;
        if (!reset && origin.distanceToSqr(lastServerPos) > 64)
            rebase(origin);
        serverSimulatedTick = tick;
        lastServerPos = origin;
        if (reset) {
            resetSolver(origin, heading, tick, cast, clock);
        }
        subStep(origin, heading, tick, cast, clock, 1f, collider, posture, false);
    }

    // Simulate exactly once per client tick, including while off camera. Never drop time
    // when a render frame spans multiple ticks, or run physics twice for a second view.
    void clientTickFallback(WhiteDragon d) {
        if (shots[3] != null && simulatedTick == d.tickCount)
            return;
        updateContext(d);
        Vec3 endpoint = d.position();
        if (descent >= 0) {
            Vec3 entry = Vec3.atCenterOf(d.stormCenter()).add(Descent.path(descent, descentYaw));
            endpoint = entry.lerp(endpoint, Descent.ramp(descent, Descent.ROAR + 7, Descent.END));
        }
        advanceClient(endpoint, d.heading(), d.tickCount, d.casting(), d.clock(), cachedCollider, d.posture(),
                d.aim(), d.watchedEye());
        if (d.deathTime > 0)
            touchdown(cachedCollider);
    }

    void advanceClient(Vec3 raw, float yaw, int tick, int cast, int clock, Collider collider, int posture) {
        advanceClient(raw, yaw, tick, cast, clock, collider, posture, yaw);
    }

    void advanceClient(Vec3 raw, float yaw, int tick, int cast, int clock, Collider collider, int posture, float aim) {
        advanceClient(raw, yaw, tick, cast, clock, collider, posture, aim, null);
    }

    void advanceClient(Vec3 raw, float yaw, int tick, int cast, int clock, Collider collider, int posture, float aim,
            Vec3 eye) {
        if (shots[3] != null && simulatedTick == tick)
            return;
        watchedEye = eye == null ? null : eye.scale(1.0 / scale);
        aimYaw = aim;
        riteClock = posture == ROARING ? clock : 0;
        if (collider instanceof LevelCollider level)
            level.beginTick();
        if (cast == 0)
            clock = -500;
        raw = raw.scale(1.0 / scale);
        previousLid = restLid;
        // A client can skip updating a nearby entity for several ticks. Resume
        // from its last solved pose; straightening it here whips the tail across
        // the screen. The normal filters bridge the gap without replaying hits.
        boolean reset = shots[3] == null || tick < simulatedTick || tick - simulatedTick > 20;
        boolean correction = !reset && raw.distanceToSqr(lastSubRawPos) > 64;
        simulatedTick = tick;
        lastRenderResult = null;
        if (reset || correction) {
            visualRoot.reset(raw);
            if (correction) {
                rebase(raw);
            } else {
                visualYaw.reset(yaw);
                resetSolver(raw, yaw, tick, cast, clock);
                subStep(raw, yaw, tick, cast, clock, SUB_DT, collider, posture);
            }
            for (int i = 0; i < shots.length; i++) {
                if (shots[i] == null)
                    shots[i] = new Shot();
                shots[i].capture(poseOrigin, visualYaw.val, localClock, pose, null);
            }
        } else {
            // Keep the previous tick's endpoint, recycle the other three samples.
            Shot spare = shots[0];
            shots[0] = shots[3];
            shots[3] = spare;
            float delta = (float) Math.IEEEremainder(yaw - lastSubRawYaw, 360);
            for (int i = 1; i <= 3; i++) {
                float f = i / 3f;
                visualRoot.step(lastSubRawPos.lerp(raw, f), 1.45, SUB_DT);
                visualYaw.stepAngle(lastSubRawYaw + delta * f, 1.65f, SUB_DT);
                subStep(visualRoot.pos(), visualYaw.val, tick - 1 + f, cast, clock - 1 + f, SUB_DT, collider, posture);
                shots[i].capture(poseOrigin, visualYaw.val, localClock, pose, shots[i - 1]);
                if (i > 1)
                    blendTangents(shots[i - 1], shots[i]);
            }
            for (int i = 1; i <= 3; i++)
                fitMidpoint(shots[i - 1], shots[i]);
        }
        lastSubRawPos = raw;
        lastSubRawYaw = yaw;
    }

    RenderFrame renderFrame(WhiteDragon d, float partialTick) {
        clientTickFallback(d);
        float t = Math.clamp(partialTick, 0f, 1f);
        if (lastRenderResult != null && t == sampledPartial)
            return lastRenderResult;
        sampledPartial = t;
        return lastRenderResult = interpolateClient(d.getPosition(t), t);
    }

    // Fit the interpolated mesh about each real attachment, never about the entity origin.
    private static void fitFrame(Pose frame, Vector3f tmp) {
        seat(frame, segment[0], HEAD, tmp);
        for (int child = 0; child <= 6; child++)
            seat(frame, HEAD, child, tmp);
        for (int i = TRAIN; i <= TIP; i++)
            seat(frame, i == TIP ? TRAIN : segment[LINKS - 1], i, tmp);
        for (int leg = 0; leg < 4; leg++) {
            int root = 7 + 4 * leg;
            Vector3f socket = tmp.set(shoulder[leg]).rotate(frame.r[root]).mul(frame.scale).add(frame.p[root]);
            float ratio = frame.meshScale(root) / frame.scale;
            for (int i = root; i < root + 4; i++)
                frame.p[i].sub(socket).mul(ratio).add(socket);
        }
        // Keep the pearl centered as it moves between palm and chin.
        frame.p[PEARL].fma(frame.scale - frame.meshScale(PEARL), tmp.set(localPivot[PEARL]).rotate(frame.r[PEARL]));
    }

    private static void seat(Pose frame, int parent, int child, Vector3f tmp) {
        frame.p[child].set(localPivot[child]).rotate(frame.r[parent]).mul(frame.meshScale(parent))
                .add(frame.p[parent]).fma(-frame.meshScale(child), tmp.set(localPivot[child]).rotate(frame.r[child]));
    }

    private static float monotone(float prior, float delta) {
        return prior * delta <= 0 ? 0 : 2 * prior * delta / (prior + delta);
    }

    private static void blendTangents(Shot knot, Shot next) {
        knot.vx = monotone((float) knot.vx, (float) next.vx);
        knot.vy = monotone((float) knot.vy, (float) next.vy);
        knot.vz = monotone((float) knot.vz, (float) next.vz);
        for (int i = 0; i < PARTS; i++) {
            var v = knot.velocity[i];
            var u = next.velocity[i];
            knot.tangent[i].set(monotone(v.x, u.x), monotone(v.y, u.y), monotone(v.z, u.z));
        }
    }

    // Only adjust the render samples, never the contacts or the hitboxes.
    private final Vector3f[] midSpine = vectors(LINKS);

    private boolean folded(int i, Vector3f a, Vector3f b) {
        float span = .77f * (length[i] + length[i - 1]);
        return a.distanceSquared(b) < span * span;
    }

    private void fitFold(Vector3f[] centers) {
        for (int i = 2; i < LINKS; i++) {
            if (!folded(i, centers[segment[i]], centers[segment[i - 2]]))
                continue;
            for (int j = 0; j < LINKS; j++)
                midSpine[j].set(centers[segment[j]]);
            fitSpine();
            for (int j = 0; j < LINKS; j++)
                midSpine[j].sub(centers[segment[j]]);
            for (int part = 0; part < PARTS; part++)
                centers[part].add(midSpine[attach[part]]);
            return;
        }
    }

    // Fit a compressed Hermite chord once per substep, never per draw.
    private void fitMidpoint(Shot a, Shot b) {
        for (int i = 0; i < LINKS; i++) {
            int j = segment[i];
            var p = midSpine[i].set(a.centers[j]).lerp(b.centers[j], .5f)
                    .fma(.125f, a.tangent[j]).fma(-.125f, b.tangent[j]);
            if (i > 0) {
                float d2 = p.distanceSquared(midSpine[i-1]), l2 = length[i] * length[i];
                if (d2 < .85f * l2 || d2 > 1.16f * l2 || i > 1 && folded(i, p, midSpine[i - 2]))
                    b.refit = true;
            }
        }
        if (!b.refit)
            return;
        if (b.midOffset == null)
            b.midOffset = vectors(LINKS);
        for (int i = 0; i < LINKS; i++)
            b.midOffset[i].set(midSpine[i]);
        fitSpine();
        for (int i = 0; i < LINKS; i++)
            b.midOffset[i].sub(midSpine[i]).negate();
    }

    private void fitSpine() {
        for (int pass = 0; pass < 8; pass++) {
            for (int i = 1; i < LINKS; i++) {
                if (i > 1) {
                    float minSpan = .84f * (length[i] + length[i-1]);
                    if (midSpine[i].distanceSquared(midSpine[i-2]) < minSpan * minSpan)
                        fitSpan(i-2, i, minSpan);
                }
                fitSpan(i-1, i, length[i]);
            }
        }
    }

    private void fitSpan(int from, int to, float span) {
        Vector3f a = midSpine[from], b = midSpine[to];
        Vector3f d = sDelta.set(b).sub(a);
        float distance = d.length();
        if (distance < 1e-6f)
            return;
        d.mul((1 - span / distance) * (from == 0 ? 1 : .5f));
        if (from != 0)
            a.add(d);
        b.sub(d);
    }

    RenderFrame interpolateClient(Vec3 raw, float t) {
        int k = Math.min(2, (int) (3 * t));
        float f = t * 3 - k;
        Shot a = shots[k], b = shots[k + 1];
        float u = f * f * (3 - 2 * f);
        float start = f * (1 - f) * (1 - f), end = -f * f * (1 - f);
        // Zero correction and zero derivative at both original knots.
        float correction = 16 * f * f * (1 - f) * (1 - f);
        Vec3 pivot = a.origin.lerp(b.origin, u).add(start * a.vx + end * b.vx,
                start * a.vy + end * b.vy, start * a.vz + end * b.vz);
        if (interpolationScratch == null)
            interpolationScratch = new Pose(vectors(PARTS), rotations(PARTS), scale);
        Pose frame = interpolationScratch;
        var p = frame.p;
        var r = frame.r;
        var rotatedPivot = new Vector3f();
        for (int i = 0; i < PARTS; i++) {
            Quaternionf from = a.rotations[i], to = b.rotations[i];
            // Tiny substep rotations are nearly collinear. Preserve spherical timing on larger turns.
            Quaternionf rotation = r[i];
            if (Math.abs(from.dot(to)) > .999f)
                from.nlerp(to, f, rotation);
            else
                from.slerp(to, f, rotation);
            if (i <= 6 || i == HEAD || i >= TRAIN && i <= TIP) {
                // Reattached below at the interpolated parent's socket.
                continue;
            }
            a.centers[i].lerp(b.centers[i], u, p[i])
                    .fma(start, a.tangent[i]).fma(end, b.tangent[i])
                    .sub(localPivot[i].rotate(rotation, rotatedPivot));
            if (b.refit)
                p[i].fma(correction, b.midOffset[attach[i]]);
            p[i].mul(scale);
        }
        if (impact != null)
            impact.apply(p, simulatedTick, t, scale);
        if (fadingImpact != null)
            fadingImpact.apply(p, simulatedTick, t, scale);
        // Scaled sockets are seated directly. An unscaled bind here would just be overwritten.
        if (scale == 1) {
            bindHead(p, r, rotatedPivot);
            bindTrain(p, r, rotatedPivot);
        } else {
            fitFrame(frame, rotatedPivot);
        }
        float clk = Math.abs(a.clock - b.clock) > 4 ? b.clock : a.clock + (b.clock - a.clock) * f;
        RenderPose result = new RenderPose(frame);
        result.silk = new float[SilkFlow.SIZE];
        for (int i = 0; i < result.silk.length; i++)
            result.silk[i] = a.silk[i] + (b.silk[i] - a.silk[i]) * f;
        return new RenderFrame(result, (float) (pivot.x * scale - raw.x), (float) (pivot.y * scale - raw.y),
                (float) (pivot.z * scale - raw.z),
                a.yaw + (b.yaw - a.yaw) * f, clk);
    }

    /** Headless entry point kept compatible with FlightTest and Course. */
    void step(Vec3 origin, float heading, int age, int clock, boolean attacking) {
        int castId = attacking ? (clock >= -45 && clock <= 40 ? Move.TAIL.ordinal() + 1 : Move.FROST.ordinal() + 1) : 0;
        step(origin, heading, age, castId, clock, null);
    }

    /** Advances one 20Hz tick as 3 smooth 60Hz sub-steps while maintaining exact tick-level Hermite endpoints. */
    void step(Vec3 origin, float heading, int age, int castId, int serverClock, Collider collider) {
        step(origin, heading, age, castId, serverClock, collider, 0);
    }

    void step(Vec3 origin, float heading, int age, int castId, int serverClock, Collider collider, int posture) {
        aimYaw = heading;
        watchedEye = null;
        boolean reset = lastStepOrigin == null || origin.distanceToSqr(lastStepOrigin) > 64.0;
        if (reset) {
            resetSolver(origin, heading, age, castId, serverClock);
            subStep(origin, heading, age, castId, serverClock, 1f, collider, posture);
            lastStepOrigin = origin;
            lastStepHeading = heading;
            return;
        }
        Pose tickStart = pose;
        Vector3f[] startVel = new Vector3f[PARTS];
        for (int i = 0; i < PARTS; i++)
            startVel[i] = new Vector3f(velNew[i]);

        Vec3 prevOrigin = lastStepOrigin;
        float prevHeading = lastStepHeading;
        float dYaw = (float) Math.IEEEremainder(heading - prevHeading, 360.0);
        for (int s = 1; s <= 3; s++) {
            float f = s / 3f;
            Vec3 p = prevOrigin.lerp(origin, f);
            float h = prevHeading + dYaw * f;
            subStep(p, h, (age - 1) + f, castId, (float) serverClock - (1f - f), SUB_DT, collider, posture);
        }
        lastStepOrigin = origin;
        lastStepHeading = heading;

        // Restore full-tick Hermite segment [tickStart -> pose] so sample(0f) matches previous tick's sample(1f).
        if (tickStart != null) {
            old = tickStart;
            for (int i = 0; i < PARTS; i++)
                velOld[i].set(startVel[i]);
            updatePoseVel();
        }
    }

    private void updatePoseVel() {
        Vector3f d = new Vector3f();
        for (int i = 0; i < PARTS; i++) {
            d.set(pose.p[i]).sub(old.p[i]);
            float d2 = d.lengthSquared();
            if (d2 > 25f) {
                velOld[i].zero();
                velNew[i].zero();
            } else {
                Vector3f vNext = velNew[i].set(velOld[i]).lerp(d, 0.72f);
                if (vNext.dot(d) <= 0f) {
                    vNext.set(d).mul(0.5f);
                } else {
                    float maxLen = (float) Math.sqrt(d2) * 1.12f;
                    if (vNext.lengthSquared() > maxLen * maxLen && maxLen > 1e-6f)
                        vNext.normalize(maxLen);
                }

            }
        }
    }

    // Local rings, bends and animation phases stay intact. Only the trail is
    // absolute. Never feed a network correction through the velocity filters.
    private void rebase(Vec3 origin) {
        Vec3 shift = origin.subtract(last);
        for (int i = 0; i < count; i++) {
            int slot = (first + i) % trace.length;
            trace[slot] = trace[slot].add(shift);
        }
        last = oldOrigin = poseOrigin = origin;
        smoothVel.zero();
        prevSmoothVel.zero();
        smoothAccel.zero();
        for (Vector3f v : linkVel)
            v.zero();
        updateWorldBounds(origin);
    }

    private void resetSolver(Vec3 origin, float heading, float age, int castId, float serverClock) {
        impact = fadingImpact = null;
        silkFlow = null;
        last = origin;
        oldOrigin = poseOrigin = origin;
        count = 0;
        travelLength = 0;
        driveSpring.reset(0f);
        yawSpring.reset(heading);
        bankSpring.reset(0f);
        pitchSpring.reset(0f);
        castSpring.reset(castId != 0 ? 1f : 0f);
        step.action = step.reach = step.roll = 0f;
        foreLoad.reset(0);
        hindLoad.reset(0);
        limbTuckSpring.reset(0f);
        jawSpring.reset(0f);
        windSpring.reset(0f);
        pearlLag.zero();
        pearlReady = false;
        engagement.reset(0);
        moveYawSpring.reset(0f);
        combatSpring.reset(engaged ? 1f : 0f);
        pearlX.reset(0f);
        pearlY.reset(0f);
        pearlZ.reset(0f);
        staggerSpring.reset(0f);
        roarSpring.reset(0f);
        ceremonySpring.reset(0f);
        for (var stride : strides)
            stride.reset(0f);
        tailArc = tailRate = 0f;
        java.util.Arrays.fill(fanFollow, null);
        maneFollow = null;
        headClearance = 10f;
        flinchAge = 10f;
        flinchSign = 1f;
        step.lastLook = 0f;
        lookSpring.reset(0f);
        nodSpring.reset(0f);
        tiltSpring.reset(0f);
        body.reset();
        followSpring.reset(0f);
        for (int i = 0; i < LINKS; i++)
            lastRingUp[i].set(0, 1, 0);
        smoothVel.zero();
        prevSmoothVel.zero();
        smoothAccel.zero();
        swimPhase = age * 0.139f;
        quietPhase = ((age % N) + N) % N;
        flutterPhase = age * 0.2f;
        cadence.reset(0);
        lastSwimMul = 1f;
        localClock = prevLocalClock = serverClock;
        lastCastId = castId;
        windTotal = Math.max(12f, -serverClock);
        launchAge = 0;
        transitionAge = 100;
        step.releaseAge = 30;
        sweepRecovering = false;
        bend = null;
        now = null;
        pose = old = null;
        velOld = velNew = null;
        linkVel = new Vector3f[LINKS];
        for (int i = 0; i < LINKS; i++)
            linkVel[i] = new Vector3f();
    }

    // Project onto the intersection of the link sphere and the contact half-space.
    // Earlier links are already final. Only the current link is allowed to move.
    private static void limitDirection(Vector3f dir, Vector3f normal, float minCos) {
        float c = dir.dot(normal);
        if (c >= minCos)
            return;
        if (minCos >= 1) {
            dir.set(normal);
            return;
        }
        dir.fma(-c, normal);
        if (dir.lengthSquared() < 1e-10f) {
            if (Math.abs(normal.y) < .9f)
                dir.set(0, 1, 0);
            else
                dir.set(1, 0, 0);
            dir.fma(-dir.dot(normal), normal);
        }
        dir.normalize((float) Math.sqrt(Math.max(0, 1 - minCos * minCos))).fma(minCos, normal).normalize();
    }

    private static boolean exclude(Vector3f base, Vector3f dir, Vector3f point, float len, Vector3f center,
            float radius, Vector3f n) {
        if (point.distanceSquared(center) >= radius * radius - 1e-6f)
            return false;
        n.set(base).sub(center);
        float d = n.length();
        if (d < 1e-6f)
            return false;
        float limit = (radius * radius - d * d - len * len) / (2 * d * len);
        limitDirection(dir, n.div(d), limit + 1e-5f);
        point.set(base).fma(len, dir);
        return true;
    }

    private void subStep(Vec3 origin, float heading, float age, int castId, float serverClock, float dt,
            Collider collider, int posture) {
        subStep(origin, heading, age, castId, serverClock, dt, collider, posture, true);
    }

    private void subStep(Vec3 origin, float heading, float age, int castId, float serverClock, float dt,
            Collider collider, int posture, boolean renderParts) {
        step.controls(origin, castId, serverClock, dt, posture);
        step.solve(origin, heading, age, dt, collider, renderParts);
        if (renderParts)
            step.compose(origin, dt, collider);
    }

    // Reused by this dragon only. Each stage overwrites its outputs before the next one reads them.
    // Keep the three hot loops small enough for the JVM to compile them independently.
    private final MotionStep step = new MotionStep();

    private void captureCourse() {
        for (int i = 1; i < LINKS; i++)
            entryDir[i] = diff(now[i], now[i - 1]).normalize();
        transitionAge = 0;
    }

    private final class MotionStep {
        private float releaseAge = 30;
        private Vec3 priorOrigin;
        private Vector3f travel, headFwd, headUp, headRight;
        private float invDt, clk, castBlend, ceremony, stagger, aimRad, action, reach, roll, whipFrame, coil;
        private float mantle;
        private float windup, chest, claw, recovery, movePitch, moveYaw, moveRoll, moveStreamline, spineRipple;
        private float roar, moveDashActive, specialTuck, flying, speed3d, longAccel, yawRateRad, bankAngle, room;
        private float thrustEffort, diveStreamline, activeCastBlend, cruise, follow, nearGroundHead, free, watch;
        private float gestureDt, nod, highGlide, combat, battleEnergy, lastLook;
        private Move move;
        private boolean isTail, lungeCast, isCastRoar;
        private Quaternionf root, neckTurn, glance;
        private final Quaternionf skull = new Quaternionf(), ring = new Quaternionf(), headCorrection = new Quaternionf();
        private final MotionTrack.Cursor quiet = tracks.new Cursor(), strike = tracks.new Cursor();
        private MotionTrack.Cursor whip;
        private Vector3f[] rest, next;
        private double wx, wy, wz;
        // Reusable scratch objects for zero-allocation 60Hz pose composition
        private final Vector3f scV1 = new Vector3f(), scV2 = new Vector3f(), scV3 = new Vector3f(),
                scV4 = new Vector3f(), scV5 = new Vector3f(), scV6 = new Vector3f(), scV7 = new Vector3f(),
                scV8 = new Vector3f();
        private final Quaternionf scQ1 = new Quaternionf(), scQ2 = new Quaternionf(), scQ3 = new Quaternionf();
        private final Matrix3f scMat = new Matrix3f();

        private void controls(Vec3 origin, int castId, float serverClock, float dt, int posture) {
            priorOrigin = last;
            travel = v(origin.subtract(last));
            last = origin;
            invDt = 1f / Math.max(0.05f, dt);
            Vector3f velPerTick = new Vector3f(travel).mul(invDt);

            prevSmoothVel.set(smoothVel);
            float velAlpha = 1f - (float) Math.exp(-dt * 1.9f);
            smoothVel.lerp(velPerTick, velAlpha);
            // The network/root interpolator may deliver a different increment
            // during each substep. Filter its derivative before posing the animal.
            sRawVel.set(smoothVel).sub(prevSmoothVel).mul(invDt);
            smoothAccel.lerp(sRawVel, 1f - (float) Math.exp(-dt * .85f));

            prevLocalClock = localClock;
            transitionAge += dt;
            if (releaseAge < 30) releaseAge += dt;
            // No flight history exists at spawn. Never replay the launch on a cast.
            if (castId != 0 || posture != 0)
                launchAge = 50;
            else if (now != null)
                launchAge = Math.min(50f, launchAge + dt);
            if (castId != lastCastId) {
                // Capture the solved curve, not a library pose. Re-anchoring its
                // tangents at the moving skull also handles a cast interruption.
                if (now != null && (lastCastId != 0 || serverClock >= -14f)) {
                    captureCourse();
                }
                lastCastId = castId;
                sweepRecovering = false;
                if (castId != 0) {
                    localClock = prevLocalClock = serverClock;
                    windTotal = Math.max(14f, -serverClock);
                } else {
                    localClock = prevLocalClock = -500f;
                }
            } else if (castId != 0) {
                localClock += dt;
                float diff = serverClock - localClock;
                if (Math.abs(diff) > 5.5f) {
                    localClock = serverClock;
                    prevLocalClock = serverClock - dt;
                } else if (Math.abs(diff) > 1.25f) {
                    localClock += diff * (1f - (float) Math.exp(-dt * 0.7f));
                }
            }

            move = Move.fromCast(castId);
            isTail = move == Move.TAIL;
            clk = move != null ? localClock : -500f;

            float targetCastBlend = move != null ? 1f : 0f;
            castBlend = castSpring.step(targetCastBlend, targetCastBlend > castSpring.val ? 0.45f : 0.25f, dt);
            combat = combatSpring.step(engaged ? 1f : 0f, engaged ? 0.85f : 0.26f, dt);
            battleEnergy = combat * (1f + 0.20f * (tier - 1) + (ascended ? 0.24f : 0f));
            ceremony = ceremonySpring.step(posture == ROARING ? 1f : 0f, .53f, dt);
            mantle = tier < 2 ? 0 : ceremony * smoother((tier == 3 ? 68f : 56f) / 22f - riteClock / 22f)
                    * smoother((riteClock - 8f) / 19f);
            float targetStagger = posture == 2 ? 1.0f : posture == 1 ? (duel ? .91f : .35f) : 0f;
            stagger = staggerSpring.step(targetStagger, targetStagger > staggerSpring.val ? 0.55f : 0.32f, dt);

            aimRad = (float) Math.toRadians(aimYaw);
            if (isTail) {
                action = smoother((clk + 16f) / 11f) * smoother((32f - clk) / 14f);
                reach = smoother((clk + 14f) / 12f) * smoother((17f - clk) / 14f);
                roll = smoother((clk + 16f) / 14f) * smoother((31f - clk) / 21f);
                float rawFrame = Math.clamp(clk + 45f, 0f, N - 1f);
                if (rawFrame >= 20f && rawFrame <= 50f) {
                    float u = (rawFrame - 20f) / 30f;
                    float warped = u * u * (3f - 2f * u);
                    whipFrame = 20f + 30f * (u * 0.45f + warped * 0.55f);
                } else {
                    whipFrame = rawFrame;
                }
            } else {
                // A stagger can cancel the sweep at full extension. Blend the last
                // sampled pose out over five ticks without advancing its hit window.
                float release = dt / 5f;
                action = Math.max(0, action - release);
                roll = Math.max(0, roll - release);
                reach = Math.max(0, reach - release);
            }

            // Load from the current pose. A moving dragon keeps its trajectory while
            // the muzzle and shoulders lead the lift. A hover can use the full spine.
            lungeCast = move == Move.DASH || move == Move.LANCE;
            coil = lungeCast ? castBlend * coil(clk) : 0f;
            // Set the crest and shoulders early, then release in the original hit window.
            windup = move != null ? castBlend * smoother((clk + 21f) / 12f) * smoother((2f - clk) / 4f) : 0f;
            if (move == Move.SKYFALL || move == Move.REBOUND)
                windup = castBlend * smoother((clk + move.wind) / 16f) * smoother((3f - clk) / 6f);
            float calm = tier == 1 && posture == 0 && move == null && !engaged ? 1f : 0f;
            restLid += (calm - restLid) * (1f - (float) Math.exp(-dt * (calm > 0f ? .17f : (engaged ? .72f : .48f))));
            float inhale = move == Move.FROST || move == Move.THUNDER || move == Move.ECLIPSE || move == Move.STAR
                    || move == Move.PETAL || move == Move.REBOUND || move == Move.SKYFALL ? windup : 0f;
            chest = Math.max(inhale, ceremony);
            claw = move == Move.WAVE ? clawBeat(clk) + clawBeat(clk - 22f)
                    : move == Move.SKYFALL ? clawBeat(clk - Battle.SKY_IMPACT)
                    : move == Move.ECLIPSE ? clawBeat(clk - 48f) : 0f;
            recovery = move != null ? castBlend * tuckWindow(clk - move.duration(), -3f, 3f, 13f) : 0f;
            movePitch = 0f;
            moveYaw = 0f;
            moveRoll = 0f;
            moveStreamline = 0f;
            spineRipple = 0f;
            if (windup > 0f) {
                switch (move) {
                case SKYFALL -> {
                    moveRoll = -.53f * windup;
                    movePitch = -.32f * windup;
                    spineRipple = 1.4f * windup;
                }
                case REBOUND -> movePitch = -.46f * windup;
                case CYCLONE -> {
                    moveRoll = .64f * windup;
                    moveYaw = 34 * windup;
                }
                case RING -> {
                    moveRoll = (-.38f - .14f * combat) * windup;
                    movePitch = (-.10f - .08f * combat) * windup;
                }
                case HAIL -> {
                    moveRoll = .14f * windup;
                    movePitch = (-.23f - .10f * combat) * windup;
                }
                case STAR, PETAL -> {
                    moveRoll = (move == Move.STAR ? .30f : -.30f) * (1f + .10f * combat) * windup;
                    movePitch = (-.17f - .05f * combat) * windup;
                }
                case THUNDER -> {
                    movePitch = -.09f * combat * windup;
                }
                case FROST -> {
                    // Proud throat-swell inhale lift before sweeping dragon breath across the arena.
                    movePitch = -.10f * combat * windup;
                }
                case DASH, LANCE -> {
                    // Predatory lowered brow and coiled strike readiness before launching.
                    movePitch = .09f * combat * windup;
                }
                default -> {
                }
                }
            }
            if (move != null && !isTail && clk >= 0f) {
                switch (move) {
                case SKYFALL -> {
                    moveStreamline = tuckWindow(clk, 0f, 5f, 17f);
                    movePitch = .78f * moveStreamline - .28f * pulseBell(clk, 20, 5, 10);
                    spineRipple = 1.85f * pulseBell(clk, 16, 6, 14);
                }
                case REBOUND, CYCLONE -> {
                    float snap = pulseBell(clk, 2, 3, 6);
                    movePitch = .45f * snap;
                    moveRoll = move == Move.CYCLONE ? -.8f * snap : 0;
                    spineRipple = 1.6f * snap;
                }
                case DASH -> {
                    float burst = smoother(clk / 2f) * smoother(1f - clk / 14f);
                    movePitch = (0.30f + 0.08f * combat) * burst;
                    moveStreamline = burst;
                    spineRipple = 0.55f * combat * burst;
                }
                case FROST -> {
                    float env = smoother(clk / 2.5f) * smoother((18f - clk) / 4f);
                    movePitch = (0.22f + 0.08f * combat) * env;
                    moveYaw = (float) (-22.0 + 44.0 * smoother(clk / 17f)) * env;
                    spineRipple = (0.85f + 0.35f * combat) * env;
                }
                case LANCE -> {
                    float b1 = smoother(clk / 2f) * smoother(1f - clk / 14f);
                    float b2 = smoother((clk - 17f) / 2f) * smoother((32f - clk) / 13f);
                    float turnBank = pulseBell(clk, 16.5f, 3f, 3f);
                    float lunge = Math.max(b1, b2);
                    movePitch = (0.32f + 0.08f * combat) * lunge;
                    moveRoll = (0.42f + 0.16f * combat) * turnBank;
                    moveStreamline = Math.max(tuckWindow(clk, 0f, 3f, 14f), tuckWindow(clk, 19f, 22f, 32f));
                    spineRipple = Math.max(pulseBell(clk, 2f, 3f, 8f), pulseBell(clk, 21f, 3f, 8f))
                            * (1.15f + 0.25f * combat);
                }
                case RING -> {
                    float env = smoother(clk / 3f) * smoother((20f - clk) / 5f);
                    moveRoll += (0.40f + 0.16f * combat) * env;
                    movePitch += (0.16f + 0.06f * combat) * env;
                    spineRipple = (1.25f + 0.35f * combat) * env;
                }
                case WAVE -> {
                    float b1 = pulseBell(clk, 3f, 3f, 10f), b2 = pulseBell(clk, 23f, 3f, 11f);
                    float strike = Math.max(b1, b2);
                    movePitch = (0.40f + 0.08f * combat) * strike - (0.24f + 0.14f * combat) * pulseBell(clk, 14f, 5f, 5f);
                    spineRipple = strike * (1.45f + 0.25f * combat);
                }
                case HAIL -> {
                    float strike = Math.max(pulseBell(clk, 2f, 4f, 10f), pulseBell(clk, 13f, 3f, 8f));
                    movePitch += (0.26f + 0.08f * combat) * strike;
                    spineRipple = strike * (1.05f + 0.25f * combat);
                }
                case THUNDER -> {
                    float b = Math.max(pulseBell(clk, 2f, 4f, 10f),
                            Math.max(mutedThunder ? 0f : pulseBell(clk, 17f, 4f, 10f), pulseBell(clk, 32f, 4f, 12f)));
                    movePitch = (0.34f + 0.10f * combat) * b
                            - (mutedThunder ? 0f : (0.18f + 0.08f * combat) * pulseBell(clk, 11f, 4f, 4f))
                            - (0.18f + 0.08f * combat) * pulseBell(clk, 26f, 4f, 4f);
                    spineRipple = b * (1.25f + 0.35f * combat);
                }
                case STAR, PETAL -> {
                    float b1 = pulseBell(clk, 2f, 5f, 14f), b2 = pulseBell(clk, 26f, 5f, 16f);
                    float strike = Math.max(b1, b2);
                    movePitch += (0.30f + 0.12f * combat) * strike;
                    moveYaw = (10f + 4f * combat) * (b2 - b1);
                    moveRoll += (0.22f + 0.12f * combat) * (b2 - b1);
                    spineRipple = strike * (1.25f + 0.35f * combat);
                }
                case ECLIPSE -> {
                    float b1 = pulseBell(clk, 2f, 5f, 14f), b2 = pulseBell(clk, 26f, 5f, 14f),
                            b3 = pulseBell(clk, 50f, 6f, 18f);
                    float strike = Math.max(b1, Math.max(b2, b3));
                    float plunge = pulseBell(clk, 43f, 7f, 6f);
                    movePitch = (0.34f + 0.08f * combat) * strike + (0.42f + 0.10f * combat) * plunge
                            - (0.24f + 0.10f * combat) * pulseBell(clk, 36f, 5f, 5f);
                    moveYaw = (10f + 4f * combat) * (b2 - b1);
                    moveRoll = (0.26f + 0.10f * combat) * (b3 - b2);
                    moveStreamline = 0.85f * tuckWindow(clk, 36f, 43f, 49f);
                    spineRipple = strike * (1.5f + 0.25f * combat);
                }
                default -> {
                }
                }
                movePitch *= castBlend;
                moveYaw *= castBlend;
                moveRoll *= castBlend;
                spineRipple *= castBlend;
            }

            isCastRoar = move != null && !isTail && move != Move.DASH && move != Move.LANCE && move != Move.FROST;
            float targetRoar = isCastRoar
                    ? (clk >= -2f ? castBlend * pulseBell(clk, 4f, 5f, 18f) : 0f)
                    : move == Move.FROST ? (clk >= -2f && clk <= 18f ? castBlend * 0.75f : 0f)
                            : move == Move.LANCE
                                    ? (((clk >= -2f && clk <= 13f) || (clk >= 18f && clk <= 31f)) ? castBlend * 0.70f : 0f)
                                    : (move == Move.DASH && clk >= -2f && clk <= 14f ? castBlend * 0.65f : 0f);
            float call = ceremony * (tier >= 2 ? .16f + .84f * smooth((32f - riteClock) / 8f) : 1f);
            roar = roarSpring.step(Math.max(call, targetRoar), 0.75f, dt);
        }

        private void solve(Vec3 origin, float heading, float age, float dt, Collider collider, boolean renderParts) {
            // C2 critically-damped yaw closely synchronized with visualRoot, plus signed forward speed so reversing never triggers flight-trail pull
            float yaw = yawSpring.stepAngle(heading, 1.15f + 0.65f * action, dt);
            float yawRad = (float) Math.toRadians(yaw);
            float fwdX = -(float) Math.sin(yawRad), fwdZ = (float) Math.cos(yawRad);
            float hFwdDot = smoothVel.x * fwdX + smoothVel.z * fwdZ;
            float fwdSpeed = Math.max(0f, hFwdDot) + (hFwdDot >= -0.02f ? 0.35f * Math.abs(smoothVel.y) : 0f);
            float thrust = smooth((fwdSpeed - .032f) / .26f);
            float drive = driveSpring.step(thrust, thrust > driveSpring.val ? 0.44f : 0.11f, dt);
            moveDashActive = (move == Move.DASH && clk >= 0f) ? moveStreamline : 0f;
            // These poses tuck the limbs without borrowing the dash acceleration and corkscrew.
            specialTuck = move == Move.LANCE || move == Move.SKYFALL || move == Move.ECLIPSE ? castBlend * moveStreamline : 0f;
            flying = Math.min(1f, Math.max(drive, moveDashActive)) * (1f - action);

            float yawRate = yawSpring.vel;
            float hSpeed = (float) Math.hypot(smoothVel.x, smoothVel.z);
            speed3d = smoothVel.length();
            longAccel = smoothAccel.x * fwdX + smoothAccel.z * fwdZ;
            yawRateRad = (float) Math.toRadians(yawRate);
            float centripetal = Math.max(0f, hFwdDot) * yawRateRad;
            // Turn load comes from the change of the velocity vector. A glance
            // across the path on its own should not roll the entire animal.
            float lateralAccel = (smoothVel.x * smoothAccel.z - smoothVel.z * smoothAccel.x) / Math.max(.12f, hSpeed);
            centripetal += .48f * flying * (1f - castBlend) * (lateralAccel - centripetal);
            float coordBank = Math.clamp((float) Math.atan2(centripetal, 0.068f), -0.56f, 0.56f);
            float targetBank = coordBank * (0.20f + 0.80f * flying) + moveRoll;
            targetBank -= .18f * recovery * Math.clamp(bankSpring.val * 5f, -1f, 1f);
            bankAngle = bankSpring.step(targetBank, 0.36f, dt);
            swingTail(.33f * targetBank + .25f * roll + .14f * coil - .12f * recovery, dt);
            if (flinchAge < 8f)
                flinchAge += dt;
            float kick = flinchAge < 8f
                    ? .10f * flinchSign * (float) Math.sin(Math.PI * flinchAge / 8f) * (1f - stagger) * (1f - action)
                    : 0f;

            float gamma = (float) Math.atan2(-smoothVel.y, Math.max(0.20f, hSpeed));
            float flareAoA = Math.clamp(-longAccel * 1.75f, -0.10f, 0.24f) * flying * (1f - moveDashActive);
            // Reuse the last head probe and anticipate the floor while diving.
            float horizon = 2f + 2.5f * smooth((-smoothVel.y - .25f) / .3f);
            room = smooth((headClearance + horizon * Math.min(0f, smoothVel.y) - 2.6f) / 4.4f);
            float limitPitch = .24f + .71f * room;
            float arch = chest * (1f - flying) + .65f * ceremony * flying;
            // A vertical departure has little forward speed. Let the nose rise
            // with lift instead of waiting for the horizontal drive threshold.
            float departure = (1f - smooth((launchAge - 12f) / 18f)) * room * smooth(smoothVel.y / .15f);
            float pitchDrive = flying + (1f - flying) * departure * smooth(speed3d / .33f);
            float targetPitch = gamma * pitchDrive + flareAoA + 0.24f * stagger + movePitch
                    - .22f * coil - .27f * arch - .20f * Math.max(0f, claw)
                    - .17f * recovery * (1f - stagger) * (1f - action);
            float pitchAngle = pitchSpring.step(Math.clamp(targetPitch, -limitPitch, limitPitch),
                    .38f - .15f * departure + .68f * (1f - room) * smooth((Math.abs(pitchSpring.val) - .24f) / .25f), dt);

            thrustEffort = Math.clamp(longAccel * 2.6f + Math.max(0f, smoothVel.y) * 1.3f, -0.45f, 0.85f);
            diveStreamline = Math.max(moveDashActive, smooth((speed3d - 0.42f) / 0.34f));
            diveStreamline += 0.30f * specialTuck * (1f - diveStreamline);
            // One filtered speed drives both the travelling wave and the authored
            // limb cycle. A steady glide has a steady beat, even during a bank.
            float pace = cadence.step(Math.min(speed3d, .70f), .40f, dt);
            body.load(pace, smoothAccel.dot(smoothVel) / Math.max(.16f, speed3d), smoothVel.y, bankSpring.vel, dt);
            float bankEffort = Math.min(1f, Math.abs(bankAngle) * 1.2f);
            float hold = 1f - .93f * coil;
            // Weighty, authoritative celestial swim cadence (never frantic rapid wriggling).
            lastSwimMul = (.46f + .68f * pace - .19f * (1 - smooth(pace / .22f))) * (1f + .08f * battleEnergy) * hold;
            swimPhase += .114f * lastSwimMul * dt;
            // Keep a trace of motion in the hands and fins while the body is coiled.
            quietPhase = (quietPhase + (.49f + .24f * pace) * (1f + .08f * combat) * (1f - .61f * coil) * dt) % N;
            if (!Float.isFinite(quietPhase))
                quietPhase = 0f;

            // Ease out of cruise before contact and unwind during the recovery echo.
            // An interrupted cast also decays through the spring instead of jumping to idle.
            float attackWeight = move == null ? 0f : smoother((clk + 5f) / 6f)
                    * smoother((move.duration() + 10f - clk) / 11f);
            activeCastBlend = engagement.step(Math.max(action, attackWeight * castBlend), 0.72f, dt);
            float smoothMoveYaw = moveYawSpring.step(moveYaw, 0.55f, dt);
            float sweepClock = isTail ? clk : whipFrame - 45f;
            float swing = 45f + 4.5f * flying - roll * (50f + Math.clamp(sweepClock * 1.35f, -20f, 14f)) + smoothMoveYaw;
            float idleTilt = 0.26f - 0.08f * flying - 0.06f * activeCastBlend;
            root = new Quaternionf().rotationY((float) Math.toRadians(swing - yaw))
                    .rotateX(0.21f * reach)
                    .rotateZ((float) Math.sin(age * .063) * .03f + idleTilt - 0.44f * reach);
            if (Math.abs(pitchAngle) > 1e-5f)
                root.premul(new Quaternionf().rotationAxis(pitchAngle, fwdZ, 0f, -fwdX));
            if (Math.abs(bankAngle) > 1e-5f)
                root.premul(new Quaternionf().rotationAxis(bankAngle, fwdX, 0f, fwdZ));
            root.normalize();

            Vector3f[] quietPivots = bufQuiet;
            quiet.idle(quietPhase);
            quiet.pivots(quietPivots);
            Vector3f[] whipPivots = null;
            whip = null;
            if (action > 0.001f) {
                whipPivots = bufWhip;
                strike.strike(whipFrame);
                whip = strike;
                whip.pivots(whipPivots);
            }

            rest = bufRest;
            next = now == bufNextA ? bufNextB : bufNextA;
            for (int i = 0; i < LINKS; i++) {
                Vector3f base = whipPivots != null ? rest[i].set(quietPivots[i]).lerp(whipPivots[i], action)
                        : rest[i].set(quietPivots[i]);
                base.rotate(root);
            }
            // Fold the neck during a break or a low final pass. Ordinary recovery only reaches .35.
            float settle = smooth((stagger - .35f) / .65f);
            if (settle > 0) {
                float drop = Math.max(0f, rest[0].y + RENDER_Y_OFFSET - WORLD_RAD[0]) * settle;
                for (int i = 0; i < 16; i++)
                    rest[i].y -= drop * smooth(1f - i / 16f);
            }
            Vector3f neckExit = diff(rest[1], rest[0]);
            if (neckExit.lengthSquared() < 1e-7f)
                neckExit.set(-fwdX, 0f, -fwdZ);
            neckExit.normalize();
            headFwd = new Vector3f(fwdX, Math.clamp(-pitchAngle * 0.35f, -0.28f, 0.28f), fwdZ).normalize();
            Vector3f flightBack = new Vector3f(headFwd).negate();
            // The first joint is the attachment point of the head, not the entity origin.
            Vec3 headSocket = origin.add(rest[0].x, rest[0].y, rest[0].z);
            if (isTail && !sweepRecovering && clk >= 5f && clk < 18f && now != null)
                carrySweep(headSocket);
            else if (now != null && speed3d > .015f) {
                if (count == 0) {
                    // The section the head has not flown through yet starts on
                    // the resolved spine. Its shape travels backward as we advance.
                    first = 0;
                    count = LINKS;
                    Vec3 anchor = priorOrigin.add(now[0].x, now[0].y, now[0].z);
                    for (int i = 0; i < LINKS; i++) {
                        Vector3f offset = sDiffTmp.set(now[i]).sub(now[0]).mul(TRAIL_SCALE);
                        trace[i] = anchor.add(offset.x, offset.y, offset.z);
                    }
                }
                remember(headSocket, headFwd);
            }
            Vector3f[] dirs = path();

            next[0].set(rest[0]);
            body.advance(origin, next[0], watchedEye, yawRad, pitchAngle, bankAngle, thrustEffort, spineRipple,
                    activeCastBlend, stagger, smoothVel.y, tailArc, flying, combat, lastLook, dt);
            neckTurn = new Quaternionf().rotationY(body.neck() * (1 - action))
                    .rotateAxis(body.bow() * (1 - action), fwdZ, 0f, -fwdX);
            neckExit.rotate(neckTurn);
            lastNeckExit.set(neckExit);
            // The skull can change pitch before the old trail has curved.
            cruise = flying * (1f - castBlend) * (1f - stagger);
            float swimming = flying * (1f - activeCastBlend) * (1f - stagger);
            float pitchLead = cruise * room * (1f - departure) * Math.clamp(.95f * pitchSpring.vel, -.075f, .075f);
            var guide = new Vector3f(next[0]);
            int tracked = 0;
            for (int i = 1; i < LINKS && dirs[i] != null; i++)
                tracked = i;

            follow = followSpring
                    .step(smooth((speed3d - .018f) / .12f) * room * (1f - activeCastBlend) * (1f - stagger), .56f, dt);
            int flown = Math.min(measured, tracked);
            guideCourse(flightBack, dirs, flown, speed3d, dt);
            if (isTail && (clk <= -36f || now == null || transitionAge <= dt)) {
                float prev = 0;
                for (int i = 1; i < LINKS; i++) {
                    float a = (float) Math.atan2(course[i].x, -course[i].z) - aimRad;
                    prev = sweepFrom[i] = prev + (float) Math.IEEEremainder(a - prev, 2 * Math.PI);
                }
            }

            wx = origin.x;
            wy = origin.y + RENDER_Y_OFFSET;
            wz = origin.z;
            float bed = (float) (flightPlane - wy);
            if (collapseTicks > 0 && fallTurns == null)
                landingCourse(now == null ? rest : now, yawRad);
            double gyHead0 = collider != null ? collider.smoothGroundY(wx + next[0].x, wz + next[0].z, wy + next[0].y)
                    : Double.NaN;
            float clearHead0 = !Double.isNaN(gyHead0) ? (float) ((wy + next[0].y) - gyHead0)
                    : (floor > -1000f ? (next[0].y - floor) : 10f);
            headClearance += (clearHead0 - headClearance)
                    * (1f - (float) Math.exp(-dt * (clearHead0 < headClearance ? 1.1f : .35f)));
            nearGroundHead = smooth((3.5f - clearHead0) / 2.2f);
            float waveAmpScale = Math.clamp(
                    (0.94f + 0.22f * Math.max(0f, thrustEffort) + 0.13f * bankEffort) * (1f - 0.30f * diveStreamline),
                    0.46f, 1.26f);
            // Until the roar, the arrival completely defines every tangent.
            // Keep the trail warm for release, but skip discarded terrain
            // probes, inertial targets and free-flight collision prediction.
            if (descent >= 0 && descent <= Descent.ROAR) {
                arrivalCues(dt, renderParts, waveAmpScale, swimming);
                aimHead(dt, kick, pitchLead, departure, gamma - pitchAngle, settle);
                finishSpine(origin, age, dt, collider, renderParts, neckExit, swimming);
                return;
            }
            float dynLift = Math.min(1f, (speed3d * speed3d) / 0.14f);
            // Leave space for the bank in tight turns and for the cast's own windup.
            float undulation = dynLift * room * (1 - coil) * (1 - action)
                    * (1f - .60f * smooth(Math.abs(bankAngle) / .30f));
            // When the route is shorter than the animal, carry the altitude
            // gained on that route into a shallow rising arc behind the hips.
            // Fade it out as real samples reach the tip.
            float rise = flown == 0 ? 0f : -bufSamples[flown].y;
            // Level the leading third in open air. Keep the travelling crest in the hips and fan.
            highGlide = swimming * smooth((headClearance - 5f) / 7f) * (1f - departure)
                    * (1f - diveStreamline) * (1f - smooth(Math.abs(bankAngle) / .43f));
            float takeoff = smooth((rise - 1f) / 6f) * (1f - activeCastBlend) * (1f - stagger);
            // A 70-block tail can still be following ground samples well after
            // takeoff. Let the back share the lift as the head clears the court.
            // An early sweep warning may begin during the climb. Release the
            // back as the tail winds up, before the active strike.
            float freeBack = isTail ? 1f - smooth((clk + 25f) / 12f) : 1f;
            float carry = bed > -1000 && collapseTicks == 0
                    ? Math.clamp((next[0].y - bed - 4f) * .52f, 0f, 7.5f) * (1f - stagger) * freeBack : 0;
            double cachedGTop = gyHead0;
            for (int i = 1; i < LINKS; i++) {
                float u = i / (LINKS - 1f);
                Vector3f stepDir = sStepDir.set(rest[i]).sub(rest[i - 1]).normalize();
                float ribcage = chestWeight(i), loin = waistWeight(i);
                float freedom = room * swimming * (.025f + .045f * loin + .045f * smooth((u - .54f) / .38f))
                        * smooth((i - 10f) / 15f);
                float stream = smoother((i - 1f) / 9f) * (1f - freedom);
                // Fair the chest over a longer span. The flexible waist and tail
                // retain their own travelling bend as they change heading.
                float span = room * flying * (1f - activeCastBlend) * (1f - stagger) * smooth(u / .23f);
                float localFlow = room * swimming;
                Vector3f flow = courseTarget.set(course[i]).mul(2f + localFlow)
                        .fma(1f - localFlow, course[Math.max(1, i - 6)])
                        .fma(1f - localFlow, course[Math.min(LINKS - 1, i + 6)])
                        .fma(localFlow, course[Math.max(1, i - 4)]).fma(localFlow, course[Math.min(LINKS - 1, i + 4)]);
                if (span > 0) {
                    float wide = span * (.27f + .73f * ribcage);
                    flow.fma(span, course[Math.max(1, i - 2)]).fma(span, course[Math.min(LINKS - 1, i + 2)])
                            .fma(wide, course[Math.max(1, i - 9)]).fma(wide, course[Math.min(LINKS - 1, i + 9)]);
                }
                if (flow.lengthSquared() < .01f)
                    flow.set(course[i]);
                stepDir.lerp(flow.normalize(), stream);
                if (stepDir.lengthSquared() < 1e-6f)
                    stepDir.set(course[i]);
                stepDir.normalize();
                // Compute smooth ground clearance for terrain-adaptive serpentine wave flattening
                double gx = wx + guide.x, gyRef = wy + guide.y, gz = wz + guide.z;
                double gTop;
                if (collider == null) {
                    gTop = Double.NaN;
                } else if (renderParts || collapseTicks > 0 || (i & 3) == 1) {
                    gTop = collider.smoothGroundY(gx, gz, gyRef);
                    cachedGTop = gTop;
                } else {
                    gTop = cachedGTop;
                }
                float clear = (!Double.isNaN(gTop)) ? (float) (gyRef - gTop) : (floor > -1000f ? (guide.y - floor) : 10f);
                float nearGround = smooth((3.8f - clear) / 2.6f);

                body.shape(i, stepDir, swimPhase, dt, flying, action, stagger, nearGround, waveAmpScale, stream,
                        room * swimming, combat);
                if (isTail)
                    sweepCourse(i, arc[i] / arc[LINKS - 1], clk, stepDir, aimRad);
                // A very slow, broad S carries the stopping impulse into the
                // trailing half without pulling it back towards the muzzle.
                if (flying < 1f && action < 1f) {
                    float drift = (1 - flying) * (1 - action) * (1 - coil) * smooth(u / .33f);
                    float bend = drift * .16f * (float) Math.sin(4.4f * u - .30f * swimPhase);
                    stepDir.rotateY(bend);
                }
                // Let the lifting impulse reach the shoulder first, then the hips
                // and fan. Contacts and the recorded path are never delayed.
                float liftFront = launchAge >= 44f ? 1f : smoother((launchAge - 16f * u) / (10f + 18f * u));
                float flex = tailFlex[i] = u > .50f ? smooth((u - .5f) / .46f) * room * (1f - nearGround) * (1f - action)
                        : 0f;
                if (flex > 0f) {
                    float side = flex * (tailArc + cruise * (body.tailBend(i) - tailArc));
                    float x = stepDir.x;
                    stepDir.x -= side * stepDir.z;
                    stepDir.z += side * x;
                    stepDir.normalize();
                }
                if ((coil > 0f || arch > 0f) && u < .55f) {
                    // Two opposing arcs between shoulders and waist compress the
                    // attack pose without moving the neck socket or resetting the tail.
                    float fore = smooth((u - .035f) / .10f) * smooth((.27f - u) / .11f);
                    float waist = smooth((u - .16f) / .12f) * smooth((.55f - u) / .19f);
                    float curl = coil * (.48f * fore - .33f * waist);
                    stepDir.x += curl * fwdZ;
                    stepDir.z -= curl * fwdX;
                    stepDir.y += (.46f * fore - .29f * waist) * arch * (1f - nearGround);
                    stepDir.normalize();
                }
                // A travelling sagittal wave: lower the chest behind the skull,
                // then arch the loin. Long majestic single-crest wavelength avoids inchworm kinks.
                if (undulation > 0f) {
                    float lift = liftFront * undulation * (1 - nearGround) * smooth(u / .08f);
                    lift *= 1f - .20f * highGlide * smooth((.54f - u) / .32f);
                    float lead = smooth((.77f - u) / .22f);
                    float train = smooth((u - .47f) / .31f);
                    float glide = flying * (1f - activeCastBlend) * (1f - stagger) * (1f - .48f * diveStreamline);
                    stepDir.y += lift * (-(.075f - .040f * glide) * lead * (float) Math.sin(4.2f * u)
                            + (.085f + .035f * train + .020f * glide) * (float) Math.sin(4.8f * u - .50f * swimPhase));
                    stepDir.normalize();
                }
                // Spread rising flight over the back. A steep path sample
                // behind the head must not feed a vertical dive into the loin.
                if (stepDir.y < -.20f && u > .12f && action < 1f) {
                    float support = smooth((u - .12f) / .51f) * (1f - activeCastBlend) * (1f - stagger);
                    float slope = -stepDir.y - .20f;
                    stepDir.y += support * (slope - .14f * (float) Math.tanh(slope / .14f));
                    stepDir.normalize();
                }
                // The neck has crested but the hips are still climbing. Keep a
                // long arch through the diagonal between them, even in a bank.
                if (takeoff > 0f && u > .14f && u < .82f) {
                    float crest = (u - .14f) / .68f;
                    float arcLift = .235f * takeoff * room * (1f - nearGround) * (1f - action);
                    stepDir.y -= arcLift * (float) Math.sin(6.2831853f * crest) * smooth(crest / .18f)
                            * smooth((1f - crest) / .18f);
                    stepDir.normalize();
                }
                if (takeoff > 0f && i > tracked) {
                    float lift = takeoff * smooth((i - tracked) / 19f) * smooth((u - .24f) / .44f);
                    float slope = .035f + .15f * (float) Math.sin(9f * u - .4f * swimPhase);
                    stepDir.y += lift * (slope - stepDir.y);
                    stepDir.normalize();
                }
                // Caudal J-hook tail counterweight when climbing or banking sharply
                if (u > 0.70f && stagger < 0.2f) {
                    float jLift = Math.clamp(Math.max(body.tailLift(i) * .85f, Math.abs(body.bank(i)) * .60f), 0f, 0.32f)
                            * smooth((u - 0.70f) / 0.22f) * (1f - action) * (1f - stagger);
                    if (jLift > 0.002f) {
                        stepDir.y += liftFront * jLift;
                        stepDir.normalize();
                    }
                }
                // Reorient tangents, never individual meshes. The same constrained chain drives
                // hitboxes and rendering, and clearance fades the downward curl against terrain.
                if (mantle > .001f) {
                    float bend = mantle * smooth(u / .13f) * (1f - nearGround);
                    float angle = tier == 3 ? 5.4f * u : 1.04f * (float) Math.sin(6.28f * u);
                    float x = (float) Math.sin(angle), z = (float) Math.cos(angle);
                    float sink = tier == 3 ? -.95f + 1.3f * smooth((u - .58f) / .31f)
                            : -.34f * (float) Math.sin(8f * u);
                    Vector3f tangent = courseTarget.set(fwdZ * x - fwdX * z, sink, -fwdX * x - fwdZ * z).normalize();
                    if (stepDir.dot(tangent) < -.9f)
                        stepDir.y -= .25f * bend;
                    stepDir.lerp(tangent, bend);
                    if (stepDir.lengthSquared() < 1e-5f)
                        stepDir.set(tangent);
                    stepDir.normalize();
                }
                // Feed the new action in from the neck. Finish well before the
                // authored tail strike, even on the shortest wind-ups.
                if (transitionAge < 26f) {
                    float mix = smoother((transitionAge - 6f * u) / (6f + 13f * u));
                    if (mix < 1f) {
                        Vector3f prior = entryDir[i];
                        if (prior.dot(stepDir) < -.85f) {
                            Quaternionf turn = new Quaternionf().rotationTo(prior, stepDir);
                            stepDir.set(prior).rotate(new Quaternionf().slerp(turn, mix));
                        } else
                            stepDir.lerp(prior, 1f - mix).normalize();
                    }
                }
                // Carry the chest over the approach instead of dragging all 88 links after
                // the head into a crater. Keep the sweep and the broken neck low and reachable.
                float clearance = carry * smooth((u - .045f) / .19f);
                if (bed > -1000 && freeBack > 0f && i > 2) {
                    float archHeight = freeBack * (1 - stagger) * smooth((u - .025f) / .25f)
                            * (1.55f + .65f * smooth((u - .55f) / .32f)) + clearance;
                    float gap = guide.y - bed - WORLD_RAD[i] - archHeight;
                    if (gap < 2.5f) {
                        float slope = Math.clamp(-gap * .30f, -.68f, .40f);
                        if (stepDir.y < slope)
                            limitDirection(stepDir, sDiffTmp.set(0, 1, 0), slope);
                    }
                }
                float sink = collapseTicks == 0 ? 0 : smoother((collapseTicks - 8 - 40 * u) / (22 + 9 * u));
                if (sink > 0) {
                    float land = Float.isFinite(bed) ? bed : floor;
                    // Across a terrace the head's flight plane can sit above
                    // solid ground. Ease down only as a real lower surface comes
                    // within reach. Keep the full flight guard over the void.
                    float local = Double.isFinite(gTop) ? (float) (gTop - wy) : land;
                    float depth = Math.clamp(land - local, 0f, 7f / scale) * sink;
                    float step = .20f * dt;
                    restingDrop[i] += Math.clamp(depth - restingDrop[i], -step, step);
                    land = Math.max(land - restingDrop[i], local);
                    float slope = Math.clamp((land + WORLD_RAD[i] + .05f - guide.y) * .42f, -.65f, .52f);
                    float turn = fallTurns[i];
                    Vector3f flat = sDiffTmp.set((float) Math.sin(turn), slope, -(float) Math.cos(turn)).normalize();
                    stepDir.lerp(flat, sink);
                    if (stepDir.lengthSquared() < .001f)
                        stepDir.set(flat);
                    stepDir.normalize();
                }
                guide.fma(length[i], stepDir);
                if (i <= tracked && follow > 0f && sink < 1f) {
                    float release = swimming * room * (.12f + .20f * loin + .20f * smooth((u - .5f) / .36f));
                    float weight = .235f * (1f - sink) * (1f - release) * follow * smooth((i - 1f) / 7f)
                            * smooth((tracked + 6f - i) / 10f) * (1f - action);
                    // Correct position as well as tangent. Without this a nod at the
                    // socket displaces the whole 46-block body in the same frame.
                    // Fair the join between the initial horizontal spine and the
                    // climb. Mirrored taps preserve a straight trail exactly.
                    int spanAlong = Math.min(9, Math.min(i, tracked - i));
                    int inner = spanAlong / 2;
                    Vector3f prior = sDiffTmp.set(bufSamples[i]).mul(.26f)
                            .fma(.22f, bufSamples[i - inner]).fma(.22f, bufSamples[i + inner])
                            .fma(.15f, bufSamples[i - spanAlong]).fma(.15f, bufSamples[i + spanAlong])
                            .mul(1f / TRAIL_SCALE).add(next[0]);
                    // A position blend shortens the chord on a tight bend. Steer
                    // tangentially, then advance exactly one segment to avoid buckling.
                    prior.sub(guide);
                    prior.fma(-prior.dot(stepDir), stepDir);
                    guide.fma(-length[i], stepDir);
                    float steering = weight / (length[i] + weight * prior.length());
                    stepDir.fma(steering, prior).normalize();
                    guide.fma(length[i], stepDir);
                }
                Vector3f target = next[i].set(guide);
                if (now != null) {
                    // Anisotropic quadratic fluid drag + dynamic-pressure lift support / low-speed gravity sag
                    Vector3f tHat = sTHat.set(now[i]).sub(now[i - 1]);
                    if (tHat.lengthSquared() > 1e-6f)
                        tHat.normalize();
                    else
                        tHat.set(stepDir);
                    Vector3f v = sVel.set(linkVel[i]);
                    // Damp free recoil while the rear still lacks a measured path.
                    if (liftFront < 1f)
                        v.mul(1f - .86f * (1f - liftFront) * smooth(u / .4f) * dt);
                    float vProj = v.dot(tHat);
                    Vector3f vPar = sVPar.set(tHat).mul(vProj);
                    Vector3f vPerp = sVPerp.set(v).sub(vPar);
                    float parDamp = 1f / (1f + 0.055f * vPar.length() * dt);
                    float freeRecoil = swimming * room * (.11f * loin + .15f * flex);
                    float perpDamp = 1f
                            / (1f + (.54f - .12f * flex - freeRecoil) * (BODY_RAD[i] / .45f) * vPerp.length() * dt);
                    v.set(vPar).mul(parDamp).fma(perpDamp, vPerp);
                    float gravSag = -0.016f * (1f - dynLift) * (1f - action) * (0.25f + 0.75f * u) * (1f - nearGround);
                    float groundCushion = 0.018f * nearGround * dynLift * (1f - action);
                    float staggerSettle = -0.042f * stagger * (1f - action) * (0.15f + 0.85f * u)
                            * (1f - nearGround * 0.75f);
                    v.y += (gravSag + groundCushion + staggerSettle) * dt;
                    float maxSpd = 1.15f + .45f * flex;
                    if (v.lengthSquared() > maxSpd * maxSpd)
                        v.normalize(maxSpd);
                    Vector3f predicted = sPred.set(now[i]).sub(travel).fma(dt, v);
                    float flexScale = 0.97f + 0.12f * Math.min(1f, spineRipple);
                    float baseTether = Math.clamp(((0.33f - 0.20f * u) * flexScale) / Math.max(0.75f, INV_MASS[i] * 0.85f),
                            0.10f, 0.42f);
                    // Let airborne rear links carry momentum into recovery. Keep
                    // authored tail strikes, contact constraints and speed caps intact.
                    baseTether *= 1f - (.16f + .12f * recovery) * flex - .10f * swimming * room * loin;
                    float tether = dt == 1f ? baseTether : 1f - (float) Math.pow(1f - baseTether, dt);
                    target.set(predicted.lerp(target, tether + (1f - tether) * action));
                    if (clearance > 0) {
                        // Soft acceleration only. Leave the length, terrain and
                        // self-contact constraints free to bend around parapets.
                        float below = bed + WORLD_RAD[i] + clearance - target.y;
                        if (below > 0)
                            target.y += Math.min(.54f, below * .19f) * dt;
                    }
                    // Start sliding along a wall before the length solver hits it.
                    // Probe the swept centre with the real radius, not a larger box
                    // that would lift the whole dragon off the ground.
                    if (collider != null && i > 6 && action < .05f && linkVel[i].lengthSquared() > .09f) {
                        Vector3f ahead = sDelta.set(now[i]).sub(travel).fma(2.1f, linkVel[i]);
                        if (collider.resolve(wx + ahead.x, wy + ahead.y, wz + ahead.z, WORLD_RAD[i], sDiffTmp)) {
                            float inward = linkVel[i].dot(sDiffTmp);
                            if (inward < 0f) {
                                if (sDiffTmp.lengthSquared() > .16f)
                                    sDiffTmp.normalize(.4f);
                                target.fma(.92f * dt, sDiffTmp);
                            }
                        }
                    }
                    // A long tail can move many blocks from one small change in
                    // heading. Bound the free motion before contacts and length solve.
                    if (i > 1) {
                        float release = action * smoother((clk + 27f) / 14f);
                        float limit = (0.76f + .28f * u + .25f * flex + 3.6f * release + speed3d) * dt;
                        Vector3f delta = sDelta.set(target).sub(now[i]).add(travel);
                        if (delta.lengthSquared() > limit * limit)
                            target.set(now[i]).sub(travel).add(delta.normalize(limit));
                    }
                }

            }

            aimHead(dt, kick, pitchLead, departure, gamma - pitchAngle, settle);
            finishSpine(origin, age, dt, collider, renderParts, neckExit, swimming);
        }

        private void arrivalCues(float dt, boolean renderParts, float amplitude, float swimming) {
            for (int i = 1; i < LINKS; i++) {
                float u = i / (LINKS - 1f);
                tailFlex[i] = smooth((u - .5f) / .46f) * room * (1 - action);
                // Only the client needs the delayed roll, bank and limb phase.
                if (renderParts)
                    body.shape(i, sStepDir.set(0, 0, -1), swimPhase, dt, flying, action, stagger,
                            0, amplitude, 0, room * swimming, combat);
            }
        }

        // Keep solve() below HotSpot's 8,000-byte method compilation limit.
        private void finishSpine(Vec3 origin, float age, float dt, Collider collider, boolean renderParts,
                Vector3f neckExit, float swimming) {
            float floorBound = isTail ? smooth((clk + 45f) / 10f) * smooth((32f - clk) / 13f) : 1f;
            if (descent < 0 && serverDragon != null && now != null && serverDragon.clearMovingSpine(serverDragon.position(), next, now, travel)) {
                if (collider instanceof LevelCollider levelCollider)
                    levelCollider.beginTick();
            }
            float arrival = descent + age - (float)Math.ceil(age);
            // Solve the flight target before blending it in. Applying the full
            // skull constraints to a vertical neck would kick it sideways on release.
            if (descent < 0 || arrival > Descent.ROAR)
                solveContacts(next, rest, wx, wy, wz, collider, neckExit, headFwd, headUp, headRight, action, floorBound, dt,
                        renderParts);
            if (descent >= 0)
                descendingPose(arrival, (float)(1 - Descent.ramp(arrival, Descent.ROAR, Descent.END)));
            else
                coast = null;
            updateVelocities(dt, swimming);
            if (!renderParts) {
                now = next;
                oldOrigin = poseOrigin == null ? origin : poseOrigin;
                poseOrigin = origin;
                updateWorldBounds(origin);
            }
        }

        private Coast coast;

        private void diveLink(Vector3f dst, double t, double s, double u, double yaw, double a) {
            double stroke = Descent.stroke(t, u);
            double rise = Descent.ramp(t, 150 + u*37, 193 + u*33);
            double coil = a - s/13.5;
            double sweep = 1.08*Math.sin(s*.193 - stroke*.076);
            double elevation = .1*Math.cos(2*coil) + .15*Math.sin(.42*s - t*.15);
            double carry = Descent.ramp(u,.36,.69);
            double pitch = 1.30 - .36*Math.sin(s*.23-stroke*.065)
                    - .74*Descent.ramp(t,207,Descent.STOP)*Math.exp(-s*.21);
            pitch = pitch*(1-carry) + (.08+.24*Math.sin(s*.26-stroke*.1))*carry;
            double dir = -Math.PI*.5 - coil;
            double finish = -Math.PI + sweep + carry*(u-.45)*5.8;
            dir += (finish-dir)*rise;
            elevation += (pitch-elevation)*rise;
            double h = Math.cos(elevation);
            dst.set((float)(Math.sin(dir+yaw)*h), (float)Math.sin(elevation), (float)(Math.cos(dir+yaw)*h));
        }

        // Differentiate the same incoming curve for 20 Hz, 60 Hz and late
        // trackers. Integrating angular drag analytically avoids substep drift.
        private final class Coast {
            final Vector3f[] axis = newVecArr(), velocity = newVecArr();

            Coast(double yaw, double a) {
                for (int i=1; i<LINKS; i++) {
                    double s = arc[i]*scale, u = arc[i]/arc[LINKS-1];
                    diveLink(axis[i], Descent.STOP, s, u, yaw, a);
                    diveLink(velocity[i], Descent.STOP-.125, s, u, yaw, a);
                    velocity[i].sub(axis[i]).mul(-8);
                    velocity[i].fma(-velocity[i].dot(axis[i]),axis[i]);
                }
            }

            void tangent(int i, double elapsed, Vector3f dst) {
                float distance = (float)Descent.coast(elapsed, arc[i]/arc[LINKS-1]);
                dst.set(axis[i]).fma(distance, velocity[i]).normalize();
            }
        }

        // Build from tangents, never lerp two sets of world positions. Every vertebra
        // keeps its length. The brake and rebound reach the hips later than the neck.
        private void descendingPose(float t, float weight) {
            double yaw = -Math.toRadians(descentYaw);
            float brakeX = (float)-Math.sin(yaw), brakeZ = (float)-Math.cos(yaw);
            double easeOut = Math.clamp(t-161, 0., 18.);
            double a = Descent.orbit(Math.min(t, 161) + easeOut*(1-easeOut/36));
            double turn = Descent.ramp(t, 146, 188);
            double brake = Descent.ramp(t, 207, 221);
            double call = Descent.ramp(t, 240, 249) * (1 - Descent.ramp(t, 253, 269));
            double dip = .12 + 1.25 * turn - .86 * brake - .52 * call;
            double az = (Math.PI * .5 - a) * (1 - turn) + yaw
                    + .075 * Math.sin((t-221)*.15) * brake * (1-call);
            if (watchedEye != null && t > Descent.STOP - 10 && t < Descent.ROAR + 4) {
                double dx = watchedEye.x - wx, dz = watchedEye.z - wz;
                double look = Descent.ramp(t, Descent.STOP - 10, Descent.STOP + 6) * (1-call);
                az += look * Math.clamp(Math.IEEEremainder(Math.atan2(dx, dz)-az, 2*Math.PI), -.40, .40);
                dip += look * Math.clamp(Math.atan2(wy-watchedEye.y, Math.hypot(dx,dz))-dip, -.14, .18);
            }
            var gaze = scV4.set((float)(Math.sin(az)*Math.cos(dip)), (float)-Math.sin(dip),
                    (float)(Math.cos(az)*Math.cos(dip)));
            var right = scV5.set((float)Math.cos(az), 0, (float)-Math.sin(az));
            var up = scV6.set(gaze).cross(right).rotateAxis((float)(.135 * Descent.ramp(t,221,234)
                    * (1 - Descent.ramp(t,239,248))), gaze.x, gaze.y, gaze.z);
            var offset = scQ1.rotationTo(headFwd, gaze);
            var before = scV7.set(headUp).rotate(offset);
            float twist = (float)Math.atan2(scV8.set(before).cross(up).dot(gaze), before.dot(up));
            offset.premul(scQ2.rotationAxis(twist, gaze)).slerp(scQ3.identity(), 1-weight);
            glance.premul(offset).normalize();
            lastHeadFwd.set(headFwd.rotate(offset));
            lastHeadUp.set(headUp.rotate(offset));
            headRight.rotate(offset);
            var prior = scV8.set(next[0]);
            next[0].lerp(scV1.set(0, .52f - RENDER_Y_OFFSET + .07f*(float)Math.sin(.12*Math.min(t, Descent.STOP)), 0), weight);
            for (int i = 1; i < LINKS; i++) {
                double s = arc[i] * scale, u = arc[i] / arc[LINKS-1];
                Vector3f link = scV2;
                if (t < Descent.STOP) {
                    diveLink(link, t, s, u, yaw, a);
                } else {
                    // No new power stroke during the stare.
                    if (coast == null)
                        coast = new Coast(yaw, a);
                    coast.tangent(i, t - Descent.STOP, link);
                }
                float flex = Descent.flex(t, u);
                if (flex != 0)
                    link.add(brakeX*flex, -.45f*flex, brakeZ*flex).normalize();
                if (weight < 1) {
                    scV3.set(next[i]).sub(prior);
                    prior.set(next[i]);
                    if (scV3.lengthSquared() > 1e-8f)
                        link.lerp(scV3.normalize(), 1-weight).normalize();
                }
                next[i].set(next[i-1]).fma(length[i], link);
            }
            lastHeadPush.zero();
            java.util.Arrays.fill(bufCollided, false);
        }

        private void aimHead(float dt, float kick, float pitchLead, float departure, float pitchDelta,
                float settle) {
            // Look into a turn, then settle onto the telegraphed bearing. Keep the
            // neck tangent for trail history, but point the shields with the skull.
            quiet.rotationInto(HEAD, skull);
            // The Blender idle track includes a repeated left/right head scan.
            // Fade that local gesture out in flight, leaving the actual neck
            // movement and the steering/attack poses in control of the head.
            quiet.rotationInto(segment[0], ring);
            Quaternionf neutralHead = scQ1.set(NEUTRAL_HEAD).premul(ring);
            Quaternionf authored = scQ2.set(skull);
            skull.slerp(neutralHead, (.24f + .68f * flying) * (1f - activeCastBlend));
            if (whip != null) {
                Quaternionf strikeHead = whip.rotationInto(HEAD, scQ3);
                authored.slerp(strikeHead, action);
                skull.slerp(strikeHead, action);
            }
            headCorrection.set(skull).mul(authored.conjugate()).normalize();
            skull.premul(root).premul(neckTurn).normalize();
            headFwd.set(SKULL_FORWARD).rotate(skull);
            headUp = new Vector3f(SKULL_UP).rotate(skull);
            headRight = new Vector3f(headUp).cross(headFwd).normalize();
            free = (1f - action) * (1f - stagger);
            boolean directionalCast = move == Move.FROST || move == Move.DASH || move == Move.LANCE;
            float focus = directionalCast ? activeCastBlend : 0f;
            float bearing = (float) Math.toRadians(aimYaw);
            float aimSide = -(float) Math.sin(bearing) * headRight.x + (float) Math.cos(bearing) * headRight.z;
            float lead = Math.clamp(-yawRateRad * (1.9f + 1.3f * cruise), -.23f, .23f);
            watch = body.focus() * (1 - activeCastBlend);
            float fixation = watch * (1f - (.34f - .08f * combat) * cruise);
            float track = lead * (1 - fixation) + body.sightYaw(headFwd, headRight) * fixation + body.search();
            float look = lookSpring.step(free * ((1f - focus) * track + focus * Math.clamp(aimSide, -.43f, .43f)),
                    .46f + .06f * combat - .08f * restLid * (1f - fixation), dt);
            float strike = Math.min(1f, spineRipple);
            // Let the muzzle rise before the chest, holding the roar across the
            // end of the windup. Limit the extra lift if already climbing.
            float preLift = Math.max(1f - flying, smoother((clk + 1f) / 3f));
            float raise = isCastRoar ? castBlend * preLift * smoother((clk + 19f) / 10f) * smoother((2f - clk) / 4f) : 0f;
            float dip = free * (-raise * Math.clamp(.12f - headFwd.y, 0f, .50f) + .19f * strike + .12f * moveDashActive)
                    + .20f * stagger - .09f * Math.clamp(-longAccel * 3f, 0f, 1f) * flying;
            dip += free * fixation * body.sightDip(headUp) + pitchLead;
            dip -= .045f * highGlide * (1f - fixation);
            dip += departure * (1f - fixation) * Math.clamp(.65f * pitchDelta, -.30f, .30f);
            dip -= free * chest * (.17f - .03f * flying) + .14f * ceremony * free;
            dip += mantle * (tier == 3 ? .78f : .56f) * smooth((riteClock - 23f) / 9f);
            dip -= nearGroundHead * Math.max(0f, dip + .09f);
            if (settle > 0) {
                // The long muzzle extends well past the neck contact. Rest the jaw nearly level
                // even when the authored skull and the diving body both point down.
                float restingDip = (float) Math.atan2(headFwd.y, headUp.y) + .14f;
                dip += settle * (Math.clamp(restingDip, -.95f, .95f) - dip);
            }
            gestureDt = contact ? dt * .72f : dt;
            nod = nodSpring.step(dip, .48f + .18f * activeCastBlend, gestureDt);
            float tilt = tiltSpring.step(-.24f * bankAngle * free, (.48f - .09f * restLid), gestureDt);
            look += kick * (1f - .65f * focus);
            lastLook = look;
            tilt += .7f * kick;
            float headYaw = look - body.headCarry() * (1f - fixation) * free;
            glance = new Quaternionf().rotationAxis(headYaw, headUp).rotateAxis(nod, headRight)
                    .rotateAxis(tilt, headFwd).normalize();
            headFwd.rotate(glance);
            headUp.rotate(glance);
            headRight.rotate(glance);
            lastHeadFwd.set(headFwd);
            lastHeadUp.set(headUp);
        }

        private void updateVelocities(float dt, float swimming) {
            // Filter vertebra velocities and damp rebound at contacts.
            if (now != null) {
                for (int i = 0; i < LINKS; i++) {
                    float velFilter = 1f - (float) Math.exp(-dt * (1.4f - .30f * swimming * room * tailFlex[i]));
                    Vector3f rawVel = sRawVel.set(next[i]).sub(now[i]).add(travel).mul(invDt);
                    float maxVel = 1.10f + .45f * tailFlex[i];
                    if (rawVel.lengthSquared() > maxVel * maxVel)
                        rawVel.normalize(maxVel);
                    linkVel[i].lerp(rawVel, velFilter);
                    if (bufCollided[i])
                        linkVel[i].mul(0.55f);
                }
            }
        }

        private void compose(Vec3 origin, float dt, Collider collider) {
            // Twist-free parallel transport + gentle incremental sky-up roll (eliminates +/-180 deg ring/fin flips)
            if (ringBuffers == null)
                ringBuffers = new RingBuffers();
            var turns = ringBuffers.turns;
            var curTangents = ringBuffers.tangents;
            var ringRotations = ringBuffers.rings;
            var neutral = new Vector3f();
            var rotated = new Vector3f();
            var up = new Vector3f();
            var sky = new Vector3f();
            var aim = new Quaternionf();
            var twistRotation = new Quaternionf();
            float skyRate = 1f - (float) Math.exp(-dt * 0.95f);
            float opening = descent >= Descent.ROAR
                    ? smooth((descent - Descent.ROAR) / 16f)
                    : 1 - smooth((releaseAge - 16) / 14f);
            for (int i = 0; i < LINKS; i++) {
                int a = Math.max(0, i - 1), b = Math.min(LINKS - 1, i + 1);
                neutral.set(rest[b]).sub(rest[a]);
                if (neutral.lengthSquared() > 1e-8f)
                    neutral.normalize();
                else
                    neutral.set(0, 0, 1);
                Vector3f actual = curTangents[i].set(next[b]).sub(next[a]);
                if (actual.lengthSquared() > 1e-8f)
                    actual.normalize();
                else
                    actual.set(neutral);
                // Distribute the turning load across the overlapping plates.
                // The joint positions, collision volumes and head stay exact.
                if (opening > 0 && i > 1) {
                    int left = Math.max(0, i - 4), right = Math.min(LINKS - 1, i + 4);
                    float w = .84f * opening * smooth((i - 1) / 4f);
                    rotated.set(next[right]).sub(next[left]);
                    if (rotated.lengthSquared() > .01f)
                        actual.lerp(rotated.normalize(), w).normalize();
                }
                Quaternionf q = turns[i];
                if (i == 0) {
                    ringRotations[0].set(ring);
                    q.set(neckTurn);
                    continue;
                }
                quiet.rotationInto(segment[i], ringRotations[i]);
                aim.rotationTo(neutral, actual);
                if (bend != null) {
                    rotated.set(neutral).rotate(bend[i]);
                    q.rotationTo(rotated, actual).mul(bend[i]).normalize();
                    if (Math.abs(actual.y) < .88f) {
                        float u = i / (LINKS - 1f);
                        double gyRing = collider != null
                                ? collider.smoothGroundY(wx + next[i].x, wz + next[i].z, wy + next[i].y)
                                : Double.NaN;
                        float clearRing = !Double.isNaN(gyRing) ? (float) ((wy + next[i].y) - gyRing)
                                : (floor > -1000f ? (next[i].y - floor) : 10f);
                        float ringNearGround = smooth((3.5f - clearRing) / 2.2f);
                        float diveCorkscrew = moveDashActive * 0.36f * (float) Math.sin(Math.PI * u);
                        // Carry the inside shoulder into a high bank while leaving
                        // the skimming and trailing rings free to level out.
                        float shoulder = 1f
                                + (.085f + .25f * cruise * room) * (1f - ringNearGround) * smooth(u / .13f)
                                        * smooth((.54f - u) / .23f)
                                + .50f * cruise * room * smooth((clearRing - 4.0f) / 3f) * chestWeight(i);
                        float localBank = bankAngle + cruise * (body.bank(i) - bankAngle);
                        float ringBank = Math.clamp((localBank * shoulder * (1f - 0.45f * u) + diveCorkscrew)
                                * (1f - 0.94f * ringNearGround) * (1f - stagger), -0.62f, 0.62f);
                        up.set(0, 1, 0).rotate(ringRotations[i]).rotate(root).rotate(q);
                        up.fma(-up.dot(actual), actual);
                        if (up.lengthSquared() > 1e-6f) {
                            up.normalize();
                            sky.set(0, 1, 0).fma(-actual.y, actual);
                            if (sky.lengthSquared() > 1e-6f) {
                                sky.normalize();
                                // actual points head->tail (-fwd), so -ringBank aligns dorsal ridge inward with the turn
                                if (Math.abs(ringBank) > 1e-4f)
                                    sky.rotateAxis(-ringBank, actual.x, actual.y, actual.z);
                                float twistErr = (float) Math.atan2(rotated.set(up).cross(sky).dot(actual), up.dot(sky));
                                twistErr = Math.clamp(twistErr, -1.5f, 1.5f);
                                float fade = smooth(i / 6f) * smooth((0.88f - Math.abs(actual.y)) / .24f);
                                q.premul(twistRotation.rotationAxis(twistErr * skyRate * fade, actual));
                            }
                        }
                    }
                    float hoverRelax = 0.20f * (1f - smooth(i / 6f));
                    float linkRelax = 1f - (float) Math.exp(-dt * (hoverRelax + .18f * action));
                    q.slerp(aim, linkRelax).normalize();
                } else {
                    q.set(aim);
                }
                if (!q.isFinite())
                    q.identity();

            }
            // Neighbor ring twist smoothing pass (flows like a continuous silk ribbon with zero per-ring flicker)
            // All previous bends have been consumed. The unsmoothed turns can
            // become part bases only after the neighbour pass is complete.
            var smoothedTurns = ringBuffers.smoothed;
            smoothedTurns[0].set(neckTurn);
            smoothedTurns[LINKS - 1].set(turns[LINKS - 1]);
            var mid = new Quaternionf();
            for (int i = 1; i < LINKS - 1; i++) {
                mid.set(turns[i - 1]).slerp(turns[i + 1], 0.5f);
                float blend = i == 1 ? 0.38f : i == 2 ? 0.26f : 0.18f;
                smoothedTurns[i].set(turns[i]).slerp(mid, blend).normalize();
                if (!smoothedTurns[i].isFinite())
                    smoothedTurns[i].set(turns[i]);
            }
            Quaternionf[] bases = turns;
            turns = smoothedTurns;
            for (int i = 0; i < LINKS; i++) {
                var bRot = bases[i].set(turns[i]).mul(root);
                if (i > 0)
                    bRot.premul(twistRotation.rotationAxis(body.twist(i), curTangents[i]));
                Vector3f u = up.set(0f, 1f, 0f).rotate(ringRotations[i]).rotate(bRot);
                Vector3f act = curTangents[i];
                u.fma(-u.dot(act), act);
                if (u.lengthSquared() > 1e-6f)
                    lastRingUp[i].set(u).normalize();
                else
                    lastRingUp[i].set(0f, 1f, 0f);
            }
            now = next;
            bend = turns;
            oldOrigin = poseOrigin == null ? origin : poseOrigin;
            poseOrigin = origin;
            updateWorldBounds(origin);

            if (poseRing == null) {
                poseRing = new Pose[4];
                for (int r = 0; r < poseRing.length; r++)
                    poseRing[r] = new Pose(vectors(PARTS), rotations(PARTS));
            }
            Pose targetPose = poseRing[poseRingIdx++ & 3];
            Vector3f[] pos = targetPose.p;
            Quaternionf[] rot = targetPose.r;
            for (int i = 0; i < PARTS; i++) {
                if (i == HEAD) {
                    pos[i].zero();
                    rot[i].set(skull).premul(glance).normalize();
                    continue;
                }
                int j = attach[i];
                var basis = bases[j];
                Quaternionf qRot = rot[i];
                if (i == segment[j])
                    qRot.set(ringRotations[j]);
                else
                    quiet.rotationInto(i, qRot);
                if (whip != null)
                    qRot.slerp(whip.rotationInto(i, scQ1), action);
                if (i <= 6)
                    qRot.premul(headCorrection);
                qRot.premul(basis).normalize();
                if (i <= 6) {
                    pos[i].zero();
                    qRot.premul(glance).normalize();
                    continue;
                }
                if (i == segment[j]) {
                    // SLERP changes the local offset nonlinearly. Anchor each ring
                    // to the solved joint even halfway through a sweep or stagger.
                    if (pose != null && j > 6 && dt < .6f) {
                        Quaternionf prior = pose.r[i];
                        float dot = Math.abs(prior.dot(qRot));
                        // At most 36 degrees per substep. Keep normal banking untouched.
                        if (dot < .9510565f)
                            qRot.slerp(prior, 1f - .31415927f / (float) Math.acos(dot)).normalize();
                    }
                    pos[i].set(next[j]).sub(scV1.set(localPivot[i]).rotate(qRot));
                    continue;
                }
                Vector3f qOff = quiet.offsetInto(i, pos[i]);
                if (whip != null)
                    qOff.lerp(whip.offsetInto(i, scV1), action);
                qOff.rotate(basis).add(next[j]);
            }

            // Aerodynamic & inertial secondary motion on jaw, whiskers, mane silk, limbs, tail fan, and moon pearl
            float qAero = Math.min(1f, (speed3d * speed3d) / 0.22f);
            float windStrength = windSpring.step(Math.max(qAero, moveDashActive), 0.52f, dt);
            float battleWind = Math.max(windStrength, Math.min(1f, (.36f + .16f * (tier - 1) + (ascended ? .18f : 0f)) * combat));
            flutterPhase += (0.28f + 0.56f * battleWind) * (1f + .18f * combat) * (1f - .24f * restLid) * gestureDt;
            float decelFlare = Math.clamp(-longAccel * (1.8f + 3.7f * cruise), 0f, 1f) * (1f - moveDashActive);
            float targetLimbTuck = 0.30f * Math.max(diveStreamline, windStrength * 0.75f) - 0.15f * decelFlare
                    - 0.12f * nearGroundHead * flying * (1f - moveDashActive) - 0.24f * stagger;
            targetLimbTuck += cruise * (.14f * diveStreamline + .18f * Math.max(0f, thrustEffort) - .22f * decelFlare);
            float limbTuck = limbTuckSpring.step((targetLimbTuck + 0.16f * specialTuck) * (1f - action), 0.52f, dt);
            float breath = move == Move.FROST ? castBlend * smoother((clk + 2f) / 3f) * smoother((20f - clk) / 4f) : 0f;
            float snap = lungeCast ? Math.max(bite(clk), move == Move.LANCE ? bite(clk - 19f) : 0f) * castBlend : 0f;
            float cry = isCastRoar ? castBlend * smoother(clk / 2f) * smoother((13f - clk) / 6f) : 0f;
            // Subtle bared-fang combat snarl during engaged stalking & attack windups (kept at 0 when un-engaged).
            float snarl = combat * (1f - stagger) * (1f - action)
                    * (0.16f * windup + (tier >= 2 || ascended ? 0.085f : 0.045f) * (1f - castBlend));
            float targetJaw = Math.max(Math.max(snap, snarl),
                    .63f * Math.max(Math.max(cry, breath), lungeCast ? .18f * roar : roar))
                    + .06f * Math.max(0f, thrustEffort);
            // Hold the bite on confirmed contact without delaying the next attack.
            float jawOpen = jawSpring.step(Math.clamp(targetJaw, 0f, .63f), .95f, contact ? dt * .055f : dt);
            Vector3f targetLag = scV1.set(smoothAccel).mul(-2.4f).fma(-.28f, smoothVel);
            // An orbiting pearl has its own momentum around the turning head.
            targetLag.fma(1.45f * yawRateRad, headRight).fma(1.35f * pitchSpring.vel, headUp);
            if (targetLag.lengthSquared() > 0.62f * 0.62f)
                targetLag.normalize(0.62f);
            pearlLag.set(pearlX.elastic(targetLag.x, .58f, .94f, dt),
                    pearlY.elastic(targetLag.y, .58f, .94f, dt),
                    pearlZ.elastic(targetLag.z, .58f, .94f, dt));
            if (pearlLag.lengthSquared() > 0.68f * 0.68f)
                pearlLag.normalize(0.68f);
            if (!pearlLag.isFinite())
                pearlLag.zero();

            {
                rot[0].premul(scQ1.rotationAxis(jawOpen, headRight));
                // Positive yaw turns towards -right, making +right the outside.
                float turn = Math.clamp(1.28f * bankAngle + 2.2f * yawRateRad, -1f, 1f) * free;
                if (maneFollow == null)
                    maneFollow = new Quaternionf(rot[HEAD]);
                Quaternionf drag = follow(maneFollow, rot[HEAD], .42f, .22f, dt, scQ2);
                // 1..2: Ornaments, 3..4: Mane Silk, 5..6: Whiskers sweep back into slipstream with wind & storm-static flutter
                for (int idx = 1; idx <= 6; idx++) {
                    float sideSign = (idx & 1) == 1 ? 1f : -1f;
                    float sweepBase = idx >= 5 ? 0.24f : (idx >= 3 ? 0.26f : 0.14f);
                    float fltAmp = idx >= 5 ? .018f : (idx >= 3 ? .028f : .015f);
                    // Mirror the axial slipstream, then advect both tips to the
                    // outside of the turn. bindHead keeps their roots seated.
                    int phase = idx >= 5 ? 5 : idx;
                    float staticSurge = combat * (idx >= 3 ? (0.018f + 0.012f * windup) * (float) Math.sin(flutterPhase * 1.45f + idx * 1.7f) : 0f);
                    float yawFlt = sideSign * (sweepBase * battleWind
                            + fltAmp * battleWind * (float) Math.sin(flutterPhase * 1.15f + phase * 1.7f) + staticSurge);
                    float pitchFlt = 0.03f * battleWind * (float) Math.cos(flutterPhase * 1.3f + phase)
                            + 0.035f * combat * windup * (idx >= 3 ? 1f : 0f);
                    if (idx >= 5) {
                        yawFlt -= .175f * turn;
                        pitchFlt += .062f * sideSign * turn;
                    }
                    Quaternionf qPart = scQ1.rotationAxis(yawFlt, headUp).rotateAxis(pitchFlt, headRight)
                            .normalize();
                    if (idx == 3 || idx == 4)
                        qPart.premul(drag);
                    rot[idx].premul(qPart).normalize();
                }
                bindHead(pos, rot, scV1);
                // Limb groups in the rig are far fore, far hind, near fore, near hind.
                // Actuate shoulders independently, then rotate all four children of
                // each leg as a unit so wrists and claws stay on their sockets.
                float paddle = (1f - action) * (1f - coil) * (1f - Math.max(moveDashActive, specialTuck));
                // Signed change of speed along the actual flight path. A bank at
                // constant speed must not trigger a braking gesture.
                float load = Math.clamp(smoothAccel.dot(smoothVel) / Math.max(.18f, speed3d) * 23f, -1f, 1f);
                float fore = foreLoad.step(load, .64f, dt);
                float hind = hindLoad.step(fore, .42f, dt);
                float rake = move == Move.RING || move == Move.STAR || move == Move.PETAL
                        ? windup + (.62f + .26f * combat) * spineRipple
                        : 0f;
                float hoverPress = move == Move.HAIL || move == Move.THUNDER || (combat > 0f && move == Move.STAR)
                        ? windup + (.75f + .24f * combat) * spineRipple : 0f;
                // Sovereign storm-conjuring mudra: lift both foreclaws high during sorcery windup, press down on beat.
                float conjuring = combat * (move == Move.THUNDER || move == Move.STAR || move == Move.PETAL || move == Move.ECLIPSE
                        ? (0.28f * windup - 0.16f * Math.min(1f, spineRipple)) : 0f);
                // Lift the swept palms farther forward on the windup only.
                // Keep the impact angle, recoil and beat timing unchanged.
                float clawReach = 1.2f * claw + (move == Move.ECLIPSE ? .24f : .19f) * Math.max(0f, claw);
                // The wrists lag one neck length behind a rising head. Open
                // the shoulders during lift-off, after the low counter window.
                float riseFlare = duel && collapseTicks == 0 ? smooth((smoothVel.y - .07f) / .26f)
                        * (1f - stagger) * (1f - smooth((headClearance - 10f) / 5f)) : 0;
                for (int gi = 0; gi < 4; gi++) {
                    int firstPart = 7 + 4 * gi, linkIdx = attach[firstPart];
                    boolean front = (gi & 1) == 0;
                    float side = gi < 2 ? -1f : 1f;
                    float stroke = (float) Math.sin(swimPhase * 1.7f + (front ? 0f : 2.4f)) * side;
                    stroke += (body.stroke(linkIdx) * side - stroke) * (.48f * cruise * room);
                    float sweep = paddle * (.09f + .13f * flying) * stroke * (1f - .55f * diveStreamline);
                    float press = front ? (.13f + .17f * side) * hoverPress : 0f;
                    float stalkPoise = front ? .15f * combat * paddle * (1f - activeCastBlend) * (1f - diveStreamline) : 0f;
                    // Alternate the lead palm. The other claw stays braced until the rebound.
                    float leadPalm = move == Move.WAVE ? side * (1f - 2f * smooth((clk - 6f) / 8f)) : 0f;
                    float reachTarget = front
                            ? (.32f * chest + clawReach * (1f + .32f * leadPalm) * castBlend + conjuring + stalkPoise
                                    + (tier == 2 ? .40f : -.24f) * mantle)
                                    * (1f - .85f * specialTuck * (1f - Math.max(0f, claw)))
                                    + .29f * side * rake + press
                            : .12f * claw - .12f * chest;
                    float reachAngle = strides[gi].step((reachTarget + sweep) * (1f - action), front ? 1.45f : .85f, dt);
                    float flare = front ? .22f * roar + .18f * stagger + .34f * chest + .20f * Math.max(0f, claw)
                            + .17f * rake + .14f * combat * (1f - diveStreamline) + .18f * Math.max(0f, conjuring)
                            : .10f * stagger + .06f * combat * (1f - diveStreamline);
                    float fold = limbTuck - reachAngle;
                    float glide = paddle * (1f - activeCastBlend);
                    float outside = side * (turn + .32f * cruise * (body.bank(linkIdx) - bankAngle));
                    fold += glide * (front ? -.24f - .21f * outside : .112f + .035f * windStrength);
                    flare += glide * (front ? .031f + .088f * outside + .76f * riseFlare : .048f);
                    fold -= highGlide * (front ? .075f : .025f);
                    flare += highGlide * (front ? .055f : .035f);
                    float driveLoad = front ? fore : hind;
                    float brake = Math.max(0f, -driveLoad);
                    float tuck = cruise * (.60f * diveStreamline + .40f * driveLoad);
                    fold += (front ? .39f : .27f) * tuck - cruise * brake * (front ? .31f : .20f);
                    flare += cruise * (brake * (front ? .35f : .22f) + Math.max(0f, outside) * (front ? .07f : .045f))
                            - .065f * tuck;
                    // Tuck the inside hand clear of the pearl when looking
                    // down across the inside wing of a pursuit turn.
                    if (front)
                        flare -= .19f * watch * glide * smooth(nod / .45f) * smooth(-outside / .45f);
                    // A vertical dive has no unique world-down plane. Use the
                    // parallel-transported ring frame there instead of dropping the pose.
                    Vector3f limbBack = curTangents[linkIdx];
                    Vector3f right = scV1.set(limbBack).cross(lastRingUp[linkIdx]);
                    if (right.lengthSquared() < 1e-6f)
                        continue;
                    right.normalize();
                    // Look ahead along the actual spine. Open the elbow spur and
                    // hock away from the inside arc before the body rolls under it.
                    Vector3f ahead = scV2.set(next[linkIdx + 9]).sub(next[linkIdx]);
                    float inside = smooth((side * right.dot(ahead) / Math.max(.01f, ahead.length()) - .03f) / .37f) * glide;
                    flare += inside * (front ? .043f : .13f);
                    if (front)
                        flare -= .125f * glide * smooth((limbBack.y - .29f) / .46f);
                    fold -= inside * (front ? .07f : .13f);
                    Quaternionf qLimb = scQ1
                            .rotationAxis(-side * inside * (front ? .25f : .32f), lastRingUp[linkIdx])
                            .rotateAxis(-side * flare * (1f - action), limbBack)
                            .rotateAxis(fold, right).normalize();
                    Vector3f socket = scV3.set(shoulder[gi]).rotate(rot[firstPart]).add(pos[firstPart]);
                    socket.lerp(next[linkIdx], 1f - cruise);
                    for (int k = firstPart; k < firstPart + 4; k++)
                        rotatePartAround(pos, rot, k, socket, qLimb);
                    // In mesh order the palm precedes both the elbow and the wrist.
                    // Carry every descendant around the same moving hinge.
                    if (cruise > 0f) {
                        float gather = tuck - .25f * cruise * brake + .23f * cruise * stroke;
                        int elbow = firstPart + 2, wrist = firstPart + 3;
                        socket.set(localPivot[elbow]).rotate(rot[elbow]).add(pos[elbow]);
                        Quaternionf hinge = qLimb.rotationAxis((front ? -.27f : .23f) * gather, right);
                        for (int k = firstPart + 1; k <= wrist; k++)
                            rotatePartAround(pos, rot, k, socket, hinge);
                        socket.set(localPivot[wrist]).rotate(rot[wrist]).add(pos[wrist]);
                        hinge.rotationAxis((front ? .33f : -.19f) * gather, right);
                        rotatePartAround(pos, rot, wrist, socket, hinge);
                        rotatePartAround(pos, rot, firstPart + 1, socket, hinge);
                    }
                    if (!front && glide > 0f) {
                        // Keep the trailing foot under the haunch until the falling
                        // inside arc approaches it. Open at the hip, preserving all
                        // three joint lengths and the wrist's independent attitude.
                        int palm = firstPart + 1;
                        Vector3f foot = scV4.set(localPivot[palm]).rotate(rot[palm]).add(pos[palm]);
                        float gap = Float.POSITIVE_INFINITY;
                        for (int j = linkIdx + 4; j <= linkIdx + 12; j++)
                            gap = Math.min(gap, foot.distance(next[j]) - BODY_RAD[j]);
                        float ease = smooth((1.78f - gap) / 1.22f);
                        socket.set(shoulder[gi]).rotate(rot[firstPart]).add(pos[firstPart]);
                        qLimb.rotationAxis(-.206f * glide * ease, right);
                        foot.sub(socket).rotate(qLimb);
                        // When both feet are swept under a steep bank the inner
                        // talons must still pass on opposite sides of the keel.
                        float span = side * right.dot(foot) + side * right.dot(scV5.set(socket).sub(next[linkIdx]));
                        float open = .121f * glide * smooth((2.51f - span) / .75f);
                        Vector3f axis = foot.cross(right, scV5);
                        if (open > 0f && axis.lengthSquared() > 1e-6f)
                            qLimb.premul(scQ2.rotationAxis(side * open, axis.normalize()));
                        if (ease > 0f || open > 0f)
                            for (int k = firstPart; k < firstPart + 4; k++)
                                rotatePartAround(pos, rot, k, socket, qLimb);
                    }
                    float pitch = (front ? .875f : .926f) + .04f * stroke - (front ? .06f : .025f) * outside;
                    flexPalm(pos, rot, gi, limbBack, right, side, pitch - .35f * cruise * brake + .18f * tuck,
                            1f - action, scV4, scV5, scV6, scV7, scV8, scMat, scQ3);
                }
                bracePalm(pos, rot, wx, wy, wz);
                // The shaft takes the turn first. Drag the two shorter locks
                // separately in a bank and let the flexible tip follow last.
                int last = LINKS - 1;
                float wind = descent >= Descent.STOP && descent < Descent.ROAR
                        ? 0 : Math.min(1f, linkVel[last].lengthSquared() / .25f);
                Vector3f lateral = scV1.set(lastRingUp[last]).cross(curTangents[last]);
                if (lateral.lengthSquared() < 1e-5f)
                    lateral.set(headRight);
                lateral.normalize();
                float crosswind = Math.clamp(linkVel[last].dot(lateral) * 1.4f, -1f, 1f);
                for (int i = TRAIN; i <= TIP; i++) {
                    int slot = i - TRAIN;
                    float side = slot == 1 ? 1f : slot == 2 ? -1f : 0f;
                    float rate = i == TRAIN ? .62f : i == TIP ? .23f : .38f + .085f * side * crosswind;
                    float limit = i == TRAIN ? .16f : i == TIP ? .38f : .25f;
                    if (fanFollow[slot] == null)
                        fanFollow[slot] = new Quaternionf(rot[i]);
                    Quaternionf lag = follow(fanFollow[slot], rot[i], rate, limit, dt, scQ1);
                    float phase = flutterPhase * .78f
                            - (i == TRAIN ? 0f : i == TIP ? 1.42f : .72f + .38f * side * crosswind);
                    float angle = wind * (i == TRAIN ? .013f : i == TIP ? .050f : .031f) * (float) Math.sin(phase);
                    rot[i].premul(lag).premul(scQ2.rotationAxis(angle, lateral)).normalize();
                }
                bindTrain(pos, rot, scV2);
                // Carry the bead beneath the same front palm through banks, never swap hands.
                // Work with the centre, leaving the independent axial spin intact.
                Vector3f spin = scV1.set(localPivot[PEARL]).rotate(rot[PEARL]);
                Vector3f palm = scV2.set(localPivot[PEARL_PALM]).rotate(rot[PEARL_PALM]).add(pos[PEARL_PALM]);
                Vector3f target = scV3.set(palm).fma(-.46f, curTangents[attach[PEARL_PALM]])
                        .add(0, -1.92f + .09f * (float) Math.sin(swimPhase * 1.6f), 0);
                // Draw the pearl to the muzzle for the lightning sequence, then return it gradually.
                if (move == Move.THUNDER || move == Move.ECLIPSE || move == Move.PETAL
                        || (combat > 0.05f && move == Move.STAR)) {
                    float release = move == Move.THUNDER ? 30f : 24f;
                    float draw = castBlend * smoother((clk + 25f) / 17f) * smoother((release + 15f - clk) / 16f);
                    Vector3f orbit = scV4.set(spin).add(pos[PEARL]).sub(next[0]);
                    scV5.set(orbit).rotate(glance);
                    target.lerp(orbit.lerp(scV5, .67f).add(next[0]), draw);
                }
                if (combat > 0.05f) {
                    target.y += 0.08f * combat * (float) Math.sin(swimPhase * 3.1f);
                }
                // The palm leads by about one tick. Acceleration lag adds the longer, slower swing.
                if (!pearlReady) {
                    pearlFollow.set(target);
                    pearlReady = true;
                } else {
                    pearlFollow.lerp(target, 1f - (float) Math.exp(-1.15f * dt));
                }
                target.set(pearlFollow).add(pearlLag);
                double groundY = collider == null ? Double.NaN : collider.smoothGroundY(wx + target.x, wz + target.z,
                        wy + palm.y);
                if (Double.isFinite(groundY))
                    target.y = Math.max(target.y, (float) (groundY - wy) + .94f);
                // On a low pass roll the bead forward rather than pinning it inside the talons.
                float clearance = palm.distance(target);
                if (clearance < 1.62f) {
                    float forward = target.sub(palm).dot(headFwd);
                    float beadReach = (float) Math.sqrt(1.62f * 1.62f - clearance * clearance + forward * forward);
                    target.add(palm).fma(beadReach - forward, headFwd);
                    if (Double.isFinite(groundY))
                        target.y = Math.max(target.y, (float) (groundY - wy) + .94f);
                }
                pos[PEARL].set(target).sub(spin);
                // Resolve the residual when the jaw itself opens or the head
                // pitches sharply. Work in jaw space so spin cannot orbit the bead.
                Quaternionf invJaw = scQ1.set(rot[0]).conjugate();
                Vector3f bead = scV4.set(localPivot[PEARL]).rotate(rot[PEARL]).add(pos[PEARL])
                        .sub(pos[0]).rotate(invJaw);
                Vector3f clear = scV5.set(bead);
                for (int j = 0; j < beard.length; j++) {
                    float d = clear.distance(beard[j]);
                    if (d < pearlClearance[j] && d > 1e-5f)
                        clear.sub(beard[j]).mul(pearlClearance[j] / d).add(beard[j]);
                }
                pos[PEARL].add(clear.sub(bead).rotate(rot[0]));
                clearWhiskers(pos, rot, bead.set(localPivot[PEARL]).rotate(rot[PEARL]).add(pos[PEARL]));
            }

            old = pose;
            pose = targetPose;
            if (old == null || velOld == null) {
                old = pose;
                velOld = new Vector3f[PARTS];
                velNew = new Vector3f[PARTS];
                for (int i = 0; i < PARTS; i++) {
                    velOld[i] = new Vector3f();
                    velNew[i] = new Vector3f();
                }
            } else {
                for (int i = 0; i < PARTS; i++)
                    velOld[i].set(velNew[i]);
                updatePoseVel();
            }
        }
    }

    private void solveContacts(Vector3f[] next, Vector3f[] rest, double wx, double wy, double wz, Collider collider,
            Vector3f neckExit, Vector3f headFwd, Vector3f headUp, Vector3f headRight,
            float action, float floorBound, float dt, boolean renderParts) {
        // --- Iterative Bilateral PBD Constraint Solver ---
        Vector3f tmpPush = new Vector3f();
        boolean useFloorFallback = collider == null && floor > -1000f;
        float bed = (float) (flightPlane - wy);
        if (Float.isFinite(bed)) {
            floorBound = 1;
            useFloorFallback = true;
        } else
            bed = floor;
        boolean[] collided = bufCollided;
        java.util.Arrays.fill(collided, false);

        lastHeadPush.zero();
        if (collider != null
                && collider.resolve(wx + next[0].x, wy + next[0].y, wz + next[0].z, WORLD_RAD[0], tmpPush)) {
            next[0].add(tmpPush);
            lastHeadPush.set(tmpPush);
            collided[0] = true;
        }
        if (Float.isFinite(flightPlane) && next[0].y < bed + WORLD_RAD[0]) {
            next[0].y = bed + WORLD_RAD[0];
            collided[0] = true;
        }

        // Virtual head-neck socket point & 3 head shield spheres covering skull, snout/chin, and crown/antlers
        Vector3f vHead = new Vector3f(next[0]).fma(-length[1], neckExit);
        Vector3f cSkull = new Vector3f(next[0]).fma(0.65f * HEAD_SIZE, headFwd).fma(0.15f * HEAD_SIZE, headUp);
        Vector3f cSnout = new Vector3f(next[0]).fma(1.45f * HEAD_SIZE, headFwd).fma(-0.30f * HEAD_SIZE, headUp);
        // Lower the crown with the shorter antlers, retaining the full skull clearance.
        Vector3f cCrown = new Vector3f(next[0]).fma(-0.20f * HEAD_SIZE, headFwd).fma(CROWN_HEIGHT, headUp);
        Vector3f[] shieldCenters = { cSkull, cSnout, cCrown };
        float[] shieldRads = { 1.15f * HEAD_SIZE, 1.05f * HEAD_SIZE, HEAD_SIZE };
        int[] shieldMinJ = { 4, 3, 8 };

        float l1Head = length[1];
        float cosLim0 = 0.965f - 0.045f * action;
        float minChord0 = (float) Math.sqrt(2f * l1Head * l1Head * (1f + cosLim0));
        for (int i = 1; i < LINKS - 1; i++) {
            float u = i / (LINKS - 1f);
            float ribcage = chestWeight(i), loin = waistWeight(i);
            float cosLim = .954f + .034f * ribcage - .024f * loin - .046f * smooth((i - 47f) / 40f)
                    - (.055f + .025f * u) * action - .055f * tailFlex[i];
            float l1 = length[i], l2 = length[i + 1];
            minChordSq[i] = l1 * l1 + l2 * l2 + 2f * l1 * l2 * cosLim;
        }
        final int ITERS = !renderParts ? 2 : (dt < 0.6f ? 10 : 12);
        for (int it = 0; it < ITERS; it++) {
            for (int i = 1; i < LINKS; i++) {
                Vector3f a = next[i - 1], b = next[i];
                float dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < 1e-6f) {
                    b.set(a).add(diff(rest[i], rest[i - 1]).normalize(length[i]));
                    continue;
                }
                float err = (d - length[i]) / d;
                float wa = INV_MASS[i - 1], wb = INV_MASS[i], wSum = wa + wb;
                if (wSum > 1e-6f) {
                    if (wa > 0f)
                        a.add(dx * err * (wa / wSum), dy * err * (wa / wSum), dz * err * (wa / wSum));
                    b.add(-dx * err * (wb / wSum), -dy * err * (wb / wSum), -dz * err * (wb / wSum));
                }
            }
            for (int i = LINKS - 1; i >= 1; i--) {
                Vector3f a = next[i - 1], b = next[i];
                float dx = b.x - a.x, dy = b.y - a.y, dz = b.z - a.z;
                float d = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < 1e-6f)
                    continue;
                float err = (d - length[i]) / d;
                float wa = INV_MASS[i - 1], wb = INV_MASS[i], wSum = wa + wb;
                if (wSum > 1e-6f) {
                    if (wa > 0f)
                        a.add(dx * err * (wa / wSum), dy * err * (wa / wSum), dz * err * (wa / wSum));
                    b.add(-dx * err * (wb / wSum), -dy * err * (wb / wSum), -dz * err * (wb / wSum));
                }
            }

            // Head-to-neck socket bending constraint: neck must exit tangentially out of the skull
            {
                float l1 = length[1];
                Vector3f b = next[1];
                float dx = b.x - vHead.x, dy = b.y - vHead.y, dz = b.z - vHead.z;
                float d2 = dx * dx + dy * dy + dz * dz;
                if (d2 < minChord0 * minChord0 && d2 > 1e-7f) {
                    float d = (float) Math.sqrt(d2);
                    float push = (minChord0 - d) / d * 0.65f;
                    b.add(dx * push, dy * push, dz * push);
                } else if (d2 <= 1e-7f) {
                    b.set(next[0]).fma(l1, neckExit);
                }
            }

            for (int i = 1; i < LINKS - 1; i++) {
                Vector3f a = next[i - 1], c = next[i + 1];
                float dx = c.x - a.x, dy = c.y - a.y, dz = c.z - a.z;
                float d2 = dx * dx + dy * dy + dz * dz;
                if (d2 < minChordSq[i] && d2 > 1e-7f) {
                    float minChord = (float) Math.sqrt(minChordSq[i]);
                    float d = (float) Math.sqrt(d2);
                    float push = (minChord - d) / d * 0.55f;
                    float wa = INV_MASS[i - 1], wc = INV_MASS[i + 1], wSum = wa + wc;
                    if (wSum > 1e-6f) {
                        if (wa > 0f)
                            a.add(-dx * push * (wa / wSum), -dy * push * (wa / wSum), -dz * push * (wa / wSum));
                        c.add(dx * push * (wc / wSum), dy * push * (wc / wSum), dz * push * (wc / wSum));
                    }
                }
            }

            for (int c = 0; c < CHUNKS; c++) {
                int start = c * CHUNK_SIZE, end = Math.min(LINKS, start + CHUNK_SIZE);
                float x0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY;
                float y0 = Float.POSITIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
                float z0 = Float.POSITIVE_INFINITY, z1 = Float.NEGATIVE_INFINITY;
                for (int k = start; k < end; k++) {
                    Vector3f pk = next[k];
                    if (pk.x < x0)
                        x0 = pk.x;
                    if (pk.x > x1)
                        x1 = pk.x;
                    if (pk.y < y0)
                        y0 = pk.y;
                    if (pk.y > y1)
                        y1 = pk.y;
                    if (pk.z < z0)
                        z0 = pk.z;
                    if (pk.z > z1)
                        z1 = pk.z;
                }
                cMinX[c] = x0;
                cMaxX[c] = x1;
                cMinY[c] = y0;
                cMaxY[c] = y1;
                cMinZ[c] = z0;
                cMaxZ[c] = z1;
            }
            for (int i = 0; i < LINKS; i++) {
                int jStart = MIN_SEP[i];
                if (jStart >= LINKS)
                    continue;
                Vector3f pi = next[i];
                float wi = i == 0 ? 0f : (0.35f + 0.65f * (i / (LINKS - 1f)));
                for (int c = jStart / CHUNK_SIZE; c < CHUNKS; c++) {
                    float padI = (BODY_RAD[i] + CHUNK_MAX_RAD[c]) * 1.14f + 0.60f;
                    if (pi.x < cMinX[c] - padI || pi.x > cMaxX[c] + padI
                            || pi.y < cMinY[c] - padI || pi.y > cMaxY[c] + padI
                            || pi.z < cMinZ[c] - padI || pi.z > cMaxZ[c] + padI)
                        continue;
                    int cEnd = Math.min(LINKS, (c + 1) * CHUNK_SIZE);
                    for (int j = Math.max(jStart, c * CHUNK_SIZE); j < cEnd; j++) {
                        float minD = selfMinDist(i, j);
                        Vector3f pj = next[j];
                        float dx = pj.x - pi.x;
                        if (dx >= minD || dx <= -minD)
                            continue;
                        float dy = pj.y - pi.y;
                        if (dy >= minD || dy <= -minD)
                            continue;
                        float dz = pj.z - pi.z;
                        if (dz >= minD || dz <= -minD)
                            continue;
                        float d2 = dx * dx + dy * dy + dz * dz;
                        if (d2 >= minD * minD)
                            continue;
                        float nx, ny, nz, pen;
                        if (d2 > 1e-7f) {
                            float d = (float) Math.sqrt(d2);
                            float inv = 1f / d;
                            nx = dx * inv;
                            ny = dy * inv;
                            nz = dz * inv;
                            pen = minD - d;
                        } else {
                            nx = 0f;
                            ny = 1f;
                            nz = 0f;
                            pen = minD;
                        }
                        float wj = 0.35f + 0.65f * (j / (LINKS - 1f));
                        float invW = 0.82f * pen / (wi + wj);
                        if (wi > 0f) {
                            pi.add(-nx * invW * wi, -ny * invW * wi, -nz * invW * wi);
                            collided[i] = true;
                        }
                        pj.add(nx * invW * wj, ny * invW * wj, nz * invW * wj);
                        collided[j] = true;
                    }
                }
            }

            // Multi-sphere head collision shield (keeps coils/tail off skull, snout, and antlers)
            for (int s = 0; s < 3; s++) {
                Vector3f sc = shieldCenters[s];
                float sr = shieldRads[s];
                int sMin = shieldMinJ[s];
                for (int c = sMin / CHUNK_SIZE; c < CHUNKS; c++) {
                    float padS = sr + CHUNK_MAX_RAD[c] + 1.60f;
                    if (sc.x < cMinX[c] - padS || sc.x > cMaxX[c] + padS
                            || sc.y < cMinY[c] - padS || sc.y > cMaxY[c] + padS
                            || sc.z < cMinZ[c] - padS || sc.z > cMaxZ[c] + padS)
                        continue;
                    int cEnd = Math.min(LINKS, (c + 1) * CHUNK_SIZE);
                    for (int j = Math.max(sMin, c * CHUNK_SIZE); j < cEnd; j++) {
                        float minD = sr + BODY_RAD[j] + 0.14f;
                        float softD = minD + 0.45f;
                        Vector3f pj = next[j];
                        float dx = pj.x - sc.x;
                        if (dx >= softD || dx <= -softD)
                            continue;
                        float dy = pj.y - sc.y;
                        if (dy >= softD || dy <= -softD)
                            continue;
                        float dz = pj.z - sc.z;
                        if (dz >= softD || dz <= -softD)
                            continue;
                        float d2 = dx * dx + dy * dy + dz * dz;
                        if (d2 >= softD * softD)
                            continue;
                        float nx, ny, nz, push;
                        if (d2 > 1e-7f) {
                            float d = (float) Math.sqrt(d2);
                            float inv = 1f / d;
                            nx = dx * inv;
                            ny = dy * inv;
                            nz = dz * inv;
                            if (d >= minD) {
                                float tSoft = (softD - d) / 0.45f;
                                push = 0.063f * tSoft * tSoft;
                            } else {
                                push = 0.063f + 0.78f * (minD - d);
                            }
                        } else {
                            nx = headRight.x;
                            ny = headRight.y;
                            nz = headRight.z;
                            push = 0.063f + 0.78f * minD;
                        }
                        float fx = pj.x - next[0].x, fy = pj.y - next[0].y, fz = pj.z - next[0].z;
                        float fwdProj = fx * headFwd.x + fy * headFwd.y + fz * headFwd.z;
                        float sideAlign = Math.abs(nx * headRight.x + ny * headRight.y + nz * headRight.z);
                        if (fwdProj > 0f && sideAlign < 0.38f) {
                            float shunt = 0.45f * smooth((0.38f - sideAlign) / 0.14f);
                            float sideSign = (fx * headRight.x + fy * headRight.y + fz * headRight.z) >= 0f ? 1f : -1f;
                            nx += shunt * sideSign * headRight.x;
                            ny += shunt * sideSign * headRight.y;
                            nz += shunt * sideSign * headRight.z;
                            float nLen = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                            if (nLen > 1e-6f) {
                                nx /= nLen;
                                ny /= nLen;
                                nz /= nLen;
                            }
                        }
                        pj.add(nx * push, ny * push, nz * push);
                        if (d2 < minD * minD)
                            collided[j] = true;
                    }
                }
            }

            if (collider != null || useFloorFallback) {
                for (int i = 1; i < LINKS; i++) {
                    if (collider != null && collider.resolve(wx + next[i].x, wy + next[i].y, wz + next[i].z,
                            WORLD_RAD[i], tmpPush)) {
                        next[i].add(tmpPush);
                        collided[i] = true;
                    }
                    float minY = bed + WORLD_RAD[i] - (restingDrop == null ? 0 : restingDrop[i]);
                    if (useFloorFallback && next[i].y < minY) {
                        next[i].y += (minY - next[i].y) * floorBound;
                        collided[i] = true;
                    }
                }
            }
        }

        for (int c = 0; c < CHUNKS; c++) {
            cMinX[c] = cMinY[c] = cMinZ[c] = Float.POSITIVE_INFINITY;
            cMaxX[c] = cMaxY[c] = cMaxZ[c] = Float.NEGATIVE_INFINITY;
        }
        {
            Vector3f p0 = next[0];
            cMinX[0] = cMaxX[0] = p0.x;
            cMinY[0] = cMaxY[0] = p0.y;
            cMinZ[0] = cMaxZ[0] = p0.z;
        }
        final int maxPass = renderParts ? 24 : 6;
        // The forward length pass can push the parent beyond its child's target.
        // Limit motion again on the length sphere, before the final contact checks.
        float reach = (1.55f + step.speed3d + 3.6f * action) * dt;
        if (step.releaseAge < 26 && lastCastId == 0) {
            // Preserve room for root translation, release the excess speed
            // gradually as the body takes up the opening turn.
            float blend = smoother((step.releaseAge - 7) / 19);
            reach -= (1 - blend) * (1.04f + .28f * step.speed3d) * dt;
        }
        for (int i = 1; i < LINKS; i++) {
            Vector3f base = next[i - 1];
            Vector3f dir = sDir.set(next[i]).sub(base);
            if (dir.lengthSquared() < 1e-7f)
                dir.set(rest[i]).sub(rest[i - 1]);
            dir.normalize();
            if (i == 1) {
                limitDirection(dir, neckExit, 0.92f);
            } else {
                if (now != null && i > 6) {
                    Vector3f prior = sDelta.set(now[i]).sub(step.travel).sub(base);
                    float len = length[i], d2 = prior.lengthSquared();
                    if (d2 > 1e-7f && d2 + len * len - 2 * len * prior.dot(dir) > reach * reach) {
                        float d = (float) Math.sqrt(d2);
                        limitDirection(dir, prior.div(d), (d2 + len * len - reach * reach) / (2 * d * len));
                    }
                }
                Vector3f tangent = sVPerp.set(base).sub(next[i - 2]).normalize();
                limitDirection(dir, tangent, i <= 6 ? .90f : .20f);
            }
            Vector3f cand = sCand.set(base).fma(length[i], dir);
            // Revalidate the actual fixed-length pose against body, skull and terrain
            // together. Each correction keeps the link length invariant.
            float maxShieldDist = 1.45f * HEAD_SIZE + 1.15f * HEAD_SIZE + BODY_RAD[i] + 1.0f;
            float maxShieldDistSq = maxShieldDist * maxShieldDist;
            int jMax = i - 6;
            int maxC = jMax >= 0 ? jMax / CHUNK_SIZE : -1;
            for (int pass = 0; pass < maxPass; pass++) {
                boolean moved = false;
                for (int c = 0; c <= maxC; c++) {
                    float padI = BODY_RAD[i] + CHUNK_MAX_RAD[c] + 0.10f;
                    if (cand.x < cMinX[c] - padI || cand.x > cMaxX[c] + padI
                            || cand.y < cMinY[c] - padI || cand.y > cMaxY[c] + padI
                            || cand.z < cMinZ[c] - padI || cand.z > cMaxZ[c] + padI)
                        continue;
                    int cEnd = Math.min(jMax + 1, (c + 1) * CHUNK_SIZE);
                    for (int j = c * CHUNK_SIZE; j < cEnd; j++) {
                        if (i >= MIN_SEP[j])
                            moved |= exclude(base, dir, cand, length[i], next[j], BODY_RAD[j] + BODY_RAD[i] + .045f,
                                    tmpPush);
                    }
                }
                if (cand.distanceSquared(next[0]) < maxShieldDistSq) {
                    for (int j = 0; j < shieldCenters.length; j++) {
                        if (i >= shieldMinJ[j])
                            moved |= exclude(base, dir, cand, length[i], shieldCenters[j], shieldRads[j] + BODY_RAD[i],
                                    tmpPush);
                    }
                }
                if (collider != null) {
                    if (collider.resolve(wx + cand.x, wy + cand.y, wz + cand.z, WORLD_RAD[i], tmpPush)) {
                        float pen = tmpPush.length();
                        if (pen > 1e-5f) {
                            tmpPush.div(pen);
                            limitDirection(dir, tmpPush, dir.dot(tmpPush) + pen / length[i]);
                            cand.set(base).fma(length[i], dir);
                            moved = true;
                        }
                    }
                }
                float bottom = bed + WORLD_RAD[i] - (restingDrop == null ? 0 : restingDrop[i]);
                if (useFloorFallback && floorBound > .01f && cand.y < bottom - 1e-5f) {
                    float minY = (bottom - base.y) / length[i];
                    limitDirection(dir, tmpPush.set(0, 1, 0), dir.y + floorBound * (minY - dir.y));
                    cand.set(base).fma(length[i], dir);
                    moved = true;
                }
                if (!moved)
                    break;
                collided[i] = true;
            }
            // Resolving a blocked coil may move the entire free end again.
            // Bound that propagated displacement on the fixed-length sphere.
            if (now != null && i > 6) {
                float maxTravel = reach + .35f;
                Vector3f from = sDelta.set(now[i]).sub(step.travel);
                if (cand.distanceSquared(from) > maxTravel * maxTravel) {
                    from.sub(base);
                    float d = from.length(), len = length[i];
                    if (d > 1e-5f) {
                        limitDirection(dir, from.div(d), (d * d + len * len - maxTravel * maxTravel) / (2 * d * len));
                        cand.set(base).fma(len, dir);
                    }
                }
            }
            next[i].set(cand);
            int ci = i / CHUNK_SIZE;
            if (cand.x < cMinX[ci])
                cMinX[ci] = cand.x;
            if (cand.x > cMaxX[ci])
                cMaxX[ci] = cand.x;
            if (cand.y < cMinY[ci])
                cMinY[ci] = cand.y;
            if (cand.y > cMaxY[ci])
                cMaxY[ci] = cand.y;
            if (cand.z < cMinZ[ci])
                cMinZ[ci] = cand.z;
            if (cand.z > cMaxZ[ci])
                cMaxZ[ci] = cand.z;
        }
    }

    Pose sample(float alpha) {
        if (pose == null)
            return null;
        float t = Math.clamp(alpha, 0f, 1f);
        float t2 = t * t, t3 = t2 * t;
        float h00 = 2f * t3 - 3f * t2 + 1f;
        float h10 = t3 - 2f * t2 + t;
        float h01 = -2f * t3 + 3f * t2;
        float h11 = t3 - t2;
        var p = new Vector3f[PARTS];
        var r = new Quaternionf[PARTS];
        for (int i = 0; i < PARTS; i++) {
            Vector3f a = old.p[i], b = pose.p[i], va = velOld[i], vb = velNew[i];
            p[i] = new Vector3f(
                    h00 * a.x + h10 * va.x + h01 * b.x + h11 * vb.x,
                    h00 * a.y + h10 * va.y + h01 * b.y + h11 * vb.y,
                    h00 * a.z + h10 * va.z + h01 * b.z + h11 * vb.z);
            r[i] = new Quaternionf(old.r[i]).slerp(pose.r[i], t);
        }
        Vector3f tmp = new Vector3f();
        bindHead(p, r, tmp);
        bindTrain(p, r, tmp);
        return new Pose(p, r);
    }

    private void updateWorldBounds(Vec3 origin) {
        solvedRoot = origin = origin.scale(scale);
        if (now == null) {
            cachedBounds = new AABB(origin.x - 3, origin.y, origin.z - 3, origin.x + 3, origin.y + 4, origin.z + 3);
            return;
        }
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < LINKS; i++) {
            double x = origin.x + now[i].x * scale, y = origin.y + (RENDER_Y_OFFSET + now[i].y) * scale,
                    z = origin.z + now[i].z * scale;
            if (x < minX)
                minX = x;
            if (x > maxX)
                maxX = x;
            if (y < minY)
                minY = y;
            if (y > maxY)
                maxY = y;
            if (z < minZ)
                minZ = z;
            if (z > maxZ)
                maxZ = z;
        }
        Vec3 snout = worldSnout(origin);
        minX = Math.min(minX, snout.x);
        maxX = Math.max(maxX, snout.x);
        minY = Math.min(minY, snout.y);
        maxY = Math.max(maxY, snout.y);
        minZ = Math.min(minZ, snout.z);
        maxZ = Math.max(maxZ, snout.z);
        cachedBounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(2.5 * scale);
    }

    boolean hasPose() {
        return now != null;
    }

    // End of the most recent solved tick. Client motion filtering means this
    // can differ from the network position, especially during a dive.
    Vec3 solvedOrigin() {
        return solvedRoot;
    }

    Vec3 worldLink(Vec3 origin, int link) {
        if (now == null)
            return origin.add(0, RENDER_Y_OFFSET * scale, 0);
        int idx = Math.clamp(link, 0, LINKS - 1);
        return origin.add(now[idx].x * scale, (RENDER_Y_OFFSET + now[idx].y) * scale, now[idx].z * scale);
    }

    private Vec3 headPoint(Vec3 origin, double forward, double up) {
        float size = HEAD_SIZE * scale * (scale == 1 ? 1 : HEAD_FACTOR);
        return worldLink(origin, 0).add(
                size * (forward * lastHeadFwd.x + up * lastHeadUp.x),
                size * (forward * lastHeadFwd.y + up * lastHeadUp.y),
                size * (forward * lastHeadFwd.z + up * lastHeadUp.z));
    }

    Vec3 worldSnout(Vec3 origin) {
        return headPoint(origin, 1.35, -.22);
    }

    Vec3 worldSkull(Vec3 origin) {
        // Centre the existing box between brow and cheeks, including both pupils at diagonal yaw.
        return headPoint(origin, .84, .16);
    }

    // long.py: eye_socket(±1) pupil (-1.33, .1, ±2.53), relative to ring_space(0)
    // after head_point and the item export transform, expressed in HEAD_SIZE units.
    static Vec3 pupil(Vec3 socket, Vec3 forward, Vec3 up, float scale, int side) {
        double size = HEAD_SIZE * scale * (scale == 1 ? 1 : HEAD_FACTOR);
        return socket.add(forward.scale(size * 1.07849)).add(up.scale(size * .24440))
                .add(up.cross(forward).scale(size * (side < 0 ? -.72546 : .73018)));
    }

    Vec3 worldEye(Vec3 origin, int side) {
        return pupil(worldLink(origin, 0), new Vec3(lastHeadFwd.x, lastHeadFwd.y, lastHeadFwd.z),
                new Vec3(lastHeadUp.x, lastHeadUp.y, lastHeadUp.z), scale, side);
    }

    Vec3 eyeHit(Vec3 origin, Vec3 from, Vec3 direction, double reach, boolean broken) {
        Vec3 ray = direction.normalize();
        if (ray.lengthSqr() < .99)
            return null;
        Vec3 forward = new Vec3(lastHeadFwd.x, lastHeadFwd.y, lastHeadFwd.z);
        Vec3 lateral = new Vec3(lastHeadUp.x, lastHeadUp.y, lastHeadUp.z).cross(forward);
        double radius = (broken ? .42 : .31) * scale;
        for (int side = -1; side <= 1; side += 2) {
            // The sockets turn 29 degrees towards the nose. Reject shots through the opposite cheek.
            if (.485 * ray.dot(forward) + .875 * side * ray.dot(lateral) >= 0)
                continue;
            Vec3 eye = worldEye(origin, side);
            Vec3 to = eye.subtract(from);
            double distance = ray.dot(to);
            if (distance > 0 && to.distanceToSqr(ray.scale(Math.min(distance, reach))) <= radius * radius)
                return eye;
        }
        return null;
    }

    Vec3 partCenter(Vec3 origin, int slot) {
        if (now == null)
            return origin.add(0, RENDER_Y_OFFSET * scale, 0);
        int link = PART_SPECS[Math.clamp(slot, 0, PART_COUNT - 1)].link();
        if (link == -1)
            return worldSnout(origin);
        if (link == -2)
            return worldSkull(origin);
        return worldLink(origin, link);
    }

    AABB worldBounds() {
        return cachedBounds;
    }

    Vector3f headTerrainPush() {
        return new Vector3f(lastHeadPush).mul(scale);
    }

    Vector3f vertebra(int i) {
        return new Vector3f(now[i]);
    }

    Vector3f neckExit() {
        return new Vector3f(lastNeckExit);
    }

    Vector3f headForward() {
        return new Vector3f(lastHeadFwd);
    }

    Vector3f headUp() {
        return new Vector3f(lastHeadUp);
    }

    Quaternionf ringTurn(int i) {
        return bend != null && i >= 0 && i < bend.length ? new Quaternionf(bend[i]) : new Quaternionf();
    }

    float bankAngle() {
        return bankSpring.val;
    }

    float tailArc() {
        return tailArc;
    }

    float stride(int leg) {
        return strides[leg].val;
    }

    float pitchAngle() {
        return pitchSpring.val;
    }

    float limbTuck() {
        return limbTuckSpring.val;
    }

    Vector3f pearlLag() {
        return new Vector3f(pearlLag);
    }

    Vector3f ringUp(int i) {
        return new Vector3f(lastRingUp[Math.clamp(i, 0, LINKS - 1)]);
    }

    float jawOpen() {
        return jawSpring.val;
    }

    float staggerLevel() {
        return staggerSpring.val;
    }
}
