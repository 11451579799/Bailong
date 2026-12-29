package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.*;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StormBanks;
import dev.jixue.combat.Telegraph;
import dev.jixue.entity.DragonRemains;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.flight.Flight;
import dev.jixue.flight.RenderPose;
import java.util.*;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import static java.lang.Math.*;

/**
 * Authentic Minecraft voxel-style combat VFX renderer.
 * Every beam, lightning bolt, shockwave, telegraph, and dragon aura is built from
 * shaded 3D voxel cubes, stepped blocky prisms, 4-sided beacon columns, and 0.25-block
 * world/aim-aligned pixel floor patterns — paired with textured packed_ice clusters in {@link EclipseIce}.
 */
public final class FrostArt extends FrostGeometry {
    record Offering(Vec3 knot, Vec3 hand, int neck, double pull, double recoil) {}
    record Fall(Vec3 origin, List<Flight.Touchdown> impacts, boolean persists) {
        Fall { impacts = List.copyOf(impacts); }
    }

    record FrameContext(double age, double ox, double oy, double oz, Vec3 worldPos, int lightCoords, boolean shaderMode, double camDistSq, boolean jade) {}
    record HeadPose(double bodyYaw, Vec3 headOrigin, Vec3 headFwd, Vec3 headUp, RenderPose rig, int severed) {}
    record CastContext(Move move, double aimYaw, double time, Vec3 anchor, List<Vec3> marks, Vec3 eyeFromMark) {
        CastContext { marks = List.copyOf(marks); }
    }
    record CombatContext(int tier, double flash, double roar, boolean broken, int stance, boolean engaged, boolean ascended, boolean duel) {}
    record StormContext(int cut, int clouds, double worldTime, Vec3 cloudOffset, CourtSeals.Snapshot seals) {}
    record AftermathContext(double fade, Offering offering, Fall fall) {}

    record Cue(FrameContext frame, HeadPose headPose, CastContext cast, CombatContext combat, StormContext storm, AftermathContext aftermath) {
        Telegraph palette() {
            return Telegraph.of(cast.move(), combat.tier(), combat.ascended(), cast.time(), false);
        }

        boolean hasHorn(int side) {
            return (headPose.severed() & (1 << side)) == 0;
        }
        float bodyScale() {
            return Flight.encounterScale(combat.ascended());
        }

        float headSize() {
            return Flight.SIZE * bodyScale() * Flight.HEAD_FACTOR;
        }
    }

    static Cue cue(WhiteDragon d, CourtSeals seals, float partial, float smoothYaw, float smoothClock, float ox, float oy, float oz,
            RenderPose pose, boolean jade, int lightCoords, boolean shaderMode, double camDistSq) {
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
        return new Cue(
                new FrameContext(d.tickCount + partial, ox, oy, oz, BossHud.tracks(d) ? worldPos : null, lightCoords, shaderMode, camDistSq, jade),
                new HeadPose(toRadians(smoothYaw), headOrigin, headFwd, headUp, pose, d.severedHorns()),
                new CastContext(move, yaw, smoothClock, yaw == 0 ? anchor : anchor.yRot(yaw), move == null ? List.of() : d.sigils(yaw), yaw == 0 ? eye : eye.yRot(yaw)),
                new CombatContext(d.visualPhase(), d.flash() - partial, d.posture() == Flight.ROARING ? d.clock() - partial : 0, d.posture() == 2, d.stanceMeter(), d.isEngaged(), d.isAscended(), d.lastStand()),
                new StormContext(d.cutChannels(), d.cloudState(), d.level().getGameTime() + (double) partial, BossAtmosphere.stormCenter() == null ? null : BossAtmosphere.stormCenter().subtract(worldPos), seals.capture(d, worldPos)),
                new AftermathContext(d.deathTime > 0 ? sat((d.deathTime + partial) / Presentation.DEATH_TICKS) : 0, null, d.deathTime == 0 ? null
                        : new Fall(worldPos, d.flight.landings(), d.remainsId() >= 0)));
    }

