package dev.jixue;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import java.util.*;
import static java.lang.Math.*;
import dev.jixue.Battle.Move;

/**
 * Authentic Minecraft voxel-style combat VFX renderer.
 * Every beam, lightning bolt, shockwave, telegraph, and dragon aura is built from
 * shaded 3D voxel cubes, stepped blocky prisms, 4-sided beacon columns, and 0.25-block
 * world/aim-aligned pixel floor patterns — paired with textured packed_ice clusters in {@link EclipseIce}.
 */
final class FrostArt {
    record Cue(Move move, double bodyYaw, double aimYaw, double age, double time, Vec3 anchor, List<Vec3> marks,
            int tier, double flash, double roar, double fade, double ox, double oy, double oz, Vec3 headOrigin,
            Vec3 headFwd, Vec3 headUp, Flight.RenderPose rig, boolean broken, boolean jade, Vec3 worldPos, int stance,
            boolean engaged, boolean ascended, int lightCoords, boolean shaderMode, double camDistSq, int severed) {
        boolean hasHorn(int side) {
            return (severed & (1 << side)) == 0;
        }
        float bodyScale() {
            return Flight.encounterScale(ascended);
        }

        float headSize() {
            return Flight.SIZE * bodyScale() * Flight.HEAD_FACTOR;
        }
    }

    static Cue cue(WhiteDragon d, float partial, float smoothYaw, float smoothClock, float ox, float oy, float oz,
            Flight.RenderPose pose, boolean jade, int lightCoords, boolean shaderMode, double camDistSq) {
        Move move = Move.fromCast(d.casting());
        Vec3 headOrigin, headFwd, headUp;
        if (pose != null) {
            var sock = Flight.joint(pose, Flight.HEAD, Flight.HEAD);
            var fwd = Flight.skullForward(pose);
            var up = Flight.skullUp(pose);
            headOrigin = new Vec3(ox + sock.x, Flight.RENDER_Y_OFFSET * d.bodyScale() + oy + sock.y, oz + sock.z);
            headFwd = new Vec3(fwd.x, fwd.y, fwd.z);
            headUp = new Vec3(up.x, up.y, up.z);
        } else {
            headOrigin = new Vec3(ox, Flight.RENDER_Y_OFFSET * d.bodyScale() + oy, oz);
            headFwd = dir(toRadians(smoothYaw));
            headUp = Y;
        }
        Vec3 worldPos = d.getPosition(partial);
        // Both ice and lightning consume the same aim-local coordinates.
        float yaw = move == null || move == Move.ECLIPSE ? 0 : (float) toRadians(d.aim());
        Vec3 anchor = move == null ? Vec3.ZERO : d.castOrigin().subtract(worldPos);
        return new Cue(move, toRadians(smoothYaw), yaw, d.tickCount + partial, smoothClock,
                yaw == 0 ? anchor : anchor.yRot(yaw), move == null ? List.of() : d.sigils(yaw),
                d.visualPhase(), d.flash() - partial,
                d.posture() == Flight.ROARING ? d.clock() - partial : 0,
                d.deathTime > 0 ? (d.deathTime + partial) / 20 : 0, ox, oy, oz, headOrigin, headFwd, headUp, pose,
                d.posture() == 2, jade, BossHud.tracks(d) ? worldPos : null, d.stanceMeter(),
                d.isEngaged(), d.isAscended(), lightCoords, shaderMode, camDistSq, d.severedHorns());
    }

    private static final net.minecraft.resources.Identifier STORM = net.minecraft.resources.Identifier.fromNamespaceAndPath(Jixue.MOD_ID, "textures/entity/storm_eye.png");

