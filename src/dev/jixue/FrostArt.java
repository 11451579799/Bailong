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
    record Offering(Vec3 knot, Vec3 hand, int neck, double pull, double recoil) {}
    record Fall(Vec3 origin, List<Flight.Touchdown> impacts, boolean persists) {}

    record Cue(Move move, double bodyYaw, double aimYaw, double age, double time, Vec3 anchor, List<Vec3> marks,
            int tier, double flash, double roar, double fade, double ox, double oy, double oz, Vec3 headOrigin,
            Vec3 headFwd, Vec3 headUp, Flight.RenderPose rig, boolean broken, boolean jade, Vec3 worldPos, int stance,
            boolean engaged, boolean ascended, int lightCoords, boolean shaderMode, double camDistSq, int severed,
            boolean duel, Vec3 eyeFromMark, Offering offering, Fall fall, int cut, int clouds, double worldTime,
            Vec3 cloudOffset) {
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
        Vec3 mark = move == null ? Vec3.ZERO : d.castOrigin();
        Vec3 anchor = move == null ? Vec3.ZERO : mark.subtract(worldPos);
        // Capture the actual viewer during extraction. The collector can run
        // later, and third-person and spectator eyes need not be at the player.
        Vec3 eye = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainCamera().position()
                .subtract(move == null ? worldPos : mark);
        return new Cue(move, toRadians(smoothYaw), yaw, d.tickCount + partial, smoothClock,
                yaw == 0 ? anchor : anchor.yRot(yaw), move == null ? List.of() : d.sigils(yaw),
                d.visualPhase(), d.flash() - partial,
                d.posture() == Flight.ROARING ? d.clock() - partial : 0,
                d.deathTime > 0 ? sat((d.deathTime + partial) / Presentation.DEATH_TICKS) : 0,
                ox, oy, oz, headOrigin, headFwd, headUp, pose,
                d.posture() == 2, jade, BossHud.tracks(d) ? worldPos : null, d.stanceMeter(),
                d.isEngaged(), d.isAscended(), lightCoords, shaderMode, camDistSq, d.severedHorns(), d.lastStand(),
                yaw == 0 ? eye : eye.yRot(yaw), null, d.deathTime == 0 ? null
                        : new Fall(worldPos, d.flight.landings(), d.remainsId() >= 0), d.cutChannels(),
                d.cloudState(), d.level().getGameTime() + (double) partial,
                BossAtmosphere.stormCenter() == null ? null : BossAtmosphere.stormCenter().subtract(worldPos));
    }

    static Cue marker(DragonRemains body, float tick) {
        var marker = new Offering(body.knot().subtract(body.position()), null, body.neckLink(), 0, 0);
        return new Cue(null, 0, 0, body.tickCount + tick, 0, Vec3.ZERO, List.of(), 0, 0, 0, 0, 0, 0, 0,
                Vec3.ZERO, Z, Y, null, true, false, null, 0, false, body.ascended(), 0, false, 0, 0, false,
                Vec3.ZERO, marker, null, 0, 0, 0, null);
    }

    static Cue remains(DragonRemains body, float tick, Flight.RenderPose pose, boolean jade,
            int lightCoords, boolean shader, double distance) {
        var head = Flight.joint(pose, Flight.HEAD, Flight.HEAD);
        var fwd = Flight.skullForward(pose);
        var up = Flight.skullUp(pose);
        Vec3 at = new Vec3(head.x, head.y + Flight.RENDER_Y_OFFSET * pose.scale(), head.z);
        Vec3 hand = null;
        if (body.holder() >= 0 && body.level().getEntity(body.holder()) instanceof net.minecraft.world.entity.player.Player p) {
            Vec3 forward = p.getLookAngle();
            Vec3 side = new Vec3(-forward.z, 0, forward.x).normalize();
            double sign = p.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1 : 1;
            hand = p.getPosition(tick).subtract(body.position()).add(0, p.getEyeHeight() - .38, 0)
                    .add(forward.scale(.72)).add(side.scale(sign * .34));
        }
        var offering = new Offering(body.knot().subtract(body.position()), hand, body.neckLink(), body.pull() * .01,
                body.released() ? Presentation.sinewRecoil(body.releaseTicks(tick)) : 0);
        return new Cue(null, 0, 0, body.tickCount + tick, 0, Vec3.ZERO, List.of(), 0, 0, 0,
                body.released() ? .2 + .8 * body.fade(tick) : 0, 0, 0, 0,
                at, new Vec3(fwd.x, fwd.y, fwd.z), new Vec3(up.x, up.y, up.z), pose, true, jade, null, 0,
                false, body.ascended(), lightCoords, shader, distance, body.severed(), false, Vec3.ZERO, offering, null, 0, 0, 0, null);
    }

    private static final net.minecraft.resources.Identifier STORM = net.minecraft.resources.Identifier.fromNamespaceAndPath(Jixue.MOD_ID, "textures/entity/storm_eye.png");

    // All observers share a fixed court centre. Only the ultimate draws the eye to its strike point.
    private static void sky(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        if (q.worldPos == null || q.cloudOffset == null || !q.engaged && q.fade == 0)
            return;
        Vec3 offset = q.cloudOffset;
        double power = BossAtmosphere.stormCover() * (1 - q.fade);
        if (power < .02 || offset.lengthSqr() > 75 * 75)
            return;
        var sky = StormBanks.Sky.at(q.worldTime, q.move == Move.ECLIPSE, q.time);
        double eclipse = sky.storm();
        Vec3 eye = offset.lerp(q.anchor, eclipse);
        poses.pushPose();
        poses.translate(eye.x, eye.y, eye.z);
        StormClouds.submit(q, poses, collector, power, sky);
        poses.translate(0, 53, 0);
        poses.rotate(new Quaternionf().rotationY((float) (q.age * .0033)));
        int tint = VoxelDraw.packArgb(VoxelDraw.shadeRgb(q.tier == 3 ? 0x8774ae : 0x8eacc9,
                (float) (1 - .36 * eclipse)), power * .88);
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(STORM), (m, out) ->
                VoxelDraw.texFace(m, out, q.lightCoords, -83, 0, -83, 83, 0, -83, 83, 0, 83, -83, 0, 83,
                        tint, tint, 0, -1, 0));
        poses.popPose();
    }

    static void submit(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        if (q.offering != null && q.offering.hand == null && q.fade == 0 && q.camDistSq > 42. * 42.)
            return;
        sky(q, poses, collector);
        if (q.fall != null && !q.fall.impacts.isEmpty()) {
            var hits = q.fall.impacts;
            if (q.fade * Presentation.DEATH_TICKS < hits.getLast().tick() + 21)
                collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(StormClouds.SNOW),
                        (matrix, vertices) -> new FrostArt(q, matrix, vertices).landing(q.fall));
        }
        var strokes = BossAtmosphere.strokes();
        collector.submitCustomGeometry(poses, RenderTypes.lightning(),
                (matrix, vertices) -> new FrostArt(q, matrix, vertices).court(strokes));
        if (q.move != null && !q.marks.isEmpty()) {
            poses.pushPose();
            if (q.aimYaw != 0)
                poses.rotate(new Quaternionf().rotationY((float) -q.aimYaw));
            EclipseIce.submit(q, poses, collector);
            if (FrostFloor.visible(q.move, q.time))
                collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(StormClouds.SNOW),
                        (matrix, vertices) -> FrostFloor.frostMarks(q, matrix, vertices));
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

    // Two broken pressure fronts follow the actual dive, including the bank
    // back across the first lane. The return yaw is not the original aim.
    private void diveWake(Vec3 body, double fade) {
        Vec3 forward = q.headFwd.yRot((float) q.aimYaw);
        if (forward.lengthSqr() < .001)
            forward = Z;
        Vec3 base = body.add(0, 1.3, 0);
        shockRing3D(base.subtract(forward.scale(1.3)), forward, 1.54, .14, 8, WHITE, .66 * fade);
        if (!farLod)
            shockRing3D(base.subtract(forward.scale(3.5)), forward, 2.05, .11, 8, CYAN, .42 * fade);
    }

    static double hailPulse(double clock) {
        return clock < 1 ? clock : clock - Battle.HAIL_REPEAT;
    }

    static double hailHeight(double clock, int tier, boolean ascended) {
        double duration = clock < 1 ? min(Presentation.warningLead(Move.HAIL), Battle.windupTicks(Move.HAIL, tier, ascended))
                : Battle.HAIL_REPEAT - 1;
        double fall = sat(1 + hailPulse(clock) / (duration * .62));
        return 14.7 * (1 - fall * fall);
    }

    static double hailBurst(double t) {
        return t < 0 ? 0 : easeOut((t + .5) / 2.5) * smooth((10 - t) / 6);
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
            if (Battle.cutRay(q.cut, i))
                continue;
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
        link = clamp(link, 0., Flight.LINKS - 1.);
        int lo = min((int) link, Flight.LINKS - 2);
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
        if (q.engaged && !q.duel) {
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
        if (!q.duel && (q.tier == 3 || (q.engaged && (q.tier >= 2 || q.ascended)))) {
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
        boolean stalkWake = q.engaged && !q.duel && (q.tier >= 2 || q.ascended) && !fastMove;
        if (!farLod && q.camDistSq > 25 && (fastMove || stalkWake)) {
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

    // The last breath leaves the forehead seal, then rises through the clearing sky.
    // The thin alternating shards stay legible against snow as well as dark stone.
    private void lastBreath(double t) {
        double glow = smooth((t - .06) / .16) * smooth((.82 - t) / .14);
        if (glow <= 0)
            return;
        Vec3 seal = anchor(Flight.HEAD, Flight.SEAL);
        double rise = smooth((t - .24) / .50);
        Vec3 pearl = seal.add(0, .23 + 3.8 * rise, 0);
        double beat = .8 + .2 * sin(t * 37);
        spinningCube(pearl, (.17 + .15 * rise) * glow, age * .033, PI * .25, GOLD, glow);
        starFlare(pearl, X, Y, .82 * beat * glow, .065, WHITE, .72 * glow);
        int count = leanShaders || farLod ? 8 : 15;
        for (int i = 0; i < count; i++) {
            double u = (t * 2.9 + i / (double) count) % 1;
            double a = i * 2.4 + u * 2.3;
            Vec3 p = radial(pearl, a, (.55 + 2.7 * u) * sin(PI * u), 6 * u * u);
            double k = sin(PI * u) * glow;
            int color = (i & 1) == 0 ? 0xffb443 : 0x5cc6c4;
            spinningCube(p, .115 * k, a, age * .04, color, k);
            voxelBar(p, p.add(0, -.72 * u, 0), .046, color, k, 0);
        }
    }

    // The snow leaves stationary contact patches, even while the neck is still
    // sliding. Two lateral fans carry the impulse away from the local tangent.
    private void landing(Fall fall) {
        double tick = q.fade * Presentation.DEATH_TICKS;
        for (Flight.Touchdown hit : fall.impacts) {
            double elapsed = tick - hit.tick();
            if (elapsed < 0 || elapsed > 21)
                continue;
            Vec3 root = hit.ground().subtract(fall.origin);
            Vec3 side = hit.side(), tangent = new Vec3(-side.z, 0, side.x);
            double force = (hit.link() == 0 ? 1.24 : 1) * (1 - .44 * hit.link() / Flight.LINKS);
            int count = farLod || leanShaders ? 6 : 11;
            for (int sign = -1; sign <= 1; sign += 2) {
                double roll = elapsed / 14;
                if (roll < 1) {
                    Vec3 lip = root.add(side.scale(sign * (hit.radius() + 6.5 * force * easeOut(roll))));
                    double a = sin(PI * roll);
                    for (int j = -2; j <= 2; j++) {
                        Vec3 p = lip.add(tangent.scale(j * 1.07)).add(side.scale(-sign * .23 * j * j));
                        float height = (float) (.15 + (1.34 - abs(j) * .4) * force * a);
                        VoxelDraw.texturedBox(pose, out, q.lightCoords, (float) p.x, (float) p.y + .045f,
                                (float) p.z, (float) side.x * sign, (float) side.z * sign, 1.26f,
                                height, height * .64f, argb(0x5389ac, a * .93), argb(0xd0f6ff, a * .76), false);
                    }
                }
                for (int i = 0; i < count; i++) {
                    int seed = hit.link() * 41 + i * 17 + sign * 13 + 41;
                    double t = (elapsed - seed % 3) / (12 + seed % 8);
                    if (t <= 0 || t >= 1)
                        continue;
                    double h = (1.35 + (seed % 11) * .31) * force;
                    double speed = (3.2 + seed % 6) * force;
                    Vec3 p = root.add(side.scale(sign * (hit.radius() + speed * t)))
                            .add(tangent.scale(((i + .5) / count - .5) * (3.2 + 5.8 * t)))
                            .add(0, .18 + h * 4 * t * (1 - t), 0);
                    double alpha = smooth((1 - t) * 3.5);
                    double spin = seed + t * 5;
                    float w = (float) ((.21 + (seed % 5) * .085) * alpha);
                    VoxelDraw.texturedBox(pose, out, q.lightCoords, (float) p.x, (float) p.y, (float) p.z,
                            (float) sin(spin), (float) cos(spin), w, w * (i % 3 == 0 ? 1.85f : 1.08f), w * .4f,
                            argb(i % 3 == 0 ? 0x437ba6 : 0x80b2d0, alpha), argb(WHITE, alpha), true);
                }
            }
        }
    }

    // A loose train of gilded snow peels away where the actual joints disappear.
    private void farewell() {
        double t = q.fade;
        if (q.rig == null)
            return;
        lastBreath(t);
        if (t < .20)
            return;
        int n = leanShaders || farLod ? 28 : 54;
        for (int i = 0; i < n; i++) {
            double u = (i + .5) / n;
            double drift = (t - .20 - .5 * u) / .26;
            if (drift <= 0 || drift >= 1)
                continue;
            Vec3 link = dorsalPoint((Flight.LINKS - 1.01) * (1 - u));
            double a = i * 2.40 + drift * 2.8, k = sin(PI * drift);
            double h = drift * drift * (10 + 1.8 * (i % 7));
            Vec3 p = radial(link, a, 1.2 + drift * (2 + i % 4), h);
            int color = i % 3 == 0 ? WHITE : i % 3 == 1 ? GOLD : 0x60ced7;
            spinningCube(p, (.10 + .04 * (i % 4)) * k, age * .06 + a, i, color, k);
            voxelBar(p, p.add(0, -(.4 + 2.1 * drift), 0), .052, color, .75 * k, 0);
            if (drift < .44)
                voxelBar(link, p, .086, GOLD, k * .72, .12);
        }
        double rise = smooth((t - .65) / .15), fade = smooth((1 - t) / .2);
        if (rise <= 0)
            return;
        Vec3 point = q.headOrigin;
        beaconBeam(point, point.add(0, 52 * rise, 0), (.18 + .45 * rise) * fade, GOLD, rise * fade);
        for (int i = 0; i < 3; i++) {
            double u = sat((t - .69 - i * .035) / .22);
            if (u > 0 && u < 1)
                shockRing3D(point.add(0, 1.6 + u * (8 + 4 * i), 0), Y, 2 + 12 * easeOut(u),
                        .12, 18, i == 1 ? WHITE : GOLD, sin(u * PI) * .72);
        }
    }

    // A short free end curls back into the hand after the server commits the
    // reward. Stop it before the near plane, including in first person.
    private void recoil(Offering o) {
        double t = o.recoil;
        if (t >= 1)
            return;
        Vec3 along = o.hand.subtract(o.knot).normalize();
        Vec3 side = Y.cross(along).normalize();
        double strength = 1 - t;
        Vec3 tip = o.knot.lerp(o.hand, t).add(0, 1.25 * sin(PI * t), 0);
        Vec3 prev = tip;
        for (int i = 1; i <= 14; i++) {
            double u = i / 14., angle = TAU * (1.55 * u + 1.12 * t);
            double r = .53 * sin(PI * u) * sin(PI * t);
            Vec3 p = tip.lerp(o.hand, u).add(side.scale(r * cos(angle))).add(0, r * sin(angle), 0);
            voxelBar(prev, p, (.05 - .03 * u) * strength, GOLD, strength, strength);
            prev = p;
        }
        spinningCube(tip, .14 * strength, age, t * 8, WHITE, strength);
        shockRing3D(o.knot, along, .18 + 2.2 * easeOut(t), .09 * strength, 14, GOLD, strength);
        starFlare(o.knot, side, Y, 1.7 * strength, .06, WHITE, strength * strength);
    }

    // Follow the saved bends. The last segment leaves the neck and straightens as the player backs away.
    private void sinew(Offering o) {
        Vec3 knot = o.knot;
        double pulse = .5 + .5 * sin(age * .12);
        if (o.hand == null) {
            spinningCube(knot, .14 + .025 * pulse, age * .046, PI / 4, GOLD, .9);
            shockRing3D(knot, Y, .38 + pulse * .07, .043, 8, GOLD, .63);
            for (int i = 0; i < 3; i++) {
                double lift = (age * .016 + i / 3.) % 1;
                Vec3 p = radial(knot, age * .05 + i * 2.1, .16, lift * 2.1);
                voxelBar(p, p.add(0, -.38, 0), .032, WHITE, sin(PI * lift) * .8, 0);
            }
            return;
        }
        double pull = abs(o.pull);
        boolean bow = o.pull < 0;
        int color = bow ? CYAN : GOLD;
        int steps = leanShaders || farLod ? 19 : 32;
        Vec3 prev = knot;
        // Gold is pulled from the tail back to the neck. The cyan farewell
        // travels in the opposite direction and never reaches the hand.
        double front = bow ? pull : 1 - pull;
        double span = Flight.LINKS - 1. - o.neck;
        for (int i = 1; i <= steps; i++) {
            double u = (i - 1.) / (steps - 1), link = o.neck + u * span;
            double crest = smooth(1 - abs(u - front) / .15);
            double lift = .16 + crest * (bow ? 1.2 : .88);
            Vec3 point = dorsalPoint(link).add(0, Flight.WORLD_RAD[(int) link] * q.bodyScale() + lift, 0);
            double wave = .5 + .5 * cos(3 * TAU * u + (bow ? -1 : 1) * age * .43);
            double weight = .14 + .22 * wave + .62 * crest;
            voxelBar(prev, point, .043 + crest * .047, color, weight, weight);
            if (crest > .32 || wave > .94)
                spinningCube(point, .077 + .115 * crest, age * .08, i, WHITE, weight);
            if (crest > .5)
                voxelBar(point, point.add(0, .6 + 1.6 * crest, 0), .069, color, .81, 0);
            prev = point;
        }
        if (bow) {
            shockRing3D(knot.add(0, pull * 3, 0), Y, .4 + 2 * pull, .08, 16, CYAN, .72);
            return;
        }
        prev = knot;
        Vec3 lateral = Y.cross(o.hand.subtract(knot)).normalize();
        double knotPulse = smooth(1 - abs(pull - .33) / .075) + smooth(1 - abs(pull - .66) / .075);
        spinningCube(knot, .13 + .11 * knotPulse, age * .08, PI / 4, GOLD, .98);
        if (knotPulse > 0)
            shockRing3D(knot, o.hand.subtract(knot).normalize(), .38 + .45 * knotPulse, .058, 12, GOLD, knotPulse);
        for (int i = 1; i <= 16; i++) {
            double u = i / 16., slack = sin(PI * u) * (1 - pull);
            Vec3 point = knot.lerp(o.hand, u).add(0, -.61 * slack, 0)
                    .add(lateral.scale((.26 * slack + .11 * knotPulse * sin(PI * u)) * sin(age * .54 - TAU * u)));
            double bead = smooth(1 - abs(u - (.97 * ((pull * 3) % 1))) / .15);
            voxelBar(prev, point, .033 - .013 * u + .014 * bead, bead > .7 ? WHITE : GOLD, .95, .95);
            if (bead > .52 && i < 15)
                spinningCube(point, (.108 - .06 * u) * bead, age * .14, PI / 4, WHITE, .92);
            prev = point;
        }
    }

    /** Windup voxel halo and blocky roar bursts. */
    private void splitCloud() {
        double t = StormBanks.burstAge(q.clouds, q.worldTime);
        if (t >= 13 || q.cloudOffset == null || q.duel)
            return;
        int tile = StormBanks.tile(q.clouds), arm = tile / StormBanks.STEPS, index = tile % StormBanks.STEPS;
        var sky = StormBanks.Sky.at(q.worldTime, q.move == Move.ECLIPSE, clock);
        Vec3 center = q.cloudOffset.lerp(q.anchor, sky.storm());
        Vec3 at = center.add(sky.block(arm, index).base());
        double flash = smooth(1 - t / 9.);
        forkedBolt(at, q.headOrigin, .32, CYAN, .95 * flash, 10, arm);
        stepBolt(at, q.headOrigin, .12, WHITE, flash, 10, arm);
        for (int j = 0; j < StormBanks.STEPS; j++) {
            double dt = t - abs(j - index) * .9;
            if (dt < 0 || dt > 5)
                continue;
            var b = sky.block(arm, j);
            Vec3 end = center.add(b.base()).add(0, -.18, 0);
            if (j != index) {
                var previous = sky.block(arm, j + Integer.signum(index - j));
                stepBolt(center.add(previous.base()), end, .19, CYAN, 1 - dt / 5, 4, j);
            }
            Vec3 v = new Vec3(b.dz(), 0, -b.dx()).scale(b.width() * .43);
            stepBolt(end.subtract(v), end.add(v), .14, WHITE, 1 - dt / 5, 6, j);
        }
    }

    static double boltClearance(double distance) {
        return smooth((distance - .8) / 3.4);
    }

    private void discharge(BossAtmosphere.Stroke strike) {
        double t = (q.worldTime - strike.time()) / BossAtmosphere.STROKE_TICKS;
        if (t < 0 || t >= 1)
            return;
        Vec3 at = strike.point().subtract(q.worldPos);
        double angle = strike.point().x * 2.41 + strike.point().z * .81;
        double strength = smooth(1 - t);
        Vec3 bend = radial(at, angle, 1.5, 13);
        Vec3 source = radial(at, angle + 1.9, 4, 34);
        // Abort the bright core before the camera enters it. Keep the high
        // fork and ground splash visible to the player under the bolt.
        Vec3 viewer = q.eyeFromMark.add(q.anchor).yRot((float) -q.aimYaw);
        double distance = at.subtract(viewer).horizontalDistance();
        double clear = boltClearance(distance);
        double width = (.085 + .095 * strength) * (leanShaders ? .8 : 1.);
        int tint = q.tier == 3 ? LILAC : CYAN;
        forkedBolt(source, bend, width, tint, .8 * strength, 9, angle);
        stepBolt(bend, at.lerp(bend, .29 * (1 - clear)), width * 1.25, tint, strength, 7, angle + 4);
        if (clear > .01)
            shockRing3D(at.add(0, .18, 0), Y, .48 + 1.95 * easeOut(t), .07, 12, GOLD, clear * strength);
    }

    void court(List<BossAtmosphere.Stroke> strokes) {
        if (q.fade > 0) {
            if (q.fall != null) {
                if (q.fall.persists) {
                    lastBreath(q.fade);
                    // The last light leaves the crown. Only a player choice
                    // can start the later, tail-first dissolution.
                    double rise = smooth((q.fade - .63) / .14);
                    double beam = rise * smooth((.94 - q.fade) / .16);
                    if (beam > 0) {
                        Vec3 crown = anchor(Flight.HEAD, Flight.SEAL).add(0, 3.5, 0);
                        beaconBeam(crown, crown.add(0, 42 * rise, 0), .27 * beam, GOLD, .84 * beam);
                        shockRing3D(crown.add(0, 5 * rise, 0), Y, 1 + 8 * rise, .105, 22, WHITE, .73 * beam);
                    }
                    return;
                }
            } else if (q.offering != null && q.offering.hand != null && q.offering.pull > 0) {
                recoil(q.offering);
            }
            farewell();
            return;
        }
        if (q.offering != null) {
            sinew(q.offering);
            return;
        }
        double env = windupHaloAlpha(q.move, clock, q.tier, q.ascended);
        crown(env);
        bodyPresence();
        if (q.worldPos != null) {
            for (var strike : strokes)
                discharge(strike);
            impactEvents();
            splitCloud();
        }
        if (q.move == Move.ECLIPSE)
            stormPearl();
        else if (q.move == Move.FROST && clock < 0 && env > .005) {
            Vec3 front = q.headFwd.normalize(), side = q.headUp.cross(front).normalize();
            Vec3 mouth = mouth();
            for (int k = 0; k < (farLod ? 6 : 12); k++) {
                double u = (age * .093 + k * .618) % 1, a = k * 2.4;
                double radius = (1 - u) * 2.4;
                Vec3 p = mouth.add(front.scale(radius * .65)).add(side.scale(cos(a) * radius))
                        .add(q.headUp.scale(sin(a) * radius));
                double w = .044 + .057 * u;
                voxelBox(p, w, w, w, light, sin(PI * u) * env * .63);
            }
        } else if (q.move != Move.FROST && q.move != Move.HAIL && env > .005) {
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
        if (q.flash > 0) {
            double z = 1 - (q.flash % 17) / 17;
            Vec3 point = q.headOrigin;
            for (int i = 0; i < 12; i++) {
                Vec3 v = dir(TAU * i / 12).add(0, .65 * sin(i * 1.9), 0).normalize();
                Vec3 cPos = point.add(v.scale((1.6 + z * 4.4) * q.headSize()));
                spinningCube(cPos, (0.24 * (1 - 0.5 * z)) * q.headSize(), age * 0.2 + i, i,
                        i % 2 == 0 ? accent : WHITE, 1 - z);
            }
        }
    }

    // The second pass can cross a crater after the first charge. Keep the
    // shoulder marks above a one-block lip without tracing terrain per frame.
    private void lane(Vec3 c, Vec3 forward, double width, double len) {
        if (len < .5)
            return;
        Vec3 right = new Vec3(forward.z, 0, -forward.x);
        Vec3 viewer = q.eyeFromMark.add(q.anchor);
        int pairs = Math.clamp((int) (len / 4.5), 2, farLod ? 3 : leanShaders ? 5 : 6);
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 a = c.add(right.scale(sign * (width - .08))).add(0, .04, 0);
            voxelBar(a, a.add(forward.scale(len)), .055, light, .52, .67);
            for (int i = 0; i < pairs; i++) {
                double d = len * (i + .5) / pairs;
                Vec3 post = a.add(forward.scale(d));
                Vec3 tip = post.add(0, 1.26, 0);
                double clear = smooth((tip.distanceTo(viewer) - 1.15) / 1.45);
                if (clear < .02)
                    continue;
                double chase = .5 + .5 * cos(TAU * (d / len - age * .057));
                double power = clear * (.4 + .45 * chase);
                voxelBar(post, tip, .053, light, .11 * clear, .48 * power);
                voxelBoxOriented(tip, right, Y, forward, .072, .092, .17, WHITE, power);
                Vec3 back = tip.subtract(forward.scale(.27));
                for (int step = -1; step <= 1; step += 2)
                    voxelBoxOriented(back.add(0, step * .16, 0), right, Y, forward,
                            .065, .083, .13, q.move == Move.LANCE && clock > 0 ? GOLD : CYAN, power);
            }
        }
        int count = Math.clamp((int) (len / 4), 2, farLod ? 4 : 8);
        for (int i = 0; i < count; i++) {
            double d = (age * .42 + len * i / count) % len;
            Vec3 p = c.add(forward.scale(d)).add(0, .07, 0);
            double alpha = .86 * sin(PI * d / len);
            voxelBoxOriented(p, right, Y, forward, .29, .04, .13, WHITE, alpha);
            if (d > .38 && !farLod)
                for (int s = -1; s <= 1; s += 2)
                    voxelBoxOriented(p.add(right.scale(.49 * s)).subtract(forward.scale(.26)),
                            right, Y, forward, .22, .04, .13, accent, alpha);
        }
    }

    private void thunderMark(Vec3 pos, double pulse) {
        double r = Battle.THUNDER_RADIUS;
        double charge = smooth(1 + pulse / 12);
        double flash = pulse < 0 ? 0 : 1 - smooth(pulse);
        FrostFloor floor = new FrostFloor(pose, out, pos, opacity, coarseFloor);
        floor.rim(r, GOLD, .23 + .34 * flash);
        for (int i = 0; i < 4; i++) {
            double a = i * PI / 2;
            Vec3 tip = radial(pos, a, r - .3, .08);
            if (pulse < 0) {
                // Four broken conductors close on the contact point. No moving perimeter.
                double d = .27 + (r - .83) * (1 - charge);
                voxelBar(tip, radial(pos, a, d, .08), .075, GOLD, .28, .86);
                voxelBox(radial(pos, a, d, .1), .12, .10, .12, WHITE, .91);
            } else {
                stepBolt(pos.add(0, .17, 0), tip, .1, WHITE, flash, 3, i * 9);
            }
        }
        cloudburst(pos, pulse);
    }

    private void star(Vec3 c) {
        if (!FrostFloor.visible(Move.STAR, clock))
            return;
        boolean second = Presentation.nextBloom(Move.STAR, clock);
        double beat = second ? clock - Battle.SECOND_BLOOM : clock;
        double level = smooth((4 - beat) / 4) * smooth((beat + Presentation.warningLead(Move.STAR) + 1) / 3);
        for (int i = 0; i < 6; i++) {
            Vec3 ray = dir(Battle.ray(i, second));
            Vec3 side = new Vec3(ray.z, 0, -ray.x);
            Vec3 tip = c.add(ray.scale(Battle.STAR_REACH));
            if (beat < 0) {
                // Segmented fuses run from the six tips into the common hub.
                double head = 1.6 + 14.6 * (1 - smooth(1 + beat / Presentation.warningLead(Move.STAR)));
                for (int j = 0; j < 5; j++) {
                    double d = 2.8 + j * 3.35;
                    voxelBoxOriented(c.add(ray.scale(d)).add(0, .05, 0), side, Y, ray,
                            .10, .04, 1.13, second ? GOLD : CYAN, level * (d >= head ? .35 : .68));
                }
                voxelBoxOriented(c.add(ray.scale(head)).add(0, .10, 0), side, Y, ray,
                        .53, .09, .23, WHITE, .89 * level);
            } else {
                Vec3 root = c.add(ray.scale(.45)).add(0, .23, 0);
                stepBolt(root, tip.add(0, .23, 0), .14, second ? GOLD : CYAN, .94 * level, 7, 34 + i);
                if (!farLod)
                    for (int k = 0; k < 4; k++) {
                        double h = (.26 + .3 * sin(k * 3.7 + i) + beat * .46) * level;
                        Vec3 p = c.add(ray.scale(3 + k * 3.8 + beat * .52));
                        voxelBoxOriented(p.add(0, h + .14, 0), side, Y, ray,
                                .11, .13, .38, WHITE, .75 * level);
                    }
            }
        }
    }

    private void bloom(Vec3 c, boolean ring) {
        boolean outer = ring || Presentation.nextBloom(Move.PETAL, clock);
        double beat = ring ? (clock < 5 ? clock : clock - 10) : outer ? clock - Battle.SECOND_BLOOM : clock;
        if (beat >= 5)
            return;
        double inner = !outer ? 0 : ring ? Battle.RING_INNER : Battle.INNER;
        double end = ring ? Battle.RING_OUTER : outer ? Battle.OUTER : Battle.INNER;
        double flash = beat < 0 ? 0 : smooth(1 - beat / 5);
        double alpha = beat < 0 ? .26 : .48 * flash;
        FrostFloor floor = new FrostFloor(pose, out, c, opacity, coarseFloor);
        if (outer)
            floor.rim(inner, light, alpha);
        floor.rim(end, light, alpha);
        // Set into the danger side of each boundary. Leave the escape paths clear.
        int n = ring ? 12 : 8;
        for (int i = 0; i < n; i++) {
            double a = i * TAU / n;
            Vec3 axis = dir(a);
            Vec3 side = new Vec3(axis.z, 0, -axis.x);
            if (beat < 0) {
                double close = smooth(1 + beat / (ring && clock >= 5 ? 5 : Presentation.warningLead(q.move)));
                double r = outer ? end - 1 - close * (end - inner - 2) : .6 + close * (end - 1.1);
                voxelBoxOriented(radial(c, a, r, .09), side, Y, axis, .4, .06, .16, WHITE, .62);
                voxelBoxOriented(radial(c, a, r + (outer ? .47 : -.47), .065), side, Y, axis,
                        .19, .05, .11, accent, .72);
            } else if (flash > .02) {
                double r = outer ? inner + 1 : .35;
                stepBolt(radial(c, a, r, .12), radial(c, a, end - .36, .29), .09, light, flash, 3, i);
            }
        }
    }

    private void sweep(Vec3 c, double progress) {
        if (clock >= 6)
            return;
        if (clock < 0) {
            double r = 14.6 - 10.9 * progress;
            new FrostFloor(pose, out, c, opacity, coarseFloor).sector(r - .32, r, Battle.SWEEP, light, .56, false);
            return;
        }
        double fade = smooth(1 - clock / 6);
        for (int i = 0; i < 13; i++) {
            double a = Battle.SWEEP * (2 * i / 13. - 1);
            double b = Battle.SWEEP * (2 * (i + 1) / 13. - 1);
            double r = 11 + clock * .6;
            voxelBar(radial(c, a, r, .27), radial(c, b, r, .27), .14, light, fade, fade);
            if (!farLod)
                voxelBar(radial(c, a, r - 4.6, .15), radial(c, b, r - 4.6, .15), .075, WHITE, fade * .63, fade);
        }
    }

    private Vec3 mouth() {
        if (q.rig != null) {
            var p = Flight.breathOrigin(q.rig);
            return new Vec3(p.x + q.ox, p.y + q.oy + Flight.RENDER_Y_OFFSET * q.bodyScale(), p.z + q.oz);
        }
        double size = Flight.HEAD_SIZE * q.bodyScale() * Flight.HEAD_FACTOR;
        return q.headOrigin.add(q.headFwd.scale(1.92 * size)).subtract(q.headUp.scale(.48 * size));
    }

    private void breath(Vec3 ground, double progress) {
        FrostFloor floor = new FrostFloor(pose, out, ground, opacity, coarseFloor);
        double half = toRadians(Battle.FROST_EDGE);
        double from = Battle.FROST_INNER, end = Battle.FROST_REACH;
        floor.sector(from, end, half, light, clock < 0 ? .20 : .08, true);
        if (clock < 0) {
            double start = from + (end - from) * progress;
            floor.sector(max(from, start - .45), start, half, light, .62, false);
            return;
        }
        if (clock >= Move.FROST.duration())
            return;
        double angle = Battle.breathAngle(clock);
        Vec3 muzzle = mouth().yRot((float) q.aimYaw);
        Vec3 tip = radial(ground, angle, end - .5, .62);
        Vec3 side = new Vec3(cos(angle), 0, -sin(angle));
        Vec3 viewer = q.eyeFromMark.add(q.anchor);
        // Stagger short square streaks from the jaw into the fan. Leave gaps
        // in the outer spray and attenuate fragments crossing the camera.
        int count = farLod ? 12 : leanShaders ? 22 : 30;
        double power = smooth((clock + 1) / 3) * smooth((19 - clock) / 3);
        for (int i = 0; i < count; i++) {
            double u = (clock * .17 + i * .618034) % 1;
            double back = max(0, u - (i % 3 == 0 ? .18 : .085));
            double lateral = sin(2.4 * i) * (i % 3 == 0 ? .55 : 1.75);
            double lift = cos(4.1 * i) * .56;
            Vec3 a = streamPoint(muzzle, tip, side, back, lateral, lift);
            Vec3 b = streamPoint(muzzle, tip, side, u, lateral, lift);
            double clear = smooth((min(a.distanceTo(viewer), b.distanceTo(viewer)) - 1.4) / 2.6);
            double alpha = power * clear * (.25 + .21 * sin(PI * u));
            voxelBar(a, b, .115 + .13 * u, i % 3 == 0 ? WHITE : 0x4acde9, alpha * .43, alpha);
            if (i % 2 == 1 && clear > .35) {
                double w = .055 + .145 * u;
                voxelBox(b, w, w, w, i % 3 == 0 ? light : CYAN, alpha * .75);
            }
        }
    }

    private static Vec3 streamPoint(Vec3 mouth, Vec3 tip, Vec3 side, double u, double lateral, double lift) {
        double spread = u * (.32 + u);
        return mouth.lerp(tip, u).add(side.scale(lateral * spread)).add(0, u * (lift - 1.8 * (1 - u)), 0);
    }

    void drawMove() {
        Move m = q.move;
        // The cast is retained for 14 recovery ticks. Debris can settle then,
        // but extending the wave or a bite lane would advertise a phantom hit.
        if (m != Move.ECLIPSE && clock >= m.duration())
            return;
        int wind = Battle.windupTicks(m, q.tier, q.ascended);
        double progress = sat(1 + clock / (m == Move.ECLIPSE ? wind : min(wind, Presentation.warningLead(m))));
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
        switch (m) {
        case DASH -> {
            if (!hit)
                lane(ground, Z, Battle.rushWidth(m, q.bodyScale()), mark.horizontalDistance());
            else {
                double fade = smooth((m.duration() - clock) / 4);
                diveWake(body, fade);
                // Only the second beat discharges along the entire corridor.
                if (clock >= 10)
                    stepBolt(ground.add(0, .2, 0), new Vec3(mark.x, ground.y + .2, mark.z),
                            .14, CYAN, .94 * fade, 7, 77);
            }
        }
        case FROST -> breath(ground, progress);
        case TAIL -> sweep(ground, progress);
        case RING -> bloom(ground, true);
        case HAIL -> {
            double pulse = hailPulse(clock);
            for (Vec3 p : q.marks) {
                Vec3 pos = ground.add(p);
                FrostFloor floor = new FrostFloor(pose, out, pos, opacity, coarseFloor);
                double radius = Battle.HAIL_RADIUS;
                if (pulse < 0) {
                    double lock = smooth(1 + pulse / 9);
                    floor.rim(radius, light, .08 + .07 * lock);
                    // Only the inset fragments close. The damage boundary stays put.
                    for (int k = 0; k < 4; k++) {
                        double a = k * PI / 2;
                        Vec3 p1 = radial(pos, a, .42 + (radius - .62) * (1 - lock), .05);
                        voxelBox(p1, .15 + .28 * abs(cos(a)), .045, .15 + .28 * abs(sin(a)), WHITE, .64);
                    }
                }
                double dt = clock < Battle.HAIL_REPEAT ? clock : clock - Battle.HAIL_REPEAT;
                if (dt >= 0 && dt < 4)
                    floor.rim(.32 + (radius - .32) * easeOut(dt / 4), WHITE, .92 * (1 - dt / 4));
            }
        }
        case THUNDER -> thunderMark(mark, Presentation.thunderBeat(clock));
        case LANCE -> {
            Vec3 off = mark.subtract(ground);
            double len = max(4.0, off.horizontalDistance());
            Vec3 dir1 = off.horizontalDistanceSqr() > 1e-4 ? new Vec3(off.x, 0, off.z).normalize() : Z;
            if (!hit)
                lane(ground, dir1, Battle.rushWidth(m, q.bodyScale()), len);
            else {
                if (clock < 14 || clock >= Battle.RETURN_BITE)
                    diveWake(body, smooth(((clock < 14 ? 14 : m.duration()) - clock) / 4));
                boolean route = q.marks.size() == 4;
                if (route) {
                    Vec3 start = q.marks.get(2).horizontal();
                    Vec3 path = q.marks.get(3).horizontal().subtract(start);
                    lane(ground.add(start), path.normalize(), Battle.rushWidth(m, q.bodyScale()), path.length());
                }
                if (clock >= 5) {
                    int count = route ? 2 : q.marks.size();
                    for (int idx = 0; idx < count; idx++) {
                        Vec3 pos = ground.add(q.marks.get(idx));
                        double wakeAge = clock - Battle.lanceWakeTick(idx);
                        if (wakeAge >= 12.)
                            continue;
                        if (wakeAge < 0) {
                            FrostFloor floor = new FrostFloor(pose, out, pos, opacity, coarseFloor);
                            floor.rim(2.55, light, .78);
                            floor.rim(.4 + 1.7 * sat(-wakeAge / 12), accent, .68);
                        } else if (wakeAge < 5)
                            stepBolt(pos, pos.add(0, 4, 0), .12, WHITE, smooth(1 - wakeAge / 5), 4, idx * 5.2);
                    }
                }
            }
        }
        case STAR -> star(ground);
        case WAVE -> waves(ground, clock);
        case PETAL -> bloom(mark, false);
        }
    }

    // A slit of daylight in the storm closes just before impact. Both lids track the fixed dive target.
    private void skyEye(Vec3 ground, Vec3 target) {
        double cloud = EclipseIce.eyeFade(clock);
        if (cloud <= 0)
            return;
        Vec3 c = ground.add(0, Battle.EYE_HEIGHT - .85, 0);
        double half = EclipseIce.aperture(clock);
        // Glints travel along the bevels. Keep the central aiming area free.
        for (int sign = -1; sign <= 1; sign += 2) {
            for (int side = -1; side <= 1; side += 2) {
                double u = .28 + .65 * (.5 + .5 * cos((clock + 7 * sign) * .08));
                double arch = 1 - u * u;
                Vec3 tip = ground.add(20 * u * side, 40.1 - 1.8 * arch, sign * half * arch * (.8 + arch * .2));
                double glint = cloud * smooth((half - 2) / 5);
                starFlare(tip, X, Z, .7 + .38 * arch, .068, GOLD, .82 * glint);
            }
        }
        var sky = StormBanks.Sky.at(q.worldTime, true, clock);
        Vec3 center = q.cloudOffset == null ? ground : q.cloudOffset.lerp(q.anchor, sky.storm());
        if (clock >= Battle.OPEN_EYE && clock < Battle.CLOSE_EYE) {
            // The six separated gilt arcs are a live indicator of the remaining channels.
            for (int k = 0; k < 6; k++) {
                if (Battle.cutRay(q.cut, k))
                    continue;
                double angle = Battle.ray(k, false);
                double pulse = .68 + .2 * cos(clock * .21 + k * 2.1);
                double radius = 3.42 + .14 * pulse;
                Vec3 p = radial(c, angle - .405, radius, 0);
                for (int j = 1; j <= 4; j++) {
                    Vec3 n = radial(c, angle - .405 + j * .2025, radius, 0);
                    voxelBar(p, n, .082, GOLD, pulse, pulse);
                    p = n;
                }
                Vec3 tip = radial(c, angle, 4.48, 0);
                quad(radial(c, angle, 3.31, 0), radial(c, angle-.085, 3.93, 0),
                        tip, radial(c, angle+.085, 3.93, 0), GOLD, .98, .48);
            }
        }
        // Each filament starts on the underside of its moving bank. Severed
        // spokes disappear in pairs, even before the floor has lit up.
        double hush = 1 - smooth((clock - 24) / 4) * smooth((37 - clock) / 3);
        for (int arm = 0; arm < StormBanks.ARMS && clock < Battle.CLOSE_EYE; arm++) {
            int k = sky.spoke(arm);
            if (Battle.cutRay(q.cut, k) || StormBanks.missing(q.clouds, arm))
                continue;
            double a = Battle.ray(k, false);
            Vec3 from = radial(c, a, 4.5, 0);
            Vec3 to = center.add(sky.block(arm, 0).base());
            double flash = Presentation.leader(clock, k);
            if (flash > .01) {
                Vec3 eave = center.add(sky.block(arm, 3).base());
                forkedBolt(eave, to, .16, CYAN, flash, 7, k + 13);
                stepBolt(to, from, .15, GOLD, flash, 7, k + 59);
            }
            double travel = ((clock + 96) * .053 + k / 3.) % 1;
            Vec3 last = to;
            for (int j = 1; j <= 7; j++) {
                double u = j / 7., bend = sin(PI * u);
                Vec3 p = to.lerp(from, u).add(-cos(a) * bend * 1.55, -1.8 * bend, sin(a) * bend * 1.55);
                double crest = smooth(1 - abs(u - travel) * 4);
                double bright = cloud * hush * (.28 + .64 * crest);
                voxelBar(last, p, .056 + .067 * crest, crest > .4 ? WHITE : GOLD, bright, bright);
                last = p;
            }
        }
        // Six converging channels contract in one beat, then peel away from the descending head.
        if (clock >= 35 && clock < Battle.SLAM) {
            double u = (clock - 35) / (Battle.SLAM - 35);
            double strength = smooth(u * 4) * smooth((1 - u) * 3.5);
            for (int k = 0; k < 6; k++) {
                if (Battle.cutRay(q.cut, k))
                    continue;
                stepBolt(radial(c, k * PI / 3, 19 - 12 * u, -3),
                        q.headOrigin.add(0, 1 + 7 * u * u, 0), .20,
                        (k & 1) == 0 ? GOLD : CYAN, strength, leanShaders ? 5 : 9, k);
            }
        }
        double gust = Battle.gale(clock, 12) / .18 * Battle.channelPower(q.cut)
                * CombatMechanics.galeStrength(q.severed);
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
        var sky = StormBanks.Sky.at(q.worldTime, false, 0);
        Vec3 offset = q.cloudOffset == null ? null : q.cloudOffset.yRot((float) q.aimYaw);
        int branches = 0;
        for (int i = 0; i < StormBanks.ARMS && branches < 3; i++) {
            int arm = (i * 2 + i / 3 + (clock < 1 ? 0 : clock < 16 ? 2 : 4)) % StormBanks.ARMS;
            if (StormBanks.missing(q.clouds, arm))
                continue;
            Vec3 start = offset == null ? radial(pos, phase + TAU * i / 3, 16 + 4 * i, 39)
                    : offset.add(sky.block(arm, 1).base().yRot((float) q.aimYaw));
            branches++;
            Vec3 bend = radial(start.lerp(joint, .57), phase + 1 + TAU * i / 3, 4.5, 0);
            double a = .16 + .42 * charge + .4 * flash;
            stepBolt(start, bend, .14 + .18 * flash, LILAC, a, 5, i + 2);
            forkedBolt(bend, joint, .17 + .18 * flash, CYAN, a, 6, i + 6);
        }
        if (beat < 0) {
            double clear = boltClearance(pos.subtract(q.anchor).subtract(q.eyeFromMark).horizontalDistance());
            stepBolt(joint, pos.lerp(joint, .28 * (1 - clear)), .07 + .055 * charge, LILAC, .42 + .35 * charge, 9, 3.7);
            starFlare(joint, X, Z, 1.8 + charge * 3, .16, WHITE, charge * .7);
        }
    }

    private void eclipse(Vec3 ground, Vec3 target) {
        skyEye(ground, target);
        if (clock < -Presentation.warningLead(Move.ECLIPSE))
            return;
        FrostFloor iceFloor = new FrostFloor(pose, out, clock < 29 ? target : ground, opacity, coarseFloor);
        int frost = q.ascended ? 0xb580ff : q.jade ? 0x52e7cf : 0x7abaff;
        if (clock < 29) {
            boolean outer = clock > 4;
            double beat = outer ? clock - 24 : clock;
            double charge = outer ? sat((clock - 4) / 20.) : sat(1 + clock / Presentation.warningLead(Move.ECLIPSE));
            double inner = outer ? Battle.INNER : 0, radius = outer ? Battle.OUTER : Battle.INNER;
            iceFloor.band(inner, radius, frost, .21 + .21 * charge);
            iceFloor.rim(Battle.INNER, frost, .9);
            if (outer)
                iceFloor.rim(Battle.OUTER, frost, .87);
            double runner = outer ? Battle.OUTER - (Battle.OUTER - Battle.INNER) * charge : Battle.INNER * (1 - charge);
            if (beat < 0)
                iceFloor.rim(runner, WHITE, .67);
            else
                iceFloor.rim(inner + (radius - inner) * easeOut(beat / 5), WHITE, .98);
            fractures(iceFloor, target, inner, radius, charge, frost);
            return;
        }

        if (q.cut != 0) {
            iceFloor.shelter(q.cut);
            double a = smooth((clock - 29) / 5) * smooth((Battle.AFTERSHOCK + 3 - clock) / 5);
            for (int i = 0; i < 6; i++) {
                if (!Battle.cutRay(q.cut, i))
                    continue;
                // Paired low rails bound the real gap. Keep the lane itself clear.
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 edge = dir(Battle.ray(i, false) + side * atan(Battle.SAFE_SLOPE));
                    Vec3 start = ground.add(edge.scale(Battle.FAULT_START)).add(0, .12, 0);
                    Vec3 end = ground.add(edge.scale(Battle.SLAM_EDGE)).add(0, .12, 0);
                    iceFloor.vein(start, end, CYAN, .87 * a, false);
                    voxelBar(start, end, .045, CYAN, .85 * a, .46 * a);
                }
            }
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
        if (Battle.columnOpen(clock))
            stormColumn(ground, t);
        if (burst > 0) {
            if (t >= 0 && q.cut == 0) {
                double slamA = smooth((9 - t) / 8.);
                verticalWallRing(ground, Battle.wave(t), 2.7 * slamA, 16, WHITE, slamA * .72);
            }
            for (int i = 0; i < 6; i++) {
                if (Battle.cutRay(q.cut, i))
                    continue;
                Vec3 ray = dir(Battle.ray(i, false));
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
                    if (Battle.cutRay(q.cut, i))
                        continue;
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

    private void stormColumn(Vec3 ground, double t) {
        double radius = CombatMechanics.UPDRAFT_RADIUS, height = CombatMechanics.UPDRAFT_HEIGHT;
        double fade = smooth((Battle.AFTERSHOCK - clock) / 4);
        // The rider must still be able to see the head through the column.
        double outside = smooth((q.eyeFromMark.horizontalDistance() - radius) / 2);
        if (outside > .01)
            beaconBeam(ground.add(0, .08, 0), ground.add(0, height, 0), .31, CYAN, .53 * fade * outside);
        shockRing3D(ground.add(0, .12, 0), Y, radius, .083, 16, CYAN, .84 * fade);
        for (int i = 0; i < 6; i++) {
            double h = (t * .60 + i * 2.6) % height;
            double a = i * PI / 3 + .075 * t;
            Vec3 p = radial(ground, a, radius, h);
            double alpha = .76 * fade * smooth((height - h) / 3)
                    * smooth((p.subtract(ground).distanceToSqr(q.eyeFromMark) - .9) / 3);
            voxelBar(p, p.add(0, 1.15, 0), .087, CYAN, .08 * alpha, alpha);
            voxelBox(p.add(0, 1.25, 0), .13, .15, .13, GOLD, alpha);
        }
    }

    private void returnLightning(Vec3 ground, FrostFloor floor, int frost) {
        double dt = clock - Battle.AFTERSHOCK;
        double charge = sat((clock - Battle.FAULT_WARNING) / (Battle.AFTERSHOCK - Battle.FAULT_WARNING));
        double fade = smooth(1 - dt / 7);
        floor.faults(dt < 0 ? frost : WHITE, (.19 + .27 * charge) * fade);
        double runner = Battle.FAULT_END - (Battle.FAULT_END - Battle.FAULT_START) * charge;
        for (int i = 0; i < 6; i++) {
            if (Battle.cutRay(q.cut, i))
                continue;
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
            if (clock >= 29 && Battle.shelter(q.cut, radial.x * 10, radial.z * 10))
                continue;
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

    private void waves(Vec3 base, double tick) {
        double wt = Battle.waveTick(max(0, tick));
        double r = Battle.wave(wt);
        FrostFloor floor = new FrostFloor(pose, out, base, opacity, coarseFloor);
        // The leading edge, rather than the centre, is when a jump matters.
        floor.rim(r + Battle.WAVE_HALF - .16, WHITE, .74);
        if (r > 1.5)
            floor.rim(r - Battle.WAVE_HALF + .16, CYAN, .35);
        double before = tick < 0 ? -tick : Battle.SECOND_CLAW - tick;
        if (before > 0 && before <= Presentation.warningLead(Move.WAVE)) {
            double gap = .46 + 2.2 * smooth(before / Presentation.warningLead(Move.WAVE));
            for (int i = -1; i <= 1; i++)
                voxelBar(base.add(i * .64, .1, -gap), base.add(i * .64, .1, gap), .10, light, .3, .90);
        }
    }
}