    static Cue marker(DragonRemains body, float tick) {
        var marker = new Offering(body.knot().subtract(body.position()), null, body.neckLink(), 0, 0);
        return new Cue(
                new FrameContext(body.tickCount + tick, 0, 0, 0, null, 0, false, 0, false),
                new HeadPose(0, Vec3.ZERO, Z, Y, null, 0),
                new CastContext(null, 0, 0, Vec3.ZERO, List.of(), Vec3.ZERO),
                new CombatContext(0, 0, 0, true, 0, false, body.ascended(), false),
                new StormContext(0, 0, 0, null, CourtSeals.Snapshot.NONE),
                new AftermathContext(0, marker, null));
    }

    static Cue remains(DragonRemains body, float tick, RenderPose pose, boolean jade,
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
        return new Cue(
                new FrameContext(body.tickCount + tick, 0, 0, 0, null, lightCoords, shader, distance, jade),
                new HeadPose(0, at, new Vec3(fwd.x, fwd.y, fwd.z), new Vec3(up.x, up.y, up.z), pose, body.severed()),
                new CastContext(null, 0, 0, Vec3.ZERO, List.of(), Vec3.ZERO),
                new CombatContext(0, 0, 0, true, 0, false, body.ascended(), false),
                new StormContext(0, 0, 0, null, CourtSeals.Snapshot.NONE),
                new AftermathContext(body.released() ? .2 + .8 * body.fade(tick) : 0, offering, null));
    }

    private static final class AimScratch {
        final PoseStack.Pose pose = new PoseStack.Pose();
        final Quaternionf rot = new Quaternionf();
    }

    private static final ThreadLocal<AimScratch> AIM_SCRATCH = ThreadLocal.withInitial(AimScratch::new);