    // One drifting cyclone above the arena. The eye is world-anchored even during diving attacks.
    private static void sky(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        Vec3 center = BossAtmosphere.stormCenter();
        if (q.worldPos == null || center == null || !q.engaged)
            return;
        Vec3 offset = center.subtract(q.worldPos);
        double power = BossAtmosphere.stormCover() * (1 - q.fade);
        if (power < .02 || offset.lengthSqr() > 75 * 75)
            return;
        poses.pushPose();
        double eclipse = q.move == Move.ECLIPSE
                ? smooth((q.time + 33) / 18) * smooth((Battle.SLAM + 16 - q.time) / 20) : 0;
        Vec3 eye = offset.lerp(q.anchor, eclipse);
        poses.translate(eye.x, eye.y + 43, eye.z);
        poses.rotate(new Quaternionf().rotationY((float) (q.age * .0038)));
        int tint = VoxelDraw.packArgb(VoxelDraw.shadeRgb(q.tier == 3 ? 0x736692 : 0x7395b1,
                (float) (1 - .42 * eclipse)), power);
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(STORM), (m, out) ->
                VoxelDraw.texFace(m, out, q.lightCoords, -67, 0, -67, 67, 0, -67, 67, 0, 67, -67, 0, 67,
                        tint, tint, 0, -1, 0));
        if (eclipse > .01) {
            // A smaller lower deck rolls against the upper spiral, then breaks open on impact.
            poses.translate(0, -4, 0);
            poses.rotate(new Quaternionf().rotationY((float) (-q.age * .024)));
            int lower = VoxelDraw.packArgb(0x494065, eclipse * power * .86);
            collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(STORM), (m, out) ->
                    VoxelDraw.texFace(m, out, q.lightCoords, -46, 0, -46, 46, 0, -46, 46, 0, 46, -46, 0, 46,
                            lower, lower, 0, -1, 0));
        }
        poses.popPose();
    }

    static void submit(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        sky(q, poses, collector);
        collector.submitCustomGeometry(poses, RenderTypes.lightning(),
                (matrix, vertices) -> new FrostArt(q, matrix, vertices).court());
        if (q.move != null && !q.marks.isEmpty()) {
            poses.pushPose();
            if (q.aimYaw != 0)
                poses.rotate(new Quaternionf().rotationY((float) -q.aimYaw));
            EclipseIce.submit(q, poses, collector);
            collector.submitCustomGeometry(poses, RenderTypes.lightning(),
                    (matrix, vertices) -> new FrostArt(q, matrix, vertices).drawMove());
            poses.popPose();
        }
    }

    private final Cue q;
    private final PoseStack.Pose pose;
    private final VertexConsumer out;
    private final int ice, light, accent;
    private final double clock, age;
    private final boolean coarseFloor, leanShaders, farLod;
    private double opacity = 1;
    private final Quaternionf scratchRotation = new Quaternionf();
    private final org.joml.Vector3f scratchVec = new org.joml.Vector3f();
    private static final double TAU = PI * 2;
    private static final int GOLD = 0xf4c45c, WHITE = 0xeef9ff, CYAN = 0x5ee6f5, LILAC = 0xb88cff;
    private static final Vec3 X = new Vec3(1, 0, 0), Y = new Vec3(0, 1, 0), Z = new Vec3(0, 0, 1);

    FrostArt(Cue cue, PoseStack.Pose m, VertexConsumer b) {
        q = cue;
        pose = m;
        out = b;
        age = q.age;
        clock = q.time;
        leanShaders = q.shaderMode;
        coarseFloor = q.shaderMode || q.camDistSq > 24.0 * 24.0;
        farLod = q.camDistSq > 42.0 * 42.0;
        ice = q.ascended ? 0x6f4ad4 : q.tier == 1 ? 0x1f8db8 : q.tier == 2 ? 0x4b68d6 : 0x8659d8;
        light = q.ascended ? 0xe0b4ff : q.tier == 1 ? 0x84f2ee : q.tier == 2 ? CYAN : 0xdab0ff;
        accent = q.ascended ? GOLD : q.tier == 3 ? 0xffa878 : GOLD;
    }

    static double sat(double value) {
        return clamp(value, 0., 1.);
    }

    static double smooth(double x) {
        x = sat(x);
        return x * x * (3. - 2. * x);
    }

    static double easeIn(double x) {
        x = sat(x);
        return x * x;
    }

    static double easeOut(double x) {
        x = sat(x);
        double a = 1. - x;
        return 1. - a * a * a;
    }

    static Vec3 dir(double angle) {
        return new Vec3(sin(angle), 0, cos(angle));
    }

    private static Vec3 radial(Vec3 center, double angle, double radius, double height) {
        return center.add(sin(angle) * radius, height, cos(angle) * radius);
    }

    private int argb(int rgb, double alpha) {
        return VoxelDraw.packArgb(rgb, alpha * opacity);
    }

    void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, double s, double e) {
        VoxelDraw.quad(pose, out, (float) a.x, (float) a.y, (float) a.z,
                (float) b.x, (float) b.y, (float) b.z,
                (float) c.x, (float) c.y, (float) c.z,
                (float) d.x, (float) d.y, (float) d.z, argb(color, s), argb(color, e));
    }

    // =========================================================================
    // Core 3D Voxel Primitives (zero-allocation single-pass VoxelDraw wrappers)
    // =========================================================================

    /** Axis-aligned 6-face shaded 3D Minecraft voxel cuboid. */
    void voxelBox(Vec3 center, double hx, double hy, double hz, int col, double alpha) {
        VoxelDraw.box(pose, out, (float) center.x, (float) center.y, (float) center.z,
                (float) hx, (float) hy, (float) hz, col, alpha * opacity);
    }

    /** Oriented 6-face shaded 3D voxel prism (rotating cubes, slash slabs, lightning bars). */
    void voxelBoxOriented(Vec3 center, Vec3 ax, Vec3 ay, Vec3 az, double hx, double hy, double hz, int col, double alpha) {
        VoxelDraw.orientedBox(pose, out, (float) center.x, (float) center.y, (float) center.z,
                (float) ax.x, (float) ax.y, (float) ax.z,
                (float) ay.x, (float) ay.y, (float) ay.z,
                (float) az.x, (float) az.y, (float) az.z,
                (float) hx, (float) hy, (float) hz, col, alpha * opacity);
    }

    /** Spinning End-Crystal / Conduit style 3D voxel cube. */
    void spinningCube(Vec3 c, double halfSize, double rotY, double tiltX, int col, double alpha) {
        VoxelDraw.spinningCube(pose, out, (float) c.x, (float) c.y, (float) c.z,
                (float) halfSize, rotY, tiltX, col, alpha * opacity);
    }

    /** Single-pass 4-sided 3D square voxel bar connecting point a to point b (zero allocations). */
    void voxelBar(Vec3 a, Vec3 b, double halfThick, int col, double alphaStart, double alphaEnd) {
        VoxelDraw.bar(pose, out, (float) a.x, (float) a.y, (float) a.z,
                (float) b.x, (float) b.y, (float) b.z,
                (float) halfThick, col, alphaStart * opacity, alphaEnd * opacity);
    }

    /** Authentic 4-sided Minecraft Beacon Beam with nested white core and animated sliding voxel collars. */
    void beaconBeam(Vec3 a, Vec3 b, double r, int color, double strength) {
        float ax = (float) a.x, ay = (float) a.y, az = (float) a.z;
        float bx = (float) b.x, by = (float) b.y, bz = (float) b.z;
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float len = (float) sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f || strength <= 0.01)
            return;
        float invLen = 1f / len;
        float vx = dx * invLen, vy = dy * invLen, vz = dz * invLen;
        float ux, uy, uz;
        if (abs(vy) > 0.91f) {
            ux = vy;
            uy = -vx;
            uz = 0f;
        } else {
            ux = -vz;
            uy = 0f;
            uz = vx;
        }
        float uInv = 1f / (float) sqrt(ux * ux + uy * uy + uz * uz);
        ux *= uInv;
        uy *= uInv;
        uz *= uInv;
        float zx = vy * uz - vz * uy, zy = vz * ux - vx * uz, zz = vx * uy - vy * ux;
        double pulse = 0.92 + 0.08 * sin(age * 0.35);
        boolean single = leanShaders || farLod;
        int layers = single ? 1 : 2;
        for (int layer = 0; layer < layers; layer++) {
            float rad = (float) (r * (single ? 0.88 : (layer == 0 ? 1.25 : 0.48)));
            int col = layer == 0 ? color : WHITE;
            double al = strength * pulse * (single ? 0.45 : (layer == 0 ? 0.26 : 0.50));
            int sCol = argb(col, al), eCol = argb(col, al * 0.48);
            int shadeCol = VoxelDraw.shadeRgb(col, 0.84f);
            int sShade = argb(shadeCol, al), eShade = argb(shadeCol, al * 0.48);
            double spin = PI / 4 + floor(age * 0.25) * 0.12 * (layer == 0 ? 1 : -1);
            float cs = (float) cos(spin) * rad, sn = (float) sin(spin) * rad;
            float ox0 = ux * cs + zx * sn, oy0 = uy * cs + zy * sn, oz0 = uz * cs + zz * sn;
            float cax = ax + ox0, cay = ay + oy0, caz = az + oz0;
            float cbx = bx + ox0 * 0.86f, cby = by + oy0 * 0.86f, cbz = bz + oz0 * 0.86f;
            for (int k = 1; k <= 4; k++) {
                float ox, oy, oz;
                if (k == 4) {
                    ox = ox0;
                    oy = oy0;
                    oz = oz0;
                } else {
                    float ca = -sn, sa = cs;
                    cs = ca;
                    sn = sa;
                    ox = ux * ca + zx * sa;
                    oy = uy * ca + zy * sa;
                    oz = uz * ca + zz * sa;
                }
                float nax = ax + ox, nay = ay + oy, naz = az + oz;
                float nbx = bx + ox * 0.86f, nby = by + oy * 0.86f, nbz = bz + oz * 0.86f;
                boolean even = (k & 1) == 0;
                VoxelDraw.quad(pose, out, cax, cay, caz, nax, nay, naz, nbx, nby, nbz, cbx, cby, cbz,
                        even ? sShade : sCol, even ? eShade : eCol);
                cax = nax;
                cay = nay;
                caz = naz;
                cbx = nbx;
                cby = nby;
                cbz = nbz;
            }
        }
        int collars = single ? 1 : clamp((int) (len / 3.5f), 2, 4);
        float hs = (float) (r * 1.35), hy = (float) (r * 0.42);
        double collarAlpha = strength * 0.35 * opacity;
        for (int i = 0; i < collars; i++) {
            float frac = (float) (((i / (double) collars) + (age * 0.045)) % 1.0);
            VoxelDraw.orientedBox(pose, out, ax + dx * frac, ay + dy * frac, az + dz * frac,
                    ux, uy, uz, vx, vy, vz, zx, zy, zz, hs, hy, hs, WHITE, collarAlpha);
        }
    }

    /** Chunky stepped 3D voxel lightning: zero-allocation square prisms + joint cubes. */
    void stepBolt(Vec3 a, Vec3 b, double w, int col, double alpha, int segs, double seed) {
        double effAlpha = alpha * opacity;
        if (effAlpha * 255 < 1)
            return;
        float ax = (float) a.x, ay = (float) a.y, az = (float) a.z;
        float bx = (float) b.x, by = (float) b.y, bz = (float) b.z;
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float lenSq = dx * dx + dy * dy + dz * dz;
        if (lenSq < 1e-4f)
            return;
        float len = (float) sqrt(lenSq);
        float vx = dx / len, vy = dy / len, vz = dz / len;
        // perp = normalize(v x ref) where ref = X if |vy| > 0.9 else Y
        float p1x, p1y, p1z;
        if (abs(vy) > 0.9f) {
            p1x = 0f;
            p1y = vz;
            p1z = -vy;
        } else {
            p1x = -vz;
            p1y = 0f;
            p1z = vx;
        }
        float p1Inv = 1f / (float) sqrt(p1x * p1x + p1y * p1y + p1z * p1z);
        p1x *= p1Inv;
        p1y *= p1Inv;
        p1z *= p1Inv;
        float p2x = vy * p1z - vz * p1y, p2y = vz * p1x - vx * p1z, p2z = vx * p1y - vy * p1x;
        float prevX = ax, prevY = ay, prevZ = az;
        float stepUnit = max(0.18f, min(0.42f, len * 0.065f));
        double tickSeed = floor(age * 0.5) + seed;
        boolean singleLayer = leanShaders || farLod;
        float wSingle = (float) (w * 0.58);
        float wOuter = (float) (w * 0.78), wCore = (float) (w * 0.31);
        for (int i = 1; i <= segs; i++) {
            float t = (float) i / segs;
            float px = ax + dx * t, py = ay + dy * t, pz = az + dz * t;
            if (i < segs) {
                float q1 = (float) (round(sin(i * 11.7 + tickSeed * 3.3) * 2.0) * 0.5) * stepUnit;
                float q2 = (float) (round(cos(i * 8.9 + tickSeed * 4.1) * 2.0) * 0.5) * stepUnit;
                px += p1x * q1 + p2x * q2;
                py += p1y * q1 + p2y * q2;
                pz += p1z * q1 + p2z * q2;
            }
            if (singleLayer) {
                VoxelDraw.bar(pose, out, prevX, prevY, prevZ, px, py, pz, wSingle, (i & 1) == 0 ? WHITE : col,
                        0.92 * effAlpha, 0.78 * effAlpha);
            } else {
                VoxelDraw.bar(pose, out, prevX, prevY, prevZ, px, py, pz, wOuter, col, 0.34 * effAlpha, 0.26 * effAlpha);
                VoxelDraw.bar(pose, out, prevX, prevY, prevZ, px, py, pz, wCore, WHITE, 0.62 * effAlpha, 0.48 * effAlpha);
            }
            prevX = px;
            prevY = py;
            prevZ = pz;
        }
    }

    /** Forked 3D voxel lightning with crisp blocky sub-branches. */
    void forkedBolt(Vec3 a, Vec3 b, double w, int col, double alpha, int segs, double seed) {
        stepBolt(a, b, w, col, alpha, segs, seed);
        if (farLod)
            return;
        Vec3 d = b.subtract(a);
        double len = d.length();
        if (len < 1.8 || alpha < 0.08)
            return;
        Vec3 v = d.scale(1. / len);
        Vec3 perp = v.cross(abs(v.y) > 0.9 ? X : Y).normalize();
        Vec3 perp2 = v.cross(perp).normalize();
        double tickSeed = floor(age * 0.5) + seed;
        for (int k = 0; k < 2; k++) {
            double frac = 0.28 + 0.34 * k + 0.08 * sin(tickSeed * 2.1 + k * 4.3);
            Vec3 root = a.lerp(b, frac);
            int quadrant = (int) abs(round(tickSeed * 1.7 + k * 2)) & 3;
            Vec3 lat = switch (quadrant) {
            case 0 -> perp;
            case 1 -> perp2;
            case 2 -> perp.scale(-1);
            default -> perp2.scale(-1);
            };
            Vec3 branchDir = v.scale(0.55).add(lat.scale(0.84)).normalize();
            Vec3 tip = root.add(branchDir.scale(min(3.8, len * 0.28)));
            stepBolt(root, tip, w * 0.65, col, alpha * 0.82, 3, seed + 17. * (k + 1));
        }
    }

    /** 3D Minecraft Pixel-Cross Burst (center glowing cube + 4 stepped orthogonal square prisms). */
    void starFlare(Vec3 c, Vec3 right, Vec3 up, double r, double w, int col, double alpha) {
        double effAlpha = alpha * opacity;
        if (effAlpha <= 0.01 || r <= 0.01)
            return;
        float rx = (float) right.x, ry = (float) right.y, rz = (float) right.z;
        float ux = (float) up.x, uy = (float) up.y, uz = (float) up.z;
        float fx = ry * uz - rz * uy, fy = rz * ux - rx * uz, fz = rx * uy - ry * ux;
        float fLenSq = fx * fx + fy * fy + fz * fz;
        if (fLenSq < 1e-4f) {
            fx = 0f;
            fy = 0f;
            fz = 1f;
        } else {
            float inv = 1f / (float) sqrt(fLenSq);
            fx *= inv;
            fy *= inv;
            fz *= inv;
        }
        float cx = (float) c.x, cy = (float) c.y, cz = (float) c.z;
        float core = (float) max(0.08, w * 1.45);
        float wf = (float) w, rf = (float) r;
        VoxelDraw.orientedBox(pose, out, cx, cy, cz, rx, ry, rz, ux, uy, uz, fx, fy, fz, core, core, core, WHITE, effAlpha);
        VoxelDraw.orientedBox(pose, out, cx, cy, cz, rx, ry, rz, ux, uy, uz, fx, fy, fz, rf, wf * 0.72f, wf * 0.72f, col, effAlpha * 0.86);
        VoxelDraw.orientedBox(pose, out, cx, cy, cz, rx, ry, rz, ux, uy, uz, fx, fy, fz, wf * 0.72f, rf * 1.12f, wf * 0.72f, col, effAlpha * 0.86);
        VoxelDraw.orientedBox(pose, out, cx, cy, cz, rx, ry, rz, ux, uy, uz, fx, fy, fz, rf * 0.55f, wf * 0.42f, wf * 0.42f, WHITE, effAlpha);
        VoxelDraw.orientedBox(pose, out, cx, cy, cz, rx, ry, rz, ux, uy, uz, fx, fy, fz, wf * 0.42f, rf * 0.62f, wf * 0.42f, WHITE, effAlpha);
    }

    /** 3D Voxel Cube Ring perpendicular to any axis (zero allocations). */
    void shockRing3D(Vec3 c, Vec3 axis, double r, double blockHalf, int count, int col, double alpha) {
        double effAlpha = alpha * opacity;
        if (effAlpha <= 0.01 || r <= 0.05)
            return;
        float nx = (float) axis.x, ny = (float) axis.y, nz = (float) axis.z;
        float nSq = nx * nx + ny * ny + nz * nz;
        if (nSq > 1e-5f) {
            float inv = 1f / (float) sqrt(nSq);
            nx *= inv;
            ny *= inv;
            nz *= inv;
        } else {
            nx = 0f;
            ny = 1f;
            nz = 0f;
        }
        float ux, uy, uz;
        if (abs(ny) > 0.9f) {
            ux = 0f;
            uy = nz;
            uz = -ny;
        } else {
            ux = -nz;
            uy = 0f;
            uz = nx;
        }
        float uInv = 1f / (float) sqrt(ux * ux + uy * uy + uz * uz);
        ux *= uInv;
        uy *= uInv;
        uz *= uInv;
        float vx = ny * uz - nz * uy, vy = nz * ux - nx * uz, vz = nx * uy - ny * ux;
        double spin = floor(age * 0.5) * 0.08;
        int nBlocks = max(6, min(farLod ? 8 : 16, count));
        float ca = (float) cos(spin), sa = (float) sin(spin);
        float dc = (float) cos(TAU / nBlocks), ds = (float) sin(TAU / nBlocks);
        float h = (float) max(0.07, blockHalf * 1.35);
        float rf = (float) r;
        float cx = (float) c.x, cy = (float) c.y, cz = (float) c.z;
        for (int i = 0; i < nBlocks; i++) {
            float radX = ux * ca + vx * sa, radY = uy * ca + vy * sa, radZ = uz * ca + vz * sa;
            float nextCos = ca * dc - sa * ds;
            sa = sa * dc + ca * ds;
            ca = nextCos;
            float tangX = ny * radZ - nz * radY, tangY = nz * radX - nx * radZ, tangZ = nx * radY - ny * radX;
            VoxelDraw.orientedBox(pose, out, cx + radX * rf, cy + radY * rf, cz + radZ * rf,
                    tangX, tangY, tangZ, nx, ny, nz, radX, radY, radZ,
                    h * 1.65f, h, h, (i & 1) == 0 ? col : WHITE, effAlpha);
        }
    }

    /** Erupting ring of blocky square voxel energy pillars rising out of the ground (zero allocations). */
    void verticalWallRing(Vec3 base, double r, double h, int sides, int col, double alpha) {
        double effAlpha = alpha * opacity;
        if (effAlpha <= 0.01 || r <= 0.05 || h <= 0.05)
            return;
        int pillars = max(8, min(farLod ? 10 : 20, sides));
        float bw = (float) clamp(r * 0.13, 0.16, 0.42);
        float bx = (float) base.x, by = (float) base.y, bz = (float) base.z;
        for (int i = 0; i < pillars; i++) {
            double a = i * TAU / pillars;
            float ph = (float) (h * (0.65 + 0.35 * ((i & 1) == 0 ? 1.0 : 0.55)));
            float px = bx + (float) (sin(a) * r);
            float py = by + ph * 0.5f;
            float pz = bz + (float) (cos(a) * r);
            VoxelDraw.box(pose, out, px, py, pz, bw, ph * 0.5f, bw, (i & 1) == 0 ? col : light, effAlpha * 0.72);
            if (farLod)
                continue;
            VoxelDraw.box(pose, out, px, py + ph * 0.5f + bw * 0.35f, pz, bw * 0.65f, bw * 0.35f, bw * 0.65f,
                    WHITE, effAlpha * 0.92);
        }
    }

    /** Sweeping arc of staggered 3D voxel blade-blocks & trailing pixel cubes (for colossal TAIL swipe). */
    void slashCrescent(Vec3 base, double r, double frontAngle, double trailSpan, double h, int col, double alpha) {
        double effAlpha = alpha * opacity;
        if (effAlpha <= 0.01)
            return;
        int blocks = 12;
        float bx = (float) base.x, by = (float) base.y, bz = (float) base.z;
        for (int i = 0; i < blocks; i++) {
            double t = (double) i / blocks;
            double a = frontAngle + trailSpan * t;
            double env = (1. - t) * sin(PI * sat(0.18 + 0.82 * t));
            if (env <= 0.04)
                continue;
            float dx = (float) sin(a), dz = (float) cos(a);
            float bh = (float) max(0.14, h * env * 0.55);
            float dist = (float) (r - 0.55 * t);
            float px = bx + dx * dist, py = by + 0.25f + bh, pz = bz + dz * dist;
            VoxelDraw.orientedBox(pose, out, px, py, pz,
                    -dz, 0f, dx, 0f, 1f, 0f, dx, 0f, dz,
                    (float) (0.58 * env + 0.16), bh, (float) (0.28 * env + 0.10),
                    (i & 1) == 0 ? col : WHITE, effAlpha * env);
            if ((i & 1) == 0) {
                float hs = (float) (0.16 * env + 0.06);
                VoxelDraw.box(pose, out, px + dx * 0.65f, py + bh + 0.25f, pz + dz * 0.65f,
                        hs, hs, hs, WHITE, effAlpha * env * 0.92);
            }
        }
    }

    /** Blocky aerodynamic shock-frame of 4 stepped voxel wind-fins + 8 glowing cubes around a lunging snout. */
    void machCone(Vec3 nose, Vec3 fwd, double radius, double len, int col, double alpha) {
        if (alpha <= 0.01)
            return;
        Vec3 n = fwd.lengthSqr() > 1e-5 ? fwd.normalize() : Z;
        Vec3 u = n.cross(abs(n.y) > 0.9 ? X : Y).normalize();
        Vec3 v = n.cross(u).normalize();
        Vec3 ringCenter = nose.subtract(n.scale(len * 0.45));
        shockRing3D(ringCenter, n, radius * 0.88, 0.16, 8, col, alpha * 0.88);
        Vec3 backRing = nose.subtract(n.scale(len * 0.88));
        shockRing3D(backRing, n, radius * 1.18, 0.12, 8, WHITE, alpha * 0.58);
        for (int k = 0; k < 4; k++) {
            double a = k * PI * 0.5 + PI * 0.25;
            Vec3 rad = u.scale(cos(a)).add(v.scale(sin(a))).normalize();
            Vec3 finPos = nose.subtract(n.scale(len * 0.50)).add(rad.scale(radius * 0.55));
            Vec3 side = n.cross(rad).normalize();
            voxelBoxOriented(finPos, side, rad, n, 0.12, 0.22, len * 0.36, (k & 1) == 0 ? WHITE : col, alpha * 0.65);
        }
    }

    /** Stepped 3-tier Minecraft voxel crystal obelisk (zero allocations). */
    void crystal(Vec3 c, double radius, double height, double rot, int tone, double alpha) {
        double effAlpha = alpha * opacity;
        if (effAlpha * 255 < 1 || height <= 0.05)
            return;
        float cx = (float) c.x, cy = (float) c.y, cz = (float) c.z;
        float r1 = (float) max(0.08, radius * 0.92);
        float r2 = r1 * 0.66f, r3 = r1 * 0.38f;
        float h1 = (float) (height * 0.38), h2 = (float) (height * 0.36), h3 = (float) (height * 0.26);
        VoxelDraw.box(pose, out, cx, cy + h1 * 0.5f, cz, r1, h1 * 0.5f, r1, tone, effAlpha * 0.82);
        VoxelDraw.box(pose, out, cx, cy + h1 + h2 * 0.5f, cz, r2, h2 * 0.5f, r2, light, effAlpha * 0.88);
        VoxelDraw.box(pose, out, cx, cy + h1 + h2 + h3 * 0.5f, cz, r3, h3 * 0.5f, r3, WHITE, effAlpha * 0.95);
    }

    /** Square pixel-frame Minecraft wind ring trailing a diving dragon. */
    void windRing(Vec3 center, double r, double w, int col, double alpha) {
        shockRing3D(center, Z, r, max(0.08, w * 1.4), 8, col, alpha);
    }

    static double hailPulse(double clock) {
        return clock < 1 ? clock : clock - Battle.HAIL_REPEAT;
    }

    static double hailHeight(double clock, int tier, boolean ascended) {
        double duration = clock < 1 ? Battle.windupTicks(Move.HAIL, tier, ascended) : Battle.HAIL_REPEAT - 1;
        return 1.2 + 13.5 * (1 - easeIn(1 + hailPulse(clock) / duration));
    }

    static double windupHaloAlpha(Move m, double clock, int tier, boolean ascended) {
        if (m == null)
            return 0.;
        double windDur = Battle.windupTicks(m, tier, ascended);
        if (clock < -windDur - 2. || clock > 5.5)
            return 0.;
        double prog = sat(1. + clock / windDur);
        double fadeIn = smooth(prog * 3.6);
        double fadeOut = smooth(1. - max(0., clock) / 5.5);
        return fadeIn * fadeOut;
    }

    static double sealPower(int tier, boolean broken, double windup, double roar) {
        if (broken)
            return .025;
        return min(.9, .085 + .16 * (tier - 1) + .42 * windup + .36 * roar);
    }

    static boolean iceMove(Move move) {
        return move == Move.TAIL || move == Move.FROST || move == Move.WAVE || move == Move.HAIL;
    }

    static boolean stormMove(Move move) {
        return move != null && (!iceMove(move) || move == Move.HAIL);
    }

    private Vec3 anchor(int part, org.joml.Vector3f local) {
        scratchVec.set(local).mul(q.rig.meshScale(part)).rotate(q.rig.rotation(part, scratchRotation))
                .add(q.rig.x(part), q.rig.y(part), q.rig.z(part));
        return new Vec3(scratchVec.x + q.ox, scratchVec.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale(), scratchVec.z + q.oz);
    }

    private Vec3 axis(int part, org.joml.Vector3f local) {
        scratchVec.set(local).rotate(q.rig.rotation(part, scratchRotation));
        return new Vec3(scratchVec.x, scratchVec.y, scratchVec.z);
    }

    private void crown(double wind) {
        if (q.rig == null || q.fade > 0)
            return;
        int h = Flight.HEAD;
        Vec3 x = axis(h, Flight.SEAL_X), z = axis(h, Flight.SEAL_Z), normal = axis(h, Flight.SEAL_Y);
        Vec3 center = anchor(h, Flight.SEAL).add(normal.scale(.055));
        double pulse = smooth(q.roar / 10) * smooth((45 - q.roar) / 12);
        double strength = min(.95, sealPower(q.tier, q.broken, wind, pulse) + (q.engaged ? .16 : 0.)
                + (q.ascended ? .10 : 0.));
        boolean exposed = Battle.exposed(q.move, clock);
        int tint = exposed ? GOLD : q.ascended ? 0xe09dff : q.jade ? 0x72f5e7 : 0xc5a7ff;
        if (exposed) {
            strength = 1;
            double glintPulse = 0.78 + 0.22 * sin(age * 1.45);
            Vec3 flarePos = center.add(normal.scale(.24));
            starFlare(flarePos, x, z, (1.45 + 0.35 * glintPulse) * q.headSize() * 0.55, 0.085, GOLD, glintPulse);
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 edge = center.add(x.scale(sign * .88)).add(normal.scale(.24));
                stepBolt(center, edge, .085, GOLD, .94, 3, sign * 5);
                stepBolt(edge, edge.subtract(z.scale(.91)), .058, WHITE, .82, 3, sign * 9);
            }
        } else if (q.engaged && q.move != null && clock >= -7.5 && clock < -0.5) {
            double flashT = sin(PI * sat((clock + 7.5) / 7.0));
            Vec3 flarePos = center.add(normal.scale(.20));
            starFlare(flarePos, x, z, (0.78 + 0.46 * flashT) * q.headSize() * 0.42, 0.065,
                    stormMove(q.move) ? accent : WHITE, 0.88 * flashT);
        }
        // Crisp glowing voxel forehead gem cube
        voxelBoxOriented(center, x, normal, z, .14, .06, .14, tint, strength);
        if (q.broken) {
            // Echo the sky eye on the actual vulnerable sockets, leaving the iris visible to aim at.
            Vec3 lateral = q.headUp.cross(q.headFwd);
            double glow = .77 + .21 * sin(age * .34);
            for (int side = -1; side <= 1; side += 2) {
                Vec3 eye = Flight.pupil(q.headOrigin, q.headFwd, q.headUp, q.bodyScale(), side)
                        .add(lateral.scale(side * .10)).add(q.headFwd.scale(.06));
                Vec3 tangent = q.headFwd.scale(.875).subtract(lateral.scale(side * .485));
                double r = .44 * q.bodyScale();
                for (int sign = -1; sign <= 1; sign += 2) {
                    Vec3 corner = eye.add(tangent.scale(sign * r));
                    voxelBar(corner, eye.add(q.headUp.scale(.56 * r)), .034, GOLD, glow, .18);
                    voxelBar(corner, eye.add(q.headUp.scale(-.56 * r)), .034, GOLD, glow, .18);
                }
            }
            return;
        }
        if (q.stance >= 75) {
            double stress = sat((q.stance - 70.) / 30.);
            double flicker = 0.55 + 0.45 * sin(age * 1.15);
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 edge = center.add(x.scale(sign * (0.55 + 0.35 * stress))).add(normal.scale(0.18));
                stepBolt(center, edge, 0.058, GOLD, stress * flicker * 0.85, 3, 501 + sign * 7);
            }
        }
        // Square voxel gem rim bars
        Vec3 rim = center.subtract(normal.scale(.055));
        for (int j = 0; j < 4; j++) {
            Vec3 a = (j < 2 ? x : x.scale(-1)).scale(.26);
            Vec3 b = (j % 3 == 0 ? z : z.scale(-1)).scale(.26);
            Vec3 d = j % 2 == 0 ? b : a;
            voxelBar(rim.add(a).add(b), rim.add(a).add(b).subtract(d.scale(2)), .025 + .025 * strength, tint, strength,
                    strength);
        }
        if (wind < .01)
            return;
        for (int s = 0; s < 2; s++) {
            Vec3 side = q.headUp.cross(q.headFwd).normalize().scale(s == 0 ? 1 : -1);
            if (iceMove(q.move)) {
                int part = 3 + s;
                var locks = Flight.LOCKS[s];
                for (int j = 0; j < locks.length; j += 3) {
                    double w = smooth(wind * 1.35 - j * .037);
                    Vec3 a = anchor(part, locks[j]), b = anchor(part, locks[j + 1]), c = anchor(part, locks[j + 2]);
                    Vec3 outward = b.subtract(q.headOrigin)
                            .subtract(q.headFwd.scale(b.subtract(q.headOrigin).dot(q.headFwd))).normalize();
                    a = a.add(outward.scale(.24));
                    b = b.add(outward.scale(.16));
                    c = c.add(outward.scale(.07));
                    voxelBar(a, a.lerp(b, min(1, w * 2)), .055, 0x74daff, .35 * w, .82 * w);
                    if (w > .5) {
                        Vec3 tip = b.lerp(c, w * 2 - 1);
                        voxelBar(b, tip, .052, WHITE, .80 * w, .60 * w);
                        voxelBox(tip, .09 * w, .09 * w, .09 * w, 0x8aeaff, .88 * w);
                    }
                }
            }
            if (stormMove(q.move)) {
                for (int line = 0; line < 2; line++) {
                    if (line == 0 && !q.hasHorn(s))
                        continue;
                    var points = line == 0 ? Flight.HORNS[s] : Flight.WHISKERS[s];
                    int part = line == 0 ? h : 5 + s;
                    Vec3 prev = null;
                    for (int j = 0; j < points.length; j++) {
                        Vec3 p = anchor(part, points[j]);
                        double offset = line == 0 ? .237 - .037 * j : .083;
                        p = p.add(side.scale(offset)).add(q.headUp.scale(offset * .48));
                        if (prev != null)
                            stepBolt(prev, p, line == 0 ? .075 : .045, tint, wind * (line == 0 ? .96 : .73), 3,
                                    j + 13 * s + 23 * line);
                        prev = p;
                    }
                }
            }
        }
    }

    /** Charge the moving pearl in three blocky voxel bursts. */
    private void stormPearl() {
        if (q.rig == null || q.broken || clock > EclipseIce.IMPACT)
            return;
        double untilHit = (clock < 4 ? 0 : clock < 28 ? 24 : EclipseIce.IMPACT) - clock;
        double power = smooth((20 - untilHit) / 16) * smooth((untilHit + 4) / 4);
        if (power < .005)
            return;
        var p = Flight.joint(q.rig, Flight.PEARL, Flight.PEARL);
        Vec3 pearl = new Vec3(p.x + q.ox, p.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale(), p.z + q.oz);
        int tint = q.ascended ? GOLD : q.jade ? CYAN : 0xab91ff;
        for (int i = 0; i < 6; i++) {
            double angle = i * TAU / 6 + age * .11;
            Vec3 pos = radial(pearl, angle, 1.0 + 1.15 * (1 - power), .75 * sin(angle * 2));
            spinningCube(pos, 0.12 + 0.08 * power, age * 0.14 + i, age * 0.09, i % 2 == 0 ? WHITE : tint, .90 * power);
            if (i % 2 == 0)
                stepBolt(pearl, pos, .055, tint, .80 * power, 3, i + 41);
        }
        if (power > .57) {
            for (int i = 0; i < 2; i++) {
                var points = Flight.WHISKERS[i];
                Vec3 start = anchor(5 + i, points[points.length / 2]);
                stepBolt(start, pearl, .078, CYAN, .84 * smooth((power - .57) / .43), 5, 63 + i);
            }
        }
    }

    private Vec3 dorsalPoint(double link) {
        int lo = (int) link;
        int a = Flight.segment[lo], b = Flight.segment[lo + 1];
        var p = Flight.joint(q.rig, a, a).lerp(Flight.joint(q.rig, b, b), (float) (link - lo));
        return new Vec3(p.x + q.ox, p.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale() + .65, p.z + q.oz);
    }

    private void bodyPresence() {
        if (q.rig == null || q.fade > 0 || q.broken)
            return;
        int tint = q.ascended ? 0xd98cff : q.tier == 3 ? LILAC : q.jade ? 0x65f5da : 0x9ecaff;
        // 1. Floating Dragon Pearl orbiting 3D voxel pixel-cubes (+ golden square lock-frame when channeling)
        var jp = Flight.joint(q.rig, Flight.PEARL, Flight.PEARL);
        Vec3 pearl = new Vec3(jp.x + q.ox, jp.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale(), jp.z + q.oz);
        double pearlAlpha = (0.34 + 0.18 * (q.tier - 1)) * (q.engaged ? 1.25 : 0.78);
        int pearlCubes = farLod ? 0 : (q.engaged ? 6 : 4);
        double pearlRad = 0.86 + 0.10 * sin(age * (q.engaged ? 0.18 : 0.12));
        for (int i = 0; i < pearlCubes; i++) {
            double a = age * 0.075 + i * TAU / pearlCubes;
            Vec3 cp = pearl.add(cos(a) * pearlRad, 0.34 * sin(a * 2.0 + age * 0.04), sin(a) * pearlRad);
            spinningCube(cp, q.engaged ? 0.095 : 0.070, age * 0.12 + i, age * 0.08,
                    (i & 1) == 0 ? tint : (q.ascended ? GOLD : WHITE), pearlAlpha);
        }
        boolean channeling = CombatMechanics.isPearlChanneling(q.move, (int) Math.floor(clock));
        if (channeling) {
            double pulse = 0.65 + 0.35 * sin(age * 0.75);
            shockRing3D(pearl, q.headFwd, 1.38 + 0.18 * pulse, 0.09, 8, GOLD, 0.88 * pulse);
            starFlare(pearl, X, Y, 1.25 * pulse, 0.075, GOLD, 0.82 * pulse);
        }
        // 2. Engaged Sovereign Voxel Crown: rotating Conduit-style square voxel frame + orbiting cubes (P2+/Ascended)
        if (q.engaged) {
            if (q.tier >= 2 || q.ascended) {
                Vec3 fwd = q.headFwd.lengthSqr() > 1e-4 ? q.headFwd.normalize() : dir(q.bodyYaw);
                Vec3 upRef = q.headUp.lengthSqr() > 1e-4 ? q.headUp.normalize() : Y;
                Vec3 right = upRef.cross(fwd);
                if (right.lengthSqr() < 1e-4)
                    right = X;
                right = right.normalize();
                Vec3 up = fwd.cross(right).normalize();
                Vec3 hub = q.headOrigin.add(fwd.scale(-1.60 * q.headSize())).add(up.scale(0.95 * q.headSize()));
                double spin = age * (q.ascended ? 0.036 : 0.022);
                double rad = (1.42 + 0.18 * (q.tier - 2)) * q.headSize();
                double haloA = q.ascended ? 0.72 : q.tier == 3 ? 0.56 : 0.38;
                // 4 rotating blocky corner brackets + 4 orbiting voxel crystal cubes
                for (int i = 0; i < 4; i++) {
                    double a0 = spin + i * PI / 2, a1 = a0 + PI / 2;
                    Vec3 p0 = hub.add(right.scale(rad * cos(a0))).add(up.scale(rad * sin(a0)));
                    Vec3 p1 = hub.add(right.scale(rad * cos(a1))).add(up.scale(rad * sin(a1)));
                    voxelBar(p0.lerp(p1, 0.18), p0.lerp(p1, 0.82), 0.042 * q.headSize(),
                            (i & 1) == 0 ? tint : (q.ascended ? GOLD : WHITE), haloA, haloA);
                    spinningCube(p0, 0.14 * q.headSize(), age * 0.10 + i, age * 0.07,
                            (i & 1) == 0 ? (q.ascended ? GOLD : WHITE) : tint, haloA * 1.15);
                }
            }
            // Horn-to-horn crown arc & horn-to-pearl blocky discharge
            double cycle = (age * (q.tier == 3 || q.ascended ? 0.28 : 0.18)) % 3.0;
            if (cycle < 1.15 && q.severed != CombatMechanics.BOTH_HORNS) {
                double burst = sin(PI * cycle / 1.15);
                Vec3 leftTip = anchor(Flight.HEAD, Flight.HORNS[0][Flight.HORNS[0].length - 1]);
                Vec3 rightTip = anchor(Flight.HEAD, Flight.HORNS[1][Flight.HORNS[1].length - 1]);
                if (q.tier >= 2 || q.ascended) {
                    int s = ((int) floor(age * 0.09)) & 1;
                    if (!q.hasHorn(s))
                        s = 1 - s;
                    stepBolt(s == 0 ? leftTip : rightTip, pearl, 0.062, tint,
                            burst * (q.tier == 3 || q.ascended ? 0.88 : 0.58), 4, 101 + s);
                }
                if (q.severed == 0 && (q.tier == 3 || q.ascended || (q.move != null && clock < 0))) {
                    stepBolt(leftTip, rightTip, 0.052, q.ascended ? GOLD : WHITE, burst * 0.68, 3, 119);
                }
            }
            // Foreclaw voxel gleam cubes on martial / storm casts
            boolean clawGlow = q.move == Move.WAVE || q.move == Move.DASH || q.move == Move.LANCE
                    || q.move == Move.RING || q.move == Move.ECLIPSE || q.move == Move.THUNDER
                    || q.move == Move.STAR || q.move == Move.PETAL;
            if (clawGlow || q.ascended) {
                double cAlpha = clawGlow ? (clock < 0 ? 0.68 : 0.90) : 0.42;
                Vec3 rightAxis = q.headUp.cross(q.headFwd).normalize();
                for (int palmIdx : new int[] { 8, 16 }) {
                    var cp = Flight.joint(q.rig, palmIdx, palmIdx);
                    Vec3 clawPos = new Vec3(cp.x + q.ox, cp.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale(), cp.z + q.oz);
                    starFlare(clawPos, rightAxis, q.headUp, clawGlow ? 0.88 : 0.55, 0.058,
                            q.ascended ? GOLD : tint, cAlpha);
                }
            }
        }
        // 3. Living spine blocky storm arcs hugging true dorsal segment joints (P2 engaged / P3 / Ascended)
        if (q.tier == 3 || (q.engaged && (q.tier >= 2 || q.ascended))) {
            int strands = (q.tier == 3 || q.ascended) ? 2 : 1;
            for (int st = 0; st < strands; st++) {
                // Slide over fractional joints and dim before wrapping from tail to neck.
                double phase = (age * (q.engaged ? .057 : .043) + st * .5) % 1;
                double start = 4 + phase * 58;
                double envelope = smooth(min(phase, 1 - phase) * 7);
                if (envelope < .01)
                    continue;
                int arcCol = st == 1 && q.ascended ? GOLD : tint;
                double alpha = (q.tier == 3 || q.ascended ? .72 : .45) * envelope;
                stepBolt(dorsalPoint(start), dorsalPoint(start + 14), .072, arcCol, alpha, 4, 137 + st * 31);
            }
        }
        // 4. Voxel slipstream cube trails off antlers + tail tip, plus blocky mach shock-frame on lunges
        boolean fastMove = q.move != null && clock >= 0
                && (q.move == Move.DASH || q.move == Move.LANCE || q.move == Move.RING || q.move == Move.TAIL
                        || (q.move == Move.ECLIPSE && clock >= 34 && clock <= 50));
        boolean stalkWake = q.engaged && (q.tier >= 2 || q.ascended) && !fastMove;
        if (!farLod && (fastMove || stalkWake)) {
            Vec3 back = q.headFwd.lengthSqr() > 1e-4 ? q.headFwd.normalize().scale(-1.) : dir(q.bodyYaw).scale(-1.);
            Vec3 sideAxis = q.headUp.cross(q.headFwd).normalize();
            double trailLen = fastMove ? (q.move == Move.ECLIPSE ? 7.2 : 5.6) : 3.6;
            double wakeStrength = fastMove ? 0.88 : (q.ascended ? 0.52 : 0.36);
            int cubes = fastMove ? 6 : 4;
            for (int s = 0; s < 2; s++) {
                if (!q.hasHorn(s))
                    continue;
                Vec3 tip = anchor(Flight.HEAD, Flight.HORNS[s][Flight.HORNS[s].length - 1]);
                for (int k = 1; k <= cubes; k++) {
                    double frac = k / (double) cubes;
                    double sway = round(sin(age * 0.45 - k * 0.8 + s * PI) * 2.0) * 0.16 * frac;
                    Vec3 p = tip.add(back.scale(trailLen * frac)).add(sideAxis.scale(sway)).add(0, 0.22 * frac, 0);
                    double hs = (fastMove ? 0.16 : 0.10) * (1.15 - 0.65 * frac);
                    spinningCube(p, hs, age * 0.15 + k + s, k * 0.5, (k & 1) == 0 ? WHITE : tint,
                            wakeStrength * (1. - 0.72 * frac));
                }
            }
            if (fastMove) {
                var tp = Flight.joint(q.rig, Flight.TIP, Flight.TIP);
                var tpPrev = Flight.joint(q.rig, Flight.TRAIN, Flight.TRAIN);
                Vec3 tailTip = new Vec3(tp.x + q.ox, tp.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale(), tp.z + q.oz);
                Vec3 tailDir = new Vec3(tp.x - tpPrev.x, tp.y - tpPrev.y, tp.z - tpPrev.z);
                if (tailDir.lengthSqr() > 1e-5) {
                    Vec3 td = tailDir.normalize();
                    for (int k = 1; k <= 5; k++) {
                        double frac = k / 5.;
                        Vec3 pt = tailTip.add(td.scale(4.6 * frac)).add(0, 0.20 * sin(age * 0.4 + k), 0);
                        spinningCube(pt, 0.18 * (1.1 - 0.6 * frac), age * 0.16 + k, k * 0.6, WHITE,
                                0.80 * (1. - 0.75 * frac));
                    }
                }
            }
            boolean lunging = q.move == Move.DASH || (q.move == Move.LANCE && (clock < 14 || clock >= Battle.RETURN_BITE))
                    || (q.move == Move.ECLIPSE && clock >= 36 && clock <= 49);
            if (lunging) {
                Vec3 snout = q.headOrigin.add(q.headFwd.normalize().scale(2.1 * q.headSize()));
                machCone(snout, q.headFwd, 2.45, 4.8, tint, 0.78);
            }
        }
    }

    /** World-space 3D voxel impact bursts for Parry, Orb Break, Stagger Break, and Crash touchdown. */
    private void impactEvents() {
        if (CameraImpulse.parryAgeSec < 0.48) {
            double t = sat(CameraImpulse.parryAgeSec / 0.48);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.parryPos.subtract(q.worldPos);
            Vec3 toHead = q.headOrigin.subtract(pos);
            Vec3 axis = toHead.lengthSqr() > 1e-4 ? toHead.normalize() : Y;
            shockRing3D(pos, axis, 0.60 + 2.95 * ease, 0.12 * (1. - 0.4 * t), 10, GOLD, alpha);
            shockRing3D(pos, axis, 0.35 + 1.85 * ease, 0.08, 8, WHITE, alpha * 0.92);
            Vec3 u = axis.cross(abs(axis.y) > 0.9 ? X : Y).normalize();
            Vec3 v = axis.cross(u).normalize();
            starFlare(pos, u, v, 1.45 * (1. - 0.35 * t), 0.10, GOLD, alpha);
            if (t < 0.72) {
                double arcA = smooth((0.72 - t) / 0.42);
                forkedBolt(pos, q.headOrigin, 0.11, GOLD, arcA * 0.95, 5, 611);
            }
        }
        if (CameraImpulse.orbBreakAgeSec < 0.68) {
            double t = sat(CameraImpulse.orbBreakAgeSec / 0.68);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.orbBreakPos.subtract(q.worldPos);
            shockRing3D(pos, Y, 0.8 + 5.2 * ease, 0.15 * (1. - 0.4 * t), 10, CYAN, alpha);
            shockRing3D(pos, X, 0.6 + 4.0 * ease, 0.11, 8, GOLD, alpha * 0.92);
            starFlare(pos, X, Y, 2.4 * (1. - 0.3 * t), 0.12, GOLD, alpha);
        }
        if (CameraImpulse.shatterAgeSec < 0.78) {
            double t = sat(CameraImpulse.shatterAgeSec / 0.78);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.shatterPos.subtract(q.worldPos);
            shockRing3D(pos, Y, 1.1 + 7.2 * ease, 0.18 * (1. - 0.35 * t), 12, GOLD, alpha);
            shockRing3D(pos, new Vec3(0.4, 0.85, 0.3), 0.9 + 5.6 * ease, 0.12, 8, WHITE, alpha * 0.88);
            starFlare(pos, X, Y, 3.2 * (1. - 0.35 * t), 0.15, GOLD, alpha);
            for (int i = 0; i < 8; i++) {
                double a = i * TAU / 8;
                Vec3 d = dir(a).add(0, 0.35 * sin(i * 2.1), 0).normalize();
                stepBolt(pos.add(d.scale(0.6 + 2.2 * ease)), pos.add(d.scale(1.8 + 5.8 * ease)), 0.09,
                        i % 2 == 0 ? GOLD : CYAN, alpha * 0.9, 3, 211 + i);
            }
        }
        if (CameraImpulse.crashAgeSec < 0.68) {
            double t = sat(CameraImpulse.crashAgeSec / 0.68);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.crashPos.subtract(q.worldPos).add(0, 0.18, 0);
            verticalWallRing(pos, 1.2 + 6.5 * ease, 2.4 * (1. - 0.50 * t), 14, light, alpha);
            for (int i = 0; i < 6; i++) {
                double a = i * TAU / 6 + 0.25;
                Vec3 end = radial(pos, a, 2.4 + 4.8 * ease, .1);
                stepBolt(radial(pos, a, .9, 0), end, 0.085, CYAN, alpha * 0.85, 3, 251 + i);
            }
        }
    }

    /** Windup voxel halo + Warden-style cubic roar sonic bursts + dissolution pillar. */
    void court() {
        double env = windupHaloAlpha(q.move, clock, q.tier, q.ascended);
        crown(env);
        bodyPresence();
        if (q.worldPos != null)
            impactEvents();
        if (q.move == Move.ECLIPSE)
            stormPearl();
        else if (env > 0.005) {
            double haloAlpha = 0.82 * env;
            Vec3 fwd = q.headFwd.lengthSqr() > 1e-4 ? q.headFwd.normalize() : dir(q.bodyYaw);
            Vec3 upRef = q.headUp.lengthSqr() > 1e-4 ? q.headUp.normalize() : Y;
            Vec3 right = upRef.cross(fwd);
            if (right.lengthSqr() < 1e-4)
                right = Y.cross(fwd);
            if (right.lengthSqr() < 1e-4)
                right = X;
            right = right.normalize();
            Vec3 up = fwd.cross(right).normalize();
            Vec3 hub = q.headOrigin.add(fwd.scale(-1.25 * q.headSize())).add(up.scale(0.75 * q.headSize()));
            double spin = age * .022;
            double rad = (1.68 + 0.36 * env) * q.headSize();
            // Chunky double rotating voxel square frame + 4 stepped voxel obelisk cubes
            for (int layer = 0; layer < 2; layer++) {
                double rot = layer == 0 ? spin : -spin + PI / 4;
                double rL = rad * (layer == 0 ? 1.0 : 0.84);
                for (int i = 0; i < 4; i++) {
                    double a0 = rot + i * PI / 2, a1 = a0 + PI / 2;
                    Vec3 p0 = hub.add(right.scale(rL * cos(a0))).add(up.scale(rL * sin(a0)));
                    Vec3 p1 = hub.add(right.scale(rL * cos(a1))).add(up.scale(rL * sin(a1)));
                    voxelBar(p0.lerp(p1, 0.14), p0.lerp(p1, 0.86), 0.046 * q.headSize(),
                            layer == 0 ? light : accent, haloAlpha, haloAlpha);
                    if (layer == 0)
                        spinningCube(p0, 0.18 * q.headSize(), age * 0.12 + i, age * 0.08,
                                (i & 1) == 0 ? accent : WHITE, haloAlpha * 1.1);
                }
            }
        }
        if (q.roar > 0) {
            double power = smooth((45 - q.roar) / 18) * smooth(q.roar / 12);
            double release = easeOut((24 - q.roar) / 24);
            Vec3 axis = q.headFwd.normalize(), up = q.headUp.normalize(), side = up.cross(axis).normalize();
            Vec3 hub = q.headOrigin.subtract(axis.scale(2.8)).add(up.scale(1.25));
            // Two counter-rotating cubic voxel ice rings around the roaring crown
            for (int layer = 0; layer < 2; layer++) {
                double radius = 3.6 + layer * 1.05 + release * (layer == 0 ? 5.2 : 8.5);
                int n = 8 + layer * 4;
                double rot = age * (layer == 0 ? .045 : -.032);
                for (int i = 0; i < n; i++) {
                    double a = rot + i * TAU / n;
                    Vec3 p = hub.add(side.scale(radius * cos(a))).add(up.scale(radius * sin(a)));
                    spinningCube(p, layer == 0 ? 0.28 : 0.22, age * 0.14 + i, i * 0.7,
                            layer == 0 ? accent : light, power * 0.90);
                }
            }
            // Three expanding 3D sonic voxel cube shockwaves roaring forward out of the jaws
            if (q.roar <= 24.5) {
                double elapsed = 24.5 - q.roar;
                Vec3 jawOrigin = q.headOrigin.add(axis.scale(1.8 * q.headSize()));
                for (int k = 0; k < 3; k++) {
                    double t = (elapsed - k * 4.5) / 14.0;
                    if (t <= 0. || t >= 1.)
                        continue;
                    double e = easeOut(t);
                    double a = (1. - t) * (1. - t) * 0.92;
                    Vec3 ringCenter = jawOrigin.add(axis.scale(1.2 + 10.5 * e));
                    shockRing3D(ringCenter, axis, 1.5 + 7.2 * e, 0.22 * (1. - 0.4 * t), 12,
                            k == 0 ? WHITE : light, a);
                }
                if (elapsed < 10.) {
                    double boltA = (1. - elapsed / 10.) * 0.88;
                    for (int k = 0; k < 4; k++) {
                        double a = k * PI / 2 + age * 0.10;
                        Vec3 outDir = side.scale(cos(a)).add(up.scale(sin(a))).add(axis.scale(0.35)).normalize();
                        forkedBolt(jawOrigin, jawOrigin.add(outDir.scale(5.8)), 0.095, q.tier == 3 ? LILAC : CYAN,
                                boltA, 4, 301 + k);
                    }
                }
            }
        }
        // Voxel starburst + blocky ascension beacon pillar on phase shift / shatter / death
        if (q.flash > 0 || q.fade > 0) {
            double z = q.fade > 0 ? q.fade : 1 - (q.flash % 17) / 17;
            Vec3 point = q.headOrigin;
            for (int i = 0; i < 12; i++) {
                Vec3 v = dir(TAU * i / 12).add(0, .65 * sin(i * 1.9), 0).normalize();
                Vec3 cPos = point.add(v.scale((1.6 + z * 4.4) * q.headSize()));
                spinningCube(cPos, (0.24 * (1 - 0.5 * z)) * q.headSize(), age * 0.2 + i, i,
                        i % 2 == 0 ? accent : WHITE, 1 - z);
            }
            if (q.fade > 0) {
                double ascend = easeOut(z);
                double fadeAlpha = (1. - z) * 0.94;
                beaconBeam(point.subtract(0, 1.5, 0), point.add(0, 16.0 * ascend + 4.0, 0), 0.78 * (1. - 0.5 * z),
                        GOLD, fadeAlpha);
                for (int k = 0; k < 3; k++) {
                    double ry = point.y + (k * 2.4 + ascend * 9.5);
                    shockRing3D(new Vec3(point.x, ry, point.z), Y, 2.2 + 5.8 * ascend + k * 0.9, 0.20, 12,
                            k == 1 ? GOLD : WHITE, fadeAlpha * (0.9 - k * 0.2));
                }
            }
        }
    }

    /** Pixel-quantized floor runway + marching pixel chevrons + square beacon beam on strike. */
    void lane(Vec3 c, Vec3 dirVec, double width, double len, double power, boolean strike) {
        if (len <= 0.5)
            return;
        // Rotate pixel floor around `c` so pixel grid aligns crisply with the corridor direction
        Vec3 forward = dirVec.horizontalDistanceSqr() > 1e-4 ? new Vec3(dirVec.x, 0, dirVec.z).normalize() : Z;
        Vec3 right = new Vec3(-forward.z, 0, forward.x);
        if (abs(forward.x) < 1e-4 && forward.z > 0.99) {
            FrostFloor floor = new FrostFloor(pose, out, c, opacity, coarseFloor);
            floor.rect(width, 0, len, ice, 0.22);
            floor.laneRails(width, 0, len, light, 0.88);
            int nChev = max(2, (int) (len / 4.0));
            for (int i = 0; i < nChev; i++) {
                double dist = ((i * 4.0 + age * 0.34) % max(2.0, len));
                double chevA = 0.85 * sin(PI * sat(dist / max(1.0, len)));
                floor.chevron(width * 0.85, dist, accent, chevA);
            }
        } else {
            // Oriented blocky lane tiles for rotated corridors (STAR / LANCE pass 2)
            Vec3 end = c.add(forward.scale(len));
            Vec3 side = right.scale(width);
            quad(c.add(side), c.subtract(side), end.subtract(side), end.add(side), ice, 0.14, 0.24);
            for (int j = -1; j <= 1; j += 2) {
                Vec3 u = side.scale(j);
                voxelBar(c.add(u).add(0, 0.05, 0), end.add(u).add(0, 0.05, 0), 0.08, light, 0.88, 0.88);
            }
            int nChev = max(2, (int) (len / 4.0));
            for (int i = 0; i < nChev; i++) {
                double dist = ((i * 4.0 + age * 0.34) % max(2.0, len));
                Vec3 tip = c.add(forward.scale(dist)).add(0, 0.08, 0);
                double chevA = 0.85 * sin(PI * sat(dist / max(1.0, len)));
                voxelBoxOriented(tip, right, Y, forward, width * 0.55, 0.05, 0.16, accent, chevA);
            }
        }
        if (strike) {
            Vec3 end = c.add(forward.scale(len));
            beaconBeam(c.add(0, .65, 0), end.add(0, .65, 0), .42, light, power);
            for (int i = 2; i < len; i += 3)
                crystal(c.add(forward.scale(i)), .42, 1.95 * power, 0, ice, power);
        }
    }

    /** Pixel-rasterized ground target burst (FrostFloor bands + contracting voxel square frame + stepped obelisks). */
    void burst(Vec3 c, double r, boolean inside, double elapsed) {
        boolean hit = elapsed >= 0;
        double t = hit ? sat(1 - elapsed / 14.) : sat((elapsed + 32) / 32.);
        FrostFloor floor = new FrostFloor(pose, out, c, opacity, coarseFloor);
        if (inside)
            floor.band(0, r, ice, 0.24);
        else
            floor.band(r, 11.3, ice, 0.22);
        floor.rim(r, light, 0.92);
        if (!inside)
            floor.rim(11.3, accent, 0.90);
        if (!hit) {
            // Contracting blocky pixel square target-lock frame
            double boxR = max(0.35, r * (1 - .78 * easeIn(t)));
            floor.squareRim(boxR, accent, 0.94);
            for (int k = 0; k < 4; k++) {
                double sx = (k & 1) == 0 ? boxR : -boxR;
                double sz = k < 2 ? boxR : -boxR;
                voxelBox(c.add(sx, 0.22, sz), 0.16, 0.22, 0.16, WHITE, 0.88);
            }
        } else if (inside) {
            for (int j = 0; j < 4 && t > 0; j++) {
                double a = j * PI / 2 + PI / 4;
                Vec3 root = radial(c, a, r * .75, 0);
                stepBolt(root, root.add(0, 3.0 * t, 0), .10, light, .88 * t, 4, j + 12);
                crystal(root, .32, 1.55 * easeOut(t), 0, light, easeOut(t));
            }
        } else {
            for (int i = 0; i < 12; i++) {
                double a = i * TAU / 12;
                crystal(radial(c, a, 6.8 + sin(i * 2) * 1.5, 0), .48, 3.6 * t, 0, ice, t);
            }
        }
    }

    void drawMove() {
        Move m = q.move;
        double progress = sat(1 + clock / Battle.windupTicks(m, q.tier, q.ascended));
        opacity = smooth(progress * 4.2) * smooth(1 - max(0, clock - m.duration() + 1) / 14.);
        if (opacity <= 0.)
            return;
        if (m == Move.ECLIPSE) {
            Vec3 floor = q.anchor.add(0, .02, 0);
            Vec3 target = q.marks.getFirst();
            eclipse(floor, floor.add(target.x, 0, target.z));
            return;
        }
        Vec3 ground = q.anchor.add(0, .02, 0);
        Vec3 body = new Vec3(q.ox, q.oy, q.oz).yRot((float) q.aimYaw);
        Vec3 mark = ground.add(q.marks.getFirst());
        boolean hit = clock >= 0;
        double accelProg = easeIn(progress);
        double flare = sat(1 - clock / 14.);
        if (!hit) {
            FrostFloor originFloor = new FrostFloor(pose, out, ground, opacity, coarseFloor);
            originFloor.squareRim(1.8 + 0.6 * smooth(progress), light, 0.82);
            // 4 converging rotating voxel cubes orbiting the charging dragon
            for (int i = 0; i < 4; i++) {
                Vec3 d = dir(i * PI / 2 + age * .075);
                Vec3 pos = body.add(0, 1.65, 0).add(d.scale(3.2 - 2.0 * accelProg))
                        .add(0, .28 * sin(age * .20 + i), 0);
                spinningCube(pos, 0.22, age * 0.12 + i, age * 0.08, (i & 1) == 0 ? light : accent, 0.90);
            }
        }
        switch (m) {
        case DASH -> {
            if (!hit)
                lane(ground, Z, Battle.rushWidth(m, q.bodyScale()), mark.horizontalDistance(), 1, false);
            else {
                double streakFade = smooth(1 - max(0, clock - m.duration() + 1) / 10.);
                for (int i = 0; i < 3; i++)
                    windRing(body.add(0, 1.35, -1.2 - i * 2.2), 1.65 + i * 0.35, .10, i == 0 ? WHITE : light,
                            (0.84 - i * 0.18) * streakFade);
                // Stepped voxel lightning fissure running along the dive corridor floor
                stepBolt(new Vec3(ground.x, ground.y + 0.25, ground.z), new Vec3(mark.x, ground.y + 0.25, mark.z),
                        0.12, CYAN, 0.88 * streakFade, 7, 77);
            }
        }
        case FROST -> {
            double h = toRadians(Battle.FROST_EDGE);
            FrostFloor floor = new FrostFloor(pose, out, ground, opacity, coarseFloor);
            floor.sector(1.5, Battle.FROST_REACH, h, ice, 0.16 + 0.10 * accelProg, false);
            floor.sector(1.5, Battle.FROST_REACH, h, light, 0.90, true);
            if (!hit) {
                floor.sector(max(1.5, 16.5 * accelProg - 0.35), 16.5 * accelProg, h, accent, 0.90, false);
            } else {
                double sweep = Battle.breathAngle(clock);
                Vec3 ray = dir(sweep);
                double env = smooth(clock / 2.) * smooth((18. - clock) / 4.);
                Vec3 muzzleWorld = q.headOrigin.add(q.headFwd.normalize().scale(1.45 * q.headSize()));
                Vec3 muzzle = q.rig != null ? muzzleWorld.yRot((float) q.aimYaw)
                        : body.add(0, 1.25, 0).add(ray.scale(1.1));
                Vec3 impact = ground.add(ray.scale(17)).add(0, 0.35, 0);
                // Thick 4-sided square voxel cryogenic breath beam + helical orbiting frost cubes
                beaconBeam(muzzle, impact, .52, light, 0.96 * env);
                stepBolt(muzzle, impact, .11, accent, 0.90 * env, 6, 2.1);
                Vec3 beamDelta = impact.subtract(muzzle);
                if (beamDelta.lengthSqr() > 1.0) {
                    Vec3 bv = beamDelta.normalize();
                    Vec3 bu = bv.cross(abs(bv.y) > 0.9 ? X : Y).normalize();
                    Vec3 bw = bv.cross(bu).normalize();
                    for (int k = 1; k <= 10; k++) {
                        double f = k / 10.;
                        double rHelix = (0.45 + 0.72 * f) * env;
                        double ang = f * TAU * 2.2 - age * 0.48;
                        Vec3 hp = muzzle.lerp(impact, f).add(bu.scale(cos(ang) * rHelix))
                                .add(bw.scale(sin(ang) * rHelix));
                        spinningCube(hp, 0.16 * env + 0.05, age * 0.18 + k, k, (k & 1) == 0 ? WHITE : CYAN, 0.85 * env);
                    }
                }
                shockRing3D(impact, Y, 1.6 + 0.6 * sin(age * 0.6), 0.16, 8, WHITE, 0.88 * env);
                for (int i = 3; i <= 16; i += 3)
                    crystal(ground.add(ray.scale(i)), .42, 1.85 * env, 0, ice, env);
            }
        }
        case TAIL -> {
            double s = Battle.SWEEP;
            FrostFloor floor = new FrostFloor(pose, out, ground, opacity * flare, coarseFloor);
            floor.sector(3, 15, s, ice, 0.14 + 0.14 * accelProg, false);
            floor.sector(3, 15, s, accent, 0.88, true);
            double uSweep = sat((clock + 6) / 12.);
            double easedSweep = uSweep * 0.35 + smooth(uSweep) * 0.65;
            double front = s * (1 - 2 * easedSweep);
            if (clock >= -8) {
                double bladeAlpha = smooth((clock + 8) / 3.) * smooth((15 - clock) / 7.);
                slashCrescent(ground, 13.8, front, min(s - front, 1.15), 2.5, light, bladeAlpha * 0.94);
                slashCrescent(ground, 9.2, front + 0.08, min(s - front, 0.95), 1.65, accent, bladeAlpha * 0.78);
                for (int j = 0; j < 4; j++) {
                    double r = 4.5 + 3.1 * j;
                    crystal(radial(ground, front, r, 0), .24, .88, 0, WHITE, flare);
                }
            }
        }
        case RING -> {
            FrostFloor floor = new FrostFloor(pose, out, ground, opacity, coarseFloor);
            floor.band(3.25, 12, ice, 0.20);
            floor.rim(3.25, light, 0.92);
            floor.rim(12, accent, 0.92);
            floor.rim(3.25 + accelProg * 8.75, WHITE, 0.82);
            if (hit) {
                double rPulse = clock < 10 ? sat(1 - clock / 10.) : sat(1 - (clock - 10) / 10.);
                for (int i = 0; i < 12; i++) {
                    double a = i * TAU / 12 + age * 0.05;
                    crystal(radial(ground, a, 5.2 + 4.8 * (1 - rPulse), 0), .46, 3.0 * rPulse, 0, ice, rPulse);
                }
                for (int i = 0; i < 6; i++) {
                    double a1 = age * 0.22 + i * TAU / 6, a2 = a1 + 0.55;
                    stepBolt(radial(ground, a1, 7.6, .85),
                            radial(ground, a2, 8.2, 1.25), .10, LILAC, 0.90 * rPulse, 3, i * 2.3);
                }
                // Spiraling 3D voxel cyclone cubes rising around the storm ring
                for (int k = 0; k < 16; k++) {
                    double frac = k / 16.;
                    double ang = age * 0.22 + frac * TAU * 1.6;
                    double rr = 11.4 - 2.6 * frac;
                    Vec3 vp = radial(ground, ang, rr, .5 + 5.2 * frac);
                    spinningCube(vp, 0.24 * (1.1 - 0.4 * frac), age * 0.16 + k, k,
                            (k & 1) == 0 ? CYAN : WHITE, 0.82 * rPulse);
                }
            }
        }
        case HAIL, THUNDER -> {
            double showPulse = m == Move.HAIL ? hailPulse(clock)
                    : clock < 1 ? clock : clock < 16 ? clock - 15 : clock - 30;
            double dropY = m == Move.HAIL && showPulse < 0 ? hailHeight(clock, q.tier, q.ascended) + .3 : 0;
            for (int idx = 0; idx < q.marks.size(); idx++) {
                Vec3 pos = ground.add(q.marks.get(idx));
                burst(pos, m == Move.HAIL ? 2.85 : 2.62, true, showPulse);
                if (m == Move.THUNDER) {
                    cloudburst(pos, showPulse);
                    if (showPulse >= 0) {
                        double strikeA = sat(1 - showPulse / 9.);
                        if (showPulse < 4.0)
                            beaconBeam(pos, pos.add(0, 22, 0), 0.36 * (1. - showPulse / 4.0), LILAC,
                                    0.90 * (1. - showPulse / 4.0));
                        for (int k = 0; k < 4; k++) {
                            double a = k * PI / 2 + idx * 0.7;
                            stepBolt(pos.add(0, 0.22, 0),
                                    radial(pos, a, 3.0 * (1. - 0.3 * strikeA), .22),
                                    0.085, CYAN, strikeA * 0.85, 3, idx * 11 + k);
                        }
                    }
                } else {
                    if (showPulse < 0) {
                        shockRing3D(pos.add(0, dropY, 0), Y, 1.05, 0.14, 6, CYAN, 0.82);
                    } else {
                        double strikeA = sat(1 - showPulse / 9.);
                        forkedBolt(pos, pos.add(0, 16, 0), .13, CYAN, strikeA, 6, idx * 4.1);
                        if (showPulse < 3.5)
                            verticalWallRing(pos, 0.8 + showPulse * 0.85, 1.6 * (1. - showPulse / 3.5), 10, CYAN,
                                    0.82 * (1. - showPulse / 3.5));
                    }
                }
            }
        }
        case LANCE -> {
            Vec3 off = mark.subtract(ground);
            double len = max(4.0, off.horizontalDistance());
            Vec3 dir1 = off.horizontalDistanceSqr() > 1e-4 ? new Vec3(off.x, 0, off.z).normalize() : Z;
            if (!hit)
                lane(ground, dir1, Battle.rushWidth(m, q.bodyScale()), len, 1, false);
            else {
                double streakFade = smooth(1 - max(0, clock - m.duration() + 1) / 10.);
                if (clock < 14 || clock >= Battle.RETURN_BITE) {
                    for (int i = 0; i < 2; i++)
                        windRing(body.add(0, 1.3, -1.2 - i * 2.2), 1.5 + i * 0.35, .09, CYAN,
                                (0.84 - i * 0.2) * streakFade);
                }
                boolean route = q.marks.size() == 4;
                if (route) {
                    Vec3 start = q.marks.get(2).horizontal();
                    Vec3 path = q.marks.get(3).horizontal().subtract(start);
                    lane(ground.add(start), path.normalize(), Battle.rushWidth(m, q.bodyScale()), path.length(), 1, false);
                }
                if (clock >= 5) {
                    int count = route ? 2 : q.marks.size();
                    for (int idx = 0; idx < count; idx++) {
                        Vec3 pos = ground.add(q.marks.get(idx));
                        double wakeAge = clock - Battle.lanceWakeTick(idx);
                        if (wakeAge >= 12.)
                            continue;
                        burst(pos, 2.55, true, wakeAge);
                        if (wakeAge < 0)
                            stepBolt(pos, pos.add(0, 12, 0), .075, LILAC, 0.65 * streakFade, 5, idx * 5.2);
                    }
                }
            }
        }
        case STAR -> {
            boolean second = clock > 3.5;
            double pulse = second ? clock - 24 : clock;
            FrostFloor floor = new FrostFloor(pose, out, ground, opacity, coarseFloor);
            floor.rim(6.4, light, 0.85);
            floor.rim(17, accent, 0.88);
            floor.squareRim(4.5, light, 0.72);
            for (int i = 0; i < 6; i++) {
                Vec3 ray = dir(Battle.ray(i, second));
                double pwr = sat(1 - pulse / 13.);
                lane(ground, ray, .88, 17, pwr, pulse >= 0);
                if (pulse >= 0 && pwr > 0.08)
                    forkedBolt(ground.add(0, 0.85, 0), ground.add(ray.scale(17)).add(0, 0.85, 0), 0.12,
                            q.tier == 3 ? LILAC : CYAN, pwr * 0.88, 6, 401 + i);
            }
        }
        case WAVE -> waves(ground, clock);
        case PETAL -> {
            boolean outer = clock > 4;
            double beat = outer ? clock - 24 : clock;
            burst(mark, 3.95, !outer, beat);
            // Blooming 8-pillar stepped voxel crystal lotus framing the inner/outer ring
            double petalOpen = outer ? smooth((clock - 4) / 14.) : smooth(progress);
            double petalFade = beat >= 0 ? sat(1. - beat / 12.) : 0.88;
            for (int i = 0; i < 8; i++) {
                double a = i * TAU / 8 + age * 0.015;
                Vec3 rDir = dir(a);
                double rad = (outer ? 7.8 : 3.6) * (0.55 + 0.45 * petalOpen);
                Vec3 pillarPos = mark.add(rDir.scale(rad));
                crystal(pillarPos, 0.34, (1.45 + 0.55 * (i & 1)) * petalOpen, 0,
                        (i & 1) == 0 ? light : accent, 0.88 * petalFade);
            }
            if (beat >= 0 && beat < 8) {
                double strikeA = sat(1. - beat / 8.);
                if (!outer) {
                    forkedBolt(mark, mark.add(0, 20, 0), 0.15, LILAC, strikeA, 6, 701);
                } else {
                    for (int i = 0; i < 4; i++) {
                        Vec3 p = radial(mark, i * PI / 2, 7.5, 0);
                        forkedBolt(p, p.add(0, 20, 0), 0.14, LILAC, strikeA, 6, 711 + i);
                    }
                }
            }
        }
        }
    }

    // A slit of daylight in the storm closes just before impact. Both lids track the fixed dive target.
    private void skyEye(Vec3 ground, Vec3 target) {
        double cloud = smooth((clock + 33) / 17) * smooth((Battle.SLAM + 9 - clock) / 12);
        if (cloud <= 0)
            return;
        double open = smooth((clock + 30) / 25) * smooth((Battle.SLAM - 1 - clock) / 15);
        Vec3 c = ground.add(0, 37, 0);
        // Build the lids in contiguous two-block steps. Only the opening animates.
        double half = 1 + 8.5 * open;
        for (int x = -19; x <= 19; x += 2) {
            double arch = 1 - x*x / 400.;
            double z = half * (round(arch * 10) * .1);
            double depth = .52 + .0045 * abs(x) * half;
            for (int side = -1; side <= 1; side += 2)
                voxelBox(c.add(x, -.5 * round(arch * 3), side * z), 1, .42, depth,
                        abs(x) < 6 ? WHITE : GOLD, .94 * cloud);
        }
        for (int i = -4; i <= 4; i++) {
            double width = (3 - abs(i) / 2) * open;
            if (width > .02)
                voxelBox(c.add(0, -2.35, i * half / 4.5), width, .5, half / 9,
                        abs(i) < 2 ? WHITE : GOLD, cloud * open);
        }
        // Broad lightning forks stay above the court so only a real strike touches the floor.
        for (int k = 0; k < 6; k++) {
            double a = k * PI / 3 + age * .012;
            Vec3 from = radial(c, a, 14, 2);
            Vec3 to = radial(c, a + .62, 32, -6 - 4 * sin(a));
            double pulse = .5 + .5 * cos(clock * .33 + k * 2.1);
            Vec3 last = from;
            for (int j = 1; j <= 6; j++) {
                Vec3 p = from.lerp(to, j / 6.);
                Vec3 corner = new Vec3(p.x, last.y, last.z);
                voxelBar(last, corner, .21, LILAC, cloud * pulse, cloud * pulse);
                voxelBar(corner, p, .18, WHITE, cloud * pulse, cloud * pulse);
                if (j == 3)
                    voxelBox(p.add(0, -1.4, 0), .24, 1.4, .24, LILAC, cloud * pulse);
                last = p;
            }
            if (clock > 31 && clock < Battle.SLAM)
                stepBolt(to, q.headOrigin, .16, CYAN, smooth((clock - 31) / 10) * cloud, 10, k);
        }
        double gust = Battle.gale(clock, 12) / .18;
        if (gust < .01)
            return;
        // Torn snow streamers spiral inward at player height, leaving the escape ring clear.
        int count = leanShaders || farLod ? 14 : 24;
        for (int i = 0; i < count; i++) {
            double u = (i * .618 + (clock + 32) * .073) % 1;
            double a = i * 2.4 + u * .6, r = 24 - u * 17;
            double h = .55 + 3.1 * (i % 5) / 5. + u*u;
            Vec3 p = radial(target, a, r, h);
            Vec3 tail = radial(target, a - .19, r + 3.8, h - .4);
            double alpha = gust * sin(PI * u);
            voxelBar(tail, p, .044, CYAN, 0, .64 * alpha);
            voxelBox(p, .085, .095, .085, WHITE, alpha);
        }
    }

    // Three stepped leaders descend from different directions, feeding the same telegraphed strike.
    private void cloudburst(Vec3 pos, double beat) {
        double charge = smooth(1 + beat / 13.);
        double flash = beat < 0 ? 0 : smooth(1 - beat / 5.);
        double phase = clock < 1 ? 0 : clock < 16 ? 2.1 : 4.2;
        Vec3 joint = pos.add(0, 13 + 7 * (1 - charge), 0);
        for (int i = 0; i < 3; i++) {
            Vec3 start = radial(pos, phase + TAU * i / 3, 16 + 4 * i, 39);
            Vec3 bend = radial(start.lerp(joint, .57), phase + 1 + TAU * i / 3, 4.5, 0);
            double a = .16 + .42 * charge + .4 * flash;
            stepBolt(start, bend, .14 + .18 * flash, LILAC, a, 5, i + 2);
            forkedBolt(bend, joint, .17 + .18 * flash, CYAN, a, 6, i + 6);
        }
        if (beat < 0) {
            stepBolt(joint, pos, .07 + .055 * charge, LILAC, .42 + .35 * charge, 9, 3.7);
            starFlare(joint, X, Z, 1.8 + charge * 3, .16, WHITE, charge * .7);
        } else
            forkedBolt(joint, pos, .46, WHITE, flash, 8, 9.2);
    }

    private void eclipse(Vec3 ground, Vec3 target) {
        skyEye(ground, target);
        FrostFloor iceFloor = new FrostFloor(pose, out, clock < 29 ? target : ground, opacity, coarseFloor);
        int frost = q.ascended ? 0xb580ff : q.jade ? 0x52e7cf : 0x7abaff;
        if (clock < 29) {
            boolean outer = clock > 4;
            double beat = outer ? clock - 24 : clock;
            double charge = outer ? sat((clock - 4) / 20.) : sat(1 + clock / (Move.ECLIPSE.wind - 4. * (q.tier - 1)));
            double inner = outer ? 3.95 : 0, radius = outer ? 11.3 : 3.95;
            iceFloor.band(inner, radius, frost, .21 + .21 * charge);
            iceFloor.rim(3.95, frost, .9);
            if (outer)
                iceFloor.rim(11.3, frost, .87);
            double runner = outer ? 11.3 - 7.35 * charge : 3.95 * (1 - charge);
            if (beat < 0)
                iceFloor.rim(runner, WHITE, .67);
            else
                iceFloor.rim(inner + (radius - inner) * easeOut(beat / 5), WHITE, .98);
            fractures(iceFloor, target, inner, radius, charge, frost);
            return;
        }

        double t = clock - EclipseIce.IMPACT;
        double pressure = smooth((t + 19) / 17);
        double burst = smooth((t + 2) / 3) * smooth((9 - t) / 7);
        double fade = smooth((16 - t) / 10);
        if (fade > 0) {
            double radius = t < 0 ? 6.5 : 6.5 + 2.5 * easeOut(t / 9);
            fractures(iceFloor, ground, 0, radius, pressure * fade, frost);
            if (t < 0) {
                iceFloor.rim(.85 + 5.8 * (1 - pressure), frost, .92);
                iceFloor.band(0, 1.2, WHITE, .42 * pressure);
            }
        }
        if (burst > 0) {
            // Sky-to-ground cataclysmic square beacon pillar + erupting voxel shockwave pillars
            if (t >= 0 && t < 11) {
                double slamA = smooth((11 - t) / 8.);
                beaconBeam(ground, ground.add(0, 26, 0), 0.96 * slamA, frost, slamA * 0.94);
                verticalWallRing(ground, 1.8 + t * 0.95, 3.6 * slamA, 16, WHITE, slamA * 0.90);
            }
            for (int i = 0; i < 7; i++) {
                Vec3 ray = dir(TAU * (i + .17) / 7);
                Vec3 base = ground.add(ray.scale(1.1));
                Vec3 elbow = ground.add(ray.scale(3.6)).add(0, 1.4 + .85 * cos(7.4 * i), 0);
                Vec3 end = ground.add(ray.scale(5.8 + 1.1 * sin(i * 9.))).add(0, .15, 0);
                forkedBolt(base, elbow, .15, frost, burst, 4, i);
                stepBolt(elbow, end, .11, LILAC, .82 * burst, 4, i + 11);
            }
        }
        if (t >= 0 && t < 20) {
            double r = Battle.wave(t);
            double strength = smooth((20 - t) / 1.5);
            iceFloor.band(max(0, r - .94), r + .94, frost, .45 * strength);
            iceFloor.rim(r, WHITE, strength);
            iceFloor.rim(r + .8, frost, .87 * strength);
            if (t > 2 && t < 16) {
                double heave = smooth((t - 2) / 5) * smooth((16 - t) / 5);
                for (int i = 0; i < 6; i++) {
                    Vec3 ray = dir(i * TAU / 6);
                    Vec3 start = ground.add(ray.scale(min(9, r - 1.6))).add(0, .14, 0);
                    Vec3 top = start.add(ray.scale(1.35)).add(0, (2.4 + .88 * sin(i * 4.4)) * heave, 0);
                    Vec3 end = start.add(ray.scale(2.84)).add(0, .26, 0);
                    stepBolt(start, top, .14, frost, heave, 4, i + 20);
                    stepBolt(top, end, .09, LILAC, heave, 4, i + 28);
                }
            }
        }
        if (clock >= Battle.FAULT_WARNING && clock < Battle.AFTERSHOCK + 7)
            returnLightning(ground, iceFloor, frost);
    }

    private void returnLightning(Vec3 ground, FrostFloor floor, int frost) {
        double dt = clock - Battle.AFTERSHOCK;
        double charge = sat((clock - Battle.FAULT_WARNING) / (Battle.AFTERSHOCK - Battle.FAULT_WARNING));
        double fade = smooth(1 - dt / 7);
        floor.faults(dt < 0 ? frost : WHITE, (.19 + .27 * charge) * fade);
        double runner = Battle.FAULT_END - (Battle.FAULT_END - Battle.FAULT_START) * charge;
        for (int i = 0; i < 6; i++) {
            Vec3 ray = dir(Battle.ray(i, false));
            Vec3 root = ground.add(ray.scale(Battle.FAULT_START));
            Vec3 tip = ground.add(ray.scale(Battle.FAULT_END));
            Vec3 front = ground.add(ray.scale(runner));
            floor.vein(tip, front, WHITE, .94 * fade, false);
            if (dt < 0) {
                Vec3 side = ray.cross(Y).scale(Battle.FAULT_WIDTH);
                voxelBar(front.add(side).add(0, 0.08, 0), front.subtract(side).add(0, 0.08, 0), 0.12, WHITE,
                        .88 * fade, .88 * fade);
            } else {
                Vec3 crest = ground.add(ray.scale(7.8)).add(0, 1.95 * fade, 0);
                forkedBolt(tip, crest, .18, LILAC, fade, 5, i + 44);
                stepBolt(crest, root, .14, WHITE, fade, 5, i + 51);
            }
        }
    }

    private void fractures(FrostFloor iceFloor, Vec3 center, double inner, double outer, double power, int color) {
        for (int i = 0; i < 12; i++) {
            Vec3 radial = dir(i * TAU / 12 + (i % 2 == 0 ? 0 : .11 * sin(i * 17.)));
            Vec3 side = radial.cross(Y);
            Vec3 prev = center.add(radial.scale(inner));
            for (int k = 1; k <= 6; k++) {
                double z = inner + k * (outer - inner) / 6;
                double x = k == 6 ? 0 : round(3 * sin(31 * i + k * 9.7)) * .125;
                Vec3 tip = center.add(radial.scale(z)).add(side.scale(x));
                double strength = power * (.95 - k * .055);
                iceFloor.vein(prev, tip, color, strength, false);
                if (k == 3 || k == 5)
                    iceFloor.vein(prev, tip.add(side.scale(x > 0 ? -.93 : .93)), color, strength, true);
                prev = tip;
            }
        }
    }

    /** Pixel-rasterized shockwave ring + erupting blocky voxel pillars (paired with packed_ice slabs in EclipseIce). */
    void waves(Vec3 base, double tick) {
        double r = tick < 0 ? 1.1 : Battle.wave(q.move == Move.WAVE ? Battle.waveTick(tick) : tick);
        FrostFloor floor = new FrostFloor(pose, out, base, opacity, coarseFloor);
        floor.band(max(0, r - .75), r + .75, ice, 0.28);
        floor.rim(r, WHITE, 0.94);
        if (tick >= 0) {
            double wt = q.move == Move.WAVE ? Battle.waveTick(tick) : tick;
            if (wt < 12.) {
                double wallA = smooth((12. - wt) / 7.);
                verticalWallRing(base, r, 1.85 * wallA, 14, light, wallA * 0.88);
            }
        } else {
            double boxR = 3.2 + 0.45 * sin(age * .12);
            floor.squareRim(boxR, accent, 0.92);
            for (int k = 0; k < 4; k++) {
                double sx = (k & 1) == 0 ? boxR : -boxR;
                double sz = k < 2 ? boxR : -boxR;
                crystal(base.add(sx, 0, sz), 0.24, 0.95, 0, accent, 0.88);
            }
        }
    }
}
