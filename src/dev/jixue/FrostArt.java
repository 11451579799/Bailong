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
 * Client-only voxel-styled celestial frost & lightning mesh brush.
 * Combines crisp Minecraft geometric facets (4-sided beacon beams, diamond crystal obelisks,
 * octagonal astrolabe sigils, stepped angular lightning) with server-driven vanilla particles.
 */
final class FrostArt {
    record Cue(Move move, double bodyYaw, double aimYaw, double age, double time, Vec3 anchor, List<Vec3> marks,
            int tier, double flash, double roar, double fade, double ox, double oy, double oz, Vec3 headOrigin,
            Vec3 headFwd, Vec3 headUp, Flight.Pose rig, boolean broken, boolean jade) {
    }

    static Cue cue(WhiteDragon d, float partial, float smoothYaw, float smoothClock, float ox, float oy, float oz,
            Flight.Pose pose, boolean jade) {
        int i = d.casting();
        Move move = Move.fromCast(i);
        Vec3 headOrigin, headFwd, headUp;
        if (pose != null) {
            var sock = Flight.joint(pose, Flight.HEAD, Flight.HEAD);
            var fwd = Flight.skullForward(pose);
            var up = Flight.skullUp(pose);
            headOrigin = new Vec3(ox + sock.x, Flight.RENDER_Y_OFFSET + oy + sock.y, oz + sock.z);
            headFwd = new Vec3(fwd.x, fwd.y, fwd.z);
            headUp = new Vec3(up.x, up.y, up.z);
        } else {
            headOrigin = new Vec3(ox, Flight.RENDER_Y_OFFSET + oy, oz);
            headFwd = dir(toRadians(smoothYaw));
            headUp = Y;
        }
        return new Cue(move, toRadians(smoothYaw), toRadians(d.aim()), d.tickCount + partial, smoothClock,
                d.castOrigin().subtract(d.getPosition(partial)), move == null ? List.of() : d.sigils(),
                Battle.phase(d.getHealth() / d.getMaxHealth()), d.flash() - partial,
                d.posture() == Flight.ROARING ? d.clock() - partial : 0,
                d.deathTime > 0 ? (d.deathTime + partial) / 20 : 0, ox, oy, oz, headOrigin, headFwd, headUp, pose,
                d.posture() == 2, jade);
    }

