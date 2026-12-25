package dev.jixue;

import static java.lang.Math.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import dev.jixue.Battle.Move;

/**
 * Authentic Minecraft voxel combat ice geometry using vanilla packed_ice textures.
 * Zero block placement or entity overhead; purely client-side textured 3D voxel clusters,
 * stepped glacier ridges, falling voxel meteors, and ballistic shattered ice cubes.
 */
final class EclipseIce {
    static final int IMPACT = Battle.SLAM;
    private static final Identifier PACKED_ICE = Identifier.withDefaultNamespace("textures/block/packed_ice.png");
    private static final double TAU = PI * 2;
    private static final int SIDES = 9;
    private final VertexConsumer out;
    private final PoseStack.Pose pose;
    private final FrostArt.Cue cue;
    private final int base, middle, crest, packedLight;
    private final Vec3 origin;
    private final double time;

    static void submit(FrostArt.Cue cue, PoseStack poses, SubmitNodeCollector collector) {
        Move m = cue.move();
        if (m == Move.ECLIPSE) {
            double t = cue.time() - IMPACT;
            if (t < -14 || t >= 20)
                return;
            collector.submitCustomGeometry(poses, RenderTypes.entityCutoutCull(PACKED_ICE),
                    (matrix, vertices) -> new EclipseIce(cue, matrix, vertices, t).drawEclipse());
            return;
        }
        double t = cue.time();
        boolean visible = switch (m) {
            case HAIL -> t >= -Battle.windupTicks(m, cue.tier(), cue.ascended()) && t < Battle.HAIL_REPEAT + 12;
            case TAIL -> t > -5 && t < 17;
            case FROST -> t > 0 && t < 22;
            case RING, PETAL, WAVE, DASH, LANCE -> t >= 0 && t <= m.duration() + 8;
            default -> false;
        };
        if (visible)
            collector.submitCustomGeometry(poses, RenderTypes.entityCutoutCull(PACKED_ICE),
                    (matrix, vertices) -> new EclipseIce(cue, matrix, vertices, t).drawMoveVoxelIce());
    }

    private EclipseIce(FrostArt.Cue cue, PoseStack.Pose pose, VertexConsumer out, double t) {
        this.cue = cue;
        this.out = out;
        this.pose = pose;
        this.origin = cue.anchor();
        this.time = t;
        base = cue.ascended() ? 0xff4b347c : cue.jade() ? 0xff195e70 : 0xff394f88;
        middle = cue.ascended() ? 0xffb388ff : cue.jade() ? 0xff67ead2 : 0xff92d6ff;
        crest = cue.ascended() ? 0xffffecff : cue.jade() ? 0xffdefff4 : 0xfff0fdff;
        int blk = Math.max(8, LightCoordsUtil.block(cue.lightCoords()));
        int sky = Math.max(13, LightCoordsUtil.sky(cue.lightCoords()));
        packedLight = LightCoordsUtil.pack(blk, sky);
    }

