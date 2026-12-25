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
    private final double cell, invCell;
    private final boolean coarse;

    FrostFloor(PoseStack.Pose pose, VertexConsumer out, Vec3 center, double alpha) {
        this(pose, out, center, alpha, false);
    }

    FrostFloor(PoseStack.Pose pose, VertexConsumer out, Vec3 center, double alpha, boolean coarse) {
        this.pose = pose;
        this.out = out;
        this.x = center.x;
        this.y = center.y;
        this.z = center.z;
        this.alpha = alpha;
        this.coarse = coarse;
        this.cell = coarse ? 0.50 : 0.25;
        this.invCell = coarse ? 2.0 : 4.0;
    }

    private void span(int left, int right, int row, int color, double power) {
        fill(left, right, row, row + 1, cell, color, power);
    }

    // Merge adjacent rows when their quantized bounds are identical.
    private void fill(int left, int right, int z0, int z1, double step, int color, double power) {
        if (left >= right || z0 >= z1 || power <= .002)
            return;
        int rgb = color | (int) (255 * FrostArt.sat(power * alpha)) << 24;
        if ((rgb >>> 24) == 0)
            return;
        float a = (float) (x + left * step), b = (float) (x + right * step);
        float h = (float) y, c = (float) (z + z0 * step), d = (float) (z + z1 * step);
        out.addVertex(pose, a, h, c).setColor(rgb);
        out.addVertex(pose, a, h, d).setColor(rgb);
        out.addVertex(pose, b, h, d).setColor(rgb);
        out.addVertex(pose, b, h, c).setColor(rgb);
    }

    void rim(double radius, int color, double power) {
        double half = coarse ? 0.25 : 0.16;
        band(max(0, radius - half), radius + half, color, power);
    }

    /** Pixel-quantized rectangular floor lane in local X/Z space (for DASH, LANCE, STAR). */
    void rect(double halfW, double minZ, double maxZ, int color, double power) {
        if (power <= .002 || maxZ <= minZ)
            return;
        int lx = (int) floor(-halfW * invCell), rx = (int) ceil(halfW * invCell);
        int z0 = (int) floor(minZ * invCell), z1 = (int) ceil(maxZ * invCell);
        fill(lx, rx, z0, z1, cell, color, power);
    }

    /** Pixel-quantized border rails along a rectangular lane. */
    void laneRails(double halfW, double minZ, double maxZ, int color, double power) {
        if (power <= .002 || maxZ <= minZ)
            return;
        int lx = (int) floor(-halfW * invCell), rx = (int) ceil(halfW * invCell);
        int z0 = (int) floor(minZ * invCell), z1 = (int) ceil(maxZ * invCell);
        fill(lx, lx + 1, z0, z1, cell, color, power);
        fill(rx - 1, rx, z0, z1, cell, color, power);
    }

    /** Pixel-quantized forward-pointing chevron (>>>) along +Z for dive lanes. */
    void chevron(double halfW, double tipZ, int color, double power) {
        if (power <= .002)
            return;
        int maxCols = max(2, (int) floor(halfW * (invCell * 0.75)));
        int tz = (int) round(tipZ * invCell);
        span(-1, 1, tz, color, power);
        for (int k = 1; k <= maxCols; k++) {
            int row = tz - k;
            span(-k - 1, -k, row, color, power);
            span(k, k + 1, row, color, power);
        }
    }

    /** Pixel-quantized square border frame (Minecraft Conduit / Altar voxel sigil). */
    void squareRim(double halfSize, int color, double power) {
        if (power <= .002 || halfSize <= cell)
            return;
        int r = max(1, (int) round(halfSize * invCell));
        span(-r, r, -r, color, power);
        span(-r, r, r - 1, color, power);
        fill(-r, -r + 1, -r + 1, r - 1, cell, color, power);
        fill(r - 1, r, -r + 1, r - 1, cell, color, power);
    }

    /**
     * Analytical O(1) scanline bounds for a sector centered on +Z with half-angle {@code halfAngle}.
     * Coordinates are in 0.25-block pixel units. Returns true if the row intersects the sector, writing
     * {@code [xMin, xMax]} (non-negative half-widths) into {@code outMinMax}.
     */
    static boolean sectorRowBounds(double z, double rIn4, double rOut4, double halfAngle, double[] outMinMax) {
        return sectorRowBounds(z, rIn4, rOut4, halfAngle, tan(halfAngle), outMinMax);
    }

    private static boolean sectorRowBounds(double z, double rIn4, double rOut4, double halfAngle,
            double slope, double[] outMinMax) {
        double rOut2 = rOut4 * rOut4;
        double z2 = z * z;
        if (z2 >= rOut2)
            return false;
        double xMax = sqrt(rOut2 - z2);
        double rIn2 = rIn4 * rIn4;
        double xMin = z2 >= rIn2 ? 0.0 : sqrt(rIn2 - z2);
        if (halfAngle < PI * 0.5 - 1e-6) {
            if (z <= 0.0)
                return false;
            xMax = min(xMax, z * slope);
        } else if (halfAngle <= PI * 0.5 + 1e-6) {
            if (z < 0.0)
                return false;
        } else if (z < 0.0) {
            // halfAngle in (PI/2, PI): negative z requires |x| >= |z| * (-tan(halfAngle))
            xMin = max(xMin, z * slope);
        }
        if (xMax <= xMin + 1e-6)
            return false;
        outMinMax[0] = xMin;
        outMinMax[1] = xMax;
        return true;
    }

    private void sectorFill(double inner, double outer, double halfAngle, int color, double power) {
        if (power <= .002 || outer <= inner)
            return;
        double rInS = inner * invCell, rOutS = outer * invCell;
        int bound = (int) ceil(rOutS);
        int zMin = halfAngle > PI * 0.5 ? -bound : 0;
        double slope = tan(halfAngle);
        double[] bounds = new double[2];
        for (int row = zMin; row <= bound; row++) {
            double z = row + .5;
            if (!sectorRowBounds(z, rInS, rOutS, halfAngle, slope, bounds))
                continue;
            int right = (int) floor(bounds[1] + .5);
            int left = bounds[0] <= 0.0 ? 0 : (int) ceil(bounds[0] - .5);
            if (right <= left)
                continue;
            if (left <= 0) {
                span(-right, right, row, color, power);
            } else {
                span(-right, -left, row, color, power);
                span(left, right, row, color, power);
            }
        }
    }

    /** O(R) analytical pixel-quantized angular sector centered on +Z (replaces O(R^2) per-pixel sqrt loop). */
    void sector(double inner, double outer, double halfAngle, int color, double power, boolean rimOnly) {
        if (power <= .002 || outer <= inner)
            return;
        if (!rimOnly) {
            sectorFill(inner, outer, halfAngle, color, power);
            return;
        }
        double rimW = coarse ? 0.52 : 0.32;
        sectorFill(max(inner, outer - rimW), outer, halfAngle, color, power);
        if (inner > cell)
            sectorFill(inner, min(outer, inner + rimW), halfAngle, color, power);
        double sinA = sin(halfAngle), cosA = cos(halfAngle);
        int steps = max(1, (int) ceil((outer - inner) * invCell));
        for (int i = 0; i <= steps; i++) {
            double rad = (inner + (outer - inner) * i / steps) * invCell;
            int row = (int) floor(rad * cosA);
            int col = (int) floor(rad * sinA);
            span(col, col + 1, row, color, power);
            if (col > 0)
                span(-col - 1, -col, row, color, power);
        }
    }

    void band(double inner, double outer, int color, double power) {
        if (power <= .002)
            return;
        double scale2 = invCell * invCell;
        double rr = outer * outer * scale2, hole = inner * inner * scale2;
        for (int row = 0; row + .5 < outer * invCell; row++) {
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
            fill(run.left, run.right, run.row, run.row + 1, .25, tint, power);
    }

    /** Short angular veins and detached ice grains. Pattern follows the ground, never the camera. */
    void vein(Vec3 a, Vec3 b, int tint, double power, boolean branch) {
        if (power <= .005)
            return;
        double ax = (a.x - x) * invCell, az = (a.z - z) * invCell;
        double dx = (b.x - a.x) * invCell, dz = (b.z - a.z) * invCell;
        int n = max(1, (int) ceil(max(abs(dx), abs(dz))));
        for (int i = 0; i < n; i++) {
            int u = (int) floor(ax + dx * i / n), v = (int) floor(az + dz * i / n);
            int pattern = u * 31 + v * 17 + u * v * 5;
            if (!branch && !coarse) {
                int step = (pattern & 3) == 0 ? 2 : 1;
                span(u - 1, u + step + 1, v, tint, .4 * power);
                if ((pattern & 7) < 3)
                    span(u, u + 1, v + ((pattern & 8) == 0 ? 2 : -2), tint, power * .72);
            }
            span(u, u + 1, v, branch ? tint : 0xdafaff, power);
        }
    }
}
