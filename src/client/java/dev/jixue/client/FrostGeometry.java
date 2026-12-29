package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.*;
import dev.jixue.client.FrostArt.*;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.Telegraph;
import dev.jixue.flight.Flight;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import static java.lang.Math.*;

public abstract class FrostGeometry {
    final Cue q;
    final PoseStack.Pose pose;
    final VertexConsumer out;
    final int ice, light, accent;
    final double clock, age;
    final boolean coarseFloor, leanShaders, farLod;
    double opacity = 1;
    final Quaternionf scratchRotation = new Quaternionf();
    final org.joml.Vector3f scratchVec = new org.joml.Vector3f();
    static final double TAU = PI * 2;
    static final int GOLD = 0xf4c45c, WHITE = 0xeef9ff, CYAN = 0x5ee6f5, LILAC = 0xb88cff;
    static final Vec3 X = new Vec3(1, 0, 0), Y = new Vec3(0, 1, 0), Z = new Vec3(0, 0, 1);

    FrostGeometry(Cue cue, PoseStack.Pose m, VertexConsumer b) {
        this(cue, m, b, null);
    }

    FrostGeometry(Cue cue, PoseStack.Pose m, VertexConsumer b, Telegraph colors) {
        q = cue;
        pose = m;
        out = b;
        age = q.frame().age();
        clock = q.cast().time();
        leanShaders = q.frame().shaderMode();
        coarseFloor = q.frame().shaderMode() || q.frame().camDistSq() > 24.0 * 24.0;
        farLod = q.frame().camDistSq() > 42.0 * 42.0;
        if (colors != null) {
            ice = colors.fill;
            light = colors.edge;
            accent = colors.fill;
            return;
        }
        ice = q.combat().ascended() ? 0x6f4ad4 : q.combat().tier() == 1 ? 0x1f8db8 : q.combat().tier() == 2 ? 0x4b68d6 : 0x8659d8;
        light = q.combat().ascended() ? 0xe0b4ff : q.combat().tier() == 1 ? 0x84f2ee : q.combat().tier() == 2 ? CYAN : 0xdab0ff;
        accent = q.combat().ascended() ? GOLD : q.combat().tier() == 3 ? 0xffa878 : GOLD;
    }