    static void submit(Cue q, PoseStack poses, SubmitNodeCollector collector) {
        if (q.aftermath().offering() != null && q.aftermath().offering().hand == null && q.aftermath().fade() == 0 && q.frame().camDistSq() > 42. * 42.)
            return;
        FrostCourt.sky(q, poses, collector);
        if (q.aftermath().fall() != null && !q.aftermath().fall().impacts.isEmpty()) {
            var hits = q.aftermath().fall().impacts;
            if (q.aftermath().fade() * Presentation.DEATH_TICKS < hits.getLast().tick() + 21)
                collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(StormClouds.SNOW),
                        (matrix, vertices) -> new FrostAftermath(q, matrix, vertices).landing(q.aftermath().fall()));
        }
        if (q.aftermath().fade() > 0 || q.aftermath().offering() != null) {
            collector.submitCustomGeometry(poses, RenderTypes.lightning(),
                    (matrix, vertices) -> new FrostAftermath(q, matrix, vertices).draw());
            return;
        }
        var strokes = BossAtmosphere.strokes();
        boolean cast = q.cast().move() != null && !q.cast().marks().isEmpty();
        // One lightning submission per dragon. The court is world-aligned, only the attack rotates.
        collector.submitCustomGeometry(poses, RenderTypes.lightning(), (matrix, vertices) -> {
            new FrostCourt(q, matrix, vertices).court(strokes);
            if (cast) {
                var aimed = matrix;
                if (q.cast().aimYaw() != 0) {
                    var scratch = AIM_SCRATCH.get();
                    aimed = scratch.pose;
                    aimed.set(matrix);
                    aimed.rotate(scratch.rot.rotationY((float) -q.cast().aimYaw()));
                }
                new FrostArt(q, aimed, vertices).drawMove();
            }
        });
        if (cast) {
            poses.pushPose();
            if (q.cast().aimYaw() != 0)
                poses.rotate(AIM_SCRATCH.get().rot.rotationY((float) -q.cast().aimYaw()));
            EclipseIce.submit(q, poses, collector);
            if (FrostFloor.visible(q.cast().move(), q.cast().time())) {
                collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(StormClouds.SNOW),
                        (matrix, vertices) -> FrostFloor.frostMarks(q, matrix, vertices));
            }
            poses.popPose();
        }
    }

    private FrostArt(Cue cue, PoseStack.Pose pose, VertexConsumer out) {
        super(cue, pose, out, cue.palette());
    }

    // Two broken pressure fronts follow the actual dive, including the bank
    // back across the first lane. The return yaw is not the original aim.
    private void diveWake(Vec3 body, double fade) {
        Vec3 forward = q.headPose().headFwd().yRot((float) q.cast().aimYaw());
        if (forward.lengthSqr() < .001)
            forward = Z;
        Vec3 base = body.add(0, 1.3, 0);
        shockRing3D(base.subtract(forward.scale(1.3)), forward, 1.54, .14, 8, WHITE, .66 * fade);
        if (!farLod)
            shockRing3D(base.subtract(forward.scale(3.5)), forward, 2.05, .11, 8, CYAN, .42 * fade);
    }

    // The second pass can cross a crater after the first charge. Keep the
    // shoulder marks above a one-block lip without tracing terrain per frame.
    private void lane(Vec3 c, Vec3 forward, double width, double len) {
        if (len < .5)
            return;
        Vec3 right = new Vec3(forward.z, 0, -forward.x);
        Vec3 viewer = q.cast().eyeFromMark().add(q.cast().anchor());
        int pairs = Math.clamp((int) (len / 4.5), 2, farLod ? 3 : leanShaders ? 5 : 6);
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 a = c.add(right.scale(sign * (width - .08))).add(0, .04, 0);
            voxelBar(a, a.add(forward.scale(len)), .055, light, .52, .67);
            for (int i = 0; i < pairs; i++) {
                double d = len * (i + .5) / pairs;
                Vec3 post = a.add(forward.scale(d));
                Vec3 tip = post.add(0, 1.26, 0);
                double clear = Easing.smooth((tip.distanceTo(viewer) - 1.15) / 1.45);
                if (clear < .02)
                    continue;
                double chase = .5 + .5 * cos(TAU * (d / len - age * .057));
                double power = clear * (.4 + .45 * chase);
                voxelBar(post, tip, .053, light, .11 * clear, .48 * power);
                voxelBoxOriented(tip, right, Y, forward, .072, .092, .17, WHITE, power);
                Vec3 back = tip.subtract(forward.scale(.27));
                for (int step = -1; step <= 1; step += 2)
                    voxelBoxOriented(back.add(0, step * .16, 0), right, Y, forward,
                            .065, .083, .13, light, power);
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
        double charge = Easing.smooth(1 + pulse / 12);
        double flash = pulse < 0 ? 0 : 1 - Easing.smooth(pulse);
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
        double level = Easing.smooth((4 - beat) / 4) * Easing.smooth((beat + Presentation.warningLead(Move.STAR) + 1) / 3);
        for (int i = 0; i < 6; i++) {
            Vec3 ray = dir(Battle.ray(i, second));
            Vec3 side = new Vec3(ray.z, 0, -ray.x);
            Vec3 tip = c.add(ray.scale(Battle.STAR_REACH));
            if (beat < 0) {
                // Segmented fuses run from the six tips into the common hub.
                double head = 1.6 + 14.6 * (1 - Easing.smooth(1 + beat / Presentation.warningLead(Move.STAR)));
                for (int j = 0; j < 5; j++) {
                    double d = 2.8 + j * 3.35;
                    voxelBoxOriented(c.add(ray.scale(d)).add(0, .05, 0), side, Y, ray,
                            .10, .04, 1.13, light, level * (d >= head ? .35 : .68));
                }
                voxelBoxOriented(c.add(ray.scale(head)).add(0, .10, 0), side, Y, ray,
                        .53, .09, .23, WHITE, .89 * level);
            } else {
                Vec3 root = c.add(ray.scale(.45)).add(0, .23, 0);
                stepBolt(root, tip.add(0, .23, 0), .14, light, .94 * level, 7, 34 + i);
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
        double flash = beat < 0 ? 0 : Easing.smooth(1 - beat / 5);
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
                double close = Easing.smooth(1 + beat / (ring && clock >= 5 ? 5 : Presentation.warningLead(q.cast().move())));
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
        double fade = Easing.smooth(1 - clock / 6);
        for (int i = 0; i < 13; i++) {
            double a = Battle.SWEEP * (2 * i / 13. - 1);
            double b = Battle.SWEEP * (2 * (i + 1) / 13. - 1);
            double r = 11 + clock * .6;
            voxelBar(radial(c, a, r, .27), radial(c, b, r, .27), .14, light, fade, fade);
            if (!farLod)
                voxelBar(radial(c, a, r - 4.6, .15), radial(c, b, r - 4.6, .15), .075, WHITE, fade * .63, fade);
        }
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
        Vec3 muzzle = mouth().yRot((float) q.cast().aimYaw());
        Vec3 tip = radial(ground, angle, end - .5, .62);
        Vec3 side = new Vec3(cos(angle), 0, -sin(angle));
        Vec3 viewer = q.cast().eyeFromMark().add(q.cast().anchor());
        // Stagger short square streaks from the jaw into the fan. Leave gaps
        // in the outer spray and attenuate fragments crossing the camera.
        int count = farLod ? 12 : leanShaders ? 22 : 30;
        double power = Easing.smooth((clock + 1) / 3) * Easing.smooth((19 - clock) / 3);
        for (int i = 0; i < count; i++) {
            double u = (clock * .17 + i * .618034) % 1;
            double back = max(0, u - (i % 3 == 0 ? .18 : .085));
            double lateral = sin(2.4 * i) * (i % 3 == 0 ? .55 : 1.75);
            double lift = cos(4.1 * i) * .56;
            Vec3 a = streamPoint(muzzle, tip, side, back, lateral, lift);
            Vec3 b = streamPoint(muzzle, tip, side, u, lateral, lift);
            double clear = Easing.smooth((min(a.distanceTo(viewer), b.distanceTo(viewer)) - 1.4) / 2.6);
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
        Move m = q.cast().move();
        // The cast is retained for 14 recovery ticks. Debris can settle then,
        // but extending the wave or a bite lane would advertise a phantom hit.
        if (m != Move.ECLIPSE && clock >= m.duration())
            return;
        int wind = Battle.windupTicks(m, q.combat().tier(), q.combat().ascended());
        double progress = sat(1 + clock / (m == Move.ECLIPSE ? wind : min(wind, Presentation.warningLead(m))));
        opacity = Easing.smooth(progress * 4.2) * Easing.smooth(1 - max(0, clock - m.duration() + 1) / 14.);
        if (opacity <= 0.)
            return;
        if (m == Move.ECLIPSE) {
            Vec3 floor = q.cast().anchor().add(0, .02, 0);
            Vec3 target = q.cast().marks().getFirst();
            eclipse(floor, floor.add(target.x, 0, target.z));
            return;
        }
        Vec3 ground = q.cast().anchor().add(0, .02, 0);
        Vec3 body = new Vec3(q.frame().ox(), q.frame().oy(), q.frame().oz()).yRot((float) q.cast().aimYaw());
        Vec3 mark = ground.add(q.cast().marks().getFirst());
        boolean hit = clock >= 0;
        switch (m) {
        case SKYFALL -> {
            double t = clock - Battle.SKY_IMPACT;
            double radius = t < 0 ? 4 : Battle.wave(t);
            FrostFloor floor = new FrostFloor(pose, out, ground, opacity, coarseFloor);
            floor.rim(radius, GOLD, .85);
            if (t < 0) {
                for (int i = 0; i < 4; i++) {
                    Vec3 at = radial(ground, i * PI / 2, 4, .1);
                    voxelBar(at, at.add(0, 3 + progress * 8, 0), .09, CYAN, .92, .08);
                }
                diveWake(body, hit ? 1 : .36);
            } else {
                shockRing3D(ground.add(0, 1, 0), Y, radius, .28, 32, WHITE, .95);
                shockRing3D(ground.add(0, 2.3, 0), Y, radius, .13, 32, CYAN, .7);
            }
        }
        case CYCLONE -> {
            for (int i = 0; i < 16; i++) {
                double a = age * .36 + i * .72;
                Vec3 at = radial(mark, a, 2 + i * .18, i * .55 - 2);
                voxelBar(at, radial(mark, a + .48, 2 + i * .18, i * .55 - 1.7), .11, CYAN, .8, .22);
            }
        }
        case REBOUND -> {
            if (hit)
                stepBolt(body, mark, .22, GOLD, 1 - clock / 8, 9, 37);
        }
        case DASH -> {
            if (!hit)
                lane(ground, Z, Battle.rushWidth(m, q.bodyScale()), mark.horizontalDistance());
            else {
                double fade = Easing.smooth((m.duration() - clock) / 4);
                diveWake(body, fade);
                // Only the second beat discharges along the entire corridor.
                if (clock >= 10)
                    stepBolt(ground.add(0, .2, 0), new Vec3(mark.x, ground.y + .2, mark.z),
                            .14, light, .94 * fade, 7, 77);
            }
        }
        case FROST -> breath(ground, progress);
        case TAIL -> sweep(ground, progress);
        case RING -> bloom(ground, true);
        case HAIL -> {
            double pulse = hailPulse(clock);
            for (Vec3 p : q.cast().marks()) {
                Vec3 pos = ground.add(p);
                FrostFloor floor = new FrostFloor(pose, out, pos, opacity, coarseFloor);
                double radius = Battle.HAIL_RADIUS;
                if (pulse < 0) {
                    double lock = Easing.smooth(1 + pulse / 9);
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
                    diveWake(body, Easing.smooth(((clock < 14 ? 14 : m.duration()) - clock) / 4));
                boolean route = q.cast().marks().size() == 4;
                if (route) {
                    Vec3 start = q.cast().marks().get(2).horizontal();
                    Vec3 path = q.cast().marks().get(3).horizontal().subtract(start);
                    lane(ground.add(start), path.normalize(), Battle.rushWidth(m, q.bodyScale()), path.length());
                }
                if (clock >= 5) {
                    int count = route ? 2 : q.cast().marks().size();
                    for (int idx = 0; idx < count; idx++) {
                        Vec3 pos = ground.add(q.cast().marks().get(idx));
                        double wakeAge = clock - Battle.lanceWakeTick(idx);
                        if (wakeAge >= 12.)
                            continue;
                        if (wakeAge < 0) {
                            FrostFloor floor = new FrostFloor(pose, out, pos, opacity, coarseFloor);
                            floor.rim(2.55, light, .78);
                            floor.rim(.4 + 1.7 * sat(-wakeAge / 12), accent, .68);
                        } else if (wakeAge < 5)
                            stepBolt(pos, pos.add(0, 4, 0), .12, WHITE, Easing.smooth(1 - wakeAge / 5), 4, idx * 5.2);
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
                double glint = cloud * Easing.smooth((half - 2) / 5);
                starFlare(tip, X, Z, .7 + .38 * arch, .068, GOLD, .82 * glint);
            }
        }
        var sky = StormBanks.Sky.at(q.storm().worldTime(), true, clock);
        Vec3 center = q.storm().cloudOffset() == null ? ground : q.storm().cloudOffset().lerp(q.cast().anchor(), sky.storm());
        if (clock >= Battle.OPEN_EYE && clock < Battle.CLOSE_EYE) {
            // The six separated gilt arcs are a live indicator of the remaining channels.
            for (int k = 0; k < 6; k++) {
                if (Battle.cutRay(q.storm().cut(), k))
                    continue;
                double angle = Battle.ray(k, false);
                double pulse = .68 + .2 * cos(clock * .21 + k * 2.1);
                double radius = 3.42 + .14 * pulse;
                Vec3 p = radial(c, angle - .405, radius, 0);
                for (int j = 1; j <= 4; j++) {
                    Vec3 n = radial(c, angle - .405 + j * .2025, radius, 0);
                    voxelBar(p, n, .125, Telegraph.JADE.fill, pulse, pulse);
                    p = n;
                }
                Vec3 tip = radial(c, angle, 4.48, 0);
                quad(radial(c, angle, 3.31, 0), radial(c, angle-.085, 3.93, 0),
                        tip, radial(c, angle+.085, 3.93, 0), Telegraph.JADE.fill, .98, .48);
            }
        }
        // Each filament starts on the underside of its moving bank. Severed
        // spokes disappear in pairs, even before the floor has lit up.
        double hush = 1 - Easing.smooth((clock - 24) / 4) * Easing.smooth((37 - clock) / 3);
        for (int arm = 0; arm < StormBanks.ARMS && clock < Battle.CLOSE_EYE; arm++) {
            int k = sky.spoke(arm);
            if (Battle.cutRay(q.storm().cut(), k) || StormBanks.missing(q.storm().clouds(), arm))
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
                double crest = Easing.smooth(1 - abs(u - travel) * 4);
                double bright = cloud * hush * (.28 + .64 * crest);
                voxelBar(last, p, .056 + .067 * crest, crest > .4 ? WHITE : GOLD, bright, bright);
                last = p;
            }
        }
        // Six converging channels contract in one beat, then peel away from the descending head.
        if (clock >= 35 && clock < Battle.SLAM) {
            double u = (clock - 35) / (Battle.SLAM - 35);
            double strength = Easing.smooth(u * 4) * Easing.smooth((1 - u) * 3.5);
            for (int k = 0; k < 6; k++) {
                if (Battle.cutRay(q.storm().cut(), k))
                    continue;
                stepBolt(radial(c, k * PI / 3, 19 - 12 * u, -3),
                        q.headPose().headOrigin().add(0, 1 + 7 * u * u, 0), .20,
                        (k & 1) == 0 ? GOLD : CYAN, strength, leanShaders ? 5 : 9, k);
            }
        }
        double gust = Battle.gale(clock, 12) / .18 * Battle.channelPower(q.storm().cut())
                * CombatMechanics.galeStrength(q.headPose().severed());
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
        double charge = Easing.smooth(1 + beat / 13.);
        double flash = beat < 0 ? 0 : Easing.smooth(1 - beat / 5.);
        double phase = clock < 1 ? 0 : clock < 16 ? 2.1 : 4.2;
        Vec3 joint = pos.add(0, 13 + 7 * (1 - charge), 0);
        var sky = StormBanks.Sky.at(q.storm().worldTime(), false, 0);
        Vec3 offset = q.storm().cloudOffset() == null ? null : q.storm().cloudOffset().yRot((float) q.cast().aimYaw());
        int branches = 0;
        for (int i = 0; i < StormBanks.ARMS && branches < 3; i++) {
            int arm = (i * 2 + i / 3 + (clock < 1 ? 0 : clock < 16 ? 2 : 4)) % StormBanks.ARMS;
            if (StormBanks.missing(q.storm().clouds(), arm))
                continue;
            Vec3 start = offset == null ? radial(pos, phase + TAU * i / 3, 16 + 4 * i, 39)
                    : offset.add(sky.block(arm, 1).base().yRot((float) q.cast().aimYaw()));
            branches++;
            Vec3 bend = radial(start.lerp(joint, .57), phase + 1 + TAU * i / 3, 4.5, 0);
            double a = .16 + .42 * charge + .4 * flash;
            stepBolt(start, bend, .14 + .18 * flash, LILAC, a, 5, i + 2);
            forkedBolt(bend, joint, .17 + .18 * flash, CYAN, a, 6, i + 6);
        }
        if (beat < 0) {
            double clear = boltClearance(pos.subtract(q.cast().anchor()).subtract(q.cast().eyeFromMark()).horizontalDistance());
            stepBolt(joint, pos.lerp(joint, .28 * (1 - clear)), .07 + .055 * charge, LILAC, .42 + .35 * charge, 9, 3.7);
            starFlare(joint, X, Z, 1.8 + charge * 3, .16, WHITE, charge * .7);
        }
    }

    private void eclipse(Vec3 ground, Vec3 target) {
        skyEye(ground, target);
        if (clock < -Presentation.warningLead(Move.ECLIPSE))
            return;
        FrostFloor iceFloor = new FrostFloor(pose, out, clock < 29 ? target : ground, opacity, coarseFloor);
        int frost = q.palette().edge;
        if (clock < 29) {
            boolean outer = Presentation.nextBloom(Move.ECLIPSE, clock);
            double beat = outer ? clock - 24 : clock;
            double charge = outer ? sat((clock - 4) / 20.) : sat(1 + clock / Presentation.warningLead(Move.ECLIPSE));
            double inner = outer ? Battle.INNER : 0, radius = outer ? Battle.OUTER : Battle.INNER;
            iceFloor.rim(Battle.INNER, frost, .9);
            if (outer)
                iceFloor.rim(Battle.OUTER, frost, .87);
            double runner = outer ? Battle.OUTER - (Battle.OUTER - Battle.INNER) * charge : Battle.INNER * (1 - charge);
            if (beat < 0)
                iceFloor.rim(runner, frost, .36);
            else
                iceFloor.rim(inner + (radius - inner) * easeOut(beat / 5), WHITE, .98);
            fractures(iceFloor, target, inner, radius, charge, frost);
            return;
        }

        if (q.storm().cut() != 0) {
            iceFloor.shelter(q.storm().cut());
            double a = Easing.smooth((clock - 29) / 5) * Easing.smooth((Battle.AFTERSHOCK + 3 - clock) / 5);
            for (int i = 0; i < 6; i++) {
                if (!Battle.cutRay(q.storm().cut(), i))
                    continue;
                // Paired low rails bound the real gap. Keep the lane itself clear.
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 edge = dir(Battle.ray(i, false) + side * atan(Battle.SAFE_SLOPE));
                    Vec3 start = ground.add(edge.scale(Battle.FAULT_START)).add(0, .12, 0);
                    Vec3 end = ground.add(edge.scale(Battle.SLAM_EDGE)).add(0, .12, 0);
                    iceFloor.vein(start, end, Telegraph.JADE.fill, .19 * a, false);
                    voxelBar(start, end, .045, Telegraph.JADE.fill, .38 * a, .19 * a);
                }
            }
        }
        double t = clock - EclipseIce.IMPACT;
        double pressure = Easing.smooth((t + 19) / 17);
        double burst = Easing.smooth((t + 2) / 3) * Easing.smooth((9 - t) / 7);
        double fade = Easing.smooth((16 - t) / 10);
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
            if (t >= 0 && q.storm().cut() == 0) {
                double slamA = Easing.smooth((9 - t) / 8.);
                verticalWallRing(ground, Battle.wave(t), 2.7 * slamA, 16, WHITE, slamA * .72);
            }
            for (int i = 0; i < 6; i++) {
                if (Battle.cutRay(q.storm().cut(), i))
                    continue;
                Vec3 ray = dir(Battle.ray(i, false));
                Vec3 base = ground.add(ray.scale(1.1));
                Vec3 elbow = ground.add(ray.scale(3.6)).add(0, 1.4 + .85 * cos(7.4 * i), 0);
                Vec3 end = ground.add(ray.scale(5.8 + 1.1 * sin(i * 9.))).add(0, .15, 0);
                forkedBolt(base, elbow, .15, frost, burst, 4, i);
                stepBolt(elbow, end, .11, frost, .82 * burst, 4, i + 11);
            }
        }
        if (t >= 0 && t < 20) {
            double r = Battle.wave(t);
            double strength = Easing.smooth((20 - t) / 1.5);
            iceFloor.band(max(0, r - .94), r + .94, frost, .45 * strength);
            iceFloor.rim(r, WHITE, strength);
            iceFloor.rim(r + .8, frost, .87 * strength);
            if (t > 2 && t < 16) {
                double heave = Easing.smooth((t - 2) / 5) * Easing.smooth((16 - t) / 5);
                for (int i = 0; i < 6; i++) {
                    if (Battle.cutRay(q.storm().cut(), i))
                        continue;
                    Vec3 ray = dir(i * TAU / 6);
                    Vec3 start = ground.add(ray.scale(min(9, r - 1.6))).add(0, .14, 0);
                    Vec3 top = start.add(ray.scale(1.35)).add(0, (2.4 + .88 * sin(i * 4.4)) * heave, 0);
                    Vec3 end = start.add(ray.scale(2.84)).add(0, .26, 0);
                    stepBolt(start, top, .14, frost, heave, 4, i + 20);
                    stepBolt(top, end, .09, frost, heave, 4, i + 28);
                }
            }
        }
        if (clock >= Battle.FAULT_WARNING && clock < Battle.AFTERSHOCK + 7)
            returnLightning(ground, iceFloor, frost);
    }

    private void stormColumn(Vec3 ground, double t) {
        double radius = CombatMechanics.UPDRAFT_RADIUS, height = CombatMechanics.UPDRAFT_HEIGHT;
        double fade = Easing.smooth((Battle.AFTERSHOCK - clock) / 4);
        // The rider must still be able to see the head through the column.
        double outside = Easing.smooth((q.cast().eyeFromMark().horizontalDistance() - radius) / 2);
        if (outside > .01)
            beaconBeam(ground.add(0, .08, 0), ground.add(0, height, 0), .31, Telegraph.JADE.fill, .53 * fade * outside);
        shockRing3D(ground.add(0, .12, 0), Y, radius, .083, 16, Telegraph.JADE.fill, .84 * fade);
        for (int i = 0; i < 6; i++) {
            double h = (t * .60 + i * 2.6) % height;
            double a = i * PI / 3 + .075 * t;
            Vec3 p = radial(ground, a, radius, h);
            double alpha = .76 * fade * Easing.smooth((height - h) / 3)
                    * Easing.smooth((p.subtract(ground).distanceToSqr(q.cast().eyeFromMark()) - .9) / 3);
            voxelBar(p, p.add(0, 1.15, 0), .087, Telegraph.JADE.fill, .08 * alpha, alpha);
            voxelBox(p.add(0, 1.25, 0), .13, .15, .13, Telegraph.JADE.edge, alpha);
        }
    }

    private void returnLightning(Vec3 ground, FrostFloor floor, int frost) {
        double dt = clock - Battle.AFTERSHOCK;
        double charge = sat((clock - Battle.FAULT_WARNING) / (Battle.AFTERSHOCK - Battle.FAULT_WARNING));
        double fade = Easing.smooth(1 - dt / 7);
        if (dt >= 0)
            floor.faults(WHITE, .15 * fade);
        double runner = Battle.FAULT_END - (Battle.FAULT_END - Battle.FAULT_START) * charge;
        for (int i = 0; i < 6; i++) {
            if (Battle.cutRay(q.storm().cut(), i))
                continue;
            Vec3 ray = dir(Battle.ray(i, false));
            Vec3 root = ground.add(ray.scale(Battle.FAULT_START));
            Vec3 tip = ground.add(ray.scale(Battle.FAULT_END));
            Vec3 front = ground.add(ray.scale(runner));
            floor.vein(tip, front, frost, .56 * fade, false);
            if (dt < 0) {
                Vec3 side = ray.cross(Y).scale(Battle.FAULT_WIDTH);
                voxelBar(front.add(side).add(0, 0.08, 0), front.subtract(side).add(0, 0.08, 0), 0.12, WHITE,
                        .88 * fade, .88 * fade);
            } else {
                Vec3 crest = ground.add(ray.scale(7.8)).add(0, 1.95 * fade, 0);
                forkedBolt(tip, crest, .18, frost, fade, 5, i + 44);
                stepBolt(crest, root, .14, WHITE, fade, 5, i + 51);
            }
        }
    }

    private void fractures(FrostFloor iceFloor, Vec3 center, double inner, double outer, double power, int color) {
        for (int i = 0; i < 12; i++) {
            Vec3 radial = dir(i * TAU / 12 + (i % 2 == 0 ? 0 : .11 * sin(i * 17.)));
            if (clock >= 29 && Battle.shelter(q.storm().cut(), radial.x * 10, radial.z * 10))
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
            floor.rim(r - Battle.WAVE_HALF + .16, light, .35);
        double before = tick < 0 ? -tick : Battle.SECOND_CLAW - tick;
        if (before > 0 && before <= Presentation.warningLead(Move.WAVE)) {
            double gap = .46 + 2.2 * Easing.smooth(before / Presentation.warningLead(Move.WAVE));
            for (int i = -1; i <= 1; i++)
                voxelBar(base.add(i * .64, .1, -gap), base.add(i * .64, .1, gap), .10, light, .3, .90);
        }
    }
}