    static void submit(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        poses.pushPose();
        collector.submitCustomGeometry(poses, RenderTypes.lightning(),
                (matrix, vertices) -> new FrostArt(q, matrix, vertices).court());
        poses.popPose();
        if (q.move != null && !q.marks.isEmpty()) {
            if (q.move == Move.ECLIPSE)
                EclipseIce.submit(q, poses, collector);
            poses.pushPose();
            if (q.move != Move.ECLIPSE)
                poses.rotate(new Quaternionf().rotationY((float) -q.aimYaw));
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
    private double opacity = 1;
    private static final double TAU = PI * 2;
    private static final int GOLD = 0xf4c45c, WHITE = 0xeef9ff, CYAN = 0x5ee6f5, LILAC = 0xb88cff;
    private static final Vec3 X = new Vec3(1, 0, 0), Y = new Vec3(0, 1, 0), Z = new Vec3(0, 0, 1);

    FrostArt(Cue cue, PoseStack.Pose m, VertexConsumer b) {
        q = cue;
        pose = m;
        out = b;
        age = q.age;
        clock = q.time;
        ice = q.tier == 1 ? 0x1f8db8 : q.tier == 2 ? 0x4b68d6 : 0x8659d8;
        light = q.tier == 1 ? 0x84f2ee : q.tier == 2 ? CYAN : 0xdab0ff;
        accent = q.tier == 3 ? 0xff9d78 : GOLD;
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

    void vertex(Vec3 p, int rgb, double alpha) {
        int a = (int) (255 * sat(alpha * opacity));
        out.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(rgb | a << 24);
    }

    void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, double s, double e) {
        vertex(a, color, s);
        vertex(b, color, s);
        vertex(c, color, e);
        vertex(d, color, e);
        vertex(d, color, e);
        vertex(c, color, e);
        vertex(b, color, s);
        vertex(a, color, s);
    }

    void flat(Vec3 a, Vec3 b, double w, int color, double alpha) {
        Vec3 diff = b.subtract(a);
        if (diff.horizontalDistanceSqr() < 1e-7)
            return;
        Vec3 side = diff.cross(Y).normalize().scale(w * .5);
        quad(a.add(side), a.subtract(side), b.subtract(side), b.add(side), color, alpha, alpha);
    }

    void silk(Vec3 a, Vec3 b, double w, int color, double start, double end) {
        Vec3 diff = b.subtract(a);
        if (diff.lengthSqr() < 1e-7)
            return;
        Vec3 v = diff.normalize();
        Vec3 u = v.cross(abs(v.y) > .91 ? Z : Y).normalize().scale(w * .5);
        Vec3 z = v.cross(u);
        quad(a.add(u), a.subtract(u), b.subtract(u), b.add(u), color, start, end);
        quad(a.add(z), a.subtract(z), b.subtract(z), b.add(z), color, start, end);
    }

    /** Crisp 4-sided vanilla Beacon-style square beam with bright core and clean faceted sheath. */
    void beaconBeam(Vec3 a, Vec3 b, double r, int color, double strength) {
        Vec3 diff = b.subtract(a);
        if (diff.lengthSqr() < 1e-7)
            return;
        Vec3 v = diff.normalize();
        Vec3 u = v.cross(abs(v.y) > .91 ? Z : Y).normalize();
        Vec3 z = v.cross(u);
        double[] radii = { r * 1.55, r * 0.58 };
        int[] cols = { color, WHITE };
        double[] alphas = { 0.38 * strength, 0.92 * strength };
        for (int layer = 0; layer < 2; layer++) {
            double rad = radii[layer];
            int col = cols[layer];
            double al = alphas[layer];
            double spin = age * (layer == 0 ? 0.05 : -0.08);
            Vec3[] ca = new Vec3[4], cb = new Vec3[4];
            for (int k = 0; k < 4; k++) {
                double ang = spin + k * PI / 2 + PI / 4;
                Vec3 off = u.scale(cos(ang) * rad).add(z.scale(sin(ang) * rad));
                ca[k] = a.add(off);
                cb[k] = b.add(off);
            }
            for (int k = 0; k < 4; k++) {
                int kn = (k + 1) & 3;
                quad(ca[k], ca[kn], cb[kn], cb[k], col, al, al * 0.72);
            }
        }
    }

    /** Crisp stepped vanilla-style lightning bolt (clean white core + tight outer envelope, no fog bloom). */
    void stepBolt(Vec3 a, Vec3 b, double w, int col, double alpha, int segs, double seed) {
        Vec3 d = b.subtract(a);
        if (d.lengthSqr() < 1e-4)
            return;
        Vec3 v = d.normalize();
        Vec3 perp = v.cross(abs(v.y) > 0.9 ? X : Y).normalize();
        Vec3 perp2 = v.cross(perp).normalize();
        Vec3 prev = a;
        double jitter = min(0.38, d.length() * 0.055);
        double tickSeed = floor(age * 0.5) + seed;
        for (int i = 1; i <= segs; i++) {
            double t = (double) i / segs;
            Vec3 p = a.lerp(b, t);
            if (i < segs) {
                // Snapped angular offsets for crisp voxel-lightning silhouette
                double s1 = round(sin(i * 11.7 + tickSeed * 3.3) * 2.0) * 0.5 * jitter;
                double s2 = round(cos(i * 8.9 + tickSeed * 4.1) * 2.0) * 0.5 * jitter;
                p = p.add(perp.scale(s1)).add(perp2.scale(s2));
            }
            silk(prev, p, w * 1.75, col, 0.52 * alpha, 0.34 * alpha);
            silk(prev, p, w * 0.55, WHITE, 0.95 * alpha, 0.75 * alpha);
            prev = p;
        }
    }

    void arc(Vec3 c, double r, double w, double a, double total, int n, int col, double alpha) {
        Vec3 b = c.add(dir(a).scale(r));
        for (int i = 1; i <= n; i++) {
            Vec3 d = c.add(dir(a + total * i / n).scale(r));
            flat(b, d, w, col, alpha);
            b = d;
        }
    }

    /** Crisp polygonal astrolabe ring (octagonal/12-sided Minecraft geometric clarity, optional dashed ticks). */
    void polyRing(Vec3 c, double r, double w, double turn, int sides, int col, double alpha, boolean dashed) {
        for (int i = 0; i < sides; i++) {
            double a0 = turn + i * TAU / sides, a1 = turn + (i + 1) * TAU / sides;
            Vec3 p0 = c.add(dir(a0).scale(r)), p1 = c.add(dir(a1).scale(r));
            if (dashed) {
                Vec3 m0 = p0.lerp(p1, 0.14), m1 = p0.lerp(p1, 0.86);
                flat(m0, m1, w, col, alpha);
            } else {
                flat(p0, p1, w, col, alpha);
            }
        }
    }

    void annulus(Vec3 c, double inner, double outer, double from, double span, int col, double alpha) {
        int segments = (int) max(8, ceil(24 * span / TAU));
        for (int i = 0; i < segments; i++) {
            Vec3 a = dir(from + span * i / segments), b = dir(from + span * (i + 1) / segments);
            quad(c.add(a.scale(inner)), c.add(b.scale(inner)), c.add(b.scale(outer)), c.add(a.scale(outer)), col,
                    alpha * .20, alpha);
        }
    }

    /** Sharp 4-sided diamond voxel crystal obelisk (authentic Minecraft facet silhouette). */
    void crystal(Vec3 c, double radius, double height, double rot, int tone, double alpha) {
        Vec3 top = c.add(0, height, 0), bottom = c.add(0, -height * .48, 0);
        for (int i = 0; i < 4; i++) {
            Vec3 a = c.add(dir(rot + i * PI / 2).scale(radius)), b = c.add(dir(rot + (i + 1) * PI / 2).scale(radius));
            quad(a, b, top, top, i % 2 == 0 ? light : tone, alpha * (.40 + (i % 2) * .18), .18 * alpha);
            quad(b, a, bottom, bottom, tone, alpha * .48, .06 * alpha);
            silk(a, top, .028, WHITE, .82 * alpha, .20 * alpha);
        }
    }

    /** Refined Eastern Celestial Astrolabe sigil: crisp polygonal frame, cardinal diamond ticks, low clutter. */
    void astrolabe(Vec3 c, double r, double turn, int sides, double level) {
        polyRing(c, r, .072, turn, sides, light, .82 * level, false);
        polyRing(c, r * .92, .034, -turn * 0.6, sides, accent, .68 * level, true);
        for (int i = 0; i < sides; i++) {
            double a = turn + i * TAU / sides;
            Vec3 v = dir(a), l = dir(a + PI / 2);
            Vec3 tip = c.add(v.scale(r * 1.08)), inner = c.add(v.scale(r * .84));
            if (i % 2 == 0) {
                Vec3 mid = c.add(v.scale(r * .96));
                flat(inner, mid.add(l.scale(r * .045)), .042, accent, .78 * level);
                flat(inner, mid.subtract(l.scale(r * .045)), .042, accent, .78 * level);
                flat(mid.add(l.scale(r * .045)), tip, .038, WHITE, .85 * level);
                flat(mid.subtract(l.scale(r * .045)), tip, .038, WHITE, .85 * level);
            } else {
                flat(c.add(v.scale(r * .94)), c.add(v.scale(r * 1.03)), .036, light, .65 * level);
            }
        }
    }

    void diamondFloor(Vec3 c, double r, double w, double rot, int col, double alpha) {
        polyRing(c, r, w, rot, 4, col, alpha, false);
    }

    void windRing(Vec3 center, double r, double w, int col, double alpha) {
        Vec3 prev = null;
        for (int i = 0; i <= 8; i++) {
            double a = i * TAU / 8 + age * 0.14;
            Vec3 p = center.add(cos(a) * r, sin(a) * r, 0);
            if (prev != null)
                silk(prev, p, w, col, alpha, alpha);
            prev = p;
        }
    }

    private double moveEnvelope(Move m) {
        double windDur = max(8., m.wind - (m == Move.TAIL ? 0 : (q.tier - 1) * 4.));
        double prog = sat(1 + clock / windDur);
        double fadeIn = smooth(prog * 4.2);
        double fadeOut = smooth(1 - max(0, clock - m.duration() + 1) / 14.);
        return fadeIn * fadeOut;
    }

    static double windupHaloAlpha(Move m, double clock, int tier) {
        if (m == null)
            return 0.;
        double windDur = max(8., m.wind - (m == Move.TAIL ? 0 : (tier - 1) * 4.));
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
        var v = new org.joml.Vector3f(local).rotate(q.rig.r()[part]).add(q.rig.p()[part]);
        return new Vec3(v.x + q.ox, v.y + q.oy + Flight.RENDER_Y_OFFSET, v.z + q.oz);
    }

    private Vec3 axis(int part, org.joml.Vector3f local) {
        var v = new org.joml.Vector3f(local).rotate(q.rig.r()[part]);
        return new Vec3(v.x, v.y, v.z);
    }

    private void crown(double wind) {
        if (q.rig == null || q.fade > 0)
            return;
        // Draw the light on the raised diamond, in the pose of the skull.
        int h = Flight.HEAD;
        Vec3 x = axis(h, Flight.SEAL_X), z = axis(h, Flight.SEAL_Z), normal = axis(h, Flight.SEAL_Y);
        Vec3 center = anchor(h, Flight.SEAL).add(normal.scale(.055));
        double pulse = smooth(q.roar / 10) * smooth((45 - q.roar) / 12);
        double strength = sealPower(q.tier, q.broken, wind, pulse);
        boolean exposed = Battle.exposed(q.move, clock);
        int tint = exposed ? GOLD : q.jade ? 0x72f5e7 : 0xc5a7ff;
        if (exposed) {
            strength = 1;
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 edge = center.add(x.scale(sign * .88)).add(normal.scale(.24));
                stepBolt(center, edge, .087, GOLD, .94, 4, sign * 5);
                stepBolt(edge, edge.subtract(z.scale(.91)), .055, WHITE, .82, 4, sign * 9);
            }
        }
        Vec3 u = x.scale(.127), v = z.scale(.127);
        quad(center.add(u).add(v), center.add(u).subtract(v), center.subtract(u).subtract(v), center.subtract(u).add(v),
                tint, strength, strength);
        if (q.broken)
            return;
        // Outline the larger gem just below the raised central stone.
        Vec3 rim = center.subtract(normal.scale(.055));
        for (int j = 0; j < 4; j++) {
            Vec3 a = (j < 2 ? x : x.scale(-1)).scale(.26);
            Vec3 b = (j % 3 == 0 ? z : z.scale(-1)).scale(.26);
            Vec3 d = j % 2 == 0 ? b : a;
            silk(rim.add(a).add(b), rim.add(a).add(b).subtract(d.scale(2)), .027 + .043 * strength, tint, strength,
                    strength);
        }
        if (wind < .01)
            return;
        for (int s = 0; s < 2; s++) {
            Vec3 side = q.headUp.cross(q.headFwd).normalize().scale(s == 0 ? 1 : -1);
            if (iceMove(q.move)) {
                int part = 3 + s;
                var locks = Flight.LOCKS[s];
                // Thin frost follows the outer faces of each lock, growing toward the tip.
                for (int j = 0; j < locks.length; j += 3) {
                    double w = smooth(wind * 1.35 - j * .037);
                    Vec3 a = anchor(part, locks[j]), b = anchor(part, locks[j + 1]), c = anchor(part, locks[j + 2]);
                    Vec3 outward = b.subtract(q.headOrigin)
                            .subtract(q.headFwd.scale(b.subtract(q.headOrigin).dot(q.headFwd))).normalize();
                    a = a.add(outward.scale(.272));
                    b = b.add(outward.scale(.174));
                    c = c.add(outward.scale(.071));
                    silk(a, a.lerp(b, min(1, w * 2)), .105, 0x74daff, .26 * w, .80 * w);
                    if (w > .5) {
                        Vec3 mid = b.lerp(c, .4), tip = b.lerp(c, w * 2 - 1);
                        Vec3 edge = outward.cross(c.subtract(b)).normalize().scale(.11 * (w * 2 - 1));
                        quad(b, mid.add(edge), tip, mid.subtract(edge), 0x66dbff, .36 * w, .68 * w);
                        silk(b, tip, .076, WHITE, .75 * w, .52 * w);
                    }
                    if (w > .68) {
                        Vec3 along = c.subtract(b).normalize();
                        Vec3 end = c.add(along.scale(.72 * (w - .68) / .32));
                        Vec3 ridge = c.add(outward.scale(.10)), foot = c.subtract(along.scale(.29));
                        quad(foot, ridge, end, c.subtract(outward.scale(.10)), 0x8aeaff, .75 * w, .41 * w);
                        silk(c, end, .08, WHITE, .94 * w, .23 * w);
                    }
                }
            }
            if (stormMove(q.move)) {
                // Work in the moving whisker frames, so the arc stays attached in a bank.
                for (int line = 0; line < 2; line++) {
                    var points = line == 0 ? Flight.HORNS[s] : Flight.WHISKERS[s];
                    int part = line == 0 ? h : 5 + s;
                    Vec3 prev = null;
                    for (int j = 0; j < points.length; j++) {
                        Vec3 p = anchor(part, points[j]);
                        double offset = line == 0 ? .237 - .037 * j : .083;
                        p = p.add(side.scale(offset)).add(q.headUp.scale(offset * .48));
                        if (prev != null)
                            stepBolt(prev, p, line == 0 ? .085 : .048, tint, wind * (line == 0 ? .96 : .73), 4,
                                    j + 13 * s + 23 * line);
                        prev = p;
                    }
                }
            }
        }
    }

    /** Charge the moving pearl in three beats. Leave the eyes and the dive path clear. */
    private void stormPearl() {
        if (q.rig == null || q.broken || clock > EclipseIce.IMPACT)
            return;
        double untilHit = (clock < 4 ? 0 : clock < 28 ? 24 : EclipseIce.IMPACT) - clock;
        double power = smooth((20 - untilHit) / 16) * smooth((untilHit + 4) / 4);
        if (power < .005)
            return;
        var p = Flight.joint(q.rig, Flight.PEARL, Flight.PEARL);
        Vec3 pearl = new Vec3(p.x + q.ox, p.y + q.oy + Flight.RENDER_Y_OFFSET, p.z + q.oz);
        int tint = q.jade ? CYAN : 0xab91ff;
        for (int i = 0; i < 5; i++) {
            // Short, stepped strokes contract towards the pearl and discharge through the whiskers.
            double angle = i * TAU / 5 + age * .116;
            Vec3 radial = dir(angle);
            Vec3 tip = pearl.add(radial.scale(.96 + 1.24 * (1 - power))).add(0, .83 * sin(angle * 2), 0);
            Vec3 foot = pearl.add(dir(angle + .82).scale(.85)).add(0, .55 * cos(angle * 2), 0);
            stepBolt(foot, tip, .052 + .057 * power, tint, .82 * power, 4, i + 41);
        }
        if (power > .57) {
            for (int i = 0; i < 2; i++) {
                var points = Flight.WHISKERS[i];
                Vec3 start = anchor(5 + i, points[points.length / 2]);
                stepBolt(start, pearl, .084, CYAN, .82 * smooth((power - .57) / .43), 8, 63 + i);
            }
        }
    }

    /** Windup-only celestial halo centered strictly behind the dragon's skull. */
    void court() {
        double env = windupHaloAlpha(q.move, clock, q.tier);
        crown(env);
        if (q.move == Move.ECLIPSE)
            stormPearl();
        else if (env > 0.005) {
            double haloAlpha = 0.78 * env;
            Vec3 fwd = q.headFwd.lengthSqr() > 1e-4 ? q.headFwd.normalize() : dir(q.bodyYaw);
            Vec3 upRef = q.headUp.lengthSqr() > 1e-4 ? q.headUp.normalize() : Y;
            Vec3 right = upRef.cross(fwd);
            if (right.lengthSqr() < 1e-4)
                right = Y.cross(fwd);
            if (right.lengthSqr() < 1e-4)
                right = X;
            right = right.normalize();
            Vec3 up = fwd.cross(right).normalize();
            Vec3 hub = q.headOrigin.add(fwd.scale(-1.25 * Flight.SIZE)).add(up.scale(0.70 * Flight.SIZE));
            double spin = age * .018;
            double rad = (1.65 + 0.35 * env) * Flight.SIZE;
            // Single crisp dashed octagonal astrolabe halo
            for (int i = 0; i < 8; i++) {
                double a0 = spin + i * TAU / 8, a1 = spin + (i + 1) * TAU / 8;
                Vec3 p0 = hub.add(right.scale(rad * cos(a0))).add(up.scale(rad * sin(a0)));
                Vec3 p1 = hub.add(right.scale(rad * cos(a1))).add(up.scale(rad * sin(a1)));
                silk(p0.lerp(p1, 0.12), p0.lerp(p1, 0.88), .034 * Flight.SIZE, i % 2 == 0 ? accent : light, haloAlpha,
                        haloAlpha);
            }
            // 4 crisp cardinal voxel diamond crystals
            for (int i = 0; i < 4; i++) {
                double a = i * PI / 2 - spin * 1.4;
                Vec3 p = hub.add(right.scale((rad + 0.32 * Flight.SIZE) * cos(a)))
                        .add(up.scale((rad + 0.32 * Flight.SIZE) * sin(a)));
                crystal(p, .13 * Flight.SIZE, .30 * Flight.SIZE, a, i % 2 == 0 ? accent : light, haloAlpha * 1.05);
            }
        }
        if (q.roar > 0) {
            // Two counter-rotating ice orbits peak on the audible downbeat. Keep the face clear.
            double power = smooth((45 - q.roar) / 18) * smooth(q.roar / 12);
            double release = easeOut((24 - q.roar) / 24);
            Vec3 axis = q.headFwd.normalize(), up = q.headUp.normalize(), side = up.cross(axis).normalize();
            Vec3 hub = q.headOrigin.subtract(axis.scale(2.8)).add(up.scale(1.25));
            for (int layer = 0; layer < 2; layer++) {
                double radius = 3.6 + layer * .94 + release * (layer == 0 ? 5 : 8);
                int n = 8 + layer * 8;
                double rot = age * (layer == 0 ? .043 : -.031);
                for (int i = 0; i < n; i++) {
                    double a = rot + i * TAU / n, b = rot + (i + .72) * TAU / n;
                    Vec3 p = hub.add(side.scale(radius * cos(a))).add(up.scale(radius * sin(a)));
                    Vec3 v = hub.add(side.scale(radius * cos(b))).add(up.scale(radius * sin(b)));
                    silk(p, v, layer == 0 ? .077 : .043, layer == 0 ? accent : light, power * .82, power * .27);
                    if (layer == 1 && i % 2 == 0)
                        crystal(p, .17, .55 + power * .32, a, light, power * .87);
                }
            }
        }
        // Crisp starburst on phase shift / stagger break / death
        if (q.flash > 0 || q.fade > 0) {
            double z = q.fade > 0 ? q.fade : 1 - (q.flash % 17) / 17;
            Vec3 point = q.headOrigin;
            for (int i = 0; i < 16; i++) {
                Vec3 v = dir(TAU * i / 16).add(0, .65 * sin(i * 1.9), 0).normalize();
                silk(point.add(v.scale((1.1 + z * 2.6) * Flight.SIZE)),
                        point.add(v.scale((2.0 + z * 5.2) * Flight.SIZE)), .11 * Flight.SIZE,
                        i % 2 == 0 ? accent : WHITE, 1 - z, 0);
            }
        }
    }

    /** Clean chevron-guided ground runway (low alpha wash + sharp borders + gliding directional chevrons). */
    void lane(Vec3 c, Vec3 dir, double width, double len, double power, boolean strike) {
        Vec3 side = dir.cross(Y).scale(width), end = c.add(dir.scale(len));
        quad(c.add(side), c.subtract(side), end.subtract(side), end.add(side), ice, .10, .20);
        for (int j : new int[] { -1, 1 }) {
            Vec3 u = side.scale(j);
            flat(c.add(u), end.add(u), .095, light, .86);
            flat(c.add(u.scale(0.86)), end.add(u.scale(0.86)), .035, accent, .65);
        }
        // Animated stepped chevrons (>>>) gliding forward along the lane
        int nChev = max(2, (int) (len / 4.2));
        for (int i = 0; i < nChev; i++) {
            double dist = ((i * 4.2 + age * 0.32) % max(2.0, len));
            Vec3 tip = c.add(dir.scale(dist));
            Vec3 back = tip.subtract(dir.scale(min(1.4, dist))).add(0, 0.02, 0);
            double chevA = 0.78 * sin(PI * sat(dist / max(1.0, len)));
            flat(back.add(side.scale(0.72)), tip.add(0, 0.02, 0), .065, accent, chevA);
            flat(back.subtract(side.scale(0.72)), tip.add(0, 0.02, 0), .065, accent, chevA);
        }
        if (strike) {
            beaconBeam(c.add(0, .55, 0), end.add(0, .55, 0), .38, light, power);
            for (int i = 2; i < len; i += 3)
                crystal(c.add(dir.scale(i)), .38, 1.85 * power, i * .8, ice, power);
        }
    }

    void burst(Vec3 c, double r, boolean inside, double elapsed) {
        boolean hit = elapsed >= 0;
        double t = hit ? sat(1 - elapsed / 14.) : sat((elapsed + 32) / 32.);
        if (inside)
            annulus(c, 0, r, 0, TAU, ice, .18);
        else
            annulus(c, r, 11.3, 0, TAU, ice, .17);
        astrolabe(c, r, age * .020, 8, 0.95);
        if (!inside)
            astrolabe(c, 11.3, -age * .014, 12, 0.92);
        if (!hit) {
            diamondFloor(c, r * (1 - .82 * easeIn(t)), .075, age * .035, accent, 0.92);
        } else if (inside) {
            // Keep the centre readable for players standing inside the strike.
            for (int j = 0; j < 3 && t > 0; j++) {
                Vec3 root = c.add(dir(j * TAU / 3 + .4).scale(r * .8));
                stepBolt(root, root.add(0, 2.6 * t, 0), .095, light, .84 * t, 5, j + 12);
            }
            for (int j = 0; j < 4; j++) {
                double a = j * PI / 2 + PI / 4;
                crystal(c.add(dir(a).scale(r * 0.72)), .28, 1.4 * easeOut(t), a, light, easeOut(t));
            }
        } else {
            for (int i = 0; i < 12; i++) {
                double a = i * TAU / 12;
                crystal(c.add(dir(a).scale(6.8 + sin(i * 2) * 1.5)), .44, 3.4 * t, a, ice, t);
            }
        }
    }

    void drawMove() {
        Move m = q.move;
        if (m == null || q.marks.isEmpty())
            return;
        if (m == Move.ECLIPSE) {
            // Stay in world axes so the ice pixels and the six fractures agree with the block grid.
            Vec3 floor = q.anchor.add(0, .02, 0);
            Vec3 target = q.marks.getFirst();
            opacity = moveEnvelope(m);
            eclipse(floor, floor.add(target.x, 0, target.z));
            return;
        }
        Vec3 ground = q.anchor.yRot((float) q.aimYaw).add(0, .02, 0);
        Vec3 body = new Vec3(q.ox, q.oy, q.oz).yRot((float) q.aimYaw);
        Vec3 mark = ground.add(q.marks.getFirst().yRot((float) q.aimYaw));
        boolean hit = clock >= 0;
        double windDur = max(8., m.wind - (m == Move.TAIL ? 0 : (q.tier - 1) * 4.));
        double progress = sat(1 + clock / windDur);
        double accelProg = easeIn(progress);
        double flare = sat(1 - clock / 14.);
        opacity = moveEnvelope(m);
        if (!hit) {
            // Clean 4-crystal converging charge around the dragon + crisp origin compass
            astrolabe(ground, 1.9 + 0.6 * smooth(progress), age * .028, 8, .78);
            for (int i = 0; i < 4; i++) {
                Vec3 d = dir(i * PI / 2 + age * .075);
                crystal(body.add(0, 1.65, 0).add(d.scale(3.1 - 2.05 * accelProg)).add(0, .28 * sin(age * .20 + i), 0),
                        .16, .54, age * .08 + i, light, .86);
            }
        }
        switch (m) {
        case DASH -> {
            if (!hit)
                lane(ground, Z, 2.45, mark.horizontalDistance(), 1, false);
            else {
                double streakFade = smooth(1 - max(0, clock - m.duration() + 1) / 10.);
                // Crisp octagonal Breeze-style wind rings trailing behind body
                for (int i = 0; i < 3; i++) {
                    double zOff = -1.2 - i * 2.1;
                    windRing(body.add(0, 1.35, zOff), 1.55 + i * 0.35, .075, i == 0 ? WHITE : light,
                            (0.82 - i * 0.18) * streakFade);
                }
                // Floor-flush fractured ice-lightning crack along the dive lane (zero camera clip)
                Vec3 laneStart = new Vec3(ground.x, ground.y + 0.09, ground.z);
                Vec3 laneEnd = new Vec3(mark.x, ground.y + 0.09, mark.z);
                Vec3 laneDelta = laneEnd.subtract(laneStart);
                if (laneDelta.horizontalDistanceSqr() > 1e-4) {
                    Vec3 prev = laneStart;
                    Vec3 laneSide = laneDelta.cross(Y).normalize();
                    for (int i = 1; i <= 8; i++) {
                        double t = i / 8.0;
                        Vec3 p = laneStart.lerp(laneEnd, t);
                        if (i < 8)
                            p = p.add(laneSide.scale(round(sin(i * 10.7 + floor(age * 0.5) * 3.1) * 2.0) * 0.22));
                        flat(prev, p, .13, CYAN, 0.78 * streakFade);
                        flat(prev, p, .045, WHITE, 0.95 * streakFade);
                        prev = p;
                    }
                }
            }
        }
        case FROST -> {
            double h = toRadians(Battle.FROST_EDGE);
            annulus(ground, 1.5, Battle.FROST_REACH, -h, h * 2, ice, .14 + .10 * accelProg);
            arc(ground, Battle.FROST_REACH, .095, -h, h * 2, 16, light, 0.90);
            for (int sign : new int[] { -1, 1 }) {
                Vec3 edge = dir(sign * h);
                flat(ground.add(edge.scale(1.5)), ground.add(edge.scale(Battle.FROST_REACH)), .10, light, .88);
            }
            if (!hit) {
                arc(ground, 16.5 * accelProg, .10, -h, h * 2, 16, accent, .88);
            } else {
                double sweep = Battle.breathAngle(clock);
                Vec3 ray = dir(sweep);
                double env = smooth(clock / 2.) * smooth((18. - clock) / 4.);
                Vec3 muzzle = body.add(0, 1.25, 0).add(ray.scale(1.1));
                Vec3 impact = ground.add(ray.scale(17)).add(0, 0.40, 0);
                beaconBeam(muzzle, impact, .36, light, 0.92 * env);
                stepBolt(muzzle, impact, .09, accent, 0.85 * env, 6, 2.1);
                for (int i = 3; i <= 16; i += 3) {
                    Vec3 p = ground.add(ray.scale(i));
                    crystal(p, .36, 1.65 * env, sweep + i * 0.5, ice, env);
                }
            }
        }
        case TAIL -> {
            double s = Battle.SWEEP;
            annulus(ground, 3, 15, -s, 2 * s, ice, (.12 + .14 * accelProg) * flare);
            for (int sign : new int[] { -1, 1 }) {
                Vec3 v = dir(sign * s);
                flat(ground.add(v.scale(3)), ground.add(v.scale(15)), .085, accent, 0.85 * flare);
            }
            arc(ground, 3, .065, -s, 2 * s, 16, light, flare);
            arc(ground, 15, .095, -s, 2 * s, 24, accent, flare);
            double uSweep = sat((clock + 6) / 12.);
            double easedSweep = uSweep * 0.35 + smooth(uSweep) * 0.65;
            double front = s * (1 - 2 * easedSweep);
            if (clock >= -8) {
                for (int j = 0; j < 4; j++) {
                    double r = 4.5 + 3.1 * j;
                    Vec3 c = ground.add(0, .22 + .10 * sin(clock * .4 + j), 0);
                    for (int n = 0; n < 18; n++) {
                        double a = front + n * .065;
                        if (a > s)
                            break;
                        double k = (1 - n / 18.) * smooth((clock + 8) / 3.) * smooth((14 - clock) / 8.);
                        flat(c.add(dir(a).scale(r)), c.add(dir(a + .065).scale(r)), .26 * k,
                                j % 2 == 0 ? WHITE : accent, k);
                    }
                    crystal(c.add(dir(front).scale(r)), .18, .68, age * .35, WHITE, flare);
                }
            }
        }
        case RING -> {
            annulus(ground, 3.25, 12, 0, TAU, ice, .16);
            astrolabe(ground, 3.25, age * .016, 8, 0.92);
            astrolabe(ground, 12, -age * .014, 12, 0.92);
            polyRing(ground, 3.25 + accelProg * 8.75, .11, age * 0.02, 12, accent, .80, false);
            if (hit) {
                double rPulse = clock < 10 ? sat(1 - clock / 10.) : sat(1 - (clock - 10) / 10.);
                for (int i = 0; i < 12; i++) {
                    double a = i * TAU / 12 + age * 0.05;
                    crystal(ground.add(dir(a).scale(5.2 + 4.8 * (1 - rPulse))), .42, 2.8 * rPulse, a, ice, rPulse);
                }
                for (int i = 0; i < 6; i++) {
                    double a1 = age * 0.22 + i * TAU / 6, a2 = a1 + 0.55;
                    stepBolt(ground.add(dir(a1).scale(7.6)).add(0, 0.75, 0),
                            ground.add(dir(a2).scale(8.2)).add(0, 1.15, 0), .09, LILAC, 0.88 * rPulse, 4, i * 2.3);
                }
            }
        }
        case HAIL, THUNDER -> {
            double showPulse;
            if (m == Move.HAIL)
                showPulse = clock < 1 ? clock : clock - 12;
            else if (clock < 0)
                showPulse = clock;
            else if (clock < 15)
                showPulse = clock < 1 ? clock : clock - 15;
            else if (clock < 30)
                showPulse = clock < 16 ? clock - 15 : clock - 30;
            else
                showPulse = clock - 30;
            for (int idx = 0; idx < q.marks.size(); idx++) {
                Vec3 pos = ground.add(q.marks.get(idx).yRot((float) q.aimYaw));
                burst(pos, m == Move.HAIL ? 2.85 : 2.62, true, showPulse);
                if (m == Move.THUNDER) {
                    if (showPulse < 0)
                        stepBolt(pos, pos.add(0, 16, 0), .06, LILAC, 0.65, 7, idx * 3.7);
                    else
                        stepBolt(pos, pos.add(0, 16, 0), .13, LILAC, sat(1 - showPulse / 9.), 8, idx * 3.7);
                } else {
                    if (!hit)
                        crystal(pos.add(0, 6.5 - accelProg * 4.6, 0), .46, 1.35, age * .11, ice, .95);
                    else
                        stepBolt(pos, pos.add(0, 12, 0), .11, CYAN, sat(1 - showPulse / 9.), 7, idx * 4.1);
                }
            }
        }
        case LANCE -> {
            Vec3 off = mark.subtract(ground);
            double len = max(4.0, off.horizontalDistance());
            Vec3 dir1 = off.horizontalDistanceSqr() > 1e-4 ? new Vec3(off.x, 0, off.z).normalize() : Z;
            if (!hit)
                lane(ground, dir1, Battle.BITE_RADIUS, len, 1, false);
            else {
                double streakFade = smooth(1 - max(0, clock - m.duration() + 1) / 10.);
                if (clock < 14 || clock >= Battle.RETURN_BITE) {
                    for (int i = 0; i < 2; i++) {
                        windRing(body.add(0, 1.3, -1.2 - i * 2.2), 1.4 + i * 0.3, .07, CYAN,
                                (0.80 - i * 0.2) * streakFade);
                    }
                }
                boolean route = q.marks.size() == 4;
                if (route) {
                    Vec3 start = q.marks.get(2).horizontal().yRot((float) q.aimYaw);
                    Vec3 path = q.marks.get(3).horizontal().yRot((float) q.aimYaw).subtract(start);
                    lane(ground.add(start), path.normalize(), Battle.BITE_RADIUS, path.length(), 1, false);
                }
                if (clock >= 5) {
                    int count = route ? 2 : q.marks.size();
                    for (int idx = 0; idx < count; idx++) {
                        Vec3 pos = ground.add(q.marks.get(idx).yRot((float) q.aimYaw));
                        double wakeAge = clock - Battle.lanceWakeTick(idx);
                        if (wakeAge >= 12.)
                            continue;
                        burst(pos, 2.55, true, wakeAge);
                        if (wakeAge < 0)
                            stepBolt(pos, pos.add(0, 10, 0), .06, LILAC, 0.60 * streakFade, 6, idx * 5.2);
                    }
                }
            }
        }
        case STAR -> {
            boolean second = clock > 3.5;
            double pulse = second ? clock - 24 : clock;
            for (int i = 0; i < 6; i++) {
                Vec3 ray = dir(Battle.ray(i, second));
                double pwr = sat(1 - pulse / 13.);
                lane(ground, ray, .88, 17, pwr, pulse >= 0);
            }
            astrolabe(ground, 6.4, -age * .015, 12, .85);
            polyRing(ground, 17, .072, age * .01, 12, accent, .86, false);
        }
        case WAVE -> waves(ground, clock);
        case PETAL -> {
            if (clock > 4)
                burst(mark, 3.95, false, clock - 24);
            else
                burst(mark, 3.95, true, clock);
        }
        }
    }

    private void eclipse(Vec3 ground, Vec3 target) {
        FrostFloor iceFloor = new FrostFloor(pose, out, clock < 29 ? target : ground, opacity);
        int frost = q.jade ? 0x52e7cf : 0x7abaff;
        if (clock < 29) {
            // Alternate the safe zone without a vertical beam through the camera.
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
            // Forks creep inwards while the head drops, then propagate out from contact.
            double radius = t < 0 ? 6.5 : 6.5 + 2.5 * easeOut(t / 9);
            fractures(iceFloor, ground, 0, radius, pressure * fade, frost);
            if (t < 0) {
                iceFloor.rim(.85 + 5.8 * (1 - pressure), frost, .92);
                iceFloor.band(0, 1.2, WHITE, .42 * pressure);
            }
        }
        if (burst > 0) {
            for (int i = 0; i < 7; i++) {
                Vec3 ray = dir(TAU * (i + .17) / 7);
                Vec3 base = ground.add(ray.scale(1.1));
                Vec3 elbow = ground.add(ray.scale(3.6)).add(0, 1.4 + .85 * cos(7.4 * i), 0);
                Vec3 end = ground.add(ray.scale(5.8 + 1.1 * sin(i * 9.))).add(0, .15, 0);
                stepBolt(base, elbow, .14, frost, burst, 5, i);
                stepBolt(elbow, end, .11, LILAC, .82 * burst, 5, i + 11);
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
                    stepBolt(start, top, .146, frost, heave, 5, i + 20);
                    stepBolt(top, end, .086, LILAC, heave, 5, i + 28);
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
                flat(front.add(side), front.subtract(side), .2, WHITE, .87);
            } else {
                Vec3 crest = ground.add(ray.scale(7.8)).add(0, 1.65 * fade, 0);
                stepBolt(tip, crest, .18, LILAC, fade, 7, i + 44);
                stepBolt(crest, root, .14, WHITE, fade, 6, i + 51);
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

    /** Faceted expanding ice-ridge shockwave with sharp voxel ice teeth along the wave crest. */
    void waves(Vec3 base, double tick) {
        double r = tick < 0 ? 1.1 : Battle.wave(q.move == Move.WAVE ? Battle.waveTick(tick) : tick);
        polyRing(base, r, .12, age * .015, 16, WHITE, .92, false);
        polyRing(base, max(0.2, r - .45), .08, -age * .012, 16, light, .76, true);
        annulus(base, max(0, r - .7), r + .7, 0, TAU, ice, .24);
        if (tick >= 0) {
            for (int j = 0; j < 16; j++) {
                double a = j * TAU / 16 + age * 0.02;
                Vec3 p = base.add(dir(a).scale(r));
                crystal(p, .24, .95 + .25 * cos(j * 2), a, light, .86);
            }
        } else {
            diamondFloor(base, 3.6 + .45 * sin(age * .1), .075, age * .03, accent, 0.92);
        }
    }
}
