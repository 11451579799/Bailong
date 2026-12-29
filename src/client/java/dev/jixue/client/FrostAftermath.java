package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.*;
import dev.jixue.client.FrostArt.*;
import dev.jixue.combat.Presentation;
import dev.jixue.flight.Flight;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;

final class FrostAftermath extends FrostGeometry {
    FrostAftermath(Cue cue, PoseStack.Pose pose, VertexConsumer out) {
        super(cue, pose, out);
    }

    // The last breath leaves the forehead seal, then rises through the clearing sky.
    // The thin alternating shards stay legible against snow as well as dark stone.
    private void lastBreath(double t) {
        double glow = Easing.smooth((t - .06) / .16) * Easing.smooth((.82 - t) / .14);
        if (glow <= 0)
            return;
        Vec3 seal = anchor(Flight.HEAD, Flight.SEAL);
        double rise = Easing.smooth((t - .24) / .50);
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
    void landing(Fall fall) {
        double tick = q.aftermath().fade() * Presentation.DEATH_TICKS;
        for (Flight.Touchdown hit : fall.impacts()) {
            double elapsed = tick - hit.tick();
            if (elapsed < 0 || elapsed > 21)
                continue;
            Vec3 root = hit.ground().subtract(fall.origin());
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
                        VoxelDraw.texturedBox(pose, out, q.frame().lightCoords(), (float) p.x, (float) p.y + .045f,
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
                    double alpha = Easing.smooth((1 - t) * 3.5);
                    double spin = seed + t * 5;
                    float w = (float) ((.21 + (seed % 5) * .085) * alpha);
                    VoxelDraw.texturedBox(pose, out, q.frame().lightCoords(), (float) p.x, (float) p.y, (float) p.z,
                            (float) sin(spin), (float) cos(spin), w, w * (i % 3 == 0 ? 1.85f : 1.08f), w * .4f,
                            argb(i % 3 == 0 ? 0x437ba6 : 0x80b2d0, alpha), argb(WHITE, alpha), true);
                }
            }
        }
    }

    // A loose train of gilded snow peels away where the actual joints disappear.
    private void farewell() {
        double t = q.aftermath().fade();
        if (q.headPose().rig() == null)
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
        double rise = Easing.smooth((t - .65) / .15), fade = Easing.smooth((1 - t) / .2);
        if (rise <= 0)
            return;
        Vec3 point = q.headPose().headOrigin();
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
        double t = o.recoil();
        if (t >= 1)
            return;
        Vec3 along = o.hand().subtract(o.knot()).normalize();
        Vec3 side = Y.cross(along).normalize();
        double strength = 1 - t;
        Vec3 tip = o.knot().lerp(o.hand(), t).add(0, 1.25 * sin(PI * t), 0);
        Vec3 prev = tip;
        for (int i = 1; i <= 14; i++) {
            double u = i / 14., angle = TAU * (1.55 * u + 1.12 * t);
            double r = .53 * sin(PI * u) * sin(PI * t);
            Vec3 p = tip.lerp(o.hand(), u).add(side.scale(r * cos(angle))).add(0, r * sin(angle), 0);
            voxelBar(prev, p, (.05 - .03 * u) * strength, GOLD, strength, strength);
            prev = p;
        }
        spinningCube(tip, .14 * strength, age, t * 8, WHITE, strength);
        shockRing3D(o.knot(), along, .18 + 2.2 * easeOut(t), .09 * strength, 14, GOLD, strength);
        starFlare(o.knot(), side, Y, 1.7 * strength, .06, WHITE, strength * strength);
    }

    // Follow the saved bends. The last segment leaves the neck and straightens as the player backs away.
    private void sinew(Offering o) {
        Vec3 knot = o.knot();
        double pulse = .5 + .5 * sin(age * .12);
        if (o.hand() == null) {
            spinningCube(knot, .14 + .025 * pulse, age * .046, PI / 4, GOLD, .9);
            shockRing3D(knot, Y, .38 + pulse * .07, .043, 8, GOLD, .63);
            for (int i = 0; i < 3; i++) {
                double lift = (age * .016 + i / 3.) % 1;
                Vec3 p = radial(knot, age * .05 + i * 2.1, .16, lift * 2.1);
                voxelBar(p, p.add(0, -.38, 0), .032, WHITE, sin(PI * lift) * .8, 0);
            }
            return;
        }
        double pull = abs(o.pull());
        boolean bow = o.pull() < 0;
        int color = bow ? CYAN : GOLD;
        int steps = leanShaders || farLod ? 19 : 32;
        Vec3 prev = knot;
        // Gold is pulled from the tail back to the neck. The cyan farewell
        // travels in the opposite direction and never reaches the hand.
        double front = bow ? pull : 1 - pull;
        double span = Flight.LINKS - 1. - o.neck();
        for (int i = 1; i <= steps; i++) {
            double u = (i - 1.) / (steps - 1), link = o.neck() + u * span;
            double crest = Easing.smooth(1 - abs(u - front) / .15);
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
        Vec3 lateral = Y.cross(o.hand().subtract(knot)).normalize();
        double knotPulse = Easing.smooth(1 - abs(pull - .33) / .075) + Easing.smooth(1 - abs(pull - .66) / .075);
        spinningCube(knot, .13 + .11 * knotPulse, age * .08, PI / 4, GOLD, .98);
        if (knotPulse > 0)
            shockRing3D(knot, o.hand().subtract(knot).normalize(), .38 + .45 * knotPulse, .058, 12, GOLD, knotPulse);
        for (int i = 1; i <= 16; i++) {
            double u = i / 16., slack = sin(PI * u) * (1 - pull);
            Vec3 point = knot.lerp(o.hand(), u).add(0, -.61 * slack, 0)
                    .add(lateral.scale((.26 * slack + .11 * knotPulse * sin(PI * u)) * sin(age * .54 - TAU * u)));
            double bead = Easing.smooth(1 - abs(u - (.97 * ((pull * 3) % 1))) / .15);
            voxelBar(prev, point, .033 - .013 * u + .014 * bead, bead > .7 ? WHITE : GOLD, .95, .95);
            if (bead > .52 && i < 15)
                spinningCube(point, (.108 - .06 * u) * bead, age * .14, PI / 4, WHITE, .92);
            prev = point;
        }
    }

    /** Hand off from the fall to the persistent body or the farewell. */
    void draw() {
        if (q.aftermath().fade() > 0) {
            if (q.aftermath().fall() != null) {
                if (q.aftermath().fall().persists()) {
                    lastBreath(q.aftermath().fade());
                    // The last light leaves the crown. Only a player choice
                    // can start the later, tail-first dissolution.
                    double rise = Easing.smooth((q.aftermath().fade() - .63) / .14);
                    double beam = rise * Easing.smooth((.94 - q.aftermath().fade()) / .16);
                    if (beam > 0) {
                        Vec3 crown = anchor(Flight.HEAD, Flight.SEAL).add(0, 3.5, 0);
                        beaconBeam(crown, crown.add(0, 42 * rise, 0), .27 * beam, GOLD, .84 * beam);
                        shockRing3D(crown.add(0, 5 * rise, 0), Y, 1 + 8 * rise, .105, 22, WHITE, .73 * beam);
                    }
                    return;
                }
            } else if (q.aftermath().offering() != null && q.aftermath().offering().hand() != null && q.aftermath().offering().pull() > 0) {
                recoil(q.aftermath().offering());
            }
            farewell();
            return;
        }
        if (q.aftermath().offering() != null) {
            sinew(q.aftermath().offering());
            return;
        }
    }
}