    private void drawMoveVoxelIce() {
        Move m = cue.move();
        double clk = time;
        switch (m) {
        case WAVE -> {
            double wt = Battle.waveTick(clk);
            double r = Battle.wave(wt);
            double power = FrostArt.smooth((18 - wt) / 4) * FrostArt.easeOut((wt + 0.5) / 2.0);
            if (power <= 0.01)
                return;
            // Expanding ring of blocky textured packed_ice shockwave teeth
            int teeth = 24;
            for (int i = 0; i < teeth; i++) {
                double a = i * TAU / teeth;
                double h = (0.72 + 0.45 * cos(i * 3.7)) * power;
                double w = min(0.56, 0.30 + r * 0.045);
                block(sin(a), cos(a), r, -0.10, w, h, 0.25, middle, crest);
            }
            // Epicenter stepped voxel ridges & ballistic shattered ice cubes
            if (wt < 14) {
                double epi = FrostArt.easeOut((wt + 0.5) / 2.5) * FrostArt.smooth((14 - wt) / 5);
                for (int i = 0; i < 8; i++) {
                    double a = i * TAU / 8 + 0.2;
                    ridge(sin(a), cos(a), 1.65, 0.54, (1.5 + 0.45 * sin(i * 2.5)) * epi, 0.45);
                    double y = 0.1 + (0.48 + 0.14 * sin(i * 4.1)) * wt - 0.036 * wt * wt;
                    if (y > 0)
                        cube(1.1 + wt * 0.48, a + 0.25, y, 0.28 * min(1, y * 1.8), wt * 0.22 + i);
                }
            }
        }
        case TAIL -> {
            double s = Battle.SWEEP;
            double uSweep = FrostArt.sat((clk + 6) / 12.);
            double eased = uSweep * 0.35 + FrostArt.smooth(uSweep) * 0.65;
            double front = s * (1 - 2 * eased);
            double fade = FrostArt.smooth((clk + 5) / 3.) * FrostArt.smooth((17 - clk) / 6.);
            // Sweeping crescent of erupting voxel ice slabs & flying shattered blocks
            for (int k = 0; k < 12; k++) {
                double a = front + k * 0.11;
                if (a > s)
                    break;
                double decay = (1.0 - k / 12.0) * fade;
                double rad = 5.5 + (k % 3) * 3.2;
                double h = (1.45 + 0.55 * (k % 2)) * decay;
                if (h > 0.08)
                    ridge(sin(a), cos(a), rad, 0.56, h, 0.42);
                double y = 0.25 + 1.8 * decay + 0.35 * sin(k * 2.1);
                cube(rad + 0.9, a + 0.06, y, 0.26 * decay, clk * 0.28 + k);
            }
        }
        case HAIL -> {
            double showPulse = FrostArt.hailPulse(clk);
            double dropY = FrostArt.hailHeight(clk, cue.tier(), cue.ascended());
            for (int idx = 0; idx < cue.marks().size(); idx++) {
                Vec3 local = cue.marks().get(idx);
                if (showPulse < 0) {
                    // Looming blocky 3D voxel ice meteor falling from the storm sky
                    double spin = cue.age() * 0.08 + idx * 1.3;
                    voxelMeteor(local.x, local.y + dropY, local.z, 0.78, spin);
                } else if (showPulse < 12) {
                    double burst = FrostArt.easeOut((showPulse + 0.5) / 2.2) * FrostArt.smooth((12 - showPulse) / 5);
                    for (int k = 0; k < 6; k++) {
                        double a = k * TAU / 6 + idx;
                        double dx = sin(a), dz = cos(a);
                        box(local.x + dx * 1.4, local.y - 0.1, local.z + dz * 1.4, dx, dz, 0.48, (1.45 + 0.35 * cos(k * 3)) * burst,
                                0.35 * burst, base, crest);
                        double y = 0.1 + 0.46 * showPulse - 0.042 * showPulse * showPulse;
                        if (y > 0)
                            box(local.x + dx * (0.8 + showPulse * 0.36), local.y + y, local.z + dz * (0.8 + showPulse * 0.36),
                                    sin(showPulse * 0.3 + k), cos(showPulse * 0.3 + k), 0.26, 0.26, 0, middle, crest);
                    }
                }
            }
        }
        case FROST -> {
            double sweep = Battle.breathAngle(min(clk, 17));
            double env = FrostArt.smooth(clk / 2.0) * FrostArt.smooth((22 - clk) / 5.0);
            double dx = sin(sweep), dz = cos(sweep);
            // Jagged stepped voxel ice ridges crystallizing right beneath the sweeping breath beam
            for (int d = 3; d <= 16; d += 2) {
                double side = (d % 4 == 1 ? 0.55 : -0.55);
                double px = dx * d + dz * side, pz = dz * d - dx * side;
                double h = (1.15 + 0.45 * sin(d * 1.7 + clk * 0.2)) * env;
                box(px, -0.1, pz, dx, dz, 0.58, h, 0.22 * h, base, crest);
                if (d % 4 == 3)
                    box(px, h + 0.45, pz, cos(clk * 0.2 + d), sin(clk * 0.2 + d), 0.24, 0.24, 0, middle, crest);
            }
        }
        case RING, PETAL -> {
            double pulse = m == Move.RING
                    ? (clk < 10 ? FrostArt.sat(1 - clk / 10.) : FrostArt.sat(1 - (clk - 10) / 10.))
                    : (clk < 24 ? FrostArt.sat(1 - clk / 12.) : FrostArt.sat(1 - (clk - 24) / 12.));
            if (pulse <= 0.02)
                return;
            Vec3 c = m == Move.PETAL ? cue.marks().getFirst() : Vec3.ZERO;
            double rad = m == Move.RING ? 7.8 + 3.0 * (1 - pulse) : (clk >= 24 ? 7.6 : 3.2);
            int count = m == Move.RING ? 12 : 8;
            for (int i = 0; i < count; i++) {
                double a = i * TAU / count + cue.age() * 0.04;
                double dx = sin(a), dz = cos(a);
                double h = (2.2 + 0.6 * cos(i * 2.3)) * pulse;
                box(c.x + dx * rad, -0.1, c.z + dz * rad, dx, dz, 0.56, h, 0.28 * h, base, crest);
                box(c.x + dx * (rad + 0.8), 1.0 + 1.8 * (1 - pulse), c.z + dz * (rad + 0.8),
                        cos(cue.age() * 0.15 + i), sin(cue.age() * 0.15 + i), 0.28, 0.28, 0, middle, crest);
            }
        }
        case DASH, LANCE -> {
            Vec3 mark = cue.marks().getFirst();
            double len = max(4.0, mark.horizontalDistance());
            Vec3 dir1 = mark.horizontalDistanceSqr() > 1e-4 ? new Vec3(mark.x, 0, mark.z).normalize()
                    : new Vec3(0, 0, 1);
            double fade = FrostArt.smooth(1 - max(0, clk - m.duration() + 2) / 9.);
            if (fade <= 0.02)
                return;
            // Ground-heave voxel ice blocks jutting along the supersonic dive corridor
            for (double d = 2.0; d <= min(len, 20.0); d += 2.6) {
                double reveal = FrostArt.smooth((clk * 1.4 - d * 0.45) / 2.5);
                if (reveal <= 0.02)
                    continue;
                for (int side = -1; side <= 1; side += 2) {
                    double px = dir1.x * d + dir1.z * (1.85 * side);
                    double pz = dir1.z * d - dir1.x * (1.85 * side);
                    double h = (1.1 + 0.35 * sin(d * 2.1 + side)) * reveal * fade;
                    box(px, -0.1, pz, dir1.z * side, -dir1.x * side, 0.48, h, 0.30 * h, base, crest);
                }
            }
        }
        default -> {
        }
        }
    }

