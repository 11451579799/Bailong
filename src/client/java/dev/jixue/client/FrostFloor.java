package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.Telegraph;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;

/** World-aligned ice pixels. Horizontal runs keep the cost of a filled ring proportional to its radius. */
public final class FrostFloor {
    private final PoseStack.Pose pose;
    private final VertexConsumer out;
    private final double x, y, z, alpha;
    private final double cell, invCell;
    private final boolean coarse;
    private final boolean textured;
    private int cutChannels;

    void shelter(int cut) {
        cutChannels = cut;
    }

    FrostFloor(PoseStack.Pose pose, VertexConsumer out, Vec3 center, double alpha) {
        this(pose, out, center, alpha, false);
    }

    FrostFloor(PoseStack.Pose pose, VertexConsumer out, Vec3 center, double alpha, boolean coarse) {
        this(pose, out, center, alpha, coarse, false);
    }

    private FrostFloor(PoseStack.Pose pose, VertexConsumer out, Vec3 center, double alpha, boolean coarse, boolean textured) {
        this.pose = pose;
        this.textured = textured;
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
        if (textured) {
            VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT,
                    a, h, c, a, h, d, b, h, d, b, h, c, rgb, rgb, 0, 1, 0);
            return;
        }
        out.addVertex(pose, a, h, c).setColor(rgb);
        out.addVertex(pose, a, h, d).setColor(rgb);
        out.addVertex(pose, b, h, d).setColor(rgb);
        out.addVertex(pose, b, h, c).setColor(rgb);
    }

    public static boolean visible(Battle.Move m, double t) {
        if (t < -Presentation.warningLead(m) || t >= m.duration())
            return false;
        return switch (m) {
            case HAIL -> FrostArt.hailPulse(t) < 0;
            case FROST, PETAL, WAVE, SKYFALL -> true;
            case ECLIPSE -> true;
            case RING -> t < 14;
            case THUNDER -> Presentation.thunderBeat(t) < 1;
            case TAIL -> t < 4;
            case STAR -> t < 4 || Presentation.nextBloom(m, t);
            case DASH -> t < 11;
            case LANCE -> t < 0 || t >= Battle.RETURN_LOCK;
            default -> false;
        };
    }

    // Use tinted snow under the luminous edge so white terrain still has contrast.
    static void frostMarks(FrostArt.Cue q, PoseStack.Pose pose, VertexConsumer out) {
        boolean coarse = q.frame().shaderMode() || q.frame().camDistSq() > 24 * 24;
        double t = q.cast().time();
        double alpha = Easing.smooth((t + Presentation.warningLead(q.cast().move()) + 1) / 3);
        var palette = q.palette();
        double progress = Telegraph.progress(q.cast().move(), t);
        if (q.cast().move() != Battle.Move.HAIL && q.cast().move() != Battle.Move.FROST) {
            var floor = new FrostFloor(pose, out, q.cast().anchor(), alpha, coarse, true);
            floor.stroke(q, palette, progress);
        } else if (q.cast().move() == Battle.Move.HAIL) {
            for (Vec3 mark : q.cast().marks())
                new FrostFloor(pose, out, q.cast().anchor().add(mark), alpha, coarse, true)
                        .annulus(0, Battle.HAIL_RADIUS, palette, progress, 1);
        } else {
            var floor = new FrostFloor(pose, out, q.cast().anchor(), alpha, coarse, true);
            double h = toRadians(Battle.FROST_EDGE);
            floor.fan(Battle.FROST_INNER, Battle.FROST_REACH, h, palette, progress, t < 0 ? 1 : .55);
            if (t >= 0)
                floor.sweepingFrost(Battle.breathAngle(t), palette.fill, 0xf4fdff);
        }
    }

    private void stroke(FrostArt.Cue q, Telegraph palette, double progress) {
        double t = q.cast().time();
        Vec3 mark = q.cast().marks().getFirst();
        switch (q.cast().move()) {
        case SKYFALL -> {
            if (t < Battle.SKY_IMPACT)
                annulus(0, 4, palette, progress, 1);
            else {
                double radius = Battle.wave(t - Battle.SKY_IMPACT);
                annulus(max(0, radius - 1.15), radius + 1.15, palette, 1, .8);
            }
        }
        case STAR -> {
            boolean second = Presentation.nextBloom(q.cast().move(), t);
            double beat = second ? t - Battle.SECOND_BLOOM : t;
            double power = Easing.smooth((4 - beat) / 4) * Easing.smooth((beat + Presentation.warningLead(q.cast().move()) + 1) / 3);
            for (Run r : Star.runs(coarse, second)) {
                boolean rim = r.channel == 1;
                if (rim) {
                    span(r.left, r.right, r.row, palette.edge, power);
                    continue;
                }
                double radius = progress * Battle.STAR_REACH * invCell;
                int front = (int) round(sqrt(max(0, radius * radius - (r.row + .5) * (r.row + .5))));
                span(r.left, min(r.right, -front), r.row, palette.ink, .55 * power);
                span(max(r.left, -front), min(r.right, front), r.row, palette.fill, .61 * power);
                span(max(r.left, front), r.right, r.row, palette.ink, .55 * power);
            }
        }
        case RING -> annulus(Battle.RING_INNER, Battle.RING_OUTER, palette, progress, Easing.smooth((14 - t) / 4));
        case ECLIPSE, PETAL -> {
            if (t >= 29) {
                shelter(q.storm().cut());
                double fade = Easing.smooth((Battle.AFTERSHOCK + 5 - t) / 5);
                if (cutChannels != 0)
                    safeLanes(Easing.smooth((t - 29) / 4) * fade);
                if (t >= Battle.FAULT_WARNING)
                    faults(palette.fill, .66 * fade);
                if (Battle.columnOpen(t))
                    annulus(0, CombatMechanics.UPDRAFT_RADIUS, Telegraph.JADE, 1, fade);
                return;
            }
            boolean outer = Presentation.nextBloom(q.cast().move(), t);
            double beat = outer ? t - Battle.SECOND_BLOOM : t;
            at(q.cast().move() == Battle.Move.ECLIPSE ? mark.horizontal() : mark)
                    .annulus(outer ? Battle.INNER : 0, outer ? Battle.OUTER : Battle.INNER,
                            palette, progress, Easing.smooth((4 - beat) / 4));
        }
        case THUNDER -> at(mark).annulus(0, Battle.THUNDER_RADIUS, palette, progress, 1);
        case TAIL -> fan(3, 15, Battle.SWEEP, palette, progress, Easing.smooth((4 - t) / 4));
        case WAVE -> {
            double r = Battle.wave(Battle.waveTick(max(0, t)));
            annulus(max(0, r - Battle.WAVE_HALF), r + Battle.WAVE_HALF, palette, progress, 1);
        }
        case DASH, LANCE -> {
            boolean back = q.cast().move() == Battle.Move.LANCE && t >= 0;
            if (back && q.cast().marks().size() != 4)
                return;
            Vec3 a = back ? q.cast().marks().get(2).horizontal() : Vec3.ZERO;
            Vec3 b = back ? q.cast().marks().get(3).horizontal() : mark.horizontal();
            double width = q.cast().move() == Battle.Move.DASH && t >= 10 ? 2.2 : Battle.rushWidth(q.cast().move(), q.bodyScale());
            at(a).corridor(b.subtract(a), width, palette, progress);
        }
        default -> {}
        }
    }

    private FrostFloor at(Vec3 d) {
        return new FrostFloor(pose, out, new Vec3(x + d.x, y + d.y, z + d.z), alpha, coarse, true);
    }

    private void fan(double inner, double outer, double angle, Telegraph p, double charge, double power) {
        double front = inner + (outer - inner) * charge;
        sector(inner, front, angle, p.fill, .61 * power, false);
        sector(front, outer, angle, p.ink, .52 * power, false);
        sector(inner, outer, angle, p.edge, power, true);
    }

    // Disjoint intervals keep alpha and brightness stable under translucent sorting.
    private void annulus(double inner, double outer, Telegraph p, double charge, double power) {
        if (power <= .002)
            return;
        double w = min(max(.33, cell), (outer - inner) * .24);
        double start = inner == 0 ? 0 : inner + w;
        double end = outer - w;
        double front = end - (end - start) * charge;
        if (inner > 0)
            band(inner, start, p.edge, power);
        band(start, front, p.ink, .55 * power);
        band(front, min(end, front + w), p.edge, power);
        band(min(end, front + w), end, p.fill, .62 * power);
        band(end, outer, p.edge, power);
    }

    private void corridor(Vec3 path, double width, Telegraph p, double progress) {
        double len = path.horizontalDistance();
        if (len < .5)
            return;
        double dx = path.z / len, dz = -path.x / len;
        for (int i = -1; i <= 2; i++) {
            double a = i % 2 == 0 ? cell - width : i < 0 ? -width : width - cell;
            double b = i % 2 == 0 ? width - cell : i < 0 ? cell - width : width;
            float ax = (float) (x + a * dx), az = (float) (z + a * dz);
            float bx = (float) (x + b * dx), bz = (float) (z + b * dz);
            float h = (float) y, u = (float) path.x, v = (float) path.z;
            if (i == 0) {
                u *= progress;
                v *= progress;
            } else if (i == 2) {
                ax += u * progress;
                bx += u * progress;
                az += v * progress;
                bz += v * progress;
                u *= 1 - progress;
                v *= 1 - progress;
            }
            int color = (i == 0 ? p.fill : i == 2 ? p.ink : p.edge)
                    | (int) ((i == 0 ? 156 : i == 2 ? 130 : 255) * alpha) << 24;
            VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT, ax,h,az, ax+u,h,az+v,
                    bx+u,h,bz+v, bx,h,bz, color, color, 0,1,0);
        }
    }

    // Compile the two six-ray footprints once. Adjacent rays share their
    // centre pixels, so there is no sixfold overdraw at the intersection.
    private static final class Star {
        static final Run[][] MASK = { build(4, false), build(4, true), build(2, false), build(2, true) };

        static Run[] runs(boolean coarse, boolean second) {
            return MASK[(coarse ? 2 : 0) + (second ? 1 : 0)];
        }

        static Run[] build(int scale, boolean second) {
            var rows = new java.util.ArrayList<Run>();
            int bound = (int) ceil(Battle.STAR_REACH * scale);
            for (int z = -bound; z < bound; z++) {
                int start = -bound, ink = 0;
                for (int x = -bound; x <= bound; x++) {
                    double u = (x + .5) / scale, v = (z + .5) / scale;
                    int next = starInk(u, v, second, .5);
                    if (next != ink) {
                        if (ink != 0)
                            rows.add(new Run(start, x, z, ink));
                        start = x;
                        ink = next;
                    }
                }
            }
            return rows.toArray(Run[]::new);
        }
    }

    public static int starInk(double x, double z, boolean second, double edge) {
        if (!Battle.crossing(x, z, second))
            return 0;
        return Battle.crossing(x - edge, z, second) && Battle.crossing(x + edge, z, second)
                && Battle.crossing(x, z - edge, second) && Battle.crossing(x, z + edge, second) ? 2 : 1;
    }

    // Rasterize the current hit cone in the same fixed grid as the warning.
    private void sweepingFrost(double angle, int fill, int edge) {
        double half = toRadians(Battle.FROST_HALF);
        double lo = tan(angle - half), hi = tan(angle + half);
        double end = Battle.FROST_REACH * invCell;
        for (int row = 0; row + .5 < end; row++) {
            double depth = row + .5;
            if (depth < Battle.FROST_INNER * invCell)
                continue;
            double chord = sqrt(end * end - depth * depth);
            int a = (int) round(max(-chord, lo * depth));
            int b = (int) round(min(chord, hi * depth));
            if (b <= a)
                continue;
            span(a, b, row, fill, .78);
            span(a, a + 1, row, edge, .94);
            if (b > a + 1)
                span(b - 1, b, row, edge, .94);
        }
    }

    void rim(double radius, int color, double power) {
        double half = coarse ? 0.25 : 0.16;
        band(max(0, radius - half), radius + half, color, power);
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

    private void waveSpan(int left, int right, int row, int color, double power) {
        if (cutChannels != 0) {
            for (int i = left; i < right; i++) {
                if (Battle.shelter(cutChannels, (i + .5) * cell, (row + .5) * cell)) {
                    if (left < i)
                        span(left, i, row, color, power);
                    left = i + 1;
                }
            }
        }
        span(left, right, row, color, power);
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
                    waveSpan(-right, -left, z, color, power);
                waveSpan(left > 0 ? left : -right, right, z, color, power);
            }
        }
    }

    // Rasterize the actual hit test once. Store horizontal runs instead of emitting one quad per pixel.
    private record Run(int left, int right, int row, int channel) {}
    // Cache the exact pairs of safe wedges, including the unsafe hub around the impact.
    private static final Run[] SHELTERS = shelters();

    private static Run[] shelters() {
        var spans = new java.util.ArrayList<Run>();
        int bound = (int) ceil(Battle.SLAM_EDGE * 4);
        for (int row = -bound; row < bound; row++) {
            int start = -bound, channel = 0;
            for (int col = -bound; col <= bound; col++) {
                double x = (col + .5) * .25, z = (row + .5) * .25;
                int bit = Battle.cutChannel(0, x, z);
                int next = x * x + z * z < Battle.SLAM_EDGE * Battle.SLAM_EDGE && Battle.shelter(bit, x, z) ? bit : 0;
                if (next != channel) {
                    if (channel != 0)
                        spans.add(new Run(start, col, row, channel));
                    channel = next;
                    start = col;
                }
            }
        }
        return spans.toArray(Run[]::new);
    }

    private void safeLanes(double fade) {
        for (Run run : SHELTERS) {
            if ((run.channel & cutChannels) == 0)
                continue;
            int left = run.left, right = run.right;
            fill(left + 1, right - 1, run.row, run.row + 1, .25, Telegraph.JADE.fill, .55 * fade);
            fill(left, left + 1, run.row, run.row + 1, .25, Telegraph.JADE.edge, fade);
            fill(right - 1, right, run.row, run.row + 1, .25, Telegraph.JADE.edge, fade);
        }
    }

    private static final Run[] FAULTS = faultRuns();

    private static Run[] faultRuns() {
        var runs = new java.util.ArrayList<Run>();
        int bound = (int) ceil((Battle.FAULT_END + Battle.FAULT_WIDTH) * 4);
        for (int row = -bound; row < bound; row++) {
            int start = -bound, channel = 0;
            for (int col = -bound; col <= bound; col++) {
                double x = (col + .5) * .25, z = (row + .5) * .25;
                int next = Battle.faultHit(x, z, 0) ? Battle.cutChannel(0, x, z) : 0;
                if (next != channel) {
                    if (channel != 0)
                        runs.add(new Run(start, col, row, channel));
                    start = col;
                    channel = next;
                }
            }
        }
        return runs.toArray(Run[]::new);
    }

    void faults(int tint, double power) {
        for (Run run : FAULTS)
            if ((cutChannels & run.channel) == 0)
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