    static double sat(double value) {
        return clamp(value, 0., 1.);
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

    static Vec3 radial(Vec3 center, double angle, double radius, double height) {
        return center.add(sin(angle) * radius, height, cos(angle) * radius);
    }

    int argb(int rgb, double alpha) {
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

    void stepBolt(Vec3 a, Vec3 b, double w, int col, double alpha, int segs, double seed) {
        bolt(a, b, w, col, alpha, segs, seed, false);
    }

    void forkedBolt(Vec3 a, Vec3 b, double w, int col, double alpha, int segs, double seed) {
        bolt(a, b, w, col, alpha, segs, seed, true);
    }

    // Join branches to the actual bent spine, never to its straight chord.
    // The silhouette holds for a beat while the fine discharge flickers.
    private void bolt(Vec3 a, Vec3 b, double w, int col, double alpha, int segs, double seed, boolean fork) {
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
        float stepUnit = min(1.32f, len * .068f);
        double tickSeed = floor(age * 0.5) + seed;
        double trunk = floor(age * .125) + seed;
        boolean singleLayer = leanShaders || farLod;
        boolean branches = fork && !farLod && len > 2.5f && effAlpha > .09;
        int fork1 = max(1, segs / 3), fork2 = segs * 2 / 3;
        for (int i = 1; i <= segs; i++) {
            float t = (float) i / segs;
            float px = ax + dx * t, py = ay + dy * t, pz = az + dz * t;
            if (i < segs) {
                float q1 = (float) (.76 * sin(i * 2.72 + trunk * 1.81) + .24 * sin(i * 11.7 + tickSeed * 3.3)) * stepUnit;
                float q2 = (float) (.76 * cos(i * 1.61 + trunk * 2.73) + .24 * cos(i * 8.9 + tickSeed * 4.1)) * stepUnit;
                px += p1x * q1 + p2x * q2;
                py += p1y * q1 + p2y * q2;
                pz += p1z * q1 + p2z * q2;
            }
            float width = (float) (w * (.69 + .31 * t));
            if (singleLayer) {
                VoxelDraw.bar(pose, out, prevX, prevY, prevZ, px, py, pz, width * .55f, col,
                        .86 * effAlpha, .83 * effAlpha);
            } else {
                VoxelDraw.bar(pose, out, prevX, prevY, prevZ, px, py, pz, width * .93f, col, .25 * effAlpha, .24 * effAlpha);
                VoxelDraw.bar(pose, out, prevX, prevY, prevZ, px, py, pz, width * .30f, WHITE, .67 * effAlpha, .59 * effAlpha);
            }
            if (branches && (i == fork1 || i == fork2 && !leanShaders)) {
                double angle = seed * 2.1 + i * 3.71;
                double side = min(3.6, len * .22), u = cos(angle) * side, v = sin(angle) * side;
                Vec3 root = new Vec3(px, py, pz);
                Vec3 tip = root.add(vx * side + p1x * u + p2x * v, vy * side + p1y * u + p2y * v,
                        vz * side + p1z * u + p2z * v);
                stepBolt(root, tip, w * .49, col, alpha * .62, 4, seed + 17. * i);
            }
            prevX = px;
            prevY = py;
            prevZ = pz;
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

    public static double hailPulse(double clock) {
        return clock < 1 ? clock : clock - Battle.HAIL_REPEAT;
    }

    public static double hailHeight(double clock, int tier, boolean ascended) {
        double duration = clock < 1 ? min(Presentation.warningLead(Move.HAIL), Battle.windupTicks(Move.HAIL, tier, ascended))
                : Battle.HAIL_REPEAT - 1;
        double fall = sat(1 + hailPulse(clock) / (duration * .62));
        return 14.7 * (1 - fall * fall);
    }

    public static double hailBurst(double t) {
        return t < 0 ? 0 : easeOut((t + .5) / 2.5) * Easing.smooth((10 - t) / 6);
    }

    public static double windupHaloAlpha(Move m, double clock, int tier, boolean ascended) {
        if (m == null)
            return 0.;
        double windDur = Battle.windupTicks(m, tier, ascended);
        if (clock < -windDur - 2. || clock > 5.5)
            return 0.;
        double prog = sat(1. + clock / windDur);
        double fadeIn = Easing.smooth(prog * 3.6);
        double fadeOut = Easing.smooth(1. - max(0., clock) / 5.5);
        return fadeIn * fadeOut;
    }

    public static double sealPower(int tier, boolean broken, double windup, double roar) {
        if (broken)
            return .025;
        return min(.9, .085 + .16 * (tier - 1) + .42 * windup + .36 * roar);
    }

    public static boolean iceMove(Move move) {
        return move == Move.TAIL || move == Move.FROST || move == Move.WAVE || move == Move.HAIL;
    }

    public static boolean stormMove(Move move) {
        return move != null && (!iceMove(move) || move == Move.HAIL);
    }

    Vec3 anchor(int part, org.joml.Vector3f local) {
        q.headPose().rig().bend(part, scratchVec.set(local)).mul(q.headPose().rig().meshScale(part)).rotate(q.headPose().rig().rotation(part, scratchRotation))
                .add(q.headPose().rig().x(part), q.headPose().rig().y(part), q.headPose().rig().z(part));
        return new Vec3(scratchVec.x + q.frame().ox(), scratchVec.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale(), scratchVec.z + q.frame().oz());
    }

    Vec3 axis(int part, org.joml.Vector3f local) {
        scratchVec.set(local).rotate(q.headPose().rig().rotation(part, scratchRotation));
        return new Vec3(scratchVec.x, scratchVec.y, scratchVec.z);
    }

    Vec3 dorsalPoint(double link) {
        link = clamp(link, 0., Flight.LINKS - 1.);
        int lo = min((int) link, Flight.LINKS - 2);
        int a = Flight.segment[lo], b = Flight.segment[lo + 1];
        var p = Flight.joint(q.headPose().rig(), a, a).lerp(Flight.joint(q.headPose().rig(), b, b), (float) (link - lo));
        return new Vec3(p.x + q.frame().ox(), p.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale() + .65, p.z + q.frame().oz());
    }

    public static double boltClearance(double distance) {
        return Easing.smooth((distance - .8) / 3.4);
    }

    Vec3 mouth() {
        if (q.headPose().rig() != null) {
            var p = Flight.breathOrigin(q.headPose().rig());
            return new Vec3(p.x + q.frame().ox(), p.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale(), p.z + q.frame().oz());
        }
        double size = Flight.HEAD_SIZE * q.bodyScale() * Flight.HEAD_FACTOR;
        return q.headPose().headOrigin().add(q.headPose().headFwd().scale(1.92 * size)).subtract(q.headPose().headUp().scale(.48 * size));
    }

}
