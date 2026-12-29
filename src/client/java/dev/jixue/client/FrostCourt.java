package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.*;
import dev.jixue.Jixue;
import dev.jixue.client.FrostArt.*;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.StormBanks;
import dev.jixue.combat.Telegraph;
import dev.jixue.flight.Flight;
import java.util.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import static java.lang.Math.*;

final class FrostCourt extends FrostGeometry {
    FrostCourt(Cue cue, PoseStack.Pose pose, VertexConsumer out) {
        super(cue, pose, out);
    }

    private static final net.minecraft.resources.Identifier STORM = net.minecraft.resources.Identifier.fromNamespaceAndPath(Jixue.MOD_ID, "textures/entity/storm_eye.png");
    private static final ThreadLocal<Quaternionf> SKY_ROT = ThreadLocal.withInitial(Quaternionf::new);

    // All observers share a fixed court centre. Only the ultimate draws the eye to its strike point.
    static void sky(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        if (q.combat().duel() || q.frame().worldPos() == null || q.storm().cloudOffset() == null || !q.combat().engaged() && q.aftermath().fade() == 0)
            return;
        Vec3 offset = q.storm().cloudOffset();
        double power = BossAtmosphere.stormCover() * RainCourt.battleClouds() * (1 - q.aftermath().fade());
        if (power < .02 || offset.lengthSqr() > 75 * 75)
            return;
        var sky = StormBanks.Sky.at(q.storm().worldTime(), q.cast().move() == Move.ECLIPSE, q.cast().time());
        double eclipse = sky.storm();
        Vec3 eye = offset.lerp(q.cast().anchor(), eclipse);
        poses.pushPose();
        poses.translate(eye.x, eye.y, eye.z);
        StormClouds.submit(q, poses, collector, power, sky);
        poses.translate(0, 53, 0);
        poses.rotate(SKY_ROT.get().rotationY((float) (q.frame().age() * .0033)));
        int tint = VoxelDraw.packArgb(VoxelDraw.shadeRgb(q.combat().tier() == 3 ? 0x8774ae : 0x8eacc9,
                (float) (1 - .36 * eclipse)), power * .88);
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(STORM), (m, out) ->
                VoxelDraw.texFace(m, out, q.frame().lightCoords(), -83, 0, -83, 83, 0, -83, 83, 0, 83, -83, 0, 83,
                        tint, tint, 0, -1, 0));
        poses.popPose();
    }

    private void crown(double wind) {
        if (q.headPose().rig() == null || q.aftermath().fade() > 0)
            return;
        int h = Flight.HEAD;
        Vec3 x = axis(h, Flight.SEAL_X), z = axis(h, Flight.SEAL_Z), normal = axis(h, Flight.SEAL_Y);
        Vec3 center = anchor(h, Flight.SEAL).add(normal.scale(.055));
        double pulse = Easing.smooth(q.combat().roar() / 10) * Easing.smooth((45 - q.combat().roar()) / 12);
        double strength = min(.95, sealPower(q.combat().tier(), q.combat().broken(), wind, pulse) + (q.combat().engaged() ? .16 : 0.)
                + (q.combat().ascended() ? .10 : 0.));
        boolean exposed = Battle.exposed(q.cast().move(), clock);
        for (int side = 0; side < 2; side++) {
            if (q.hasHorn(side))
                continue;
            Vec3 root = anchor(h, Flight.HORNS[side][0]);
            for (int i = 0; i < 4; i++) {
                double t = (age * .055 + i * .25) % 1;
                Vec3 mist = root.add(.19 * sin(age * .18 + i), t * 1.15, .23 * cos(i + age * .17));
                voxelBox(mist, .09 + .08 * t, .13, .12, 0xbce9ff, .35 * sin(PI * t));
            }
            double flare = max(0, sin(age * .72 + side) - .48);
            if (!q.combat().duel() && q.combat().tier() >= 2 && flare > 0)
                stepBolt(root, root.add(normal.scale(.74)).add(x.scale(side == 0 ? -.4 : .4)), .055,
                        ((int) age & 1) == 0 ? LILAC : GOLD, flare * 1.65, 4, side * 17);
        }
        int tint = exposed ? Telegraph.JADE.edge : q.combat().ascended() ? 0xe09dff : q.frame().jade() ? 0x72f5e7 : 0xc5a7ff;
        if (exposed && !q.combat().duel()) {
            strength = 1;
            double glintPulse = 0.78 + 0.22 * sin(age * 1.45);
            Vec3 flarePos = center.add(normal.scale(.24));
            starFlare(flarePos, x, z, (1.45 + 0.35 * glintPulse) * q.headSize() * 0.55, 0.085, Telegraph.JADE.edge, glintPulse);
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 edge = center.add(x.scale(sign * .88)).add(normal.scale(.24));
                stepBolt(center, edge, .085, Telegraph.JADE.edge, .94, 3, sign * 5);
                stepBolt(edge, edge.subtract(z.scale(.91)), .058, WHITE, .82, 3, sign * 9);
            }
        } else if (q.combat().engaged() && q.cast().move() != null && clock >= -7.5 && clock < -0.5) {
            double flashT = sin(PI * sat((clock + 7.5) / 7.0));
            Vec3 flarePos = center.add(normal.scale(.20));
            starFlare(flarePos, x, z, (0.78 + 0.46 * flashT) * q.headSize() * 0.42, 0.065,
                    stormMove(q.cast().move()) ? accent : WHITE, 0.88 * flashT);
        }
        // Crisp glowing voxel forehead gem cube
        voxelBoxOriented(center, x, normal, z, .14, .06, .14, tint, strength);
        if (q.combat().broken()) {
            // Echo the sky eye on the actual vulnerable sockets, leaving the iris visible to aim at.
            Vec3 lateral = q.headPose().headUp().cross(q.headPose().headFwd());
            double glow = .77 + .21 * sin(age * .34);
            for (int side = -1; side <= 1; side += 2) {
                Vec3 eye = Flight.pupil(q.headPose().headOrigin(), q.headPose().headFwd(), q.headPose().headUp(), q.bodyScale(), side)
                        .add(lateral.scale(side * .10)).add(q.headPose().headFwd().scale(.06));
                Vec3 tangent = q.headPose().headFwd().scale(.875).subtract(lateral.scale(side * .485));
                double r = .44 * q.bodyScale();
                for (int sign = -1; sign <= 1; sign += 2) {
                    Vec3 corner = eye.add(tangent.scale(sign * r));
                    voxelBar(corner, eye.add(q.headPose().headUp().scale(.56 * r)), .034, Telegraph.JADE.edge, glow, .18);
                    voxelBar(corner, eye.add(q.headPose().headUp().scale(-.56 * r)), .034, Telegraph.JADE.edge, glow, .18);
                }
            }
            return;
        }
        if (q.combat().stance() >= 75) {
            double stress = sat((q.combat().stance() - 70.) / 30.);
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
            Vec3 side = q.headPose().headUp().cross(q.headPose().headFwd()).normalize().scale(s == 0 ? 1 : -1);
            if (iceMove(q.cast().move())) {
                int part = 3 + s;
                var locks = Flight.LOCKS[s];
                for (int j = 0; j < locks.length; j += 3) {
                    double w = Easing.smooth(wind * 1.35 - j * .037);
                    Vec3 a = anchor(part, locks[j]), b = anchor(part, locks[j + 1]), c = anchor(part, locks[j + 2]);
                    Vec3 outward = b.subtract(q.headPose().headOrigin())
                            .subtract(q.headPose().headFwd().scale(b.subtract(q.headPose().headOrigin()).dot(q.headPose().headFwd()))).normalize();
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
            if (stormMove(q.cast().move())) {
                for (int line = 0; line < 2; line++) {
                    if (line == 0 && !q.hasHorn(s))
                        continue;
                    var points = line == 0 ? Flight.HORNS[s] : Flight.WHISKERS[s];
                    int part = line == 0 ? h : 5 + s;
                    Vec3 prev = null;
                    for (int j = 0; j < points.length; j++) {
                        Vec3 p = anchor(part, points[j]);
                        double offset = line == 0 ? .237 - .037 * j : .083;
                        p = p.add(side.scale(offset)).add(q.headPose().headUp().scale(offset * .48));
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
        if (q.headPose().rig() == null || q.combat().broken() || clock > EclipseIce.IMPACT)
            return;
        double untilHit = (clock < 4 ? 0 : clock < 28 ? 24 : EclipseIce.IMPACT) - clock;
        double power = Easing.smooth((20 - untilHit) / 16) * Easing.smooth((untilHit + 4) / 4);
        if (power < .005)
            return;
        var p = Flight.joint(q.headPose().rig(), Flight.PEARL, Flight.PEARL);
        Vec3 pearl = new Vec3(p.x + q.frame().ox(), p.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale(), p.z + q.frame().oz());
        int tint = q.combat().ascended() ? GOLD : q.frame().jade() ? CYAN : 0xab91ff;
        for (int i = 0; i < 6; i++) {
            if (Battle.cutRay(q.storm().cut(), i))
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
                stepBolt(start, pearl, .078, CYAN, .84 * Easing.smooth((power - .57) / .43), 5, 63 + i);
            }
        }
    }

    private void stormScales() {
        if (q.combat().tier() == 3) {
            var head = q.headPose();
            for (int side : new int[]{-1, 1}) {
                Vec3 eye = Flight.pupil(head.headOrigin(), head.headFwd(), head.headUp(), q.bodyScale(), side);
                starFlare(eye, head.headFwd(), head.headUp(), .47, .11, 0xff541c, .95);
                voxelBox(eye, .17, .17, .17, GOLD, .98);
                for (int i = 0; i < 4; i++) {
                    double f = (age * .06 + i * .25) % 1;
                    Vec3 ember = eye.subtract(head.headFwd().scale(f * 1.6)).add(head.headUp().scale(.5 * f));
                    spinningCube(ember, .13 * (1 - f), age, f, 0xff7625, 1 - f);
                }
            }
            for (int i = 0; i < 12; i++) {
                double t = (age * .016 + i / 12.) % 1;
                double a = i * 2.4 + age * .08;
                spinningCube(radial(dorsalPoint(t * 87), a, 1.7, sin(a) * 1.4),
                        .15, age * .13, a, CYAN, .72 * sin(PI * t));
            }
        }
        if (q.cast().move() == Move.SKYFALL && clock < Battle.SKY_IMPACT) {
            double front = (Flight.LINKS - 1) * sat(-clock / Move.SKYFALL.wind);
            Vec3 left = null, right = null;
            for (int i = Flight.LINKS - 1; i >= front; i--) {
                Vec3 at = dorsalPoint(i).add(0, -.65, 0);
                double radius = Flight.WORLD_RAD[i] * q.bodyScale() + .13;
                Vec3 side = axis(Flight.segment[i], Flight.SEAL_X).normalize().scale(radius);
                Vec3 a = at.add(side), b = at.subtract(side);
                double glow = .56 + .42 * max(0, 1 - (i - front) / 16);
                if (left != null) {
                    int tint = i % 4 == 0 ? WHITE : GOLD;
                    voxelBar(left, a, .125, tint, glow, glow);
                    voxelBar(right, b, .125, tint, glow, glow);
                }
                if (i % 5 == 0)
                    shockRing3D(at, dorsalPoint(i - 1).subtract(dorsalPoint(i + 1)).normalize(),
                            radius, .09, 8, CYAN, glow);
                left = a;
                right = b;
            }
        }
        if (q.cast().move() == Move.REBOUND && clock < 2) {
            Vec3 a = anchor(Flight.HEAD, Flight.HORNS[0][Flight.HORNS[0].length - 1]);
            Vec3 b = anchor(Flight.HEAD, Flight.HORNS[1][Flight.HORNS[1].length - 1]);
            Vec3 orb = a.lerp(b, .5);
            double radius = .28 + 1.76 * Easing.smooth(1 + clock / 28.);
            spinningCube(orb, radius * .55, age * .19, age * .24, GOLD, .98);
            for (int i = 0; i < 4; i++) {
                double angle = age * .24 + i * PI / 4;
                shockRing3D(orb, new Vec3(sin(angle), .4, cos(angle)), radius, .16, 12, 0xff4819, .9);
            }
            stepBolt(a, orb, .13, GOLD, .94, 6, 27);
            stepBolt(b, orb, .13, GOLD, .94, 6, 38);
        }
    }

    private void bodyPresence() {
        if (q.headPose().rig() == null || q.aftermath().fade() > 0 || q.combat().broken())
            return;
        if (q.combat().tier() >= 2)
            stormScales();
        int tint = q.combat().tier() == 3 ? LILAC : q.combat().tier() == 2 ? 0x80dbff : WHITE;
        // 1. Floating Dragon Pearl orbiting 3D voxel pixel-cubes (+ golden square lock-frame when channeling)
        var jp = Flight.joint(q.headPose().rig(), Flight.PEARL, Flight.PEARL);
        Vec3 pearl = new Vec3(jp.x + q.frame().ox(), jp.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale(), jp.z + q.frame().oz());
        double pearlAlpha = (0.34 + 0.18 * (q.combat().tier() - 1)) * (q.combat().engaged() ? 1.25 : 0.78);
        int pearlCubes = farLod ? 0 : (q.combat().engaged() ? 6 : 4);
        double pearlRad = 0.86 + 0.10 * sin(age * (q.combat().engaged() ? 0.18 : 0.12));
        for (int i = 0; i < pearlCubes; i++) {
            double a = age * 0.075 + i * TAU / pearlCubes;
            Vec3 cp = pearl.add(cos(a) * pearlRad, 0.34 * sin(a * 2.0 + age * 0.04), sin(a) * pearlRad);
            spinningCube(cp, q.combat().engaged() ? 0.095 : 0.070, age * 0.12 + i, age * 0.08,
                    (i & 1) == 0 ? tint : (q.combat().ascended() ? GOLD : WHITE), pearlAlpha);
        }
        boolean channeling = CombatMechanics.isPearlChanneling(q.cast().move(), (int) Math.floor(clock));
        if (channeling) {
            double pulse = 0.65 + 0.35 * sin(age * 0.75);
            shockRing3D(pearl, q.headPose().headFwd(), 1.38 + 0.18 * pulse, 0.09, 8, GOLD, 0.88 * pulse);
            starFlare(pearl, X, Y, 1.25 * pulse, 0.075, GOLD, 0.82 * pulse);
        }
        // 2. Engaged Sovereign Voxel Crown: rotating Conduit-style square voxel frame + orbiting cubes (P2+/Ascended)
        if (q.combat().engaged() && !q.combat().duel()) {
            if (q.combat().tier() >= 2) {
                Vec3 fwd = q.headPose().headFwd().lengthSqr() > 1e-4 ? q.headPose().headFwd().normalize() : dir(q.headPose().bodyYaw());
                Vec3 upRef = q.headPose().headUp().lengthSqr() > 1e-4 ? q.headPose().headUp().normalize() : Y;
                Vec3 right = upRef.cross(fwd);
                if (right.lengthSqr() < 1e-4)
                    right = X;
                right = right.normalize();
                Vec3 up = fwd.cross(right).normalize();
                Vec3 hub = q.headPose().headOrigin().add(fwd.scale(-1.60 * q.headSize())).add(up.scale(0.95 * q.headSize()));
                double spin = age * (q.combat().ascended() ? 0.036 : 0.022);
                double rad = (1.42 + 0.18 * (q.combat().tier() - 2)) * q.headSize();
                double haloA = q.combat().ascended() ? 0.72 : q.combat().tier() == 3 ? 0.56 : 0.38;
                // 4 rotating blocky corner brackets + 4 orbiting voxel crystal cubes
                for (int i = 0; i < 4; i++) {
                    double a0 = spin + i * PI / 2, a1 = a0 + PI / 2;
                    Vec3 p0 = hub.add(right.scale(rad * cos(a0))).add(up.scale(rad * sin(a0)));
                    Vec3 p1 = hub.add(right.scale(rad * cos(a1))).add(up.scale(rad * sin(a1)));
                    voxelBar(p0.lerp(p1, 0.18), p0.lerp(p1, 0.82), 0.042 * q.headSize(),
                            (i & 1) == 0 ? tint : (q.combat().ascended() ? GOLD : WHITE), haloA, haloA);
                    spinningCube(p0, 0.14 * q.headSize(), age * 0.10 + i, age * 0.07,
                            (i & 1) == 0 ? (q.combat().ascended() ? GOLD : WHITE) : tint, haloA * 1.15);
                }
            }
            // Horn-to-horn crown arc & horn-to-pearl blocky discharge
            double cycle = (age * (q.combat().tier() == 3 || q.combat().ascended() ? 0.28 : 0.18)) % 3.0;
            if (q.combat().tier() >= 2 && cycle < 1.15 && q.headPose().severed() != CombatMechanics.BOTH_HORNS) {
                double burst = sin(PI * cycle / 1.15);
                Vec3 leftTip = anchor(Flight.HEAD, Flight.HORNS[0][Flight.HORNS[0].length - 1]);
                Vec3 rightTip = anchor(Flight.HEAD, Flight.HORNS[1][Flight.HORNS[1].length - 1]);
                if (q.combat().tier() >= 2) {
                    int s = ((int) floor(age * 0.09)) & 1;
                    if (!q.hasHorn(s))
                        s = 1 - s;
                    stepBolt(s == 0 ? leftTip : rightTip, pearl, 0.062, tint,
                            burst * (q.combat().tier() == 3 || q.combat().ascended() ? 0.88 : 0.58), 4, 101 + s);
                }
                if (q.headPose().severed() == 0 && (q.combat().tier() == 3 || q.combat().ascended() || (q.cast().move() != null && clock < 0))) {
                    stepBolt(leftTip, rightTip, 0.052, q.combat().ascended() ? GOLD : WHITE, burst * 0.68, 3, 119);
                }
            }
            // Foreclaw voxel gleam cubes on martial / storm casts
            boolean clawGlow = q.cast().move() == Move.WAVE || q.cast().move() == Move.DASH || q.cast().move() == Move.LANCE
                    || q.cast().move() == Move.RING || q.cast().move() == Move.ECLIPSE || q.cast().move() == Move.THUNDER
                    || q.cast().move() == Move.STAR || q.cast().move() == Move.PETAL;
            if (clawGlow || q.combat().ascended()) {
                double cAlpha = clawGlow ? (clock < 0 ? 0.68 : 0.90) : 0.42;
                Vec3 rightAxis = q.headPose().headUp().cross(q.headPose().headFwd()).normalize();
                for (int palmIdx : new int[] { 8, 16 }) {
                    var cp = Flight.joint(q.headPose().rig(), palmIdx, palmIdx);
                    Vec3 clawPos = new Vec3(cp.x + q.frame().ox(), cp.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale(), cp.z + q.frame().oz());
                    starFlare(clawPos, rightAxis, q.headPose().headUp(), clawGlow ? 0.88 : 0.55, 0.058,
                            q.combat().ascended() ? GOLD : tint, cAlpha);
                }
            }
        }
        // 3. Living spine blocky storm arcs hugging true dorsal segment joints (P2 engaged / P3 / Ascended)
        if (q.combat().engaged() && q.combat().tier() >= 2) {
            int strands = q.combat().tier() == 3 ? 2 : 1;
            for (int st = 0; st < strands; st++) {
                // Slide over fractional joints and dim before wrapping from tail to neck.
                double phase = (age * (q.combat().engaged() ? .057 : .043) + st * .5) % 1;
                double start = 4 + phase * 58;
                double envelope = Easing.smooth(min(phase, 1 - phase) * 7);
                if (envelope < .01)
                    continue;
                int arcCol = st == 1 && q.combat().ascended() ? GOLD : tint;
                double alpha = (q.combat().tier() == 3 || q.combat().ascended() ? .72 : .45) * envelope;
                stepBolt(dorsalPoint(start), dorsalPoint(start + 14), .072, arcCol, alpha, 4, 137 + st * 31);
            }
        }
        // 4. Voxel slipstream cube trails off antlers + tail tip, plus blocky mach shock-frame on lunges
        boolean fastMove = q.cast().move() != null && clock >= 0
                && (q.cast().move() == Move.DASH || q.cast().move() == Move.LANCE || q.cast().move() == Move.RING || q.cast().move() == Move.TAIL
                        || (q.cast().move() == Move.ECLIPSE && clock >= 34 && clock <= 50));
        boolean stalkWake = q.combat().engaged() && !q.combat().duel() && (q.combat().tier() >= 2 || q.combat().ascended()) && !fastMove;
        if (!farLod && q.frame().camDistSq() > 25 && (fastMove || stalkWake)) {
            Vec3 back = q.headPose().headFwd().lengthSqr() > 1e-4 ? q.headPose().headFwd().normalize().scale(-1.) : dir(q.headPose().bodyYaw()).scale(-1.);
            Vec3 sideAxis = q.headPose().headUp().cross(q.headPose().headFwd()).normalize();
            double trailLen = fastMove ? (q.cast().move() == Move.ECLIPSE ? 7.2 : 5.6) : 3.6;
            double wakeStrength = fastMove ? 0.88 : (q.combat().ascended() ? 0.52 : 0.36);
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
                var tp = Flight.joint(q.headPose().rig(), Flight.TIP, Flight.TIP);
                var tpPrev = Flight.joint(q.headPose().rig(), Flight.TRAIN, Flight.TRAIN);
                Vec3 tailTip = new Vec3(tp.x + q.frame().ox(), tp.y + q.frame().oy() + Flight.RENDER_Y_OFFSET * q.bodyScale(), tp.z + q.frame().oz());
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
            boolean lunging = q.cast().move() == Move.DASH || (q.cast().move() == Move.LANCE && (clock < 14 || clock >= Battle.RETURN_BITE))
                    || (q.cast().move() == Move.ECLIPSE && clock >= 36 && clock <= 49);
            if (lunging) {
                Vec3 snout = q.headPose().headOrigin().add(q.headPose().headFwd().normalize().scale(2.1 * q.headSize()));
                machCone(snout, q.headPose().headFwd(), 2.45, 4.8, tint, 0.78);
            }
        }
    }

    /** World-space 3D voxel impact bursts for Parry, Orb Break, Stagger Break, and Crash touchdown. */
    private void impactEvents() {
        if (CameraImpulse.parryAgeSec < 0.48) {
            double t = sat(CameraImpulse.parryAgeSec / 0.48);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.parryPos.subtract(q.frame().worldPos());
            Vec3 toHead = q.headPose().headOrigin().subtract(pos);
            Vec3 axis = toHead.lengthSqr() > 1e-4 ? toHead.normalize() : Y;
            shockRing3D(pos, axis, 0.60 + 2.95 * ease, 0.12 * (1. - 0.4 * t), 10, GOLD, alpha);
            shockRing3D(pos, axis, 0.35 + 1.85 * ease, 0.08, 8, WHITE, alpha * 0.92);
            Vec3 u = axis.cross(abs(axis.y) > 0.9 ? X : Y).normalize();
            Vec3 v = axis.cross(u).normalize();
            starFlare(pos, u, v, 1.45 * (1. - 0.35 * t), 0.10, GOLD, alpha);
            if (t < 0.72) {
                double arcA = Easing.smooth((0.72 - t) / 0.42);
                forkedBolt(pos, q.headPose().headOrigin(), 0.11, GOLD, arcA * 0.95, 5, 611);
            }
        }
        if (CameraImpulse.orbBreakAgeSec < 0.68) {
            double t = sat(CameraImpulse.orbBreakAgeSec / 0.68);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.orbBreakPos.subtract(q.frame().worldPos());
            shockRing3D(pos, Y, 0.8 + 5.2 * ease, 0.15 * (1. - 0.4 * t), 10, CYAN, alpha);
            shockRing3D(pos, X, 0.6 + 4.0 * ease, 0.11, 8, GOLD, alpha * 0.92);
            starFlare(pos, X, Y, 2.4 * (1. - 0.3 * t), 0.12, GOLD, alpha);
        }
        if (CameraImpulse.shatterAgeSec < 0.78) {
            double t = sat(CameraImpulse.shatterAgeSec / 0.78);
            double ease = easeOut(t);
            double alpha = (1. - t) * (1. - t);
            Vec3 pos = CameraImpulse.shatterPos.subtract(q.frame().worldPos());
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
            Vec3 pos = CameraImpulse.crashPos.subtract(q.frame().worldPos()).add(0, 0.18, 0);
            verticalWallRing(pos, 1.2 + 6.5 * ease, 2.4 * (1. - 0.50 * t), 14, light, alpha);
            for (int i = 0; i < 6; i++) {
                double a = i * TAU / 6 + 0.25;
                Vec3 end = radial(pos, a, 2.4 + 4.8 * ease, .1);
                stepBolt(radial(pos, a, .9, 0), end, 0.085, CYAN, alpha * 0.85, 3, 251 + i);
            }
        }
    }

    private void splitCloud() {
        double t = StormBanks.burstAge(q.storm().clouds(), q.storm().worldTime());
        if (t >= 13 || q.storm().cloudOffset() == null || q.combat().duel())
            return;
        int tile = StormBanks.tile(q.storm().clouds()), arm = tile / StormBanks.STEPS, index = tile % StormBanks.STEPS;
        var sky = StormBanks.Sky.at(q.storm().worldTime(), q.cast().move() == Move.ECLIPSE, clock);
        Vec3 center = q.storm().cloudOffset().lerp(q.cast().anchor(), sky.storm());
        Vec3 at = center.add(sky.block(arm, index).base());
        double flash = Easing.smooth(1 - t / 9.);
        forkedBolt(at, q.headPose().headOrigin(), .32, CYAN, .95 * flash, 10, arm);
        stepBolt(at, q.headPose().headOrigin(), .12, WHITE, flash, 10, arm);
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

    private void discharge(BossAtmosphere.Stroke strike) {
        double t = (q.storm().worldTime() - strike.time()) / BossAtmosphere.STROKE_TICKS;
        if (t < 0 || t >= 1)
            return;
        Vec3 at = strike.point().subtract(q.frame().worldPos());
        double angle = strike.point().x * 2.41 + strike.point().z * .81;
        double strength = Easing.smooth(1 - t);
        Vec3 bend = radial(at, angle, 1.5, 13);
        Vec3 source = radial(at, angle + 1.9, 4, 34);
        // Abort the bright core before the camera enters it. Keep the high
        // fork and ground splash visible to the player under the bolt.
        Vec3 viewer = q.cast().eyeFromMark().add(q.cast().anchor()).yRot((float) -q.cast().aimYaw());
        double distance = at.subtract(viewer).horizontalDistance();
        double clear = boltClearance(distance);
        double width = (.085 + .095 * strength) * (leanShaders ? .8 : 1.);
        int tint = q.combat().tier() == 3 ? LILAC : CYAN;
        forkedBolt(source, bend, width, tint, .8 * strength, 9, angle);
        stepBolt(bend, at.lerp(bend, .29 * (1 - clear)), width * 1.25, tint, strength, 7, angle + 4);
        if (clear > .01)
            shockRing3D(at.add(0, .18, 0), Y, .48 + 1.95 * easeOut(t), .07, 12, GOLD, clear * strength);
    }

    void court(List<BossAtmosphere.Stroke> strokes) {
        double env = windupHaloAlpha(q.cast().move(), clock, q.combat().tier(), q.combat().ascended());
        var seals = q.storm().seals();
        for (int bits = seals.mask(); bits != 0; bits &= bits - 1) {
            Vec3 seal = seals.position(Integer.numberOfTrailingZeros(bits));
            shockRing3D(seal, Y, .72, .093, 8, Telegraph.JADE.fill, .92);
            Vec3 tip = seal.add(0, 1.25 + .2 * sin(age * .24), 0);
            voxelBar(seal, tip, .073, Telegraph.JADE.fill, .3, .7);
            voxelBox(tip, .18, .18, .18, Telegraph.JADE.edge, .91);
        }
        if (q.combat().duel())
            return;
        crown(env);
        bodyPresence();
        if (q.frame().worldPos() != null) {
            for (var strike : strokes)
                discharge(strike);
            impactEvents();
            splitCloud();
        }
        if (q.cast().move() == Move.ECLIPSE)
            stormPearl();
        else if (q.cast().move() == Move.FROST && clock < 0 && env > .005) {
            Vec3 front = q.headPose().headFwd().normalize(), side = q.headPose().headUp().cross(front).normalize();
            Vec3 mouth = mouth();
            for (int k = 0; k < (farLod ? 6 : 12); k++) {
                double u = (age * .093 + k * .618) % 1, a = k * 2.4;
                double radius = (1 - u) * 2.4;
                Vec3 p = mouth.add(front.scale(radius * .65)).add(side.scale(cos(a) * radius))
                        .add(q.headPose().headUp().scale(sin(a) * radius));
                double w = .044 + .057 * u;
                voxelBox(p, w, w, w, light, sin(PI * u) * env * .63);
            }
        } else if (q.cast().move() != Move.FROST && q.cast().move() != Move.HAIL && env > .005) {
            double haloAlpha = 0.82 * env;
            Vec3 fwd = q.headPose().headFwd().lengthSqr() > 1e-4 ? q.headPose().headFwd().normalize() : dir(q.headPose().bodyYaw());
            Vec3 upRef = q.headPose().headUp().lengthSqr() > 1e-4 ? q.headPose().headUp().normalize() : Y;
            Vec3 right = upRef.cross(fwd);
            if (right.lengthSqr() < 1e-4)
                right = Y.cross(fwd);
            if (right.lengthSqr() < 1e-4)
                right = X;
            right = right.normalize();
            Vec3 up = fwd.cross(right).normalize();
            Vec3 hub = q.headPose().headOrigin().add(fwd.scale(-1.25 * q.headSize())).add(up.scale(0.75 * q.headSize()));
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
        if (q.combat().roar() > 0 && q.combat().tier() >= 2 && q.storm().cloudOffset() != null) {
            Vec3 center = q.storm().cloudOffset();
            double charge = sat((Battle.DOME_TICKS - q.combat().roar()) / Battle.DOME_WIND);
            Vec3 hub = center.add(0, 46, 0);
            for (int j = 0; j < 2; j++) {
                double radius = j == 0 ? 19 : 24;
                int tint = j == 0 ? GOLD : Telegraph.JADE.edge;
                for (int i = 0; i < 24; i++) {
                    double a = i * TAU / 24 + age * (j == 0 ? .021 : -.016);
                    Vec3 end = radial(hub, a, radius, 0);
                    voxelBar(end, radial(hub, a + .19, radius, 0), .16, tint, charge, .24);
                    if (q.combat().roar() <= Battle.DOME_RAIN) {
                        double top = 42 - ((age * 1.9 + 31 * i + j * 12) % 37);
                        Vec3 streak = radial(center, a, radius, top);
                        voxelBar(streak, streak.add(0, -5, 0), .075, i % 4 == 0 ? WHITE : CYAN, .08, .86);
                    }
                }
            }
        }
        if (q.combat().roar() > 0) {
            double power = Easing.smooth((45 - q.combat().roar()) / 18) * Easing.smooth(q.combat().roar() / 12);
            double release = easeOut((24 - q.combat().roar()) / 24);
            Vec3 axis = q.headPose().headFwd().normalize(), up = q.headPose().headUp().normalize(), side = up.cross(axis).normalize();
            Vec3 hub = q.headPose().headOrigin().subtract(axis.scale(2.8)).add(up.scale(1.25));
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
            if (q.combat().roar() <= 24.5) {
                double elapsed = 24.5 - q.combat().roar();
                Vec3 jawOrigin = q.headPose().headOrigin().add(axis.scale(1.8 * q.headSize()));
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
                        forkedBolt(jawOrigin, jawOrigin.add(outDir.scale(5.8)), 0.095, q.combat().tier() == 3 ? LILAC : CYAN,
                                boltA, 4, 301 + k);
                    }
                }
            }
        }
        if (q.combat().flash() > 0) {
            double z = 1 - (q.combat().flash() % 17) / 17;
            Vec3 point = q.headPose().headOrigin();
            for (int i = 0; i < 12; i++) {
                Vec3 v = dir(TAU * i / 12).add(0, .65 * sin(i * 1.9), 0).normalize();
                Vec3 cPos = point.add(v.scale((1.6 + z * 4.4) * q.headSize()));
                spinningCube(cPos, (0.24 * (1 - 0.5 * z)) * q.headSize(), age * 0.2 + i, i,
                        i % 2 == 0 ? accent : WHITE, 1 - z);
            }
        }
    }

}
