package dev.jixue;

import static java.lang.Math.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** Temporary ice geometry. Nothing is placed in the level or spawned as an entity. */
final class EclipseIce {
    static final int IMPACT = Battle.SLAM;
    private static final Identifier PACKED_ICE = Identifier.withDefaultNamespace("textures/block/packed_ice.png");
    private static final double TAU = PI * 2;
    private static final int SIDES = 9;
    private final VertexConsumer out;
    private final PoseStack.Pose pose;
    private final int base, middle;
    private final Vec3 origin;
    private final double time;

    static void submit(FrostArt.Cue cue, PoseStack poses, SubmitNodeCollector collector) {
        double t = cue.time() - IMPACT;
        if (t < -14 || t >= 20)
            return;
        collector.submitCustomGeometry(poses, RenderTypes.entityCutoutCull(PACKED_ICE),
                (matrix, vertices) -> new EclipseIce(cue, matrix, vertices, t).draw());
    }

    private EclipseIce(FrostArt.Cue cue, PoseStack.Pose pose, VertexConsumer out, double t) {
        this.out = out;
        this.pose = pose;
        this.origin = cue.anchor();
        this.time = t;
        base = cue.jade() ? 0xff236280 : 0xff644392;
        middle = cue.jade() ? 0xff54eedd : 0xff9cdaff;
    }

    private void draw() {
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
                    block(sin(a), cos(a), radius, -.15, width, h, .44, middle, 0xfff0fdff);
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
        Vec3 center = origin.add(x, y, z);
        Vec3 side = new Vec3(dz * width * .5, 0, -dx * width * .5);
        Vec3 front = new Vec3(dx * width * .5, 0, dz * width * .5);
        Vec3 up = new Vec3(dx * offset, h, dz * offset);
        Vec3 a = center.subtract(side).subtract(front);
        Vec3 b = center.subtract(side).add(front);
        Vec3 c = center.add(side).add(front);
        Vec3 d = center.add(side).subtract(front);
        // Bevel the crest so a distant tooth reads as a splinter, not a pillar.
        double cut = offset > 0 ? min(h * .23, width * .42) : 0;
        Vec3 e = a.add(up).add(0, -cut, 0), f = b.add(up), g = c.add(up), k = d.add(up).add(0, -cut, 0);
        face(a, b, f, e, tint, cap, -dz, 0, dx);
        face(b, c, g, f, tint, cap, dx, 0, dz);
        face(c, d, k, g, tint, cap, dz, 0, -dx);
        face(d, a, e, k, tint, cap, -dx, 0, -dz);
        face(e, f, g, k, cap, cap, 0, 1, 0);
        if (y > 0)
            face(d, c, b, a, tint, tint, 0, -1, 0);
    }

    private void face(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int bottom, int top, double nx, double ny, double nz) {
        point(a, 0, 1, bottom, nx, ny, nz);
        point(b, 1, 1, bottom, nx, ny, nz);
        point(c, 1, 0, top, nx, ny, nz);
        point(d, 0, 0, top, nx, ny, nz);
    }

    private void point(Vec3 p, float u, float v, int color, double nx, double ny, double nz) {
        out.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(color)
                .setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0x00f000f0)
                .setNormal(pose, (float) nx, (float) ny, (float) nz);
    }
}
