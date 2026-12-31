package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.Jixue;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.Telegraph;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;

/**
 * Authentic Minecraft voxel combat ice geometry using vanilla packed_ice textures.
 * Zero block placement or entity overhead; purely client-side textured 3D voxel clusters,
 * stepped glacier ridges, falling voxel meteors, and ballistic shattered ice cubes.
 */
public final class EclipseIce {
    static final int IMPACT = Battle.SLAM;
    private static final Identifier PACKED_ICE = Identifier.withDefaultNamespace("textures/block/packed_ice.png");
    private static final Identifier IRIS = Jixue.id("textures/entity/storm_iris.png");
    private static final double TAU = PI * 2;
    private static final int SIDES = 9;
    private final VertexConsumer out;
    private final PoseStack.Pose pose;
    private final FrostArt.Cue cue;
    private final int base, middle, crest, packedLight;
    private final Vec3 origin;
    private final double time;

    static void submit(FrostArt.Cue cue, PoseStack poses, SubmitNodeCollector collector) {
        Move m = cue.cast().move();
        if (m == Move.ECLIPSE) {
            double t = cue.cast().time() - IMPACT;
            if (cue.cast().time() >= Battle.OPEN_EYE && cue.cast().time() < Battle.CLOSE_EYE) {
                collector.submitCustomGeometry(poses, RenderTypes.entityCutoutCull(IRIS),
                        (matrix, vertices) -> iris(cue, matrix, vertices));
            }
            if (eyeFade(cue.cast().time()) > .01)
                collector.submitCustomGeometry(poses, RenderTypes.entityTranslucentEmissive(StormClouds.SNOW),
                        (matrix, vertices) -> lids(cue, matrix, vertices));
            if (t < -14 || t >= 20)
                return;
            collector.submitCustomGeometry(poses, RenderTypes.entityCutoutCull(PACKED_ICE),
                    (matrix, vertices) -> new EclipseIce(cue, matrix, vertices, t).drawEclipse());
            return;
        }
        double t = cue.cast().time();
        boolean visible = switch (m) {
            case HAIL -> t >= -Presentation.warningLead(m) && t < Battle.HAIL_REPEAT + 10;
            case TAIL -> t >= 0 && t < 13;
            case STAR -> t >= 0 && (t < 7 || t >= Battle.SECOND_BLOOM && t < m.duration());
            case FROST -> t > 0 && t < 22;
            case RING, PETAL, WAVE, DASH, LANCE -> t >= 0 && t < m.duration();
            default -> false;
        };
        if (visible)
            collector.submitCustomGeometry(poses, RenderTypes.entityCutoutCull(PACKED_ICE),
                    (matrix, vertices) -> new EclipseIce(cue, matrix, vertices, t).drawMoveVoxelIce());
    }