    /** Multi-block stepped voxel ice meteor cluster (authentic Minecraft cube silhouette). */
    private void voxelMeteor(double x, double y, double z, double s, double spin) {
        double c = cos(spin), sn = sin(spin);
        box(x, y, z, sn, c, s * 1.25, s * 1.25, 0, base, middle);
        box(x, y + s * 1.05, z, c, -sn, s * 0.78, s * 0.78, 0, middle, crest);
        box(x + c * s * 0.55, y + s * 0.25, z + sn * s * 0.55, sn, c, s * 0.52, s * 0.52, 0, middle, crest);
        box(x - c * s * 0.55, y + s * 0.35, z - sn * s * 0.55, sn, c, s * 0.46, s * 0.46, 0, base, crest);
    }

    private void drawEclipse() {
        // Keep the centre open. The nine clusters lean away from the impact.
        for (int i = 0; i < SIDES; i++) {
            double a = TAU * i / SIDES + .13 * sin(i * 13.13);
            double dx = sin(a), dz = cos(a);
            double variation = cos(i * 4.1);
            double r = 2.6 + .48 * variation;
            double t = time - .8 * (1 + variation);
            double rise = FrostArt.easeOut((t + .8) / 3.7) * FrostArt.smooth((16 - t) / 8);
            if (rise > .005) {
                double h = (2.25 + .85 * sin(i * 2.6)) * rise;
                ridge(dx, dz, r, .72, h, .58 + .23 * variation);
                ridge(sin(a + .21), cos(a + .21), r + .37, .46, .51 * h, .85);
            }
            for (int j = 0; j < 4; j++) {
                double v = i * 8.2 + j * 1.7;
                double s = .12 + .09 * (.5 + .5 * cos(v));
                double u = a + .26 * sin(v);
                if (time < 0) {
                    // Brief intake before impact, small blocks rise out of the cracks.
                    double pull = FrostArt.smooth((time + 13 + 2 * cos(v)) / 11);
                    double radius = (4.8 + 1.3 * sin(v)) * (1 - .57 * pull);
                    double y = pull * (.76 + .43 * cos(v));
                    cube(radius, u, y, s * pull, time * .12 + v);
                } else {
                    // Ballistic splinters. Size tapers as they return to the floor.
                    double flight = .405 + .13 * sin(v);
                    double y = .05 + flight * time - .028 * time * time;
                    if (y > 0)
                        cube(1.2 + time * (.42 + .18 * cos(v)), u, y, s * 1.55 * min(1, y * 2), time * .19 + v);
                }
            }
        }
        // A low, discontinuous ridge follows the damaging wave. Large teeth would hide the next jump.
        if (time >= 0 && time < 20) {
            double radius = Battle.wave(time);
            // Secondary heave travels down the six cracks, behind the leading edge.
            for (int i = 0; i < 6; i++) {
                for (int j = 0; j < 3; j++) {
                    double r = 5 + j * 2;
                    double t = radius - r;
                    double lift = FrostArt.easeOut(t / 2.3) * FrostArt.smooth((7 - t) / 4);
                    if (lift <= .01)
                        continue;
                    double a = TAU * i / 6 + (j % 2 == 0 ? .041 : -.05);
                    double h = (1.52 + j * 1.27 + .52 * sin(i * 4.4)) * lift;
                    ridge(sin(a), cos(a), r, .89 + j * .15, h, .74 - .13 * j);
                    double side = a + (i % 2 == 0 ? .108 : -.108);
                    ridge(sin(side), cos(side), r, .63, h * .63, .95);
                }
            }
            double power = FrostArt.smooth((20 - time) / 3) * FrostArt.smooth((time - 1) / 4);
            double width = min(.43, radius * .09);
            int count = 42;
            for (int i = 0; i < count; i++) {
                double a = i * TAU / count;
                double h = (.49 + .26 * cos(9.2 * i)) * power;
                if (h > .03)
                    block(sin(a), cos(a), radius, -.15, width, h, .44, middle, crest);
            }
        }
    }

