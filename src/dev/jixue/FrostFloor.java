package dev.jixue;

import static java.lang.Math.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;

/** World-aligned ice pixels. Horizontal runs keep the cost of a filled ring proportional to its radius. */
final class FrostFloor {
    private final PoseStack.Pose pose;
    private final VertexConsumer out;
    private final double x, y, z, alpha;

    FrostFloor(PoseStack.Pose pose, VertexConsumer out, Vec3 center, double alpha) {
        this.pose = pose;
        this.out = out;
        this.x = center.x;
        this.y = center.y;
        this.z = center.z;
        this.alpha = alpha;
    }

    private void span(int left, int right, int row, int color, double power) {
        if (left >= right || power <= .002)
            return;
        int rgb = color | (int) (255 * FrostArt.sat(power * alpha)) << 24;
        if ((rgb >>> 24) == 0)
            return;
        float a = (float) (x + left * .25), b = (float) (x + right * .25);
        float h = (float) y, c = (float) (z + row * .25), d = c + .25f;
        out.addVertex(pose, a, h, c).setColor(rgb);
        out.addVertex(pose, a, h, d).setColor(rgb);
        out.addVertex(pose, b, h, d).setColor(rgb);
        out.addVertex(pose, b, h, c).setColor(rgb);
    }

    void rim(double radius, int color, double power) {
        band(max(0, radius - .16), radius + .16, color, power);
    }

    void band(double inner, double outer, int color, double power) {
        if (power <= .002)
            return;
        double rr = outer * outer * 16, hole = inner * inner * 16;
        for (int row = 0; row + .5 < outer * 4; row++) {
            double dy = (row + .5) * (row + .5);
            int right = (int) round(sqrt(rr - dy));
            int left = dy >= hole ? 0 : (int) round(sqrt(hole - dy));
            for (int side = 0; side < 2; side++) {
                int z = side == 0 ? row : -row - 1;
                if (left > 0)
                    span(-right, -left, z, color, power);
                span(left > 0 ? left : -right, right, z, color, power);
            }
        }
    }

    // Rasterize the actual hit test once. Store horizontal runs instead of emitting one quad per pixel.
    private record Run(int left, int right, int row) {}
    private static final Run[] FAULTS = faultRuns();

    private static Run[] faultRuns() {
        var runs = new java.util.ArrayList<Run>();
        int bound = (int) ceil((Battle.FAULT_END + Battle.FAULT_WIDTH) * 4);
        for (int row = -bound; row < bound; row++) {
            int start = -bound;
            for (int col = -bound; col <= bound; col++) {
                if (!Battle.faultHit((col + .5) * .25, (row + .5) * .25, 0)) {
                    if (start < col)
                        runs.add(new Run(start, col, row));
                    start = col + 1;
                }
            }
        }
        return runs.toArray(Run[]::new);
    }

    void faults(int tint, double power) {
        for (Run run : FAULTS)
            span(run.left, run.right, run.row, tint, power);
    }

    /** Short angular veins and detached ice grains. Pattern follows the ground, never the camera. */
    void vein(Vec3 a, Vec3 b, int tint, double power, boolean branch) {
        if (power <= .005)
            return;
        double ax = (a.x - x) * 4, az = (a.z - z) * 4;
        double dx = (b.x - a.x) * 4, dz = (b.z - a.z) * 4;
        int n = (int) ceil(max(abs(dx), abs(dz)));
        for (int i = 0; i < n; i++) {
            int u = (int) floor(ax + dx * i / n), v = (int) floor(az + dz * i / n);
            int pattern = u * 31 + v * 17 + u * v * 5;
            if (!branch) {
                int step = (pattern & 3) == 0 ? 2 : 1;
                span(u - 1, u + step + 1, v, tint, .4 * power);
                if ((pattern & 7) < 3)
                    span(u, u + 1, v + ((pattern & 8) == 0 ? 2 : -2), tint, power * .72);
            }
            span(u, u + 1, v, branch ? tint : 0xdafaff, power);
        }
    }
}