    private static void iris(FrostArt.Cue cue, PoseStack.Pose pose, VertexConsumer out) {
        Vec3 c = cue.cast().anchor();
        // Keep the luminous disc anchored to the whole six-block target, even as the lids close.
        float x = (float) c.x, y = (float) (c.y + Battle.EYE_HEIGHT - .72), z = (float) c.z;
        VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT,
                x-3, y, z-3, x+3, y, z-3, x+3, y, z+3, x-3, y, z+3, -1, -1, 0, -1, 0);
    }

    public static double eyeFade(double clock) {
        return Easing.smooth((clock - Battle.OPEN_EYE + 8) / 10) * Easing.smooth((Battle.SLAM - clock) / 9);
    }

    public static double aperture(double clock) {
        // Leave the entire iris clear as soon as arrows can strike it.
        return (3.85 + 4.35 * Easing.smooth((clock - Battle.OPEN_EYE) / 24))
                * Easing.smooth((clock - Battle.OPEN_EYE + 6) / 6)
                * Easing.smooth((Battle.SLAM - clock) / (Battle.SLAM - Battle.CLOSE_EYE));
    }

    // A recessed storm-blue socket and two curved, bevelled lids. All strips
    // share endpoints so that the opening has no sawtooth gaps at oblique angles.
    private static void lids(FrostArt.Cue cue, PoseStack.Pose pose, VertexConsumer out) {
        double half = aperture(cue.cast().time()), fade = eyeFade(cue.cast().time());
        float cx = (float) cue.cast().anchor().x, cy = (float) (cue.cast().anchor().y + 39), cz = (float) cue.cast().anchor().z;
        int ink = VoxelDraw.packArgb(cue.combat().ascended() ? 0x291e47 : 0x101f3e, .9 * fade);
        int recess = VoxelDraw.packArgb(0x142446, .36 * fade);
        int jade = VoxelDraw.packArgb(cue.combat().ascended() ? 0xb597e6 : 0x54c2c9, .77 * fade);
        int rim = VoxelDraw.packArgb(Telegraph.SOLAR_GOLD.edge, .98 * fade);
        int edge = VoxelDraw.packArgb(0xac5726, .85 * fade);
        int wash = VoxelDraw.packArgb(0x315778, 0);
        for (int sign = -1; sign <= 1; sign += 2) {
            float x = cx - 20, y = cy + 1.5f, z = cz, w = 0;
            for (int i = 1; i <= 32; i++) {
                float u = (i - 16) / 16f, arch = 1 - u * u;
                float nx = cx + u * 20, ny = cy + 1.5f - arch * 1.8f;
                float nz = cz + sign * (float) (half * arch * (.8 + arch * .2));
                float nw = sign * arch * (1.32f - .45f * arch);
                VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT,
                        x, cy+1, cz, nx, cy+1, cz, nx, ny, nz, x, y, z, recess, ink, 0, -1, 0);
                VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT,
                        x, y, z, nx, ny, nz, nx, ny-.32f, nz+nw*.45f, x, y-.32f, z+w*.45f, rim, edge, 0, -1, 0);
                VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT,
                        x, y-.32f, z+w*.45f, nx, ny-.32f, nz+nw*.45f,
                        nx, ny+.45f, nz+nw*2.2f, x, y+.45f, z+w*2.2f, ink, jade, 0, -1, 0);
                VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT,
                        x, y+.45f, z+w*2.2f, nx, ny+.45f, nz+nw*2.2f,
                        nx, ny+2, nz+nw*4, x, y+2, z+w*4, jade, wash, 0, -1, 0);
                x = nx;
                y = ny;
                z = nz;
                w = nw;
            }
        }
    }

    private EclipseIce(FrostArt.Cue cue, PoseStack.Pose pose, VertexConsumer out, double t) {
        this.cue = cue;
        this.out = out;
        this.pose = pose;
        this.origin = cue.cast().anchor();
        this.time = t;
        var colors = cue.palette();
        base = 0xff000000 | colors.ink;
        middle = 0xff000000 | colors.fill;
        crest = 0xff000000 | colors.edge;
        int blk = Math.max(8, LightCoordsUtil.block(cue.frame().lightCoords()));
        int sky = Math.max(13, LightCoordsUtil.sky(cue.frame().lightCoords()));
        packedLight = LightCoordsUtil.pack(blk, sky);
    }

    private void drawMoveVoxelIce() {
        Move m = cue.cast().move();
        double clk = time;
        switch (m) {
        case STAR -> {
            // A broken spine of packed ice lifts along each struck ray.
            // Keep the hub clear, and finish before the next pattern appears.
            boolean second = clk >= Battle.SECOND_BLOOM;
            double beat = second ? clk - Battle.SECOND_BLOOM : clk;
            double end = second ? m.duration() - Battle.SECOND_BLOOM : 7;
            double power = FrostArt.easeOut((beat + .6) / 2.3) * Easing.smooth((end - beat) / (end - 1));
            int n = cue.frame().shaderMode() || cue.frame().camDistSq() > 32 * 32 ? 3 : 5;
            for (int i = 0; i < 6; i++) {
                double a = Battle.ray(i, second);
                for (int k = 1; k <= n; k++) {
                    double u = (double) k / n;
                    double h = power * (.44 + 1.65 * u * u);
                    if (h > .08)
                        block(sin(a), cos(a), 2.0 + 13.8 * u, -.12, .39 + .19 * u, h, -.36, base, crest);
                }
            }
        }
        case WAVE -> {
            double wt = Battle.waveTick(clk);
            double r = Battle.wave(wt);
            double power = .48 + .52 * Easing.smooth((15 - wt) / 9);
            if (power <= 0.01)
                return;
            // Expanding ring of blocky textured packed_ice shockwave teeth
            int teeth = Math.clamp((int) (r * 3.8), 8, cue.frame().shaderMode() || cue.frame().camDistSq() > 32 * 32 ? 20 : 32);
            for (int i = 0; i < teeth; i++) {
                double a = i * TAU / teeth;
                double h = (0.72 + 0.45 * cos(i * 3.7)) * power;
                double w = min(0.56, 0.30 + r * 0.045);
                block(sin(a), cos(a), r, -0.10, w, h, 0.25, middle, crest);
            }
            // Epicenter stepped voxel ridges & ballistic shattered ice cubes
            if (wt < 14) {
                double epi = FrostArt.easeOut((wt + 0.5) / 2.5) * Easing.smooth((14 - wt) / 5);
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
            double since = clk - Battle.TAIL_IMPACT;
            if (since < 0)
                return;
            double power = FrostArt.easeOut((since + 1) / 2) * Easing.smooth((13 - clk) / 4);
            int n = cue.frame().shaderMode() || cue.frame().camDistSq() > 32 * 32 ? 10 : 16;
            for (int k = 0; k < n; k++) {
                double a = Battle.SWEEP * (2.0 * (k + .5) / n - 1);
                double r = Battle.tailFront(clk);
                if (power > .05)
                    block(sin(a), cos(a), r, -.11, .54, (.9 + .45 * cos(k * 3.7)) * power, .4, base, crest);
                double y = .18 + (.31 + .11 * sin(k * 3.1)) * since - .035 * since * since;
                if (y > 0)
                    cube(r - .21 * since, a - .025 * since, y, .26 * min(1, y * 2), k + since * .25);
            }
        }
        case HAIL -> {
            double pulse = FrostArt.hailPulse(clk);
            double height = FrostArt.hailHeight(clk, cue.combat().tier(), cue.combat().ascended());
            double since = clk < Battle.HAIL_REPEAT ? clk : clk - Battle.HAIL_REPEAT;
            for (int i = 0; i < cue.cast().marks().size(); i++) {
                Vec3 p = cue.cast().marks().get(i);
                if (pulse < 0)
                    meteor(p, height, clk < 0 ? clk + Presentation.warningLead(m) : clk - 1, i);
                // The first impact keeps breaking up while the second core forms overhead.
                if (since >= 0 && since < 10)
                    shatter(p, since, i + (clk >= Battle.HAIL_REPEAT ? 3.1 : 0));
            }
        }
        case FROST -> frozenWake();
        case RING, PETAL -> {
            boolean ring = m == Move.RING;
            boolean second = clk >= (ring ? 10 : Battle.SECOND_BLOOM);
            double beat = second ? clk - (ring ? 10 : Battle.SECOND_BLOOM) : clk;
            double power = FrostArt.easeOut((beat + .65) / 3) * Easing.smooth((9 - beat) / 6);
            if (power <= .02)
                return;
            Vec3 c = ring ? Vec3.ZERO : cue.cast().marks().getFirst();
            int n = ring ? 12 : 8;
            // Paired counter-leaning facets split along the outer bank on the second beat.
            double radius = ring ? (second ? 9.8 : 5.2) : second ? 7.6 : 2.45;
            for (int i = 0; i < n; i++) {
                double a = TAU * (i + (second ? .5 : 0)) / n;
                double dx = sin(a), dz = cos(a);
                double h = (1.35 + .54 * (i & 1) + .43 * sin(3.7 * i)) * power;
                double x = c.x + dx * radius, z = c.z + dz * radius;
                double lean = (second ? .55 : -.28) * h;
                box(x, c.y - .14, z, dx, dz, .66, h, lean, base, middle);
                box(x + dx * lean, c.y + h - .15, z + dz * lean,
                        dx, dz, .32, .41 * h, .29 * lean, middle, crest);
                if (cue.frame().camDistSq() < 32 * 32)
                    box(x - dz * .65, c.y - .12, z + dx * .65, dx, dz, .37, .58 * h, -.5 * lean, base, crest);
            }
        }
        case DASH, LANCE -> {
            boolean back = m == Move.LANCE && clk >= Battle.RETURN_BITE;
            // After the first pass marks are wake contacts, no longer the original goal.
            if (back && cue.cast().marks().size() != 4 || m == Move.LANCE && !back && clk >= 5)
                return;
            Vec3 start = back ? cue.cast().marks().get(2).horizontal() : Vec3.ZERO;
            Vec3 path = (back ? cue.cast().marks().get(3) : cue.cast().marks().getFirst()).horizontal().subtract(start);
            double len = path.length();
            if (len < .5)
                return;
            Vec3 axis = path.scale(1 / len);
            double age = back ? clk - Battle.RETURN_BITE : clk;
            double width = Battle.rushWidth(m, cue.bodyScale()) - .32;
            double fade = Easing.smooth(((m == Move.DASH ? 14 : 5) - age) / 3);
            for (double d = 1.5; d < min(len, 24); d += 2.7) {
                double lift = Easing.smooth((age * (m == Move.DASH ? .11 : .27) - d / len) * 2) * fade;
                if (lift <= .02)
                    continue;
                for (int s = -1; s <= 1; s += 2) {
                    double x = start.x + axis.x * d + axis.z * width * s;
                    double z = start.z + axis.z * d - axis.x * width * s;
                    double h = (.74 + .28 * sin(d * 2.1 + s)) * lift;
                    box(x, -.1, z, axis.z * s, -axis.x * s, .43, h, .43 * h, base, crest);
                }
            }
        }
        default -> {
        }
        }
    }

    private void meteor(Vec3 p, double height, double gather, int index) {
        double form = Easing.smooth(gather / 4.);
        if (form < .01)
            return;
        double spin = cue.frame().age() * .066 + index * 1.91;
        double x = p.x, y = p.y + height, z = p.z;
        double c = cos(spin), s = sin(spin);
        box(x, y, z, s, c, .96 * form, 1.25 * form, 0, base, middle);
        box(x, y + 1.19 * form, z, s, c, .59 * form, .48 * form, 0, middle, crest);
        // Jagged plates share the core's axes and lock together before the fall.
        for (int i = 0; i < 4; i++) {
            double a = spin + i * PI / 2;
            double r = .51 + 1.5 * (1 - form);
            double h = .42 + .16 * ((i + index) % 3);
            box(x + r * sin(a), y + (.18 + .13 * i) * form, z + r * cos(a), s, c,
                    .43 * form, h * form, 0, middle, crest);
        }
    }

    private void shatter(Vec3 p, double t, double seed) {
        int count = cue.frame().shaderMode() || cue.frame().camDistSq() > 42 * 42 ? 5 : 7;
        for (int k = 0; k < count; k++) {
            double a = seed * 1.73 + (k + .18 * sin(k * 7 + seed)) * TAU / count;
            double dx = sin(a), dz = cos(a), size = .5 + .5 * cos(3.7 * k + seed);
            double r = .82 + .84 * size, grow = FrostArt.hailBurst(t - .88 * size);
            double h = (.54 + .91 * size) * grow;
            if (h > .03) {
                double x = p.x + dx * r, z = p.z + dz * r;
                box(x, p.y - .12, z, dx, dz, .5 * grow, h, .21 * h, base, middle);
                if (size > .45)
                    box(x + dx * .2 * h, p.y + .83 * h - .12, z + dz * .2 * h, dx, dz,
                            .28 * grow, .44 * h, .12 * h, middle, crest);
            }
            double y = t * (.31 + .18 * size - .052 * t);
            if (y > 0) {
                double d = .57 + t * (.18 + .104 * size), spin = a + t * .4;
                box(p.x + dx * d, p.y + y, p.z + dz * d, sin(spin), cos(spin), .21, .16, 0, middle, crest);
            }
        }
    }

    // Plant each shard at the angle of its birth, so the trail melts in place
    // instead of sliding sideways with the head. Four ticks of history at most.
    private void frozenWake() {
        int now = (int) floor(time);
        for (int tick = max(0, now - 3); tick <= min(now, Move.FROST.duration() - 1); tick++) {
            double t = time - tick;
            double strength = FrostArt.easeOut((t + .45) / 1.4) * Easing.smooth((4 - t) / 3.);
            double angle = Battle.breathAngle(tick), dx = sin(angle), dz = cos(angle);
            for (int i = 0; i < 5; i++) {
                double d = 3.1 + i * 3 + .8 * sin(tick * 1.72 + i);
                double side = d * .133 * cos(tick * 4.1 + i * 2.4);
                double x = dx * d + dz * side, z = dz * d - dx * side;
                double h = strength * (.64 + .38 * sin(tick * 2.04 + i));
                box(x, -.08, z, dx, dz, .48 * strength, h, .32 * h, base, t < 1.5 ? crest : middle);
                if (t < 2 && i % 2 == 1)
                    box(x + dx * t * .35, h + .26 + t * .25, z + dz * t * .35, dx, dz, .16, .16, 0, middle, crest);
            }
        }
    }

    private void drawEclipse() {
        // Keep the centre open. The nine clusters lean away from the impact.
        for (int i = 0; i < SIDES; i++) {
            double a = TAU * i / SIDES + .13 * sin(i * 13.13);
            double dx = sin(a), dz = cos(a);
            double variation = cos(i * 4.1);
            if (Battle.shelter(cue.storm().cut(), dx * 10, dz * 10))
                continue;
            double r = 2.6 + .48 * variation;
            double t = time - .8 * (1 + variation);
            double rise = FrostArt.easeOut((t + .8) / 3.7) * Easing.smooth((16 - t) / 8);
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
                    double pull = Easing.smooth((time + 13 + 2 * cos(v)) / 11);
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
                if (Battle.cutRay(cue.storm().cut(), i))
                    continue;
                for (int j = 0; j < 3; j++) {
                    double r = 5 + j * 2;
                    double t = radius - r;
                    double lift = FrostArt.easeOut(t / 2.3) * Easing.smooth((7 - t) / 4);
                    if (lift <= .01)
                        continue;
                    double a = TAU * i / 6 + (j % 2 == 0 ? .041 : -.05);
                    double h = (1.52 + j * 1.27 + .52 * sin(i * 4.4)) * lift;
                    ridge(sin(a), cos(a), r, .89 + j * .15, h, .74 - .13 * j);
                    double side = a + (i % 2 == 0 ? .108 : -.108);
                    ridge(sin(side), cos(side), r, .63, h * .63, .95);
                }
            }
            double power = Easing.smooth((20 - time) / 3) * Easing.smooth((time - 1) / 4);
            double width = min(.43, radius * .09);
            int count = 42;
            for (int i = 0; i < count; i++) {
                double a = i * TAU / count;
                if (Battle.shelter(cue.storm().cut(), sin(a) * radius, cos(a) * radius))
                    continue;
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
        Vec3 eye = cue.cast().eyeFromMark();
        double scale = Presentation.iceScale(x - eye.x, y - eye.y, z - eye.z, width, h, offset);
        if (scale <= .01)
            return;
        VoxelDraw.texturedBox(pose, out, packedLight,
                (float) (origin.x + x), (float) (origin.y + y), (float) (origin.z + z),
                (float) dx, (float) dz, (float) (width * scale), (float) (h * scale), (float) (offset * scale),
                tint, cap, y > 0);
    }
}