    // Three offset, stepped sections form a chipped, sloping slab with a pale crest.
    private void ridge(double dx, double dz, double r, double width, double h, double lean) {
        block(dx, dz, r, -.36, width * 1.24, .36 + h * .39, lean, base, middle);
        block(dx, dz, r + lean * (.36 + h * .36), h * .36, width * .85, h * .41, lean, middle, 0xffdcf9ff);
        block(dx, dz, r + lean * (.36 + h * .74), h * .74, width * .43, h * .26, lean, 0xffe2f6ff, 0xffffffff);
    }

    private void cube(double distance, double angle, double y, double width, double spin) {
        if (width <= .018)
            return;
        box(distance * sin(angle), y, distance * cos(angle), sin(spin), cos(spin), width, width, 0, middle, 0xffffffff);
    }

    private void block(double dx, double dz, double distance, double y, double width, double height, double lean,
            int tint, int cap) {
        box(dx * distance, y, dz * distance, dx, dz, width, height, lean * height, tint, cap);
    }

    private void box(double x, double y, double z, double dx, double dz, double width, double h, double offset,
            int tint, int cap) {
        VoxelDraw.texturedBox(pose, out, packedLight,
                (float) (origin.x + x), (float) (origin.y + y), (float) (origin.z + z),
                (float) dx, (float) dz, (float) width, (float) h, (float) offset,
                tint, cap, y > 0);
    }
}
