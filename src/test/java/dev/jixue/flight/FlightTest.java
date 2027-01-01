package dev.jixue.flight;

import static dev.jixue.flight.Flight.*;
import static java.lang.Math.*;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

import com.google.gson.JsonParser;
import dev.jixue.client.BossAtmosphere;
import dev.jixue.client.EclipseIce;
import dev.jixue.client.FrostArt;
import dev.jixue.client.FrostFloor;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Presentation;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class FlightTest {
    static final FlightCollider.Collider HILLS = new FlightCollider.Collider() {
        public double smoothGroundY(double x, double z, double y) {
            return 64 + 3.5 * sin(x * .14) + 1.5 * cos(z * .16);
        }

        public boolean resolve(double x, double y, double z, float radius, Vector3f out) {
            double ground = smoothGroundY(x, z, y);
            boolean floor = y - radius < ground, wall = x + radius > 18;
            out.set(wall ? (float) (18.0 - radius - x) : 0, floor ? (float) (ground + radius - y) : 0, 0);
            if (out.lengthSquared() > .45f * .45f)
                out.normalize(.45f);
            return floor || wall;
        }
    };

    private static float selfOverlap(Flight rig) {
        var points = new Vector3f[LINKS];
        for (int i = 0; i < points.length; i++)
            points[i] = rig.vertebra(i);
        float worst = 0;
        for (int a = 0; a < points.length; a++) {
            for (int b = a + 8; b < points.length; b++) {
                float d = points[a].distance(points[b]);
                float min = BODY_RAD[a] + BODY_RAD[b];
                if (d < min)
                    worst = max(worst, (min - d) / min);
            }
        }
        return worst;
    }

    @Test
    void duelCanLaunchFromTheBlockedTerrace() {
        double range = hypot(1.718 - -2.796, 16.756 - -1.140);
        assertFalse(PursuitPath.closingForDuel(range, true, true)
                || !PursuitPath.closingForDuel(range, true, false)
                || !PursuitPath.closingForDuel(25, true, true)
                || PursuitPath.closingForDuel(15, true, false),
                "Blocked first pass must leave approach without bypassing wind-up");
    }

    @Test
    void groundHeightClampsBeforeInterpolation() {
        // Corners are -4, -3, -2 and a spike capped at -1.5.
        assertFalse(FlightCollider.groundHeight(-4, -3, -2, 80, .25, .5) != -2.8125
                || FlightCollider.groundHeight(80, -2, -3, -4, 0, 0) != -1.5,
                "Terrain interpolation or cliff cap changed");
    }

    @Test
    void testDescent() {
        for (int i = 0; i <= 10; i++) {
            double link = i*.1, speed = 1;
            for (int t = 200; t < Descent.ROAR; t++) {
                double step = Descent.stroke(t+1, link) - Descent.stroke(t, link);
                if (step < 0 || step > speed + .00001 || t >= Descent.STOP && step != 0)
                    fail("Arrival stroke reaccelerated at " + t);
                speed = step;
            }
        }
        for (double link : new double[]{0, .5, 1}) {
            double speed = 1;
            for (int i = 0; i < Descent.ROAR - Descent.STOP; i++) {
                double delta = Descent.coast(i+1, link)-Descent.coast(i, link);
                assertFalse(!(delta > 0 && delta < speed), "Driven motion during passive coast");
                speed = delta;
            }
            assertFalse(speed > .005, "Tail still swinging at roar");
        }
        for (float yaw : new float[]{0, 90, -60, 180}) {
            var previous = Descent.path(Descent.SPAWN, yaw);
            double low = previous.y;
            for (int i = Descent.SPAWN * 4 + 1; i <= Descent.END * 4; i++) {
                var p = Descent.path(i*.25, yaw);
                if (!(previous.distanceTo(p) < .36))
                    fail("Arrival discontinuity at " + i*.25);
                previous = p;
                low = min(low, p.y);
            }
            Vec3 prior = Descent.path(Descent.END - 10, yaw).subtract(Descent.path(Descent.END - 11, yaw));
            for (int t = Descent.END - 9; t <= Descent.END; t++) {
                var step = Descent.path(t, yaw).subtract(Descent.path(t-1, yaw));
                if (step.length() < .22 || step.distanceTo(prior) > .08 || step.dot(prior) <= 0)
                    fail("Roar exit stalled at " + t + " yaw=" + yaw);
                prior = step;
            }
            assertFalse(prior.distanceTo(Descent.exitVelocity(yaw)) > 1e-6 || prior.horizontalDistance() < .45 || prior.y < .30,
                    "Opening momentum lost");
            if (low < 6 || low >= 6.4 || Descent.path(Descent.STOP, yaw).y != 6.5
                    || Descent.path(Descent.TEAR, yaw).y < 27)
                fail("Missing brake or rebound " + low);
        }
        double shade = 1;
        for (int i = Descent.ROAR; i <= Descent.SKY_END + 1; i++) {
            double next = Presentation.skyCover(.32, Descent.ink(i));
            if (next > shade || next < .4 || shade - next > .02)
                fail("Storm handoff at " + i);
            shade = next;
        }
        assertFalse(shade != Presentation.skyCover(.32, 0) || Presentation.skyCover(0, 0) != 0,
                "Ritual sky outlived its transition");
        for (double normal : new double[]{4, 12, 21}) {
            double previous = Descent.bankHeight(0, normal);
            for (int i = 1; i <= Descent.BANK_TICKS; i++) {
                double h = Descent.bankHeight(i, normal);
                if ((i <= 64 && h < 18) || h < normal || h > previous || previous - h > .85)
                    fail("Grove bank clearance at " + i);
                previous = h;
            }
            assertFalse(previous != normal, "First orbit never released");
        }
    }

    @Test
    void testEyeHits() {
        Vec3 at = new Vec3(16432.5, 64.52, -32768.5);
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            Flight rig = new Flight(scale), view = new Flight(scale);
            for (int i = 0; i < 35; i++) {
                rig.stepServerOnly(at, 45, i, 0, -500, null, 2, 45, null);
                view.advanceClient(at, 45, i, 0, -500, null, 2, 45, null);
            }
            var pose = view.interpolateClient(at, 1).pose();
            var p = Flight.joint(pose, HEAD, HEAD);
            Vec3 socket = at.add(p.x, p.y + RENDER_Y_OFFSET * scale, p.z);
            Vector3f front = Flight.skullForward(pose), top = Flight.skullUp(pose);
            Vector3f f = rig.headForward(), u = rig.headUp();
            Vec3 forward = new Vec3(f.x, f.y, f.z);
            Vec3 lateral = new Vec3(u.x, u.y, u.z).cross(forward);
            for (int side = 0; side < 2; side++) {
                var tip = new Vector3f(HORNS[side][4]).mul(pose.meshScale(HEAD))
                        .rotate(pose.rotation(HEAD));
                Vec3 rendered = at.add(pose.x(HEAD) + tip.x,
                        RENDER_Y_OFFSET * scale + pose.y(HEAD) + tip.y, pose.z(HEAD) + tip.z);
                if ((side == 0 ? 1 : -1) * rendered.subtract(socket).dot(lateral) < .1)
                    fail("Horn model and pupil side disagree " + side);
            }
            Vec3 skull = rig.worldSkull(at);
            double muzzleHeight = rig.worldSnout(at).y - 64;
            if (muzzleHeight < 1 || muzzleHeight > 2.5)
                fail("Staggered muzzle clearance at " + scale + ": " + muzzleHeight);
            for (int side : new int[] {-1, 1}) {
                Vec3 eye = rig.worldEye(at, side);
                Vec3 visible = Flight.pupil(socket, new Vec3(front.x, front.y, front.z),
                        new Vec3(top.x, top.y, top.z), scale, side);
                if (visible.distanceTo(eye) > .35 * scale)
                    fail("Pupil marker off target at " + scale + ": " + visible.subtract(eye));
                Vec3 delta = eye.subtract(skull);
                Flight.PartSpec box = PART_SPECS[1];
                double half = .5 * scale * HEAD_FACTOR;
                if (max(abs(delta.x), abs(delta.z)) > box.width() * half
                        || abs(delta.y) > box.height() * half)
                    fail("Pupil outside skull box " + delta);
                Vec3 melee = eye.add(lateral.scale(1.5 * side)).with(net.minecraft.core.Direction.Axis.Y, 65.62);
                Vec3 aim = visible.subtract(melee);
                if (aim.length() > 3 || !eye.equals(rig.eyeHit(at, melee, aim, 3, true))
                        || !eye.equals(rig.eyeHit(at, eye.add(forward.scale(12)), forward.scale(-1), 13, false))
                        || rig.eyeHit(at, melee, aim, .5, true) != null
                        || rig.eyeHit(at, skull.add(forward.scale(5)), forward.scale(-1), 8, true) != null
                        || rig.eyeHit(at, eye.subtract(forward.scale(5)), forward, 8, true) != null)
                    fail("Eye ray mismatch at scale " + scale + ", side " + side + ", aim " + aim);
            }
        }
    }

    @Test
    void testEncounterScales() {
        Vec3 start = new Vec3(16432.5, 131, -32768.5);
        for (float scale : new float[] {STANDARD, ASCENDED}) {
            Flight client = new Flight(scale), server = new Flight(scale);
            Vec3 prev = null;
            for (int i = 0; i <= PursuitPath.ENTRY_TICKS; i++) {
                Vec3 at = start.add(PursuitPath.entrance(i));
                Vec3 v = at.subtract(prev == null ? at : prev);
                if (!Double.isFinite(at.y) || v.lengthSqr() > 6 || at.y < start.y + 8)
                    fail("Discontinuous entrance at " + i);
                float yaw = i == 0 ? -109 : (float) toDegrees(atan2(-v.x, v.z));
                client.advanceClient(at, yaw, i, 0, -500, null, 0);
                server.stepServerOnly(at, yaw, i, 0, -500, null, 0, yaw, null);
                var frame = client.interpolateClient(at, 1);
                var pose = frame.pose();
                assertFalse(abs(frame.ox()) > 5 || abs(frame.oy()) > 5 || abs(frame.oz()) > 5,
                        "Scaled interpolation lost world origin");
                for (int slot = 0; slot < PART_COUNT; slot++)
                    assertFalse(!server.worldBounds().contains(server.partCenter(at, slot)),
                            "Scaled contact outside broad phase");
                for (int child : new int[]{HEAD, 0, 3, 6, TRAIN, TIP}) {
                    int parent = child == HEAD ? Flight.segment[0] : child == TIP ? TRAIN
                            : child == TRAIN ? Flight.segment[LINKS-1] : HEAD;
                    if (!(Flight.joint(pose, parent, child).distance(Flight.joint(pose, child, child)) < .001f))
                        fail("Detached scaled socket " + child);
                }
                var gap = server.worldLink(at, 0).distanceTo(server.worldSnout(at));
                if (abs(gap - hypot(1.35, .22) * HEAD_SIZE * scale * HEAD_FACTOR) > .01)
                    fail("Incorrect muzzle at " + scale);
                prev = at;
            }
        }
    }

    private static float waveStrength(float speed, float acceleration, float climb) {
        var flow = new BodyFlow();
        var socket = new Vector3f();
        flow.reset();
        for (int i = 0; i < 40; i++) {
            flow.load(speed, acceleration, climb, 0, 1);
            flow.advance(Vec3.ZERO, socket, null, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1);
        }
        // Hold the carrier phase and all other pose inputs fixed.
        float sum = 0;
        for (int i = 20; i < LINKS; i++) {
            var dir = new Vector3f(0, 0, -1);
            flow.shape(i, dir, 1, 1, 1, 0, 0, 0, 1, 1, 1);
            sum += abs(dir.x);
        }
        return sum;
    }

    @Test
    void closeTurnKeepsAContinuousGuideBehindTheNeck() {
        Flight rig = new Flight(ASCENDED);
        rig.duel(true);
        rig.support(110);
        rig.expression(3, false, true, true);
        for (int t = 0; t < 65; t++) {
            double theta = t * .105;
            Vec3 pos = new Vec3(7 * cos(theta), 112, 7 * sin(theta));
            rig.advanceClient(pos, (float) toDegrees(theta), t, 0, -500, null, 0);
            if (t < 3)
                continue;
            for (int i = 7; i < LINKS; i++) {
                if (!(rig.course[i].dot(rig.course[i - 1]) > .99f))
                    fail("Abrupt guide change at " + t + " link " + i);
            }
        }
    }

    @Test
    void bankTravelsFromShoulderToFanAtBothSolverRates() {
        for (int rate : new int[] {1, 3}) {
            BodyFlow flow = new BodyFlow();
            Vector3f socket = new Vector3f(), dir = new Vector3f();
            float dt = 1f / rate;
            int[] joints = {16, 44, 87}, onset = {-1, -1, -1};
            for (int tick = -1; tick <= 26 * rate; tick++) {
                float load = tick >= 0 && tick < 5 * rate ? .3f : 0;
                flow.advance(Vec3.ZERO, socket, null, 0, 0, 0, 0, 0, 0, 0, 0, load, 1, dt);
                for (int j = 0; j < joints.length; j++) {
                    int i = joints[j];
                    flow.shape(i, dir.set(0, 0, -1), 0, dt, 1, 0, 0, 0, 1, 1, 1);
                    if (onset[j] < 0 && flow.tailBend(i) > .1f)
                        onset[j] = tick;
                }
            }
            if (!(onset[0] > 0 && onset[0] < onset[1] && onset[1] < onset[2]
                    && onset[2] == 16 * rate && flow.tailBend(87) == 0))
                fail("Bank propagation " + java.util.Arrays.toString(onset));
        }
    }

    @Test
    void testMaterialMotion() {
        float drive = waveStrength(.48f, .06f, 0), cruise = waveStrength(.48f, 0, 0);
        float glide = waveStrength(.48f, 0, -.42f), brake = waveStrength(.48f, -.07f, 0);
        float hover = waveStrength(0, 0, 0);
        assertFalse(!(drive > cruise && cruise > glide && glide > hover && hover > 0 && brake < glide),
                "Unexpected thrust / glide / brake response");
        System.out.println("Wave strength: drive=" + drive + " cruise=" + cruise + " glide=" + glide
                + " brake=" + brake + " hover=" + hover);

        int lastPeak = -1;
        for (double u : new double[]{.12, .5, .94}) {
            int peak = 0;
            float high = 0, low = 0;
            for (int t = Descent.STOP - 6; t <= Descent.ROAR; t++) {
                float value = Descent.flex(t, u);
                if (value > high) {
                    high = value;
                    peak = t;
                }
                low = min(low, value);
            }
            if (peak <= lastPeak || high < .025 || low >= 0 || -low > .22 * high || Descent.flex(Descent.ROAR, u) != 0)
                fail("Invalid brake propagation at " + u);
            lastPeak = peak;
        }

        SilkFlow flow = new SilkFlow();
        Quaternionf[] rotations = new Quaternionf[7];
        for (int i = 3; i <= 6; i++)
            rotations[i] = new Quaternionf();
        float[] bend = new float[SilkFlow.SIZE];
        float mid = 0, tip = 0;
        int midPeak = -1, tipPeak = -1;
        for (int step = 0; step < 72; step++) {
            flow.advance(rotations, rotations, new Vector3f(0, step < 3 ? .24f : 0, 0), new Vector3f());
            flow.snapshot(bend);
            for (int part = 3; part <= 6; part++) {
                var root = new Vector3f(Flight.pivotRef(part));
                SilkFlow.deform(bend, 0, part, SilkFlow.weight(part, root), root);
                assertFalse(!root.equals(Flight.pivotRef(part)), "Moving strand socket");
                Vector3f end = new Vector3f();
                SilkFlow.deform(bend, 0, part, 4, end);
                if (!end.isFinite() || end.length() > .8f || step == 71 && end.length() > .001f)
                    fail("Unstable strand " + part + " at " + step);
                if (part != 5)
                    continue;
                var half = new Vector3f();
                SilkFlow.deform(bend, 0, part, 2, half);
                if (half.length() > mid) {
                    mid = half.length();
                    midPeak = step;
                }
                if (end.length() > tip) {
                    tip = end.length();
                    tipPeak = step;
                }
            }
        }
        if (!(mid > .01f && tip > mid && tipPeak > midPeak))
            fail("Strand lag " + mid + "/" + tip + " peaks " + midPeak + "/" + tipPeak);
        System.out.println("Strand response: mid=" + mid + " tip=" + tip + " substeps=" + midPeak + "/" + tipPeak);
    }

    @Test
    void testLocalImpact() {
        Flight f = new Flight(STANDARD);
        Vec3 origin = new Vec3(0, 80, 0);
        Flight base = new Flight(STANDARD);
        int slot = 9, link = PART_SPECS[slot].link();
        Vec3 hit = new Vec3(-1, 0, 0);
        int event = SpineImpact.pack(0, slot, hit, 9);
        assertFalse(event == SpineImpact.pack(event, slot, hit, 9), "Consecutive equal hits lost");
        float centerPeak = 0, nearPeak = 0;
        int centerStep = 0, nearStep = 0;
        for (int tick = 0; tick <= 16; tick++) {
            f.advanceClient(origin, 0, tick, 0, -500, null, 0);
            base.advanceClient(origin, 0, tick, 0, -500, null, 0);
            var idle = base.interpolateClient(origin, .5f).pose();
            if (tick == 0)
                f.impact(event);
            var frame = f.interpolateClient(origin, .5f).pose();
            for (int i = 0; i < LINKS; i++) {
                int part = Flight.segment[i];
                var delta = Flight.joint(frame, part, part).sub(Flight.joint(idle, part, part));
                if (abs(delta.y) > .001 || abs(delta.z) > .001
                        || (abs(link-i) > 10 || tick >= 14) && delta.length() > .001)
                    fail("Impact leaked " + i + " tick=" + tick + " delta=" + delta);
                if (i == link && -delta.x > centerPeak) {
                    centerPeak = -delta.x;
                    centerStep = tick;
                }
                if (i == link + 4 && -delta.x > nearPeak) {
                    nearPeak = -delta.x;
                    nearStep = tick;
                }
            }
        }
        if (!(centerPeak > .1f && nearPeak > .02f && nearPeak < centerPeak && nearStep > centerStep))
            fail("Local impact falloff " + centerPeak + "/" + nearPeak);
        System.out.println("Waist response: center=" + centerPeak + " adjacent=" + nearPeak + " peaks=" + centerStep + "/" + nearStep);
    }

    @Test
    void testSnapshotIsolation() {
        Flight rig = new Flight();
        Vec3 origin = new Vec3(0, 80, 0);
        rig.advanceClient(origin, 0, 0, 0, -500, null, 0);
        var initial = rig.interpolateClient(origin, .5f).pose();
        var savedPosition = initial.position(TIP);
        var savedRotation = initial.rotation(TIP);
        initial.position(TIP).zero();
        initial.rotation(TIP).set(0, 0, 0, 0);
        for (int tick = 1; tick <= 12; tick++) {
            Vec3 here = origin.add(tick * .32, 0, tick * .18);
            rig.advanceClient(here, tick * 12, tick, 0, -500, null, 0);
            rig.interpolateClient(here, .35f);
        }
        Vector3f[] before = new Vector3f[LINKS];
        for (int i = 0; i < before.length; i++)
            before[i] = rig.vertebra(i);
        Vec3 warp = origin.add(200, 0, -200);
        rig.advanceClient(warp, 165, 13, 0, -500, null, 0);
        assertFalse(rig.solvedOrigin().distanceTo(warp) > 1e-5, "Root did not rebase");
        for (int i = 0; i < before.length; i++)
            if (before[i].distance(rig.vertebra(i)) > 1e-5)
                fail("Lost curvature at " + i);
        var first = rig.interpolateClient(warp, 0).pose();
        var last = rig.interpolateClient(warp, 1).pose();
        for (int i = 0; i < PARTS; i++) {
            if (first.position(i).distance(last.position(i)) > 1e-5f || !first.rotation(i).equals(last.rotation(i), 1e-5f))
                fail("Stale interpolation data after teleport: " + i);
        }
        rig.advanceClient(warp, 165, 14, 0, -500, null, 0);
        for (int i = 0; i < before.length; i++)
            if (before[i].distance(rig.vertebra(i)) > 2)
                fail("Correction injected momentum into " + i);
        // Rebasing a stationary server rig must be equivalent to translating
        // the entire previous trajectory, including the old breadcrumbs.
        Flight server = new Flight(), control = new Flight();
        for (int t = 0; t < 35; t++) {
            var at = origin.add(0, 0, .3 * min(18, t));
            float yaw = 5 * min(18, t);
            server.stepServerOnly(t >= 31 ? at.add(200, 30, -200) : at, yaw, t, 0, -500, null, 0, yaw, null);
            control.stepServerOnly(at, yaw, t, 0, -500, null, 0, yaw, null);
            if (t >= 31)
                for (int i = 0; i < before.length; i++)
                    if (server.vertebra(i).distance(control.vertebra(i)) > 2)
                        fail("Server correction distorted " + i);
        }
        assertFalse(!initial.position(TIP).equals(savedPosition) || !initial.rotation(TIP).equals(savedRotation),
                "Renderer pose overwritten by subsequent ticks");
    }

    @Test
    void bankCarriesMomentumAndDiveEasesIntoImpact() {
        Vec3 forward = new Vec3(0, 0, 1);
        for (int hand : new int[] {-1, 1}) {
            Vec3 outside = new Vec3(hand, 0, 0);
            Vec3 previous = forward;
            for (int age = Battle.RETURN_LOCK - 2; age < Battle.RETURN_BITE; age++) {
                Vec3 v = PursuitPath.returnBank(Vec3.ZERO, forward, outside, age);
                if (v.length() < .5 || v.dot(outside) < 0 || previous.dot(v) <= 0)
                    fail("Interrupted bank at " + age);
                previous = v;
            }
            assertFalse(previous.z >= 0, "Bank did not turn back");
        }
        Vec3 remaining = new Vec3(0, -6, 0);
        double last = 3.65;
        for (int i = 2; i >= 0; i--) {
            Vec3 step = PursuitPath.diveStep(Vec3.ZERO, remaining, i, 3.65);
            assertFalse(step.length() >= last, "Dive failed to decelerate");
            last = step.length();
            remaining = remaining.subtract(step);
        }
        assertFalse(remaining.length() > 1e-6, "Missed impact");
    }

    @Test
    void glidingWidensFastTurnsWithoutBrakingOrFlatteningTheClimb() {
        Vec3 forward = new Vec3(0, 0, 1);
        for (int hand : new int[] {-1, 1}) {
            Vec3 wanted = new Vec3(.4 * hand, .27, .85);
            Vec3 slow = PursuitPath.bank(forward.scale(.5), wanted, 1);
            Vec3 fast = PursuitPath.bank(forward, wanted, 1);
            Vec3 heavy = PursuitPath.bank(forward, wanted, 1.4);
            if (!(hand * slow.x > hand * fast.x && hand * fast.x > hand * heavy.x && hand * heavy.x > 0)
                    || abs(fast.length() - wanted.length()) > 1e-8 || fast.y != wanted.y
                    || !PursuitPath.bank(Vec3.ZERO, wanted, 1).equals(wanted))
                fail("Turn momentum " + slow + " " + fast + " " + heavy);
        }
        assertFalse(!(PursuitPath.slopeDrag(.5, 1, .04) > 0 && PursuitPath.slopeDrag(-.5, 1, .04) < 0)
                || PursuitPath.slopeDrag(0, 1, .04) != 0 || PursuitPath.slopeDrag(.5, 0, .04) != 0,
                "Unexpected glide acceleration");
    }

    @Test
    void takeoffBlendsIntoTheMovingSpiral() {
        Vec3 launch = PursuitPath.pushOff(0, 1);
        for (int hand : new int[] {-1, 1}) {
            Vec3 offset = new Vec3(0, 6, 0);
            Vec3 tangent = new Vec3(hand, .1, 0);
            Vec3 desired = PursuitPath.spiralVelocity(offset, tangent);
            assertFalse(!PursuitPath.spiralVelocity(Vec3.ZERO, tangent).equals(tangent)
                    || desired.x != tangent.x || desired.y <= tangent.y,
                    "Lost the moving tangent");
            Vec3 previous = launch;
            for (int age = 1; age <= 10; age++) {
                Vec3 next = PursuitPath.leaveGround(launch, desired, age);
                if (next.distanceTo(previous) > .25 || age == 1 && next.z < launch.z * .95)
                    fail("Abrupt takeoff command at " + age);
                previous = next;
            }
            assertFalse(!previous.equals(desired), "Held the old course past handoff");
        }
    }

    @Test
    void testRites() {
        for (int phase = 2; phase <= 3; phase++) {
            int length = Battle.DOME_TICKS;
            Flight rig = new Flight(STANDARD);
            rig.expression(phase, false, true, false);
            Vec3 last = null;
            double maxDrop = 0;
            for (int age = 0; age < length; age++) {
                int clock = length - age;
                Vec3 p = PursuitPath.riteOffset(phase, clock, 0, 1).add(0, 90, 0);
                if (clock < Battle.DOME_RAIN && p.distanceTo(last) < .15)
                    fail("Stationary head during rain at " + clock);
                assertFalse(age == 44 && (phase == 3 ? p.y > 98 : p.y < 110),
                        "The last rite needs a low bank before climbing");
                if (last != null && p.distanceTo(last) > 1.65)
                    fail("Transition target discontinuity " + clock);
                last = p;
                rig.stepServerOnly(p, 0, age, 0, clock, null, ROARING, 0, null);
                Vec3 neck = rig.worldLink(p, 0);
                for (int i = 1; i < LINKS; i++) {
                    Vec3 v = rig.worldLink(p, i);
                    if (!Double.isFinite(v.lengthSqr()))
                        fail("Invalid coil " + i);
                    if (clock >= 24 && clock <= 36)
                        maxDrop = max(maxDrop, neck.y - v.y);
                }
                assertFalse(clock == 30 && (phase == 2 ? p.y != 131 : p.y != 136), "Missing change of altitude");
            }
            if (phase == 3 && maxDrop < 7)
                fail("Vertical pose too shallow " + maxDrop);
        }
        for (String suffix : new String[] {"", "_jade"}) {
            for (int i = 0; i < 2; i++) {
                String file = "/assets/jixue/models/item/dragon_horn_" + i + suffix + ".json";
                try (var stream = Flight.class.getResourceAsStream(file)) {
                    if (stream == null || JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                            .getAsJsonObject().getAsJsonArray("elements").size() != 14)
                        fail("Broken antler model " + file);
                } catch (IOException err) {
                    fail(err);
                }
            }
        }
    }

    @Test
    void testCrown() {
        Flight calm = new Flight(), alert = new Flight();
        Vec3 at = new Vec3(0, 90, 0);
        alert.expression(3, false);
        for (int t = 1; t <= 40; t++) {
            calm.advanceClient(at, 0, t, 0, -500, null, 0);
            alert.advanceClient(at, 0, t, 0, -500, null, 0);
        }
        assertFalse(calm.lid(1) < .99f || alert.lid(1) > .001f, "Idle eyelids");
        var eyelid = new org.joml.Matrix4f();
        Flight.lidTransform(.2f, eyelid);
        for (Vector3f lash : new Vector3f[] { new Vector3f(-73.87852f, 20.07071f, 19.07018f),
                new Vector3f(-59.12218f, 21.71236f, 37.70589f) }) {
            lash.mul(.164f * ITEM_SCALE / 16);
            assertFalse(eyelid.transformPosition(new Vector3f(lash)).distance(lash) > .0001f, "Detached eyelid");
        }
        assertFalse(abs(eyelid.determinant() - .2f) > .001f, "Lid thickness");
        Flight.lidTransform(1, eyelid);
        assertFalse(!eyelid.equals(new org.joml.Matrix4f(), .0001f), "Incomplete eye closure");
        float last = calm.lid(1);
        for (int t = 41; t <= 52; t++) {
            calm.advanceClient(at, 0, t, 2, t - 71, null, 0);
            assertFalse(abs(last - calm.lid(0)) > 1e-5f || calm.lid(1) > last, "Lid discontinuity");
            last = calm.lid(1);
        }
        assertFalse(last > .005f, "Gaze obscured at release");
        double dim = FrostArt.sealPower(1, false, 0, 0), middle = FrostArt.sealPower(2, false, 0, 0);
        double bright = FrostArt.sealPower(3, false, 0, 0);
        assertFalse(!(FrostArt.sealPower(3, true, 1, 1) < dim && dim < middle && middle < bright
                && bright < FrostArt.sealPower(3, false, 1, 0)),
                "Seal state ordering");
        for (var m : Move.values()) {
            if (!FrostArt.iceMove(m) && !FrostArt.stormMove(m))
                fail("Missing cue " + m);
        }
        assertFalse(FrostArt.iceMove(null) || FrostArt.stormMove(null), "Idle cues");
        for (var paths : new Vector3f[][][] { HORNS, LOCKS, WHISKERS }) {
            for (int j = 0; j < paths[0].length; j++) {
                float span = paths[0][j].distance(paths[1][j]);
                if (!Float.isFinite(span) || span < .3f || span > 12f)
                    fail("Crown split " + span);
            }
        }
        for (int side = 0; side < 2; side++) {
            var positions = new Vector3f[7];
            var rotations = new Quaternionf[7];
            int i = 5 + side;
            for (int part = 5; part < 7; part++) {
                positions[part] = new Vector3f();
                rotations[part] = new Quaternionf();
            }
            var pose = new Flight.Pose(positions, rotations);
            Vector3f root = Flight.joint(pose, i, i), mark = WHISKERS[side][2];
            Vector3f normal = new Vector3f(mark).sub(root).cross(0, 1, 0).normalize();
            Vector3f bead = new Vector3f(mark).fma(.89f, normal);
            Flight.clearWhiskers(positions, rotations, bead);
            assertFalse(root.distance(Flight.joint(pose, i, i)) > 1e-5f ||
                    new Vector3f(mark).rotate(rotations[i]).add(positions[i]).distance(bead) < 1.11f ||
                    rotations[11 - i].angle() > 1e-5f,
                    "Whisker clearance or socket drift");
        }
        Flight hit = new Flight(), miss = new Flight();
        float before = 0;
        for (int t = 1; t <= 36; t++) {
            boolean contact = t >= 31 && t <= 33;
            hit.expression(2, contact);
            miss.expression(2, false);
            for (var rig : new Flight[] { hit, miss })
                rig.advanceClient(at, 0, t, 3, t - 30, null, 0);
            if (t == 30)
                before = hit.jawOpen();
            if (t == 33) {
                assertFalse(abs(hit.jawOpen() - before) >= .25f * abs(miss.jawOpen() - before), "No impact hold");
                assertFalse(hit.smoothClock(1) != miss.smoothClock(1), "Hit shifted the cast");
            }
        }
        System.out.println("Crown: eyelids, phase light, cues and contact hold passed");
    }

    @Test
    void testWindupAndRelease() {
        for (double clock = Battle.OPEN_EYE; clock < Battle.CLOSE_EYE; clock += .5)
            if (EclipseIce.aperture(clock) < 3.4 || EclipseIce.eyeFade(clock) < .8)
                fail("Lids obscured an open target " + clock);
        assertFalse(EclipseIce.eyeFade(Battle.SLAM) != 0 || EclipseIce.aperture(Battle.SLAM) != 0,
                "Eye remained open on impact");
        for (int i = 0; i < 12; i++)
            BossAtmosphere.strike(new net.minecraft.world.phys.Vec3(i, 0, 0), 41);
        var before = BossAtmosphere.strokes();
        BossAtmosphere.strike(net.minecraft.world.phys.Vec3.ZERO, 49);
        assertFalse(before.size() != 8 || before.getFirst().point().x != 4 || before.getLast().point().x != 11
                || BossAtmosphere.strokes().size() != 1,
                "Storm strike budget or expiry");
        assertFalse(FrostArt.boltClearance(.75) != 0 || FrostArt.boltClearance(2.5) != .5 || FrostArt.boltClearance(4.5) != 1,
                "Lightning must clear the viewer and reach distant targets");
        BossAtmosphere.reset();
        Vec3 pos = new Vec3(0, 90, 0);
        for (int c = -14; c <= -6; c++)
            assertFalse(Flight.coil(c) < Flight.coil(c - 1), "Brake reversed");
        for (int c = -6; c <= 0; c++)
            assertFalse(Flight.coil(c) != 1f, "Missing lunge hold");
        assertFalse(Flight.coil(-14) != 0f || Flight.coil(3) != 0f, "Bow failed to release");
        float minLoad = Float.MAX_VALUE, minRecover = Float.MAX_VALUE;
        for (var m : Move.values()) {
            Flight cast = new Flight(), hover = new Flight();
            float load = 0, recover = 0, bite = 0, returnBite = 0, highJaw = 0;
            for (int c = -60; c <= m.duration() + 22; c++) {
                int id = c >= -m.wind && c < m.duration() + 14 ? m.id : 0;
                cast.advanceClient(pos, 0, c + 60, id, c, null, 0);
                hover.advanceClient(pos, 0, c + 60, 0, -500, null, 0);
                if (c < 0) {
                    load = max(load, cast.vertebra(12).distance(hover.vertebra(12)));
                    assertFalse((m == Move.DASH || m == Move.LANCE) && c >= -5 && cast.lastSwimSpeedMul() > .10f,
                            "Lunge still swimming during hold");
                }
                if (c >= 0 && c <= 6)
                    bite = max(bite, cast.jawOpen());
                if (c >= 19 && c <= 26)
                    returnBite = max(returnBite, cast.jawOpen());
                if (c >= m.duration() && c < m.duration() + 12)
                    recover = max(recover, abs(cast.pitchAngle()));
                assertFalse(m == Move.LANCE && c == 15 && cast.jawOpen() > .20f,
                        "Twin bites failed to close between passes");
                highJaw = max(highJaw, cast.jawOpen());
            }
            minLoad = min(minLoad, load);
            minRecover = min(minRecover, recover);
            if (!(load > .35f && recover > .035f && abs(cast.pitchAngle()) < .03f && cast.jawOpen() < .01f))
                fail(
                        "Lost load or recovery " + m + " " + load + "/" + recover + " settled=" + cast.pitchAngle());
            if ((m == Move.DASH || m == Move.LANCE) && bite < .50f
                    || m == Move.LANCE && returnBite < .50f)
                fail("Missing bite " + m);
            if (highJaw > .65f || (m == Move.FROST || m == Move.THUNDER) && highJaw < .55f)
                fail("Jaw range " + m + " " + highJaw);
        }
        System.out
                .println("Windup+release: 11 moves, min chest travel=" + minLoad + " min recovery pitch=" + minRecover);
    }

    // The first cuboid of each Claws mesh is centered on the palm joint.
    // Read it from the exported model so a new bind cannot leave stale XYZ fixtures.
    private static Vector3f palm(int part) {
        String path = "/assets/jixue/models/item/motion/dragon/p" + part + ".json";
        try (var stream = Flight.class.getResourceAsStream(path)) {
            if (stream == null)
                fail("Missing palm mesh " + path);
            var model = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var box = model.getAsJsonArray("elements").get(0).getAsJsonObject();
            var from = box.getAsJsonArray("from");
            var to = box.getAsJsonArray("to");
            var p = new Vector3f();
            for (int i = 0; i < 3; i++)
                p.setComponent(i, (from.get(i).getAsFloat() + to.get(i).getAsFloat()) * .5f - 8);
            return p.mul(ITEM_SCALE / 16f);
        } catch (IOException e) {
            return fail(path, e);
        }
    }

    private static float clawHeight(Flight f, Flight.Pose pose, int part, Vector3f palm) {
        return new Vector3f(palm).rotate(pose.r()[part]).add(pose.p()[part]).y - f.vertebra(Flight.attach[part]).y;
    }

    @Test
    void testPearlCarry() {
        Flight f = new Flight();
        int below = 0;
        float lo = Float.POSITIVE_INFINITY, hi = 0;
        for (int i = 0; i < 160; i++) {
            float yaw = i < 80 ? 0 : (i - 80) * 1.25f;
            f.advanceClient(new Vec3(0, 90 + .3 * sin(i * .12), .33 * i), yaw, i, 0, -500, null, 0);
            if (i < 40)
                continue;
            var pose = f.pose;
            Vector3f palm = Flight.joint(pose, 16, 16);
            Vector3f bead = Flight.joint(pose, PEARL, PEARL);
            if (bead.y < palm.y - 1)
                below++;
            lo = min(lo, palm.distance(bead));
            hi = max(hi, palm.distance(bead));
        }
        System.out.println("Pearl: below palm=" + below + "/120 distance=" + lo + ".." + hi);
        assertFalse(below < 110 || !(lo > 1.55f && hi < 3.6f && hi - lo > .1f), "Pearl carrier drift");
    }

    @Test
    void testClawBeats() {
        Vector3f far = palm(8), near = palm(16);
        assertFalse(Flight.attach[8] != Flight.attach[7] || Flight.attach[16] != Flight.attach[7],
                "Foreclaws must share the shoulder ring");
        int strikes = 0;
        float minDrop = Float.MAX_VALUE;
        for (var m : new Move[] { Move.WAVE, Move.ECLIPSE }) {
            Flight f = new Flight();
            Vec3 pos = new Vec3(0, 90, 0);
            float left = Float.NaN, right = Float.NaN;
            for (int c = -60; c <= 48; c++) {
                f.advanceClient(pos, 0, c + 60, c < -m.wind ? 0 : m.id, c, null, 0);
                int time = m == Move.WAVE ? (c < 8 ? c : c - 22) : c - 48;
                if (time != -6 && time != 0)
                    continue;
                var pose = f.pose;
                float l = clawHeight(f, pose, 8, far), r = clawHeight(f, pose, 16, near);
                if (time == -6) {
                    left = l;
                    right = r;
                } else {
                    minDrop = min(minDrop, min(left - l, right - r));
                    left = right = Float.NaN;
                    strikes++;
                }
            }
        }
        if (strikes != 3 || !(minDrop > .8f))
            fail("Foreclaw strikes=" + strikes + " minimum drop=" + minDrop);
        System.out.println("Claws: WAVE x2 + ECLIPSE, minimum drop=" + minDrop);
    }

    @Test
    void testCruise() {
        Vec3 velocity = new Vec3(0, 0, .6), ahead = new Vec3(0, 0, 9);
        for (boolean powered : new boolean[] { false, true }) {
            Vec3 v = velocity;
            double drift = 0;
            int ticks = 0;
            while (v.lengthSqr() > 1e-8 && ticks++ < 24) {
                Vec3 slow = PursuitPath.brake(v, Vec3.ZERO, powered);
                if (slow.z < 0 || slow.z >= v.z || v.z - slow.z > (powered ? .168 : .081))
                    fail("Abrupt braking: " + v + " -> " + slow);
                v = slow;
                drift += v.z;
            }
            if (ticks > 20 || drift < (powered ? .8 : 2.0))
                fail("Unexpected stopping distance " + drift);
        }
        assertFalse(PursuitPath.brake(velocity, velocity.scale(-1), false).z < .51
                || PursuitPath.drift(new Vec3(3, -1, 0)).length() > 7.001
                || !PursuitPath.brake(Vec3.ZERO, ahead, true).equals(ahead),
                "Momentum lost on reversal or takeoff");
        double coast = PursuitPath.coast(ahead, velocity, .32, 3);
        if (!(coast > .32 && coast < .6 && PursuitPath.coast(ahead.scale(-1), velocity, .32, 3) == .32
                && PursuitPath.coast(new Vec3(0, 0, 2), velocity, .32, 3) == .32))
            fail("Cruise braking " + coast);
        Vec3 lead = PursuitPath.lead(velocity, new Vec3(-5, 0, 4));
        if (!(lead.x < 0 && lead.z > 0 && -lead.x < .3 * lead.z))
            fail("Turn lead " + lead);
        Flight rig = new Flight();
        Vec3 head = new Vec3(0, 90, 0);
        float gap = 0;
        for (int i = 0; i < 110; i++) {
            double speed = .18 + .62 * exp(-pow((i - 52) / 17., 2));
            float yaw = 2f * i;
            head = head.add(Vec3.directionFromRotation(0, yaw).scale(speed));
            rig.advanceClient(head, yaw, i, 0, -500, null, 0);
            for (float t : new float[] { .5f, 1f }) {
                var pose = rig.interpolateClient(head, t).pose();
                for (int arm = 7; arm < 23; arm += 4) {
                    int elbow = arm + 2, wrist = arm + 3;
                    gap = max(gap, Flight.joint(pose, arm, elbow).distance(Flight.joint(pose, elbow, elbow)));
                    gap = max(gap, Flight.joint(pose, elbow, wrist).distance(Flight.joint(pose, wrist, wrist)));
                }
            }
        }
        if (!(gap < .04f))
            fail("Cruise hinge drift " + gap);
        System.out.println("Cruise: joint gap=" + gap + " coast=" + coast + " turn=" + lead);
    }

    // Compare a rising pass to an identical straight one to cancel idle motion.
    @Test
    void testHeadLead() {
        Flight rise = new Flight(), level = new Flight();
        Vec3 p = Vec3.ZERO, q = Vec3.ZERO;
        int[] links = { -1, 7, 17, 35, 47, 87 }, crossing = new int[links.length];
        for (int i = -145; i <= 150; i++) {
            double slope = clamp(i / 16., 0, 1) * .65;
            p = p.add(0, .45 * sin(slope), .45 * cos(slope));
            q = q.add(0, 0, .45);
            rise.advanceClient(p, 0, i + 150, 0, -500, null, 0);
            level.advanceClient(q, 0, i + 150, 0, -500, null, 0);
            if (i < 0)
                continue;
            Vec3 a = p.add(0, rise.interpolateClient(p, 1).oy(), 0);
            Vec3 b = q.add(0, level.interpolateClient(q, 1).oy(), 0);
            for (int j = 0; j < links.length; j++) {
                int k = links[j];
                double dy = k < 0 ? rise.worldSnout(a).y - level.worldSnout(b).y
                        : rise.worldLink(a, k).y - level.worldLink(b, k).y;
                if (crossing[j] == 0 && dy > 2)
                    crossing[j] = i;
            }
        }
        for (int j = 1; j < links.length; j++)
            if (crossing[j] <= crossing[j - 1] || crossing[0] == 0)
                fail("Rise out of order " + java.util.Arrays.toString(crossing));
    }

    @Test
    void testLaunchImpulse() {
        Flight rig = new Flight();
        Vec3 head = Vec3.ZERO;
        Vector3f tip = null, forward = null, velocity = new Vector3f();
        float startY = 0, rise = 0, peak = 0, accel = 0, turn = 0;
        for (int i = 0; i <= 45; i++) {
            double speed = min(.36, i * .026), slope = max(.45, 1.49 - i * .026);
            head = head.add(0, speed * sin(slope), speed * cos(slope));
            rig.advanceClient(head, 0, i + 1, 0, -500, null, 0);
            Vector3f end = rig.vertebra(LINKS - 1).add(0, (float) head.y, (float) head.z);
            Vector3f nose = Flight.skullForward(rig.interpolateClient(head, 1).pose());
            if (i == 0)
                startY = end.y;
            else {
                Vector3f delta = new Vector3f(end).sub(tip);
                peak = max(peak, delta.length());
                accel = max(accel, delta.distance(velocity));
                velocity = delta;
                turn = max(turn, nose.angle(forward));
                if (i <= 12)
                    rise = max(rise, end.y - startY);
            }
            tip = end;
            forward = nose;
        }
        System.out.println("Launch: rise=" + rise + " speed=" + peak + " acceleration=" + accel + " headDeg="
                + toDegrees(turn));
        assertFalse(!(rise < 1.25f && peak < 1.2f && accel < .25f && turn < .10f), "Launch recoil");
    }

    @Test
    void testTakeoff() {
        // Early climb, before a full body length of breadcrumb history exists.
        // Measure above the floor without giving the solver contact assistance.
        Flight flight = new Flight();
        float height = Float.POSITIVE_INFINITY, span = Float.POSITIVE_INFINITY;
        for (int tick = 0; tick <= 76; tick++) {
            double t = tick / 76.;
            Vec3 head = new Vec3(0, 9 + 13 * t * t * (3 - 2 * t), .22 * tick);
            flight.advanceClient(head, 0, tick, 0, -500, null, 0);
            if (tick < 28)
                continue;
            for (int i = 47; i < LINKS; i++)
                height = min(height,
                        (float) head.y + RENDER_Y_OFFSET + flight.vertebra(i).y - WORLD_RAD[i]);
            span = min(span, flight.vertebra(47).distance(flight.vertebra(87)));
        }
        System.out.println("Takeoff: minimum clearance=" + height + " hip-to-tip chord=" + span);
        assertFalse(!(height > 1f && span > 16f), "Tail collapsed on takeoff");
    }

    @Test
    void testDiveAndTail() {
        FlightCollider.Collider floor = new FlightCollider.Collider() {
            public double smoothGroundY(double x, double z, double y) {
                return 0;
            }

            public boolean resolve(double x, double y, double z, float radius, Vector3f out) {
                out.zero();
                if (y >= radius)
                    return false;
                out.y = radius - (float) y;
                return true;
            }
        };
        FlightTrial down = new FlightTrial(), up = new FlightTrial(), skim = new FlightTrial(), turn = new FlightTrial();
        float peak = 0, rebound = 0, left = 0, right = 0;
        for (int i = 0; i <= 65; i++) {
            if (i <= 40) {
                var pos = new Vec3(0, 24 - .60 * i, .28 * i);
                down.step(pos, 0, i, 0, -500, null);
                up.step(new Vec3(0, 24 + .60 * i, .28 * i), 0, i, 0, -500, null);
                skim.step(pos, 0, i, 0, -500, floor);
            }
            float yaw = 3f * min(i, 18);
            turn.step(new Vec3(-.27 * i, 90, .39 * i), yaw, i, 0, -500, null);
            peak = max(peak, turn.rig.tailArc());
            if (i > 20)
                rebound = min(rebound, turn.rig.tailArc());
            left = max(left, turn.rig.stride(0) - turn.rig.stride(2));
            right = max(right, turn.rig.stride(2) - turn.rig.stride(0));
        }
        if (!(down.rig.pitchAngle() > .90f && down.rig.pitchAngle() <= .951f && up.rig.pitchAngle() < -.90f
                && up.rig.pitchAngle() >= -.951f
                && abs(skim.rig.pitchAngle()) < .40f))
            fail("Pitch " + down.rig.pitchAngle() + " " + up.rig.pitchAngle() + " " + skim.rig.pitchAngle());
        if (!(peak > .060f && rebound < -.01f && abs(turn.rig.tailArc()) < .01f && left > .15f && right > .15f))
            fail(
                    "Tail rebound or limb alternation failed " + peak + "/" + rebound + " " + left + "/" + right);
        System.out.println(
                "Dive: high=" + down.rig.pitchAngle() + " low=" + skim.rig.pitchAngle() + " tail arc=" + peak + "/" + rebound);
    }

    // Same approach, two exits. Braking alone should leave a long trail.
    @Test
    void sweepRequiresLowTailAtImpact() {
        for (float scale : new float[]{ STANDARD, ASCENDED }) {
            Flight rig = new Flight(scale);
            Vec3 root = new Vec3(0, 2.4, 0);
            rig.support(0);
            rig.floor = -2.4f / scale - RENDER_Y_OFFSET;
            for (int clock = -40; clock < Battle.TAIL_IMPACT; clock++)
                rig.stepServerOnly(root, 0, clock + 40, Move.TAIL.id, clock, null, 0, 0, null);
            if (rig.sweepContact(root, 0) == null || rig.sweepContact(root.add(0, 16, 0), 0) != null)
                fail("Sweep altitude gate at scale " + scale);
        }
    }

    @Test
    void shortSweepStartsFromMovingSpine() {
        Flight rig = new Flight(ASCENDED);
        rig.duel(true);
        rig.support(110);
        for (int t = 0; t < 24; t++)
            rig.advanceClient(new Vec3(.42 * t, 112, -.3 * t), -130 + 2f * t, t, 0, -500, null, 0);
        float[] bearing = new float[LINKS];
        float aim = 17f;
        for (int i = 1; i < LINKS; i++) {
            Vector3f dir = new Vector3f(rig.now[i]).sub(rig.now[i - 1]);
            bearing[i] = (float) (atan2(dir.x, -dir.z) - toRadians(aim));
        }
        java.util.Arrays.fill(rig.sweepFrom, 1, LINKS, Float.NaN);
        rig.advanceClient(new Vec3(10.08, 112, -7.2), -82, 24, Move.TAIL.id, -30, null, 0, aim);
        for (int i = 1; i < LINKS; i++) {
            double error = IEEEremainder(rig.sweepFrom[i] - bearing[i], 2 * PI);
            if (!(abs(error) < 1e-4 && abs(rig.sweepFrom[i] - rig.sweepFrom[i - 1]) <= PI))
                fail("Stale or discontinuous sweep bearing at " + i);
        }
    }

    @Test
    void turningSweepKeepsTheMarkedLaneAtBothRates() {
        assertFalse(!PursuitPath.reverseSweep(209, -59) || !PursuitPath.reverseSweep(-76, 17)
                || PursuitPath.reverseSweep(76, -17) || PursuitPath.reverseSweep(359, 0),
                "Sweep hand changed across yaw wrap");
        for (boolean client : new boolean[] {true, false}) {
            Flight rig = new Flight(ASCENDED);
            rig.duel(true);
            rig.sweepHand = -1;
            rig.support(111);
            Vec3 root = new Vec3(0, 112.6, 0);
            for (int t = -50; t <= Battle.TAIL_IMPACT; t++) {
                float yaw = clamp((t + 8) * 5f, -90f, 0f);
                int cast = t < -30 ? 0 : Move.TAIL.id;
                rig.floor = (float) ((111 - root.y) / rig.scale - RENDER_Y_OFFSET);
                if (client)
                    rig.advanceClient(root, yaw, t + 50, cast, t, null, 0, 0);
                else
                    rig.stepServerOnly(root, yaw, t + 50, cast, t, null, 0, 0, null);
            }
            Vec3 tip = rig.worldLink(root, LINKS - 1);
            if (rig.sweepContact(root, 111) == null || tip.z < 4 || tip.x < 0)
                fail("Reverse sweep missed the front lane " + tip + " client=" + client);
        }
    }

    @Test
    void brokenSpineShedsLiftBeforeTheSkullLands() {
        Flight rig = new Flight(ASCENDED);
        rig.support(111);
        double entry = 0, peak = 0;
        for (int t = -42; t <= 25; t++) {
            int fall = max(0, t);
            Vec3 pos = new Vec3(0, 156 + min(0, t) * .35 - min(44, .10 * fall * fall), .4 * t);
            rig.staggerTicks = t > 0 ? Presentation.STAGGER_DURATION : 0;
            rig.advanceClient(pos, 0, t + 42, 0, -500, null, t > 0 ? 2 : 0);
            double y = rig.worldLink(rig.solvedOrigin(), LINKS - 1).y;
            if (t == 0)
                entry = y;
            if (t > 0)
                peak = max(peak, y);
        }
        if (!(peak < entry + 4))
            fail("Tail kept climbing after break: " + entry + " -> " + peak);
    }

    // A sweep can bring the tip forward, but must keep the waist out to the side.
    @Test
    void testGlideAndSweep() {
        var tail = Move.TAIL;
        Flight glide = new Flight(), sweep = new Flight();
        Vector3f prev = null;
        int last = LINKS - 1;
        float minSpan = Float.MAX_VALUE, side = 0, peak = 0;
        for (int i = -120; i <= tail.wind + tail.duration() + 15; i++) {
            Vec3 pos = new Vec3(0, 100, min(i, 0) * .55);
            int clk = i - tail.wind;
            int cast = i >= 0 && clk < tail.duration() + 14 ? tail.id : 0;
            var eye = i >= 0 ? pos.add(0, -1, 9) : null;
            glide.advanceClient(pos, 0, i + 120, 0, -500, null, 0, 0, eye);
            sweep.advanceClient(pos, 0, i + 120, cast, clk, null, 0, 0, eye);
            if (i < 0)
                continue;
            minSpan = min(minSpan, glide.vertebra(0).distance(glide.vertebra(last)));
            Vector3f tip = sweep.vertebra(last);
            if (clk >= -18 && clk <= Battle.TAIL_IMPACT) {
                for (int k = 16; k <= last; k++) {
                    Vector3f front = new Vector3f(sweep.vertebra(k - 4)).sub(sweep.vertebra(k - 8));
                    Vector3f rear = new Vector3f(sweep.vertebra(k)).sub(sweep.vertebra(k - 4));
                    if (front.dot(rear) < 0)
                        fail("Folded sweep at " + clk + " link " + k);
                }
            }
            for (int k = 1; k <= last; k++) {
                Vector3f v = sweep.vertebra(k);
                float error = abs(v.distance(sweep.vertebra(k - 1)) - Flight.length[k]);
                if (!(error < .0001f))
                    fail("Sweep link " + k + " drifted at " + clk);
                if (clk == 0)
                    side = max(side, v.x);
            }
            if (clk == 0 && !(side > 14 && tip.z > 9 && tip.z < 16 && abs(tip.x) < 5))
                fail("Sweep missed front sector " + side + " " + tip);
            if (clk == 5 && !(tip.x < 0 && tip.z > 7))
                fail("Sweep failed to cross " + tip);
            if (clk >= 7)
                peak = max(peak, tip.distance(prev));
            prev = tip;
        }
        if (!(minSpan > 38 && peak < 2.5f))
            fail("Coiled stop or second sweep " + minSpan + "/" + peak);
        System.out.println("Glide: minimum span=" + minSpan + " sweep side=" + side + " recovery peak=" + peak);
    }

    @Test
    void testRoarAndHit() {
        FlightTrial hit = new FlightTrial(), quiet = new FlightTrial(), roar = new FlightTrial();
        float twitch = 0, neck = 0;
        for (int i = 0; i < 36; i++) {
            hit.rig.hurtTime(i < 20 ? 0 : max(30 - i, 0));
            hit.step(Vec3.ZERO, 0, i, 0, -500, null);
            quiet.step(Vec3.ZERO, 0, i, 0, -500, null);
            roar.step(Vec3.ZERO, 0, i, 0, -500, null, ROARING);
            twitch = max(twitch, hit.rig.headForward().distance(quiet.rig.headForward()));
            neck = max(neck, hit.rig.vertebra(14).distance(quiet.rig.vertebra(14)));
        }
        if (!(twitch > .05f && twitch < .16f && neck > .03f && neck < .30f
                && hit.rig.headForward().distance(quiet.rig.headForward()) < .002f
                && roar.rig.staggerLevel() < .01f && roar.rig.jawOpen() > .55f && roar.rig.pitchAngle() < -.18f))
            fail("Roar/hit pose " + twitch + " " + neck + " " + roar.rig.jawOpen());
        System.out.println("Feedback: heading deflection=" + twitch + " spine=" + neck + " roar jaw=" + roar.rig.jawOpen());
    }

    @Test
    void testHeadArticulation() {
        Flight rig = new Flight();
        Vec3 origin = new Vec3(0, 88, 0);
        float gap = 0, scan = 0, lift = -1, drop = 1, trainGap = 0, tipFlex = 0, sideFlex = 0;
        Quaternionf first = null;
        for (int i = 0; i < 270; i++) {
            int clock = i - 155;
            int cast = i < 116 ? 0 : i < 201 ? Move.THUNDER.id : Move.TAIL.id;
            if (i >= 201)
                clock = i - 246;
            rig.advanceClient(origin, 0, i, cast, clock, null, 0, 24);
            for (int j = 0; j <= 8; j++) {
                var pose = rig.interpolateClient(origin, j / 8f).pose();
                int head = HEAD, neck = Flight.segment[0];
                gap = max(gap, Flight.joint(pose, neck, head).distance(Flight.joint(pose, head, head)));
                for (int child = 0; child <= 6; child++)
                    gap = max(gap, Flight.joint(pose, head, child).distance(Flight.joint(pose, child, child)));
                for (int child = TRAIN; child <= TIP; child++) {
                    int parent = child == TIP ? TRAIN : Flight.segment[LINKS - 1];
                    trainGap = max(trainGap,
                            Flight.joint(pose, parent, child).distance(Flight.joint(pose, child, child)));
                }
                Quaternionf shaft = pose.rotation(TRAIN);
                tipFlex = max(tipFlex, 1f - abs(shaft.dot(pose.rotation(TIP))));
                sideFlex = max(sideFlex, 1f - abs(shaft.dot(pose.rotation(TRAIN + 1))));
                if (j == 8 && cast == 0) {
                    Quaternionf local = new Quaternionf(pose.rotation(neck)).conjugate().mul(pose.rotation(head));
                    if (first == null)
                        first = local;
                    scan = max(scan, (float) (2 * acos(min(1f, abs(first.dot(local))))));
                }
            }
            if (i >= 116 && i < 155)
                lift = max(lift, rig.headForward().y);
            if (i >= 155 && i < 166)
                drop = min(drop, rig.headForward().y);
        }
        if (!(trainGap < .00002f && tipFlex > .0002f && sideFlex > .0001f && tipFlex < .12f))
            fail("Detached or rigid train " + trainGap + " " + tipFlex + " " + sideFlex);
        System.out.println("Train joint gap=" + trainGap + " tip swing=" + toDegrees(2 * acos(1 - tipFlex)));
        if (!(gap < .00001f && scan > .18f && lift > .05f && drop < -.12f))
            fail("Detached or static head: " + gap + " " + scan + " " + lift + " " + drop);
        System.out.println("Head: joint gap=" + gap + " idle scan=" + toDegrees(scan) + " cast lift/drop=" + lift
                + "/" + drop);
    }

    @Test
    void testPursuit() {
        for (boolean low : new boolean[] { false, true }) {
            for (int hand : new int[] { -1, 1 }) {
                double radius = low ? 2.85 : 11;
                Vec3 p = new Vec3(radius, low ? 1.55 : 5.15, 0);
                assertFalse(PursuitPath.direction(p, new Vec3(0, 0, .3 * hand), 0) != hand, "Wrong arc");
                for (int i = 0; i < 250; i++) {
                    Vec3 d = PursuitPath.ahead(p, Vec3.ZERO, hand, radius, p.y, low).subtract(p);
                    if (hand * (p.x * d.z - p.z * d.x) < radius || abs(p.horizontalDistance() - radius) > .32)
                        fail("Stopped or missed circle at " + p);
                    p = p.add(d.normalize().scale(low ? .14 : .35));
                }
            }
        }
        Flight hunter = new Flight(), idle = new Flight();
        Vec3 anchor = new Vec3(19_000_000, 80, -19_000_000);
        float worst = 1, peak = 0, neck = 0, tail = 0, minGap = 100;
        Vector3f last = null;
        for (int i = 0; i < 200; i++) {
            Vec3 eye = i < 25 || i >= 119 ? null
                    : anchor.add(7 * cos((i - 25) * PI / 94), -2 + 2 * sin(i * .08), 10);
            hunter.advanceClient(anchor, 0, i, 0, -500, null, 0, 0, eye);
            idle.advanceClient(anchor, 0, i, 0, -500, null, 0);
            Vector3f f = hunter.headForward();
            if (last != null)
                peak = max(peak, last.distance(f));
            last = f;
            if (i >= 49 && eye != null) {
                Vec3 ray = eye.subtract(anchor);
                Vector3f desired = new Vector3f((float) ray.x, (float) ray.y - RENDER_Y_OFFSET, (float) ray.z)
                        .sub(hunter.vertebra(0)).normalize();
                worst = min(worst, f.dot(desired));
                neck = max(neck, hunter.vertebra(7).distance(idle.vertebra(7)));
                tail = max(tail, hunter.vertebra(83).distance(idle.vertebra(83)));
            }
            for (int j = 0; j < LINKS; j++) {
                Vector3f p = hunter.vertebra(j);
                for (int k = j + 8; k < LINKS; k++)
                    minGap = min(minGap, p.distance(hunter.vertebra(k)) - BODY_RAD[j] - BODY_RAD[k]);
            }
        }
        float release = hunter.headForward().distance(idle.headForward());
        System.out.println("Pursuit: minDot=" + worst + " peakStep=" + peak + " neck=" + neck + " tail=" + tail
                + " gap=" + minGap + " release=" + release);
        assertFalse(!(worst > .94f && peak < .25f && neck > .18f && tail > .4f && minGap > -.02f && release < .02f),
                "Tracking, body response or release failed");
    }

    @Test
    void testWindupContinuity() {
        float peak = 0, jerk = 0;
        for (Move move : Move.values()) {
            Flight f = new Flight();
            Vector3f prev = null, velocity = null;
            for (int i = -90; i < 16; i++) {
                double t = min(i, 0) * .033;
                Vec3 p = new Vec3(11 * cos(t), 17, 11 * sin(t));
                float yaw = (float) toDegrees(t) + 32 + clamp(i, 0, 8) * 7;
                f.advanceClient(p, yaw, i + 100, i < 0 ? 0 : move.id, i - move.wind, null, 0, 90,
                        i < 0 ? new Vec3(0, 1.62, 0) : null);
                Vector3f tip = f.vertebra(87).add((float) p.x, 17, (float) p.z);
                if (prev != null) {
                    Vector3f d = new Vector3f(tip).sub(prev);
                    if (i >= 0) {
                        peak = max(peak, d.length());
                        jerk = max(jerk, d.distance(velocity));
                    }
                    velocity = d;
                }
                prev = tip;
            }
        }
        System.out.println(
                "Windup max tip travel/tick=" + peak + " delta velocity=" + jerk + " length=" + Flight.arc[87]);
        assertFalse(!(peak < 2.5f && jerk < 1.2f), "Tail snapped on cast");
    }

    @Test
    void testInterruptedSweep() {
        Flight rig = new Flight(1.55f);
        RenderPose prior = null;
        float worstGap = 0, minDot = 1;
        for (int tick = 0; tick < 125; tick++) {
            // Stagger at full extension instead of playing through the authored recovery.
            int cast = tick >= 50 && tick < 105 ? Move.TAIL.id : 0;
            Vec3 pos = new Vec3(.28 * tick, 78, .11 * tick);
            rig.advanceClient(pos, tick * 2, tick, cast, tick - 95, null, tick >= 105 ? 2 : 0);
            for (int half = 1; half <= 2; half++) {
                var pose = rig.interpolateClient(pos, half * .5f).pose();
                Vector3f last = null;
                for (int i = 0; i < LINKS; i++) {
                    int j = Flight.segment[i];
                    var p = Flight.joint(pose, j, j);
                    if (last != null)
                        worstGap = max(worstGap, abs(last.distance(p) - Flight.length[i] * 1.55f));
                    if (prior != null && i > 6)
                        minDot = min(minDot, abs(prior.rotation(j).dot(pose.rotation(j))));
                    last = p;
                }
                prior = pose;
            }
        }
        if (!(worstGap < .1f && minDot > .89f))
            fail("Interrupted sweep: gap=" + worstGap + " rotation dot=" + minDot);
        System.out.println("Interrupted sweep: gap=" + worstGap + " rotation dot=" + minDot);
    }

    @Test
    void clientKeepsThePreviousEndpointAcrossBufferReuse() {
        Flight rig = new Flight();
        Vec3 root = new Vec3(0, 70, 0);
        rig.advanceClient(root, 0, 0, 0, -500, null, 0);
        for (int tick = 1; tick <= 12; tick++) {
            var before = rig.interpolateClient(root, 1).pose();
            rig.advanceClient(root.add(0, .03, .3), tick * 5, tick, 0, -500, null, 0);
            var after = rig.interpolateClient(root, 0).pose();
            for (int i = 0; i < PARTS; i++)
                if (!(before.position(i).distance(after.position(i)) < .0001f
                        && abs(before.rotation(i).dot(after.rotation(i))) > .99999f))
                    fail("Client endpoint changed at tick " + tick + ", part " + i);
            root = root.add(0, .03, .3);
        }
    }

    @Test
    void testClientTimeline() {
        Flight visible = new Flight(), hidden = new Flight();
        Vec3 last = new Vec3(19000000, 78, -19000000);
        for (int i = 0; i < 120; i++) {
            Vec3 pos = last.add(.28, .05 * sin(i * .15), .11);
            int cast = i < 50 ? 0 : Move.TAIL.id;
            for (var rig : new Flight[] { visible, hidden })
                rig.advanceClient(pos, i * 2, i, cast, i - 95, null, 0);
            for (int j = 0; j < 9; j++) {
                float a = j / 9f;
                var f = visible.interpolateClient(last.lerp(pos, a), a);
                assertFalse(!Float.isFinite(f.ox()) || !f.pose().rotation(0).isFinite(), "nonfinite render");
            }
            if (i % 19 == 0 || i == 119) {
                var a = visible.interpolateClient(pos, 1);
                var b = hidden.interpolateClient(pos, 1);
                for (int k = 0; k < PARTS; k++)
                    assertFalse(a.pose().position(k).distance(b.pose().position(k)) > 1e-5,
                            "Render cadence changed simulation");
                assertFalse(abs(a.ox() - b.ox()) > 1e-6 || a.smoothClock() != b.smoothClock(), "Clock mismatch");
            }
            last = pos;
        }
        // Simulate the short gaps seen during the first orbit in a fresh world.
        Flight paused = new Flight();
        Vector3f tip = null;
        for (int i = 1; i <= 150; i++) {
            if ((i > 50 && i < 60) || i == 73 || i == 91 || i == 111)
                continue;
            float theta = (float) (i * .027);
            Vec3 root = new Vec3(11 * cos(theta), 120 + sin(theta), 11 * sin(theta));
            paused.advanceClient(root, (float) toDegrees(theta), i, 0, -500, null, 0);
            var next = new Vector3f(paused.vertebra(LINKS - 1));
            if (tip != null && next.distance(tip) > 4f)
                fail("Resume whip " + i + " " + next.distance(tip));
            tip = next;
        }
        Vec3 far = new Vec3(260, 90, -200);
        paused.advanceClient(far, 10, 151, 0, -500, null, 0);
        var jump = paused.interpolateClient(far, 1f);
        assertFalse(abs(jump.ox()) + abs(jump.oy()) + abs(jump.oz()) > .0001, "Teleport failed to reset");
        assertFalse(Battle.waveTick(22) != 0 || Battle.waveTick(44) != 22, "extra wave");
        System.out.println("Client timeline: 180 fps and 19-tick gaps agree");
    }

    @Test
    void testCoreFlight() {
        var trial = new FlightTrial();
        Flight rig = trial.rig;
        float error = 0, coast = 0, bend = 0, speed = 0;
        Vec3 p = new Vec3(15110008, 115, -19000008);
        Vector3f tip = null;
        for (int i = 0; i < 520; i++) {
            Vec3 step = i < 100 ? new Vec3(.34, .05, 0)
                    : i < 156 ? new Vec3(0, -.12, .39)
                            : i < 204 ? Vec3.ZERO
                                    : i < 216 ? new Vec3(-1.21, 0, 0) : i == 375 ? new Vec3(28, 30, 40) : Vec3.ZERO;
            p = p.add(step);
            boolean sweep = i >= 250 && i <= 327;
            trial.step(p, i < 100 ? -90 : i < 204 ? 0 : 90, i, sweep ? Move.TAIL.id : 0, sweep ? i - 295 : -500, null);
            var pose = trial.sample(.5F);
            for (int k = 0; k < PARTS; k++) {
                if (!pose.p()[k].isFinite() || !pose.r()[k].isFinite()
                        || abs(pose.r()[k].lengthSquared() - 1) > .0001)
                    fail("invalid transform at i=" + i + " k=" + k + " p=" + pose.p()[k] + " r="
                            + pose.r()[k] + " rLen2=" + pose.r()[k].lengthSquared());
            }
            for (int k = 1; k < LINKS; k++)
                error = max(error, abs(rig.vertebra(k).distance(rig.vertebra(k - 1)) - Flight.length[k]));
            assertFalse(i == 99 && rig.vertebra(83).x > -14, "Body does not follow straight path");
            if (i == 127) {
                var a = rig.vertebra(4);
                var b = rig.vertebra(37);
                var c = rig.vertebra(80);
                bend = abs(new Vector3f(b).sub(a).normalize().dot(new Vector3f(c).sub(b).normalize()));
            }
            if (i == 155)
                tip = rig.vertebra(87);
            if (i == 164)
                coast = tip.distance(rig.vertebra(87));
            if (i == 216)
                speed = rig.vertebra(40).x;
        }
        System.out.println("Flight: maximum spacing error " + error + ", corner |dot| " + bend + ", tail drift 9 ticks "
                + coast + ", dash trail " + speed);
        assertFalse(error > .00002 || bend > .91 || coast < .3 || coast > 12.0 || speed < 4,
                "Invalid turn / stop / dash");
    }

    @Test
    void renderSeparatesTheReturningFanFromTheHead() {
        Flight flight = new Flight();
        var centers = Flight.vectors(PARTS);
        int tip = LINKS - 1;
        // A smooth full turn with the final two rings closing in on the head.
        float radius = Flight.arc[tip] / (float) (PI * 2);
        for (int i = 0; i <= tip; i++) {
            double a = Flight.arc[i] / radius;
            centers[Flight.segment[i]].set((float) sin(a) * radius, .4f * i / tip,
                    (float) (1 - cos(a)) * radius);
        }
        flight.fitFold(centers);
        var head = centers[Flight.segment[0]];
        assertFalse(!head.isFinite() || head.lengthSquared() > 1e-6f, "Unfolding the fan moved the head");
        for (int i = tip - 3; i <= tip; i++) {
            if (!(head.distance(centers[Flight.segment[i]]) >= BODY_RAD[0] + BODY_RAD[i]))
                fail("Fan still crosses head at " + i);
        }
    }

    @Test
    void renderOpensFourLinkCurlAtTheTip() {
        Flight flight = new Flight();
        var centers = Flight.vectors(PARTS);
        int last = LINKS - 1, start = last - 4;
        for (int i = 1; i <= start; i++)
            centers[Flight.segment[i]].set(0, 0, -Flight.arc[i]);
        // A four-link return can miss the eight-link contact test completely.
        for (int i = start + 1; i <= last; i++) {
            float turn = (i - start - 1) * 1.445f;
            centers[Flight.segment[i]].set(centers[Flight.segment[i - 1]])
                    .fma(Flight.length[i], new Vector3f((float) sin(turn), 0, -(float) cos(turn)));
        }
        flight.fitFold(centers);
        float gap = centers[Flight.segment[last]].distance(centers[Flight.segment[start]]);
        if (!(gap > BODY_RAD[last] + BODY_RAD[start]))
            fail("Short curl still closes on the tail: " + gap);
    }

    @Test
    void compressedTailDistributesBendAcrossLinks() {
        for (boolean client : new boolean[] { false, true }) {
            Vector3f[] next = Flight.vectors(LINKS);
            Vector3f[] rest = Flight.vectors(LINKS);
            for (int i = 1; i < LINKS; i++) {
                rest[i].set(rest[i - 1]).add(0, 0, -Flight.length[i]);
                // The tip has stopped against a ledge while the waist advances.
                next[i].set(next[i - 1]);
                if (i < 67)
                    next[i].add(0, 0, -Flight.length[i]);
                else
                    next[i].add((i % 2 == 0 ? .65f : -.65f) * Flight.length[i], 0, -.48f * Flight.length[i]);
            }
            new FlightContacts().solve(next, rest, 0, 0, 0, null, new Vector3f(0, 0, -1),
                    new Vector3f(0, 0, 1), new Vector3f(0, 1, 0), new Vector3f(1, 0, 0),
                    0, 1, 1, client, null, new Vector3f(), 1, new float[LINKS],
                    -10000, Float.NEGATIVE_INFINITY, null, 0, null, false, false);
            for (int i = 60; i < LINKS; i++) {
                Vector3f step = new Vector3f(next[i]).sub(next[i - 1]);
                Vector3f prior = new Vector3f(next[i - 1]).sub(next[i - 2]).normalize();
                if (!(abs(step.length() - Flight.length[i]) < 1e-4f && step.normalize().dot(prior) >= .74f))
                    fail("Compressed tail folded at " + i + " client=" + client);
                for (int k = 0; k <= i - 8; k++)
                    if (next[i].distance(next[k]) < BODY_RAD[i] + BODY_RAD[k])
                        fail("Tail crossed link " + k + " at " + i);
            }
        }
    }

    /** Verifies zero clipping against floor, vertical wall, and ceiling, AND zero spine self-intersection on U-turns / figure-8. */
    @Test
    void testWorldAndSelfCollision() {
        var trial = new FlightTrial();
        Flight rig = trial.rig;
        Flight server = new Flight();
        final double floorY = 64.0, wallX = 12.0, ceilY = 76.0;
        FlightCollider.Collider arena = (wx, wy, wz, radius, out) -> {
            out.zero();
            boolean hit = false;
            if (wy - radius < floorY) {
                out.y = (float) (floorY + radius - wy);
                hit = true;
            }
            if (wy + radius > ceilY) {
                out.y = (float) (ceilY - radius - wy);
                hit = true;
            }
            if (wx + radius > wallX) {
                out.x = (float) (wallX - radius - wx);
                hit = true;
            }
            return hit;
        };

        float maxFloorPen = 0, maxWallPen = 0, maxCeilPen = 0, maxSelfRatio = 0, maxSpacingErr = 0;
        var previous = new Vector3f[LINKS];
        float minBendCos = 1, maxLinkStep = 0;
        // Fly low along a tight figure-8 right next to a wall, then reverse 180 degrees and hover low!
        for (int i = 0; i < 360; i++) {
            Vec3 head;
            float yaw;
            int castId = 0, clock = -500;
            if (i < 180) {
                // Figure-8 crossing its own path close to floorY and wallX
                double t = i * 0.045;
                double x = 6.0 + 4.6 * sin(t);
                double y = 65.8 + 1.2 * sin(1.5 * t);
                double z = 5.0 * sin(2.0 * t);
                double dx = 4.6 * cos(t), dz = 10.0 * cos(2.0 * t);
                head = new Vec3(x, y, z);
                yaw = (float) toDegrees(atan2(-dx, dz));
            } else if (i < 240) {
                // Sharp 180-degree reversal into a tight low hover near the wall
                double u = (i - 180) / 60.0;
                double x = 10.2 - 8.0 * sin(PI * u);
                double y = 65.4;
                double z = 0.5 * cos(PI * u);
                head = new Vec3(x, y, z);
                yaw = u < 0.5 ? 90f : -90f;
            } else {
                // Low TAIL sweep right above the ground
                head = new Vec3(4.0, 65.5, 0.0);
                yaw = 0f;
                castId = Move.TAIL.id;
                clock = (i - 240) - 45;
            }
            trial.step(head, yaw, i, castId, clock, arena);
            // The reduced server pass count must also preserve bend direction after contact.
            server.stepServerOnly(head, yaw, i, castId, clock, arena, 0, yaw, null);
            Vector3f prior = server.vertebra(1).sub(server.vertebra(0));
            for (int k = 2; k < LINKS; k++) {
                Vector3f segment = server.vertebra(k).sub(server.vertebra(k - 1));
                if (!(prior.dot(segment) >= 0 && abs(segment.length() - Flight.length[k]) <= 0.0005f))
                    fail("Fold or stretch on server at tick " + i + ", link " + k);
                prior = segment;
            }
            for (int k = 1; k < LINKS; k++) {
                maxSpacingErr = max(maxSpacingErr,
                        abs(rig.vertebra(k).distance(rig.vertebra(k - 1)) - Flight.length[k]));
                Vector3f v = rig.vertebra(k);
                double wx = head.x + v.x, wy = head.y + RENDER_Y_OFFSET + v.y, wz = head.z + v.z;
                float r = WORLD_RAD[k];
                maxFloorPen = max(maxFloorPen, (float) (floorY - (wy - r)));
                maxWallPen = max(maxWallPen, (float) ((wx + r) - wallX));
                maxCeilPen = max(maxCeilPen, (float) ((wy + r) - ceilY));
            }
            // Exact lengths alone cannot catch a reversed segment or a tail teleport.
            for (int k = 2; k < LINKS; k++) {
                var p = rig.vertebra(k);
                if (previous[k] != null)
                    maxLinkStep = max(maxLinkStep, p.distance(previous[k]));
                previous[k] = p;
                var a = rig.vertebra(k - 1);
                minBendCos = min(minBendCos, new Vector3f(p).sub(a).normalize()
                        .dot(a.sub(rig.vertebra(k - 2)).normalize()));
            }
            // After initial warm-up settle (first 10 ticks), verify spine never self-intersects!
            if (i >= 12)
                maxSelfRatio = max(maxSelfRatio, selfOverlap(rig));
        }
        System.out.println("Collision: spacingErr=" + maxSpacingErr + ", floorPen=" + maxFloorPen + ", wallPen="
                + maxWallPen + ", ceilPen=" + maxCeilPen + ", selfPenRatio=" + maxSelfRatio);
        if (!(minBendCos >= 0 && maxLinkStep < 6))
            fail("Fold or snap under contact: cos=" + minBendCos + " step=" + maxLinkStep);
        if (maxSpacingErr > 0.0001f)
            fail("Spacing error under collision: " + maxSpacingErr);
        if (maxFloorPen > 0.04f || maxWallPen > 0.04f || maxCeilPen > 0.04f)
            fail(
                    "World clipping detected: floor=" + maxFloorPen + " wall=" + maxWallPen + " ceil=" + maxCeilPen);
        if (maxSelfRatio > 0.08f)
            fail("Spine self-clipping detected: ratio=" + maxSelfRatio);
    }

    /** Verifies every one of the 11 moves animates smoothly with C0/C1 sub-tick continuity and zero NaN/pop spikes. */
    @Test
    void testAllMovesAndSmoothness() {
        var trial = new FlightTrial();
        Vec3 pos = new Vec3(0, 70, 0);
        int age = 0;
        Flight.Pose prevEnd = null;
        float maxBoundaryGap = 0;
        for (Move m : Move.values()) {
            int wind = m.wind;
            int dur = m.duration();
            for (int c = -wind; c <= dur + 12; c++) {
                // Simulate gentle movement + dash acceleration
                if (m == Move.DASH && c >= 0 && c < dur) {
                    double u0 = c / (double) dur, u1 = (c + 1) / (double) dur;
                    double s0 = pow(u0, 1.85) * (2.5 - 1.5 * u0), s1 = pow(u1, 1.85) * (2.5 - 1.5 * u1);
                    pos = pos.add(0, 0, 12.0 * (s1 - s0));
                } else {
                    pos = pos.add(0.05 * sin(age * 0.1), 0.03 * cos(age * 0.12), 0.04);
                }
                int castId = c <= dur + 8 ? m.id : 0;
                trial.step(pos, (float) (20 * sin(age * 0.05)), age++, castId, c, null);
                Flight.Pose start = trial.sample(0f);
                Flight.Pose mid = trial.sample(0.5f);
                Flight.Pose end = trial.sample(1f);
                if (prevEnd != null) {
                    for (int k = 0; k < PARTS; k++) {
                        maxBoundaryGap = max(maxBoundaryGap, prevEnd.p()[k].distance(start.p()[k]));
                    }
                }
                for (Flight.Pose s : new Flight.Pose[] { start, mid, end }) {
                    for (int k = 0; k < PARTS; k++) {
                        if (!s.p()[k].isFinite() || !s.r()[k].isFinite()
                                || abs(s.r()[k].lengthSquared() - 1f) > 0.001f)
                            fail("Invalid pose in move " + m + " at clock " + c);
                    }
                }
                prevEnd = end;
            }
        }
        System.out.println("Smoothness: 11 moves verified, max sub-tick boundary gap=" + maxBoundaryGap);
        if (maxBoundaryGap > 0.0001f)
            fail("Tick boundary discontinuity: " + maxBoundaryGap);
    }

    /** Verifies C2 critically-damped springs have zero overshoot and filter 0-packet / 2-packet network jitter smoothly. */
    @Test
    void testSpringAndJitterSmoothing() {
        Flight.Spring1D s1 = new Flight.Spring1D();
        s1.reset(0f);
        float maxVal = 0f;
        for (int i = 0; i < 40; i++) {
            float v = s1.step(1f, 1.6f, 0.25f);
            if (v < 0f || v > 1.001f)
                fail("Spring1D overshoot: " + v);
            maxVal = max(maxVal, v);
        }
        if (maxVal < 0.99f)
            fail("Spring1D did not converge: " + maxVal);

        // Angle wrap test across +/-180 boundary
        Flight.Spring1D ang = new Flight.Spring1D();
        ang.reset(175f);
        for (int i = 0; i < 30; i++) {
            ang.stepAngle(-175f, 1.8f, 0.25f);
            if (ang.val < 174.9f || ang.val > 185.1f)
                fail("Spring1D angle took long path: " + ang.val);
        }

        // 3D spring double-precision & jitter resilience under alternating 0-step / 2-step / jittered tick delivery
        Flight.Spring3D s3 = new Flight.Spring3D();
        Vec3 base = new Vec3(15110008.0, 115.0, -19000008.0);
        s3.reset(base);
        Vec3 prevRaw = base, prevRawVel = Vec3.ZERO, prevSpringVel = Vec3.ZERO;
        double rawMaxAccel = 0.0, springMaxAccel = 0.0;
        for (int f = 1; f <= 180; f++) {
            // Simulate realistic client/server phase beat jitter (stalling 2 frames then jumping 1 tick forward)
            int serverTick = (f / 3) + ((f % 6 == 1) ? -1 : (f % 6 == 4) ? 1 : 0);
            serverTick = max(0, serverTick);
            Vec3 raw = base.add(serverTick * 0.42, sin(serverTick * 0.15) * 1.2, 0.0);
            Vec3 rawVel = raw.subtract(prevRaw);
            Vec3 before = s3.pos();
            s3.step(raw, 1.65, SUB_DT);
            Vec3 springVel = s3.pos().subtract(before);
            if (f > 12) {
                rawMaxAccel = max(rawMaxAccel, rawVel.distanceTo(prevRawVel));
                springMaxAccel = max(springMaxAccel, springVel.distanceTo(prevSpringVel));
            }
            prevRaw = raw;
            prevRawVel = rawVel;
            prevSpringVel = springVel;
        }
        double attenuation = rawMaxAccel / max(1e-6, springMaxAccel);
        System.out.println("Spring: C2 zero-overshoot verified, rawVecJump=" + rawMaxAccel + ", springVecJump="
                + springMaxAccel + ", attenuation=" + attenuation + "x");
        if (springMaxAccel > 0.12 || attenuation < 7.5)
            fail(
                    "C2 spring failed to smooth packet jitter: jump=" + springMaxAccel + " atten=" + attenuation);
    }

    /** Verifies uneven terrain adaptation (slope + stairs + cliff) without teleports and variable-FPS (25fps) multi-substep continuity. */
    @Test
    void testTerrainAndVariableFps() {
        var trial = new FlightTrial();
        Flight rig = trial.rig;
        var terrain = HILLS;
        float maxFloorPen = 0, maxWallPen = 0, maxSpacingErr = 0, maxSelfRatio = 0, maxVertebraTickJump = 0,
                maxVertebraAccel = 0;
        Vector3f[] prevWorld = null, prev2World = null;
        for (int i = 0; i < 320; i++) {
            double t = i * 0.028;
            double hx = 15.0 * sin(t);
            double hz = 8.5 * sin(2.0 * t);
            double gy = terrain.smoothGroundY(hx, hz, 68.0);
            // Alternate between sky flight and low terrain-skimming serpentine slithering
            double clear = 3.2 + 2.4 * sin(t * 1.5);
            Vec3 head = new Vec3(hx, gy + clear - RENDER_Y_OFFSET, hz);
            double dx = 15.0 * 0.028 * cos(t), dz = 17.0 * 0.028 * cos(2.0 * t);
            float yaw = (float) toDegrees(atan2(-dx, dz));
            trial.step(head, yaw, i, 0, -500, terrain);

            Vector3f[] curWorld = new Vector3f[LINKS];
            for (int k = 0; k < LINKS; k++) {
                Vector3f v = rig.vertebra(k);
                double wx = head.x + v.x, wy = head.y + RENDER_Y_OFFSET + v.y, wz = head.z + v.z;
                curWorld[k] = new Vector3f((float) wx, (float) wy, (float) wz);
                if (k >= 1) {
                    maxSpacingErr = max(maxSpacingErr,
                            abs(v.distance(rig.vertebra(k - 1)) - Flight.length[k]));
                    float r = WORLD_RAD[k];
                    double g = terrain.smoothGroundY(wx, wz, wy);
                    maxFloorPen = max(maxFloorPen, (float) (g - (wy - r)));
                    maxWallPen = max(maxWallPen, (float) ((wx + r) - 18.0));
                }
            }
            if (prevWorld != null && i >= 65) {
                for (int k = 1; k < LINKS; k++) {
                    maxVertebraTickJump = max(maxVertebraTickJump, curWorld[k].distance(prevWorld[k]));
                    if (prev2World != null && i >= 66) {
                        float ax = curWorld[k].x - 2f * prevWorld[k].x + prev2World[k].x;
                        float ay = curWorld[k].y - 2f * prevWorld[k].y + prev2World[k].y;
                        float az = curWorld[k].z - 2f * prevWorld[k].z + prev2World[k].z;
                        float acc = (float) sqrt(ax * ax + ay * ay + az * az);
                        if (acc > maxVertebraAccel) {
                            maxVertebraAccel = acc;
                            if (acc > 0.45f)
                                System.out.println("  peak accel i=" + i + " k=" + k + " acc=" + acc + " jump="
                                        + curWorld[k].distance(prevWorld[k]));
                        }
                    }
                }
            }
            prev2World = prevWorld;
            prevWorld = curWorld;
            if (i >= 12)
                maxSelfRatio = max(maxSelfRatio, selfOverlap(rig));
        }

        // Variable-FPS multi-substep continuity check (simulated 25 FPS = 0.8 ticks/frame)
        Flight.Spring3D vs = new Flight.Spring3D();
        Flight.Spring1D vy = new Flight.Spring1D();
        Vec3 base = new Vec3(0, 70, 0);
        vs.reset(base);
        vy.reset(0f);
        Vec3 prevRaw = base, prevPos = base;
        float prevYaw = 0f;
        double minStep = 999, maxStep = 0;
        for (int f = 1; f <= 60; f++) {
            double ticks = f * 0.8; // 25 FPS
            Vec3 raw = new Vec3(ticks * 0.4, 70 + sin(ticks * 0.2), ticks * 0.2);
            float yaw = (float) (25 * sin(ticks * 0.15));
            float dYaw = (float) IEEEremainder(yaw - prevYaw, 360.0);
            int steps = 2;
            for (int s = 1; s <= steps; s++) {
                float frac = s / (float) steps;
                vs.step(prevRaw.lerp(raw, frac), 1.45, SUB_DT);
                vy.stepAngle(prevYaw + dYaw * frac, 1.65f, SUB_DT);
            }
            double stepDist = vs.pos().distanceTo(prevPos);
            if (f > 8) {
                minStep = min(minStep, stepDist);
                maxStep = max(maxStep, stepDist);
            }
            prevRaw = raw;
            prevYaw = yaw;
            prevPos = vs.pos();
        }
        System.out.println("Terrain: spacingErr=" + maxSpacingErr + ", floorPen=" + maxFloorPen + ", wallPen="
                + maxWallPen + ", selfPen=" + maxSelfRatio + ", maxVertJump=" + maxVertebraTickJump + ", maxVertAccel="
                + maxVertebraAccel + ", varFps=[" + minStep + "," + maxStep + "]");
        if (maxSpacingErr > 0.0001f)
            fail("Terrain spacing error: " + maxSpacingErr);
        if (maxFloorPen > 0.04f || maxWallPen > 0.04f)
            fail("Terrain clipping: floor=" + maxFloorPen + " wall=" + maxWallPen);
        if (maxSelfRatio > 0.08f)
            fail("Terrain self-clipping: " + maxSelfRatio);
        if (maxVertebraAccel > 0.65f)
            fail("Vertebra teleport/spasm over terrain: accel=" + maxVertebraAccel);
        if (minStep < 0.05 || maxStep > 0.55)
            fail("Variable FPS motion anomaly: min=" + minStep + " max=" + maxStep);
    }

    /** Verifies head-to-neck socket continuity, Ring 01->02 rotation smoothness, and 3-sphere head shield clearance under recoil, dash, and 180-deg turnarounds. */
    @Test
    void testHeadBodyHarmony() {
        var trial = new FlightTrial();
        Flight rig = trial.rig;
        Vec3 pos = new Vec3(0, 70, 0);
        float minSocketCos = 1f, minSpineCos = 1f, maxRingAngle = 0f, maxShieldPen = 0f, maxSpacingErr = 0f;
        for (int i = 0; i <= 185; i++) {
            float yaw;
            int castId = 0, clock = -500;
            if (i < 60) {
                pos = pos.add(0, 0, 0.35);
                yaw = 0f;
            } else if (i < 100) {
                pos = pos.add(0, 0, -0.35);
                yaw = 0f;
                castId = Move.DASH.id;
                clock = i - 100;
            } else if (i < 116) {
                pos = pos.add(0, 0, 0.75);
                yaw = 0f;
                castId = Move.DASH.id;
                clock = i - 100;
            } else if (i <= 150) {
                double u = (i - 116) / 34.0;
                yaw = (float) (180.0 * u);
                pos = pos.add(sin(PI * u) * 0.25, 0, cos(PI * u) * 0.28);
            } else if (i <= 165) {
                yaw = 180f;
                pos = pos.add(0, 0, -0.08);
                castId = Move.STAR.id;
                clock = i - 151;
            } else {
                yaw = 180f;
                castId = Move.TAIL.id;
                clock = -25 + (i - 166);
            }
            trial.step(pos, yaw, i, castId, clock, null);
            if (i >= 10) {
                for (int k = 1; k < LINKS; k++) {
                    maxSpacingErr = max(maxSpacingErr,
                            abs(rig.vertebra(k).distance(rig.vertebra(k - 1)) - Flight.length[k]));
                }
                Vector3f v0 = rig.vertebra(0), v1 = rig.vertebra(1), v2 = rig.vertebra(2);
                Vector3f d01 = new Vector3f(v1).sub(v0).normalize();
                Vector3f d12 = new Vector3f(v2).sub(v1).normalize();
                minSocketCos = min(minSocketCos, rig.neckExit().dot(d01));
                minSpineCos = min(minSpineCos, d01.dot(d12));
                Quaternionf q1 = rig.ringTurn(1);
                float ang = (float) toDegrees(2.0 * acos(min(1.0, abs(q1.w))));
                maxRingAngle = max(maxRingAngle, ang);

                Vector3f fwd = rig.headForward(), up = rig.headUp();
                Vector3f[] centers = {
                        new Vector3f(v0).fma(0.65f * HEAD_SIZE, fwd).fma(0.15f * HEAD_SIZE, up),
                        new Vector3f(v0).fma(1.45f * HEAD_SIZE, fwd).fma(-0.30f * HEAD_SIZE, up),
                        new Vector3f(v0).fma(-0.20f * HEAD_SIZE, fwd).fma(CROWN_HEIGHT, up)
                };
                float[] rads = { 1.15f * HEAD_SIZE, 1.05f * HEAD_SIZE, HEAD_SIZE };
                int[] minJs = { 4, 3, 5 };
                for (int s = 0; s < 3; s++) {
                    for (int j = minJs[s]; j < LINKS; j++) {
                        float d = centers[s].distance(rig.vertebra(j));
                        float minD = rads[s] + BODY_RAD[j];
                        if (d < minD)
                            maxShieldPen = max(maxShieldPen, (minD - d) / minD);
                    }
                }
            }
        }
        System.out.println(
                "HeadBodyHarmony: minSocketCos=" + minSocketCos + ", minSpineCos=" + minSpineCos + ", maxRing02Deg="
                        + maxRingAngle + ", maxShieldPen=" + maxShieldPen + ", spacingErr=" + maxSpacingErr);
        if (maxSpacingErr > 0.0001f)
            fail("HeadBodyHarmony spacingErr=" + maxSpacingErr);
        if (minSocketCos < 0.88f)
            fail("Head-neck socket broke: cos=" + minSocketCos);
        if (minSpineCos < 0.86f)
            fail("Neck-spine bent sharply: cos=" + minSpineCos);
        if (maxRingAngle > 32f)
            fail("Ring 01->02 twist discontinuity: deg=" + maxRingAngle);
        if (maxShieldPen > 0.08f)
            fail("Body penetrated head shield: pen=" + maxShieldPen);
    }

    /** Verifies coordinated-turn banking, streamline limb tuck/flare, inertial pearl lag, and finite/spacing invariants. */
    @Test
    void testPhysicsAndAerodynamics() {
        // 1. Coordinated turn banking: fast turn must bank significantly more than slow hover turn at same yaw rate
        FlightTrial slowRig = new FlightTrial(), fastRig = new FlightTrial();
        Vec3 slowPos = new Vec3(0, 70, 0), fastPos = new Vec3(0, 70, 0);
        float slowBank = 0f, fastBank = 0f;
        for (int i = 0; i < 35; i++) {
            float yaw = i * 3f;
            double rad = toRadians(yaw);
            double fx = -sin(rad), fz = cos(rad);
            slowPos = slowPos.add(fx * 0.04, 0, fz * 0.04);
            fastPos = fastPos.add(fx * 0.42, 0, fz * 0.42);
            slowRig.step(slowPos, yaw, i, 0, -500, null);
            fastRig.step(fastPos, yaw, i, 0, -500, null);
        }
        slowBank = slowRig.rig.bankAngle();
        fastBank = fastRig.rig.bankAngle();
        if (fastBank <= 0f || abs(fastBank) <= abs(slowBank) * 2.5f || abs(fastBank) <= 0.14f) {
            fail("Coordinated turn banking failed: slow=" + slowBank + " fast=" + fastBank);
        }

        // 2 & 3. High-speed limb tuck vs deceleration flare, plus inertial pearl lag
        FlightTrial aeroRig = new FlightTrial();
        Vec3 pos = new Vec3(0, 70, 0);
        float fastTuck = 0f, minDecelTuck = 999f, minPearlZ = 999f, maxPearlLen = 0f, maxSpacingErr = 0f;
        double spd = 0.0;
        for (int i = 0; i <= 60; i++) {
            if (i <= 45)
                spd = min(0.55, i * (0.55 / 25.0));
            else
                spd = max(0.05, 0.55 - (i - 45) * (0.50 / 10.0));
            pos = pos.add(0, 0, spd);
            aeroRig.step(pos, 0f, i, 0, -500, null);
            var pose = aeroRig.sample(0.5f);
            for (int k = 0; k < PARTS; k++) {
                if (!pose.p()[k].isFinite() || !pose.r()[k].isFinite())
                    fail("Non-finite aero pose at i=" + i + " part=" + k);
            }
            for (int k = 1; k < LINKS; k++) {
                maxSpacingErr = max(maxSpacingErr,
                        abs(aeroRig.rig.vertebra(k).distance(aeroRig.rig.vertebra(k - 1)) - Flight.length[k]));
            }
            Vector3f lag = aeroRig.rig.pearlLag();
            minPearlZ = min(minPearlZ, lag.z);
            maxPearlLen = max(maxPearlLen, lag.length());
            if (i == 45)
                fastTuck = aeroRig.rig.limbTuck();
            if (i > 45)
                minDecelTuck = min(minDecelTuck, aeroRig.rig.limbTuck());
        }
        System.out.println("AeroPhysics: slowBank=" + slowBank + ", fastBank=" + fastBank + ", fastTuck=" + fastTuck
                + ", minDecelTuck=" + minDecelTuck + ", minPearlZ=" + minPearlZ + ", maxPearlLen=" + maxPearlLen
                + ", spacingErr=" + maxSpacingErr);
        if (fastTuck <= 0.12f || minDecelTuck >= fastTuck - 0.04f) {
            fail("Limb tuck/flare failed: fastTuck=" + fastTuck + " minDecelTuck=" + minDecelTuck);
        }
        if (minPearlZ >= -0.05f || maxPearlLen > 0.50f) {
            fail("Inertial pearl lag failed: minZ=" + minPearlZ + " maxLen=" + maxPearlLen);
        }
        if (maxSpacingErr > 0.0001f)
            fail("Aero spacingErr=" + maxSpacingErr);

        // A steady input must not create its own acceleration cycle.
        FlightTrial swimRig = new FlightTrial();
        Vec3 swimPos = new Vec3(0, 75, 0);
        float slow = 0, fast = 0, prior = 0;
        double phase = 0;
        for (int i = 0; i < 720; i++) {
            swimPos = swimPos.add(0, 0, i < 120 ? .30 : .52);
            swimRig.step(swimPos, 0f, i, 0, -500, null);
            float m = swimRig.rig.lastSwimSpeedMul();
            if (i == 30)
                slow = m;
            if (i == 150)
                fast = m;
            assertFalse(i >= 30 && i < 120 && abs(m - slow) > .002f || i >= 150 && abs(m - fast) > .002f,
                    "Uncommanded change in swim cadence");
            assertFalse(i >= 120 && i < 150 && (m < prior - .001f || m - prior > .025f), "Abrupt swim transition");
            prior = m;
        }
        assertFalse(!(fast > slow + .08f), "Swim cycle ignores speed");
        // Cover both elevations of each lobe, including the tightest turn.
        Vec3 previous = PursuitPath.patrolOffset(0, PursuitPath.ENTRY_ANGLE);
        while (phase < 4 * PI) {
            phase = PursuitPath.nextPatrolPhase(phase);
            Vec3 point = PursuitPath.patrolOffset(phase, PursuitPath.ENTRY_ANGLE);
            if (abs(point.distanceTo(previous) - PursuitPath.PATROL_SPEED) >= .001
                    || point.y < 24 || point.y > 32 || point.horizontalDistance() > 24)
                fail("Patrol envelope " + point);
            previous = point;
        }
        System.out.println("SwimCadence: steady=" + slow + " faster=" + fast);

        // 4. Cast entry must not snap: bound the change of per-tick head rotation (angular acceleration).
        Flight entryRig = new Flight();
        Vec3 entryPos = new Vec3(0, 82, 0);
        int frostId = Move.FROST.id;
        Quaternionf prevHeadRot = null;
        float maxStep = 0f, maxStepChange = 0f, prevStep = Float.NaN;
        for (int t = 0; t <= 26; t++) {
            entryPos = entryPos.add(0, 0, 0.32);
            int clk = t - 20;
            entryRig.advanceClient(entryPos, 0f, t, frostId, clk, null, 0, 0f, entryPos.add(4, -6, 12));
            Quaternionf hr = entryRig.interpolateClient(entryPos, 1f).pose().rotation(HEAD);
            if (clk >= -3 && clk <= 4 && prevHeadRot != null) {
                float dot = min(1f, abs(prevHeadRot.dot(hr)));
                float step = (float) toDegrees(2.0 * acos(dot));
                maxStep = max(maxStep, step);
                if (!Float.isNaN(prevStep))
                    maxStepChange = max(maxStepChange, abs(step - prevStep));
                prevStep = step;
            }
            prevHeadRot = hr;
        }
        System.out.println("CastEntryInertia: maxStep=" + maxStep + ", maxStepChange=" + maxStepChange);
        if (maxStep > 7.5f || maxStepChange > 3.0f)
            fail("Abrupt cast-entry head rotation: maxStep=" + maxStep + " maxStepChange="
                    + maxStepChange);
    }

    /** Verifies 3D corkscrew spine banking vs ground-skim leveling, vertical question-mark coil roar, and staggered head-low recovery. */
    @Test
    void testKangJinLoongPostures() {
        final double floorY = 64.0;
        FlightCollider.Collider flatFloor = new FlightCollider.Collider() {
            @Override
            public double smoothGroundY(double wx, double wz, double refY) {
                return floorY;
            }

            @Override
            public boolean resolve(double wx, double wy, double wz, float radius, Vector3f out) {
                out.zero();
                if (wy - radius < floorY) {
                    out.y = (float) (floorY + radius - wy);
                    return true;
                }
                return false;
            }
        };

        // 1. High-altitude 3D corkscrew turn vs low-skim flat turn
        FlightTrial highRig = new FlightTrial(), lowRig = new FlightTrial();
        Vec3 highPos = new Vec3(0, 80, 0), lowPos = new Vec3(0, floorY, 0);
        float lastYaw = 0f;
        for (int i = 0; i < 45; i++) {
            float yaw = i * 3f;
            lastYaw = yaw;
            double rad = toRadians(yaw);
            double fx = -sin(rad), fz = cos(rad);
            highPos = highPos.add(fx * 0.42, 0, fz * 0.42);
            lowPos = lowPos.add(fx * 0.42, 0, fz * 0.42);
            highRig.step(highPos, yaw, i, 0, -500, flatFloor, 0);
            lowRig.step(lowPos, yaw, i, 0, -500, flatFloor, 0);
        }
        double rad = toRadians(lastYaw);
        Vector3f inward = new Vector3f((float) -cos(rad), 0f, (float) -sin(rad));
        float highInwardSum = 0f, lowMinUpY = 1f;
        for (int k = 12; k <= 28; k++) {
            highInwardSum += highRig.rig.ringUp(k).dot(inward);
            lowMinUpY = min(lowMinUpY, lowRig.rig.ringUp(k).y);
        }
        float highAvgInward = highInwardSum / 17f;
        if (highAvgInward <= 0.08f)
            fail("High turn failed 3D spine corkscrew bank: dot=" + highAvgInward);
        if (lowMinUpY <= 0.90f)
            fail("Low skim turn failed to level spine: upY=" + lowMinUpY);

        // 2. No stiff pre-attack default body pose during windup; roar triggers on active strike with clean head harmony
        FlightTrial castRig = new FlightTrial(), cruiseRig = new FlightTrial();
        Vec3 pos = new Vec3(0, 72, 0);
        for (int i = 0; i < 55; i++) {
            pos = pos.add(0, 0, 0.36);
            castRig.step(pos, 0f, i, 0, -500, null, 0);
            cruiseRig.step(pos, 0f, i, 0, -500, null, 0);
        }
        float maxWindupBodyDiff = 0f, maxWindupJaw = 0f, maxStrikeJaw = 0f, minSocketCos = 1f, maxShieldPen = 0f;
        for (int c = -28; c <= 10; c++) {
            pos = pos.add(0, 0, 0.36);
            int age = 55 + (c + 28);
            castRig.step(pos, 0f, age, Move.THUNDER.id, c, null, 0);
            cruiseRig.step(pos, 0f, age, 0, -500, null, 0);
            if (c < 0) {
                maxWindupJaw = max(maxWindupJaw, castRig.rig.jawOpen());
                for (int k = 4; k <= 18; k++) {
                    maxWindupBodyDiff = max(maxWindupBodyDiff,
                            castRig.rig.vertebra(k).distance(cruiseRig.rig.vertebra(k)));
                }
            } else {
                maxStrikeJaw = max(maxStrikeJaw, castRig.rig.jawOpen());
            }
            Vector3f v0 = castRig.rig.vertebra(0), v1 = castRig.rig.vertebra(1);
            Vector3f d01 = new Vector3f(v1).sub(v0).normalize();
            minSocketCos = min(minSocketCos, castRig.rig.neckExit().dot(d01));
            Vector3f fwd = castRig.rig.headForward(), up = castRig.rig.headUp();
            Vector3f cSkull = new Vector3f(v0).fma(0.65f * HEAD_SIZE, fwd).fma(0.15f * HEAD_SIZE, up);
            for (int j = 4; j < LINKS; j++) {
                float d = cSkull.distance(castRig.rig.vertebra(j));
                float minD = 1.15f * HEAD_SIZE + BODY_RAD[j];
                if (d < minD)
                    maxShieldPen = max(maxShieldPen, (minD - d) / minD);
            }
        }
        if (maxWindupBodyDiff >= 0.25f)
            fail("Pre-attack body still deviated from live flight: diff=" + maxWindupBodyDiff);
        if (maxWindupJaw >= 0.05f)
            fail("Pre-attack roar still locked jaw during windup: " + maxWindupJaw);
        if (maxStrikeJaw <= 0.15f)
            fail("Strike roar failed to open jaw: " + maxStrikeJaw);
        if (minSocketCos < 0.88f || maxShieldPen > 0.08f)
            fail("Attack motion broke head harmony: cos=" + minSocketCos + " pen=" + maxShieldPen);

        // 3. Staggered head-low recovery over floor collider
        FlightTrial stagRig = new FlightTrial();
        Vec3 stagPos = new Vec3(0, 65.4, 0);
        float maxFloorPen = 0f, maxSelfRatio = 0f, maxSpacingErr = 0f;
        for (int i = 0; i < 35; i++) {
            stagRig.step(stagPos, 0f, i, 0, -500, flatFloor, 2);
            for (int k = 1; k < LINKS; k++) {
                maxSpacingErr = max(maxSpacingErr,
                        abs(stagRig.rig.vertebra(k).distance(stagRig.rig.vertebra(k - 1)) - Flight.length[k]));
                double wy = stagPos.y + RENDER_Y_OFFSET + stagRig.rig.vertebra(k).y;
                maxFloorPen = max(maxFloorPen, (float) (floorY - (wy - WORLD_RAD[k])));
            }
            if (i >= 12)
                maxSelfRatio = max(maxSelfRatio, selfOverlap(stagRig.rig));
        }
        float stagLvl = stagRig.rig.staggerLevel();
        float stagPitch = stagRig.rig.pitchAngle();
        if (stagLvl <= 0.7f || stagPitch <= 0.12f)
            fail("Stagger head-low failed: level=" + stagLvl + " pitch=" + stagPitch);
        if (maxFloorPen > 0.04f || maxSelfRatio > 0.08f || maxSpacingErr > 0.0001f) {
            fail("Stagger collision/spacing failed: floorPen=" + maxFloorPen + " self="
                    + maxSelfRatio + " err=" + maxSpacingErr);
        }
        for (int i = 35; i < 65; i++)
            stagRig.step(stagPos, 0f, i, 0, -500, flatFloor, 0);
        float recLvl = stagRig.rig.staggerLevel();
        if (recLvl >= 0.15f)
            fail("Stagger failed to recover: " + recLvl);
        assertFalse(Battle.breathAngle(0) >= -0.40 || Battle.breathAngle(17) <= 0.40, "Breath sweep range invalid");
        if (Move.LANCE.duration() != 32 || !Move.LANCE.pulse(19) || !Move.RING.pulse(10)
                || Move.FROST.duration() != 18) {
            fail("KangJinLoong move timings mismatch");
        }
        System.out.println("KangJinLoong: corkscrewInward=" + highAvgInward + ", lowUpY=" + lowMinUpY + ", windupDiff="
                + maxWindupBodyDiff + ", strikeJaw=" + maxStrikeJaw + ", staggerPitch=" + stagPitch + ", recover="
                + recLvl);
    }

    @Test
    void testCraterClearance() {
        // A field encounter over a gap has no voxel to push against. Check both physics paths.
        FlightCollider.Collider gap = (x, y, z, radius, out) -> false;
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            Flight client = new Flight(scale), server = new Flight(scale);
            client.support(111);
            server.support(111);
            for (int i = 0; i < 104; i++) {
                Vec3 origin = new Vec3(5 * sin(i * .06), 111.38 + max(0, 29 - 2.4 * i), i * .45);
                int cast = i < 42 ? Move.ECLIPSE.id : Move.TAIL.id;
                int clock = i < 42 ? 35 + i : i - 74;
                client.advanceClient(origin, i * 3, i, cast, clock, gap, 0);
                server.stepServerOnly(origin, i * 3, i, cast, clock, gap, 0, 0, null);
                Flight.RenderFrame frame = client.interpolateClient(origin, 1);
                assertFalse(client.solvedOrigin().distanceTo(origin.add(frame.ox(), frame.oy(), frame.oz())) > .001,
                        "Client hitboxes detached from rendered spine");
                for (int k = 0; k < LINKS; k++) {
                    double min = 111 + WORLD_RAD[k] * scale - .01;
                    if (server.worldLink(origin, k).y < min || client.worldLink(client.solvedOrigin(), k).y < min)
                        fail("Buried spine at tick " + i + " link " + k);
                }
            }
        }
    }

    @Test
    void testBodyTakeoff() {
        testBodyTakeoff(Move.RING, 16, 42);
        testBodyTakeoff(Move.TAIL, 30, 72);
    }

    private static void testBodyTakeoff(Move move, int start, int contact) {
        FlightCollider.Collider air = (x, y, z, radius, out) -> false;
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            for (boolean client : new boolean[] { true, false }) {
                Flight f = new Flight(scale);
                f.support(111);
                f.expression(2, false, true, scale == ASCENDED);
                double minClearance = 100;
                for (int t = -40; t < 50; t++) {
                    int fly = max(t, 0);
                    Vec3 pos = new Vec3(7 * sin(fly * .052), 111.52 + min(23, fly * .96), fly * .48);
                    int cast = t < start ? 0 : move.id;
                    if (client)
                        f.advanceClient(pos, fly * 1.2f, t + 40, cast, t - contact, air, t < 0 ? 2 : 0);
                    else
                        f.stepServerOnly(pos, fly * 1.2f, t + 40, cast, t - contact, air, t < 0 ? 2 : 0, 0, null);
                    if (t < 30)
                        continue;
                    for (int i = 10; i < LINKS; i++) {
                        Vec3 p = f.worldLink(f.solvedOrigin(), i);
                        minClearance = min(minClearance, p.y - 111 - scale * WORLD_RAD[i]);
                    }
                }
                if (!(minClearance > 6))
                    fail("Low trailing spine after takeoff " + move + " " + scale + " client=" + client
                            + " min=" + minClearance);
            }
        }
    }

    @Test
    void testForelegTakeoff() {
        // Replay the short bank out of a grounded last-stand recovery. Check
        // both turns because the pearl is carried on just one forelimb.
        for (float scale : new float[] {STANDARD, ASCENDED}) {
            double low = 100, lowPalm = 100, split = 0;
            for (int hand : new int[] {-1, 1}) {
                Flight f = new Flight(scale);
                f.support(111);
                f.duel(true);
                f.expression(3, false, true, scale == ASCENDED);
                for (int t = -30; t <= 25; t++) {
                    int up = max(t, 0);
                    float yaw = hand * min(108, up * 6);
                    Vec3 at = new Vec3(hand * up * up * .018, 111.62 + .63 * up, .33 * up);
                    f.advanceClient(at, yaw, t + 30, 0, 22, null, t < 0 ? 1 : 0);
                    for (int k = 8; k <= 16; k++) {
                        Vector3f neck = new Vector3f(f.now[k - 4]).sub(f.now[k - 8]);
                        Vector3f chest = new Vector3f(f.now[k]).sub(f.now[k - 4]);
                        if (neck.dot(chest) < 0)
                            fail("Duel neck folded at " + t + " link " + k);
                    }
                    if (up < 11)
                        continue;
                    var frame = f.interpolateClient(at, 1f);
                    var pose = frame.pose();
                    double dy = at.y - 111 + frame.oy() + RENDER_Y_OFFSET * scale;
                    for (int arm : new int[]{7, 15}) {
                        int elbow = arm + 2, wrist = arm + 3;
                        var joint = Flight.joint(pose, wrist, wrist);
                        low = min(low, dy + joint.y);
                        lowPalm = min(lowPalm, dy + Flight.joint(pose, arm + 1, arm + 1).y);
                        split = max(split, Flight.joint(pose, elbow, wrist).distance(joint));
                    }
                }
            }
            System.out.println("Takeoff scale=" + scale + " wrist=" + low + " palm=" + lowPalm + " split=" + split);
            if (!(split < .04 && low > 2.3 && lowPalm > 2.3))
                fail("Takeoff wrist clearance " + low + "/" + lowPalm + " gap=" + split);
        }
    }

    @Test
    void testNeckReach() {
        FlightCollider.Collider floor = (x, y, z, radius, out) -> false;
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            for (boolean client : new boolean[] { true, false }) {
                Flight flight = new Flight(scale);
                flight.support(111);
                flight.duel(true);
                int reachable = 0;
                for (int t = -14; t < 28; t++) {
                    Vec3 pos = new Vec3(0, 111.62 + max(0, 2.7 - t * .32), min(0, t) * .8);
                    int cast = t < 14 ? Move.DASH.id : 0;
                    if (client)
                        flight.advanceClient(pos, 0, t + 14, cast, t + 14, floor, t < 0 ? 0 : 1);
                    else
                        flight.stepServerOnly(pos, 0, t + 14, cast, t + 14, floor, t < 0 ? 0 : 1, 0, null);
                    if (t < 0)
                        continue;
                    Vec3 neck = flight.partCenter(flight.solvedOrigin(), 2);
                    double bottom = neck.y - PART_SPECS[2].height() * scale * .5;
                    // Stand beside the neck, 0.65 blocks from the edge of the box.
                    if (bottom - (111 + 1.62) < 2.85)
                        reachable++;
                }
                if (reachable < 10)
                    fail("Neck too high: " + scale + " client=" + client + " ticks=" + reachable);
            }
        }
    }

    @Test
    void testRestSnapshot() {
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            Flight f = new Flight(scale);
            f.support(111);
            f.expression(3, false, false, scale == ASCENDED);
            RenderPose approach = null;
            for (int t = 0; t <= Presentation.REST_TICK; t++) {
                f.collapse(t);
                Vec3 at = new Vec3(13, max(111, 140 - .068 * t * t), -8);
                f.stepServerOnly(at, 28, t + 1, 0, -500, null, 2, 28, null);
                if (t == 56)
                    approach = f.restPose();
            }
            var rest = f.restPose();
            float[] clearance = new float[LINKS];
            int belly = LINKS / 2, part = Flight.segment[belly];
            var eye = Flight.joint(rest, part, part);
            rest.clearView(clearance, eye.x, eye.y, eye.z, false);
            assertFalse(clearance[belly] != 0, "Fallen belly covered the player's camera");
            rest.clearView(clearance, eye.x, eye.y, eye.z, true);
            assertFalse(clearance[belly] != 0, "The rider camera is inside a solid scale");
            rest.clearView(clearance, eye.x + 240, eye.y, eye.z, false);
            for (float weight : clearance)
                assertFalse(weight != 1, "An observer lost a distant section of the body");
            Flight restored = new Flight(scale);
            restored.applyLanding(f.landingData());
            assertFalse(f.landingData().isEmpty() || !f.landingData().equals(restored.landingData()),
                    "The turn at the start of a fall was lost");
            var shifted = rest.relativeTo(new Vec3(2, 0, -1));
            assertFalse(abs(shifted.x(HEAD) + 2 - rest.x(HEAD)) > .00001
                    || abs(shifted.z(HEAD) - 1 - rest.z(HEAD)) > .00001,
                    "Rebasing a scale shifted the skeleton");
            String wire = rest.encode();
            var saved = RenderPose.decode(wire, scale);
            if (saved == null || !wire.equals(saved.encode()) || saved.scale() != scale
                    || approach.settle(saved, 0) != approach || approach.settle(saved, 1) != saved
                    || RenderPose.decode(approach.settle(saved, .5f).encode(), scale) == null
                    || RenderPose.decode(wire.substring(1), scale) != null
                    || RenderPose.decode("!".repeat(wire.length()), scale) != null
                    || RenderPose.decode("A".repeat(wire.length()), scale) != null)
                fail("Invalid saved remains for scale=" + scale);
            var head = Flight.joint(saved, HEAD, HEAD);
            var neck = Flight.joint(saved, Flight.segment[2], Flight.segment[2]);
            double bottom = head.y + (RENDER_Y_OFFSET - WORLD_RAD[0]) * scale;
            if (bottom < -.2 || bottom > 1.5)
                fail("Unsettled head after reload: " + bottom);
            System.out.printf("RestPose scale=%.2f size=%d head=(%.2f,%.2f,%.2f) neck=(%.2f,%.2f,%.2f)%n",
                    scale, wire.length(), head.x, head.y + RENDER_Y_OFFSET * scale, head.z,
                    neck.x, neck.y + RENDER_Y_OFFSET * scale, neck.z);
        }
    }

    @Test
    void testAdjacentCanopyCannotLiftRestingLinks() {
        // A bilinear probe beside a thin stem sees foliage above the link.
        // The actual sphere only touches the pavement, on both sides of the network.
        float scale = ASCENDED;
        double pavement = 111. / scale;
        FlightCollider.Collider edge = new FlightCollider.Collider() {
            public double smoothGroundY(double x, double z, double y) {
                return pavement + 3. / scale;
            }

            public boolean resolve(double x, double y, double z, float r, Vector3f out) {
                double lift = pavement + r - y;
                out.set(0, (float) max(0, lift), 0);
                return lift > 0;
            }
        };
        for (boolean client : new boolean[] {false, true}) {
            var f = new Flight(scale);
            f.support(111);
            Vec3 origin = new Vec3(0, 111, 0);
            for (int t = 1; t <= Presentation.REST_TICK; t++) {
                f.collapse(t);
                if (client)
                    f.advanceClient(origin, 0, t, 0, -500, edge, 2);
                else
                    f.stepServerOnly(origin, 0, t, 0, -500, edge, 2, 0, null);
            }
            for (int i = 12; i < LINKS; i++) {
                double bottom = f.worldLink(origin, i).y - WORLD_RAD[i] * scale;
                if (bottom < 110.95 || bottom > 112.5)
                    fail("Canopy displaced link " + i + " at " + bottom + " client=" + client);
            }
        }
    }

    @Test
    void verticalNeckKeepsItsBearingWhenLandingSideways() {
        Vector3f[] joints = new Vector3f[LINKS];
        for (int i = 0; i < joints.length; i++)
            joints[i] = new Vector3f(0, i * .4f, 0);
        for (float yaw : new float[] {90, -90}) {
            float[] turns = Flight.landingCourse(joints, (float) toRadians(yaw));
            Vec3 forward = Vec3.directionFromRotation(0, yaw);
            Vec3 back = new Vec3(sin(turns[1]), 0, -cos(turns[1]));
            if (forward.dot(back) > -.999)
                fail("Neck folded across the head at yaw=" + yaw);
        }
    }

    @Test
    void staggerSlidesWithoutReversingAndSettlesBeforeTakeoff() {
        for (float scale : new float[] {STANDARD, ASCENDED}) {
            FlightCollider.Collider ground = new FlightCollider.Collider() {
                public double smoothGroundY(double x, double z, double y) {
                    return 111. / scale;
                }
                public boolean resolve(double x, double y, double z, float radius, Vector3f out) {
                    double lift = smoothGroundY(x, z, y) + radius - y;
                    out.set(0, (float) max(0, lift), 0);
                    return lift > 0;
                }
            };
            for (boolean client : new boolean[] {false, true}) {
                Flight f = new Flight(scale);
                f.support(111);
                Vec3 v = new Vec3(0, 0, .85);
                double z = 0;
                int chestDown = -1, tailDown = -1;
                int[] links = {0, 16, 44, 87};
                int[] lifted = new int[links.length];
                Vec3 departure = Vec3.ZERO;
                for (int t = -40; t <= 116; t++) {
                    if (t > 0) {
                        v = PursuitPath.fallStep(v, new Vec3(2, 0, -2 - z), t <= 11);
                        if (v.z < 0 || t == 12 && (v.z < .15 || z < 4))
                            fail("Lost momentum before contact " + v + " z=" + z);
                        z += v.z;
                    }
                    f.staggerTicks = t <= 0 ? 0 : clamp(79 - t, 0, Presentation.STAGGER_DURATION);
                    int posture = f.staggerTicks > 0 ? 2 : 0;
                    double y = max(111.52, 122 - .1 * pow(max(t, 0), 2));
                    double bank = min(0, t) * .065;
                    float yaw = (float) toDegrees(bank);
                    if (t >= 71) {
                        // Continue directly into a banking climb after the eight recovery ticks.
                        yaw = max(0, t - 79) * 3f;
                        Vec3 step = t < 79 ? PursuitPath.pushOff(yaw, f.staggerTicks)
                                : Vec3.directionFromRotation(0, yaw).scale(1.1).add(0, .57, 0);
                        departure = departure.add(step);
                        if (t == 78 && (departure.z < 2 || departure.y < 1))
                            fail("Missing forward push-off " + departure);
                    }
                    Vec3 pos = new Vec3(13 * (cos(bank) - 1), y,
                            t < 0 ? 13 * sin(bank) : z).add(departure);
                    if (client)
                        f.advanceClient(pos, yaw, t + 41, 0, -500, ground, posture);
                    else
                        f.stepServerOnly(pos, yaw, t + 41, 0, -500, ground, posture, yaw, null);
                    if (t < 10)
                        continue;
                    if (t >= 71) {
                        for (int k = 0; k < links.length; k++) {
                            int i = links[k];
                            double gap = f.worldLink(f.solvedOrigin(), i).y - WORLD_RAD[i] * scale - 111;
                            if (gap > 1.5 && lifted[k] == 0)
                                lifted[k] = t;
                        }
                    }
                    for (int i = 0; i < LINKS; i++) {
                        double h = f.worldLink(f.solvedOrigin(), i).y - WORLD_RAD[i] * scale - 111;
                        if (!Double.isFinite(h) || h < -.05 || t == 65 && i > 8 && h > 1.4)
                            fail("Stagger clearance=" + h + " tick=" + t + " link=" + i + " client=" + client);
                        if (i == 18 && h < 1 && chestDown < 0) chestDown = t;
                        if (i == 74 && h < 1 && tailDown < 0) tailDown = t;
                        if (t >= 25 && t <= 68 && i >= 14) {
                            Vector3f a = new Vector3f(f.now[i - 1]).sub(f.now[i - 2]).normalize();
                            Vector3f b = new Vector3f(f.now[i]).sub(f.now[i - 1]).normalize();
                            if (a.dot(b) < (t >= 48 ? .94f : .60f))
                                fail("Landing kink at tick=" + t + " link=" + i + " client=" + client
                                        + " cos=" + a.dot(b) + " height=" + h);
                        }
                        if (t >= 60 && i >= 9) {
                            Vector3f front = new Vector3f(f.now[i - 4]).sub(f.now[i - 8]).normalize();
                            Vector3f back = new Vector3f(f.now[i]).sub(f.now[i - 4]).normalize();
                            if (front.dot(back) < 0)
                                fail("Takeoff fold at tick=" + t + " link=" + i + " client=" + client);
                        }
                        assertFalse(i == 18 && t == 100 && h < 4, "Chest stayed pinned during takeoff");
                    }
                    // Reproduce a compressed fan on the ground. Each hinge is legal,
                    // but the accumulated turn can feed a loop into the takeoff trail.
                    if (scale == ASCENDED && t == 37) {
                        Vector3f dir = new Vector3f(f.now[61]).sub(f.now[60]);
                        dir.y = 0;
                        dir.normalize();
                        for (int i = 62; i < LINKS; i++)
                            f.now[i].set(f.now[i - 1]).fma(Flight.length[i], dir.rotateY(.19f));
                    }
                    assertFalse(t == 65 && new Vector3f(f.now[87]).sub(f.now[60])
                            .dot(new Vector3f(f.now[60]).sub(f.now[56])) <= 0,
                            "Tail remained folded across the hips before lift-off");
                }
                if (chestDown < 0 || tailDown <= chestDown || !f.landingData().isEmpty())
                    fail("Stagger touchdown order " + chestDown + "/" + tailDown);
                if (lifted[0] == 0 || lifted[1] - lifted[0] < 3 || lifted[2] - lifted[0] < 8
                        || lifted[3] - lifted[0] < 18 || lifted[3] - lifted[0] > 31 || lifted[3] <= lifted[2])
                    fail("Takeoff sequence " + java.util.Arrays.toString(lifted)
                            + " client=" + client + " scale=" + scale);
            }
        }
    }

    @Test
    void testTerraceLanding() {
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            FlightCollider.Collider terrace = new FlightCollider.Collider() {
                public double smoothGroundY(double x, double z, double y) {
                    return hypot(x, z) * scale < 11 ? 111 / scale : 107 / scale;
                }
                public boolean resolve(double x, double y, double z, float r, Vector3f out) {
                    double delta = smoothGroundY(x, z, y) + r - y;
                    out.set(0, (float) max(0, delta), 0);
                    return delta > 0;
                }
            };
            for (boolean client : new boolean[] { false, true }) {
                Flight f = new Flight(scale);
                f.support(111);
                int last = -10, lastLink = -1, contacts = 0;
                for (int t = 0; t <= Presentation.REST_TICK; t++) {
                    f.collapse(t);
                    Vec3 pos = new Vec3(0, max(111, 136 - .064 * t * t), 0);
                    if (client)
                        f.advanceClient(pos, 0, t + 1, 0, -500, terrace, 2);
                    else
                        f.stepServerOnly(pos, 0, t + 1, 0, -500, terrace, 2, 0, null);
                    var hit = f.touchdown(terrace);
                    if (hit != null) {
                        if (hit.link() <= lastLink || hit.tick() - last < 4 || hit.tick() < 19
                                || abs(hit.side().length() - 1) > .001
                                || abs(terrace.smoothGroundY(hit.ground().x / scale, hit.ground().z / scale, 0)
                                        * scale - hit.ground().y) > .001)
                            fail("Early, duplicate or misplaced touchdown " + hit);
                        last = hit.tick();
                        lastLink = hit.link();
                        contacts++;
                    }
                }
                int low = 0, resting = 0;
                for (int i = 1; i < LINKS; i++) {
                    Vec3 p = f.worldLink(f.solvedOrigin(), i);
                    if (p.horizontalDistance() <= 16)
                        continue;
                    low++;
                    double gap = p.y - WORLD_RAD[i] * scale - 107;
                    if (gap < -.05)
                        fail("Buried link after touchdown " + i + " gap=" + gap);
                    if (gap < 1.2)
                        resting++;
                }
                String detail = "TerraceLanding scale=" + scale + " client=" + client + " resting=" + resting + "/"
                        + low + " impacts=" + contacts + " last=" + last;
                if (contacts < 5 || contacts > 8 || low < 20 || resting < low * .70)
                    fail(detail);
                System.out.println(detail);
            }
        }
    }

    @Test
    void fallenSpineSlidesBetweenBrokenPillars() {
        // Reduced from the 64/88 court landing. Keep the high blocks along the return arc.
        float scale = ASCENDED;
        int[][] pillars = {{-10, 19, 114}, {-7, 26, 115}, {-5, 14, 114}, {-4, 16, 116}, {0, 11, 113},
                {3, 10, 116}, {4, 17, 114}, {4, 30, 115}, {5, 14, 114}, {7, 15, 114}, {8, 26, 113},
                {10, 14, 114}, {11, 22, 113}, {12, 18, 113}, {13, 26, 113}};
        FlightCollider.Collider court = new FlightCollider.Collider() {
            public double smoothGroundY(double x, double z, double y) {
                return 110. / scale;
            }

            public boolean resolve(double x, double y, double z, float r, Vector3f out) {
                out.zero();
                for (int[] block : pillars) {
                    double dx = x * scale - clamp(x * scale, block[0], block[0] + 1);
                    double dz = z * scale - clamp(z * scale, block[1], block[1] + 1);
                    double dy = max(0, y * scale - block[2]);
                    double d = sqrt(dx * dx + dy * dy + dz * dz);
                    if (d > 0 && d < r * scale) {
                        out.set(dx, dy, dz).mul((float) (r / d - 1 / scale));
                        return true;
                    }
                }
                return false;
            }
        };
        Flight f = new Flight(scale);
        f.support(111);
        f.duel(true);
        Vec3 offset = new Vec3(2.41, 0, 3.40);
        Vec3 head = offset.add(.5, 111, 22.5);
        float heading = 92, yaw = Flight.courtYaw(offset, heading);
        f.courtCourse(offset, yaw, new Vec3(2.34, 0, -4.97));
        for (int t = 1; t <= Presentation.REST_TICK; t++) {
            f.collapse(t);
            heading += clamp((float) IEEEremainder(yaw - heading, 360), -7f, 7f);
            Vec3 p = head.add(-1.4, 0, -16.28).lerp(head, min(1, t / 14.))
                    .add(0, max(0, 9 - .045 * t * t), 0);
            f.stepServerOnly(p, heading, t, 0, -500, court, 2, heading, null);
        }
        int grounded = 0;
        double shortest = 100;
        for (int i = 0; i < LINKS; i++) {
            Vec3 p = f.worldLink(head, i);
            if (p.y - WORLD_RAD[i] * scale - 110 < 1.5)
                grounded++;
            if (i >= 10)
                shortest = min(shortest, p.distanceTo(f.worldLink(head, i - 10)));
        }
        if (grounded < 82 || shortest < 5)
            fail("Fallen spine grounded=" + grounded + " shortest ten-link chord=" + shortest);
    }

    @Test
    void testCourtLanding() {
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            double widest = 0;
            for (int k = 0; k < 6; k++) {
                Vec3 offset = new Vec3(k % 3 == 0 ? 0 : k % 3 == 1 ? 3 : 7, 0, 0).yRot(.73f * k);
                Vec3 head = offset.add(0, 111, 0);
                float heading = k * 132 - 45, yaw = Flight.courtYaw(offset, heading);
                assertFalse(abs(IEEEremainder(yaw - heading, 360)) > 90.01, "Reversed the falling neck");
                Flight f = new Flight(scale);
                f.support(111);
                Vec3 witness = k < 3 ? Vec3.ZERO : new Vec3(-5.3, 0, -10.6);
                f.courtCourse(offset, yaw, witness);
                for (int t = 1; t <= Presentation.REST_TICK; t++) {
                    f.collapse(t);
                    heading += clamp((float) IEEEremainder(yaw - heading, 360), -7f, 7f);
                    Vec3 p = head.add(0, max(0, 19 - .061 * t * t), 0);
                    f.stepServerOnly(p, heading, t, 0, -500, null, 2, heading, null);
                }
                for (int i = 0; i < LINKS; i++) {
                    Vec3 point = f.worldLink(head, i);
                    widest = max(widest, point.horizontalDistance());
                    if (point.horizontalDistance() > 15.5 || point.y < 111 - .01
                            || i > 30 && point.subtract(head).horizontalDistance() < 2.3)
                        fail("Off the court or over the skull: " + k + "/" + i + " " + point);
                }
            }
            System.out.printf("CourtLanding scale=%.2f widest=%.2f%n", scale, widest);
        }
    }

    @Test
    void testLanding() {
        FlightCollider.Collider gap = (x, y, z, radius, out) -> false;
        for (float scale : new float[] { STANDARD, ASCENDED }) {
            Flight flight = new Flight(scale);
            flight.support(111);
            Vec3[] prior = new Vec3[LINKS];
            double height = 0, drift = 0;
            for (int t = -40; t <= 125; t++) {
                // Long, rising bank into a steep fall. No voxel under the tail.
                double y = t < 0 ? 135 + t * .4 : max(111, 135 - .071 * t * t);
                Vec3 origin = new Vec3(11 * cos(min(0, t) * .05), y, min(0, t) * .36);
                flight.collapse(max(0, t));
                flight.advanceClient(origin, min(0, t) * 2, t + 40, 0, 0, gap, t > 0 ? 2 : 0);
                assertFalse(flight.touchdown(gap) != null, "Snow above the void");
                for (int i = 0; i < LINKS; i++) {
                    Vec3 link = flight.worldLink(origin, i);
                    double gapY = link.y - 111 - WORLD_RAD[i] * scale;
                    if (!Double.isFinite(link.lengthSqr()) || gapY < -.012)
                        fail("Fallen body sank through floor t=" + t + " link=" + i);
                    if (t >= 100 && i > 8) {
                        height = max(height, gapY);
                        drift = max(drift, link.distanceTo(prior[i]));
                    }
                    prior[i] = link;
                }
            }
            if (height > 1.6 || drift > .32)
                fail("Fallen spine still airborne: clearance=" + height + " drift=" + drift);
        }
    }

    @Test
    void testLanceWakeRounds() {
        for (int n = 0; n < 3; n++)
            for (int tick = 0; tick < 32; tick++) {
                boolean expected = n < 2 ? tick == 12 : tick == 28;
                if (Battle.lanceWakeHits(n, tick, 2.55, -4.49) != expected)
                    fail("Wrong wake n=" + n + " tick=" + tick);
            }
        assertFalse(Battle.lanceWakeHits(0, 12, 2.56, 0) || Battle.lanceWakeHits(2, 28, 0, 4.5),
                "Wake radius or height expanded");
        // A player on the old mark but far from the new one is safe on the second hit.
        assertFalse(Battle.lanceWakeHits(0, 28, 0, 0) || Battle.lanceWakeHits(2, 28, 3, 0)
                || !Battle.lanceWakeHits(2, 28, 0, 0),
                "Bad second-pass hit");
        System.out.println("Lance wake: 2 first-pass spots, 1 return-pass spot; old spots do not hit again");
    }

    @Test
    void testSpecialTuck() {
        Vec3 origin = new Vec3(0, 78, 0);
        for (Move m : new Move[] { Move.DASH, Move.LANCE, Move.ECLIPSE }) {
            Flight rig = new Flight();
            int id = m.id;
            float last = 0f, step = 0f, pre = 0f, first = 0f, between = 1f, second = 0f, recovered = 0f;
            int end = m.duration() + 24;
            for (int clock = -m.wind; clock <= end; clock++) {
                int cast = clock <= m.duration() + 13 ? id : 0;
                rig.advanceClient(origin, 0f, clock + m.wind, cast, clock, null, 0);
                float tuck = rig.limbTuck();
                step = max(step, abs(tuck - last));
                if (clock < 0)
                    pre = max(pre, tuck);
                if (m == Move.ECLIPSE ? clock >= 42 && clock <= 52 : clock >= 2 && clock <= 13)
                    first = max(first, tuck);
                if (m == Move.LANCE && clock >= 16 && clock <= 19)
                    between = min(between, tuck);
                if (m == Move.LANCE && clock >= 22 && clock <= 32)
                    second = max(second, tuck);
                if (clock == end)
                    recovered = tuck;
                last = tuck;
            }
            System.out.println("Pose tuck " + m + ": before=" + pre + ", first=" + first + ", gap=" + between
                    + ", second=" + second
                    + ", largest tick step=" + step + ", recovered=" + recovered);
            if (pre > 0.01f || first < 0.07f || step > 0.07f || abs(recovered) > 0.01f)
                fail("Tuck profile broke during " + m);
            assertFalse(m == Move.LANCE && (second < 0.07f || between > min(first, second) * 0.55f),
                    "Twin bite tuck is not two distinct pulses");
        }
    }

    @Test
    void testBodyProfile() {
        // Mesh radii in artist units. Check shape separately from world scale.
        float scale = .164f * ITEM_SCALE / 16;
        int fore = Flight.attach[7], hind = Flight.attach[11];
        if (LINKS != 88 || PARTS != 117 || SIZE != 1.85f || fore != 17 || hind != 47)
            fail("Unexpected rig or leg anchors " + fore + "/" + hind);
        for (int i = 7; i < 23; i++)
            if (Flight.attach[i] != (((i - 7) / 4) % 2 == 0 ? fore : hind))
                fail("Limb child detached at part " + i);
        float neck = BODY_RAD[8] / scale, shoulder = BODY_RAD[fore] / scale;
        float chest = BODY_RAD[19] / scale, waist = BODY_RAD[35] / scale;
        float hip = BODY_RAD[hind] / scale;
        float root = BODY_RAD[59] / scale, midTail = BODY_RAD[67] / scale,
                tail = BODY_RAD[75] / scale;
        float head = .92f;
        if (!(abs(HEAD_SIZE / SIZE - head) < .0001f
                && abs(CROWN_HEIGHT / HEAD_SIZE - 1.35f * 1.10f) < .0001f
                && abs(neck - 8.14f) < .02f && abs(shoulder - 9.436f) < .02f
                && abs(chest - 9.56f) < .02f && abs(waist - 8.12f) < .02f
                && abs(hip - 8.74f) < .02f && abs(root - 8.022f) < .02f
                && abs(midTail - 7.002f) < .02f && abs(tail - 5.834f) < .02f
                && abs(BODY_RAD[84] / scale - 4.648f) < .02f
                && (midTail - tail) / 8 > (hip - midTail) / (67 - hind)
                && abs(Flight.arc[LINKS - 1] - 46.19f) < .02f))
            fail("Unexpected body profile " + neck + "/" + shoulder + "/" + chest + "/" + waist
                    + "/" + hip + "/" + root + "/" + midTail + "/" + tail);
        // The head and last three fan links have separate collision radii.
        for (int i = 2; i < LINKS - 3; i++) {
            float change = (BODY_RAD[i] - BODY_RAD[i - 1]) / scale;
            boolean rising = (i > 8 && i <= 19) || (i > 35 && i <= hind);
            if (abs(change) > .22f || (rising ? change <= 0 : change >= 0))
                fail("Discontinuous or reversed taper at ring " + i + ": " + change);
        }
        // All 16 hitboxes must follow the exported sections. The body
        // reference radii are the original contour at the PartSpec links.
        float[] reference = { 9.392975f, 9.873804f, 9.959596f, 9.202020f, 9.518817f, 9.631413f, 9.129299f,
                8.501049f, 7.766783f, 7.058674f, 6.365492f, 5.608268f, 4.836448f, 4.053620f };
        float[] widths = { 2.45f, 2.95f, 2.40f, 2.55f, 2.80f, 2.60f, 2.60f, 2.55f,
                2.45f, 2.35f, 2.45f, 2.25f, 2.20f, 2.15f, 2.10f, 2.05f };
        for (int i = 0; i < widths.length; i++) {
            Flight.PartSpec part = PART_SPECS[i];
            float ratio = i < 2 ? head : BODY_RAD[part.link()] / (scale * reference[i - 2]);
            if (abs(part.width() - widths[i] * ratio) > .0001f)
                fail("Hitbox does not follow mesh at slot " + i);
        }
        System.out.println("Body profile: chest radius=" + chest * scale + " tail radius=" + tail * scale + " arc="
                + Flight.arc[87]);
    }

    @Test
    void testHitboxAndSelfPhysics() {
        if (PART_COUNT != 16 || PART_COUNT < 8)
            fail("Expected 16 dragon parts, got " + PART_COUNT);
        if (!PART_SPECS[0].weakpoint() || !PART_SPECS[1].weakpoint()
                || PART_SPECS[0].damageScale() != 1.0f || PART_SPECS[1].damageScale() != 1.0f) {
            fail("Head weakpoints misconfigured");
        }
        Flight straight = new Flight();
        Vec3 sPos = Vec3.ZERO;
        for (int i = 0; i < 60; i++) {
            sPos = sPos.add(0, 0, 0.40);
            straight.stepServerOnly(sPos, 0f, i, 0, -500, null, 0, 0f, null);
        }
        double maxGap = 0;
        for (int k = 1; k < PART_COUNT; k++) {
            Vec3 a = straight.partCenter(sPos, k - 1), b = straight.partCenter(sPos, k);
            double d = a.distanceTo(b);
            double gap = d - (PART_SPECS[k - 1].width() + PART_SPECS[k].width()) * 0.5;
            maxGap = max(maxGap, gap);
        }
        if (maxGap > 1.25)
            fail("Blind hitbox gap along spine: " + maxGap);

        var terrain = HILLS;
        Flight client = new Flight(), server = new Flight();
        float maxSpacingErr = 0, maxFloorPen = 0, maxWallPen = 0, maxSelfRatio = 0;
        double sumAlignErr = 0;
        int alignCount = 0;
        for (int i = 0; i < 180; i++) {
            double t = i * 0.028;
            double hx = 14.5 * sin(t), hz = 8.5 * sin(2.0 * t);
            double gy = terrain.smoothGroundY(hx, hz, 68.0);
            double clear = 3.4 + 2.2 * sin(t * 1.5);
            Vec3 head = new Vec3(hx, gy + clear - RENDER_Y_OFFSET, hz);
            float yaw = (float) toDegrees(atan2(-14.5 * 0.028 * cos(t), 17.0 * 0.028 * cos(2.0 * t)));
            client.advanceClient(head, yaw, i, 0, -500, terrain, 0, yaw, null);
            server.stepServerOnly(head, yaw, i, 0, -500, terrain, 0, yaw, null);
            var bounds = server.worldBounds();
            for (int k = 1; k < LINKS; k++) {
                Vector3f v = server.vertebra(k);
                maxSpacingErr = max(maxSpacingErr,
                        abs(v.distance(server.vertebra(k - 1)) - Flight.length[k]));
                double wx = head.x + v.x, wy = head.y + RENDER_Y_OFFSET + v.y, wz = head.z + v.z;
                float r = WORLD_RAD[k];
                maxFloorPen = max(maxFloorPen, (float) (terrain.smoothGroundY(wx, wz, wy) - (wy - r)));
                maxWallPen = max(maxWallPen, (float) ((wx + r) - 18.0));
            }
            if (i >= 12)
                maxSelfRatio = max(maxSelfRatio, selfOverlap(server));
            for (int p = 0; p < PART_COUNT; p++) {
                Vec3 sc = server.partCenter(head, p);
                if (!bounds.contains(sc))
                    fail("Server part " + p + " outside worldBounds");
                if (i >= 30) {
                    Vec3 cc = client.partCenter(client.solvedOrigin(), p);
                    sumAlignErr += sc.distanceTo(cc);
                    alignCount++;
                }
            }
        }
        double meanAlignErr = sumAlignErr / max(1, alignCount);
        if (maxSpacingErr > 0.0005f || maxFloorPen > 0.04f || maxWallPen > 0.04f || maxSelfRatio > 0.08f) {
            fail("Server self-physics invalid: err=" + maxSpacingErr + " floor=" + maxFloorPen
                    + " wall=" + maxWallPen + " self=" + maxSelfRatio);
        }
        if (meanAlignErr >= 1.4)
            fail("Server/client hitbox drift too large: " + meanAlignErr);

        System.out.println("Hitbox+SelfPhysics: parts=" + PART_COUNT + ", maxGap=" + maxGap
                + ", serverSelfPen=" + maxSelfRatio + ", alignErr=" + meanAlignErr);
    }

    /** Verifies windup-only astrolabe halo alpha, directional facing policy, and head focus isolation. */
    @Test
    void testHaloAndFacingPolicy() {
        assertFalse(FrostArt.windupHaloAlpha(null, -10, 1, false) != 0.0, "Halo should be invisible outside moves");
        for (var move : Move.values()) {
            if (move == Move.ECLIPSE)
                continue;
            if (move == Move.CYCLONE || move == Move.REBOUND) {
                assertFalse(FrostFloor.visible(move, -1), "Air-only threat on ground");
                continue;
            }
            int lead = move.lead;
            if (FrostFloor.visible(move, -lead - .1) || !FrostFloor.visible(move, -lead)
                    || FrostFloor.visible(move, move.duration()))
                fail("Ground telegraph outside " + move + " window");
        }
        assertFalse(FrostFloor.visible(Move.STAR, 5) || !FrostFloor.visible(Move.STAR, 8)
                || Presentation.nextBloom(Move.PETAL, 3.99) || !Presentation.nextBloom(Move.PETAL, 4)
                || Presentation.thunderBeat(1) != -14 || Presentation.thunderBeat(16) != -14
                || Presentation.thunderBeat(30) != 0 || !FrostFloor.visible(Move.WAVE, 43),
                "Follow-up telegraph out of phase");
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 6; i++) {
                double a = Battle.ray(i, pass == 1);
                double x = sin(a), z = cos(a);
                assertFalse(FrostFloor.starInk(x * 10, z * 10, pass == 1, .5) != 2
                        || FrostFloor.starInk(x * 10 + .8 * z, z * 10 - .8 * x, pass == 1, .5) != 1
                        || FrostFloor.starInk(x * 10, z * 10, pass == 0, .5) != 0,
                        "Ray, edge and gap must differ");
            }
        }
        int wind = Move.HAIL.windup(3, true);
        assertFalse(hailBeat(2) != 1 || hailBeat(Battle.HAIL_REPEAT + 1) != 1
                || hailBeat(Battle.HAIL_REPEAT - 4) != 0, "Hail pose out of sync with impact");
        assertFalse(FrostArt.hailImpactAge(3, 1) != 3 || FrostArt.hailImpactAge(Battle.HAIL_LOCK, 2) >= 0
                || FrostArt.hailImpactAge(Battle.HAIL_REPEAT, 3) != 0, "Old impact followed the new marks");
        if (FrostArt.windupHaloAlpha(Move.HAIL, -wind, 3, true) != 0
                || FrostArt.hailHeight(-wind, 3, true) != FrostArt.hailHeight(1, 3, true)
                || FrostArt.hailHeight(6, 3, true) <= FrostArt.hailHeight(11, 3, true)
                || FrostArt.hailHeight(0, 3, true) != FrostArt.hailHeight(Battle.HAIL_REPEAT, 3, true)
                || FrostArt.hailPulse(Battle.HAIL_REPEAT) != 0 || !Move.HAIL.pulse(Battle.HAIL_REPEAT))
            fail("Hail telegraph must descend for both strikes");
        assertFalse(FrostArt.hailHeight(-14, 1, false) != FrostArt.hailHeight(-11, 1, false)
                || FrostArt.hailHeight(0, 1, false) != 0 || FrostArt.hailHeight(Battle.HAIL_REPEAT, 3, true) != 0
                || FrostArt.hailBurst(-.01) != 0 || FrostArt.hailBurst(10) != 0
                || FrostArt.hailBurst(3) < .9 || FrostArt.hailPulse(3) >= 0,
                "Hail must assemble, land, and fracture into the next warning");
        double windupAlpha = FrostArt.windupHaloAlpha(Move.FROST, -12, 1, false);
        if (windupAlpha <= 0.75)
            fail("Halo should shine during windup: " + windupAlpha);
        assertFalse(FrostArt.windupHaloAlpha(Move.FROST, 6, 1, false) != 0.0,
                "Halo should fade out shortly after windup ends");

        for (Move m : Move.values()) {
            boolean expected = m == Move.FROST || m == Move.DASH || m == Move.LANCE
                    || m == Move.TAIL;
            if (Battle.needsFacing(m) != expected)
                fail("Wrong needsFacing(" + m + ")=" + Battle.needsFacing(m));
        }

        // Non-directional cast (HAIL) with aimYaw=90 while flying along yaw=0 must not yank head sideways
        Flight nonDir = new Flight(), dirCast = new Flight();
        Vec3 pos = new Vec3(0, 80, 0);
        for (int i = 0; i < 66; i++) {
            pos = pos.add(0, 0, 0.35);
            int castId = i >= 35 ? Move.HAIL.id : 0;
            int clk = i >= 35 ? i - 55 : -500;
            nonDir.advanceClient(pos, 0f, i, castId, clk, null, 0, 90f, null);
            int dirId = i >= 35 ? Move.DASH.id : 0;
            dirCast.advanceClient(pos, 0f, i, dirId, clk, null, 0, 30f, null);
        }
        Vector3f nonDirFwd = nonDir.headForward();
        Vector3f dirFwd = dirCast.headForward();
        if (abs(nonDirFwd.x) >= 0.15f)
            fail("Non-directional cast cranked head sideways: " + nonDirFwd);
        if (dirFwd.x >= -0.15f)
            fail("Directional cast failed to aim toward +30deg: " + dirFwd);
        var pose = dirCast.interpolateClient(pos, 1).pose();
        Vector3f sf = Flight.skullForward(pose), su = Flight.skullUp(pose);
        if (!sf.isFinite() || !su.isFinite() || abs(sf.length() - 1f) > 1e-3f
                || abs(su.length() - 1f) > 1e-3f)
            fail("Invalid skull basis vectors: " + sf + " / " + su);
        System.out
                .println("Halo+Facing: windupAlpha=" + windupAlpha + ", nonDirX=" + nonDirFwd.x + ", dirX=" + dirFwd.x);
    }

    /** Verifies post-aggro sovereign combat posture: instant eye opening, tangential predatory gaze, faster swim cadence, martial snarl, and full kinematic safety. */
    @Test
    void testCombatPresenceAndPosture() {
        Flight calm = new Flight(), battle = new Flight();
        Vec3 center = new Vec3(0, 76, 0);
        // Phase 1 tangential orbit: dragon circles around a target at `center` while flying sideways
        float calmDotSum = 0f, battleDotSum = 0f;
        float calmSwim = 0f, battleSwim = 0f;
        for (int i = 0; i < 80; i++) {
            double ang = i * 0.065;
            Vec3 pos = new Vec3(center.x + 12.0 * cos(ang), 80.0, center.z + 12.0 * sin(ang));
            double dx = -sin(ang), dz = cos(ang);
            float yaw = (float) toDegrees(atan2(-dx, dz));
            Vec3 foeEye = center.add(0, 1.62, 0);
            calm.expression(1, false, false, false);
            battle.expression(1, false, true, false);
            calm.advanceClient(pos, yaw, i, 0, -500, null, 0, yaw, foeEye);
            battle.advanceClient(pos, yaw, i, 0, -500, null, 0, yaw, foeEye);
            if (i >= 45) {
                Vector3f toFoe = new Vector3f((float) (foeEye.x - pos.x),
                        (float) (foeEye.y - (pos.y + RENDER_Y_OFFSET)), (float) (foeEye.z - pos.z)).normalize();
                calmDotSum += calm.headForward().dot(toFoe);
                battleDotSum += battle.headForward().dot(toFoe);
                calmSwim += calm.lastSwimSpeedMul();
                battleSwim += battle.lastSwimSpeedMul();
            }
        }
        if (calm.lid(1) < 0.90f || battle.lid(1) > 0.02f)
            fail("Engaged dragon failed to open eyes in P1: calm=" + calm.lid(1) + " battle="
                    + battle.lid(1));
        if (battle.combatLevel() < 0.95f || calm.combatLevel() > 0.01f)
            fail("Combat spring mismatch: battle=" + battle.combatLevel() + " calm="
                    + calm.combatLevel());
        if (battleDotSum <= calmDotSum + 1.5f)
            fail("Engaged tangential gaze too weak: calm=" + calmDotSum + " battle="
                    + battleDotSum);
        if (battleSwim <= calmSwim * 1.05f)
            fail("Engaged combat swim cadence did not intensify: calm=" + calmSwim + " battle="
                    + battleSwim);

        // Engaged Phase 3 Ascended combat casts: martial jaw snarl + zero self-clipping / socket drift / twitch spam
        Flight asc = new Flight();
        asc.expression(3, false, true, true);
        Vec3 pos = new Vec3(0, 82, 0);
        int tick = 0;
        float maxWindupSnarl = 0f, maxSpacingErr = 0f, maxSelfRatio = 0f, minSocketCos = 1f, maxMidAccel = 0f;
        float minCombatSpineCos = 1f;
        Vector3f prevMid = null, prev2Mid = null;
        for (Move m : new Move[] { Move.THUNDER, Move.STAR, Move.DASH,
                Move.WAVE, Move.FROST, Move.ECLIPSE }) {
            for (int c = -m.wind; c <= m.duration() + 6; c++) {
                pos = pos.add(0.24 * sin(tick * 0.05), 0.08 * cos(tick * 0.07), 0.34);
                asc.hurtTime((tick % 3) == 0 ? 10 : 8); // Rapid hit spam must not cause violent spine twitching
                asc.advanceClient(pos, (float) (20 * sin(tick * 0.04)), tick++, m.id, c, null, 0, 0f,
                        pos.add(4, -6, 8));
                if (c >= -10 && c <= -3)
                    maxWindupSnarl = max(maxWindupSnarl, asc.jawOpen());
                for (int k = 1; k < LINKS; k++)
                    maxSpacingErr = max(maxSpacingErr,
                            abs(asc.vertebra(k).distance(asc.vertebra(k - 1)) - Flight.length[k]));
                Vector3f midWorld = asc.vertebra(40).add((float) pos.x, (float) pos.y, (float) pos.z);
                if (prevMid != null && prev2Mid != null && tick > 25) {
                    float ax = midWorld.x - 2f * prevMid.x + prev2Mid.x;
                    float ay = midWorld.y - 2f * prevMid.y + prev2Mid.y;
                    float az = midWorld.z - 2f * prevMid.z + prev2Mid.z;
                    maxMidAccel = max(maxMidAccel, (float) sqrt(ax * ax + ay * ay + az * az));
                }
                prev2Mid = prevMid;
                prevMid = midWorld;
                if (tick > 15) {
                    Vector3f d01 = new Vector3f(asc.vertebra(1)).sub(asc.vertebra(0)).normalize();
                    minSocketCos = min(minSocketCos, asc.neckExit().dot(d01));
                    for (int k = 1; k < LINKS - 1; k++) {
                        Vector3f da = new Vector3f(asc.vertebra(k)).sub(asc.vertebra(k - 1)).normalize();
                        Vector3f db = new Vector3f(asc.vertebra(k + 1)).sub(asc.vertebra(k)).normalize();
                        minCombatSpineCos = min(minCombatSpineCos, da.dot(db));
                    }
                    maxSelfRatio = max(maxSelfRatio, selfOverlap(asc));
                }
            }
        }
        if (maxWindupSnarl < 0.08f)
            fail("Engaged combat windup snarl missing: " + maxWindupSnarl);
        if (maxSpacingErr > 0.0001f || maxSelfRatio > 0.08f || minSocketCos < 0.88f || maxMidAccel > 0.50f
                || minCombatSpineCos < 0.86f)
            fail("Engaged combat kinematics invalid: err=" + maxSpacingErr + " self="
                    + maxSelfRatio + " cos=" + minSocketCos + " spineCos=" + minCombatSpineCos
                    + " midAccel=" + maxMidAccel);
        System.out.println("CombatPresence: lid=" + battle.lid(1) + ", gazeGain=" + (battleDotSum - calmDotSum)
                + ", snarl=" + maxWindupSnarl + ", minSocketCos=" + minSocketCos
                + ", minSpineCos=" + minCombatSpineCos + ", midAccel=" + maxMidAccel
                + ", selfPen=" + maxSelfRatio);
    }

    /** Head leads, body follows: hit flinches and gaze switches start at the skull and propagate back with delay. */
    @Test
    void testBodyFollowsHead() {
        // A. Hit spam on a straight engaged glide must not shudder the shoulders.
        Flight hit = new Flight();
        hit.expression(3, false, true, true);
        Vec3 pos = new Vec3(0, 96, 0);
        Vector3f[] prev = null, prev2 = null;
        float calmAccel = 0f, hitAccel = 0f;
        for (int t = 0; t < 160; t++) {
            pos = pos.add(0, 0, 0.40);
            if (t >= 60)
                hit.hurtTime((t % 3) == 0 ? 10 : 8);
            hit.advanceClient(pos, 0f, t, 0, -500, null, 0, 0f, pos.add(0, -8, 14));
            Vector3f[] cur = new Vector3f[21];
            for (int k = 6; k <= 20; k++)
                cur[k] = hit.vertebra(k).add((float) pos.x, (float) pos.y, (float) pos.z);
            if (prev != null && prev2 != null) {
                for (int k = 6; k <= 20; k++) {
                    float ax = cur[k].x - 2f * prev[k].x + prev2[k].x;
                    float ay = cur[k].y - 2f * prev[k].y + prev2[k].y;
                    float az = cur[k].z - 2f * prev[k].z + prev2[k].z;
                    float acc = (float) sqrt(ax * ax + ay * ay + az * az);
                    if (t >= 30 && t <= 58)
                        calmAccel = max(calmAccel, acc);
                    else if (t >= 63)
                        hitAccel = max(hitAccel, acc);
                }
            }
            prev2 = prev;
            prev = cur;
        }

        // B. Gaze switches: the skull turns first, the neck follows later and by less.
        Flight gaze = new Flight();
        gaze.expression(3, false, true, true);
        pos = new Vec3(0, 96, 0);
        float[] headYaw = new float[240], neckYaw = new float[240], upperNeckYaw = new float[240];
        for (int t = 0; t < 240; t++) {
            pos = pos.add(0, 0, 0.40);
            boolean right = t >= 40 && ((t - 40) / 30) % 2 == 0;
            Vec3 eye = pos.add(right ? 12 : -12, -6, 10);
            gaze.advanceClient(pos, 0f, t, 0, -500, null, 0, 0f, eye);
            Vector3f sf = Flight.skullForward(gaze.interpolateClient(pos, 1f).pose());
            headYaw[t] = (float) toDegrees(atan2(-sf.x, sf.z));
            Vector3f nk = gaze.vertebra(4).sub(gaze.vertebra(12));
            neckYaw[t] = (float) toDegrees(atan2(-nk.x, nk.z));
            Vector3f unk = gaze.vertebra(0).sub(gaze.vertebra(6));
            upperNeckYaw[t] = (float) toDegrees(atan2(-unk.x, unk.z));
        }
        float lagSum = 0f;
        int windows = 0;
        for (int n = 1; n <= 5; n++) {
            int start = 40 + 30 * n, end = min(240, 70 + 30 * n);
            int tHead = start, tNeck = start;
            float bestHead = -1f, bestNeck = -1f;
            for (int t = max(1, start); t < end; t++) {
                float dh = abs(headYaw[t] - headYaw[t - 1]), dn = abs(neckYaw[t] - neckYaw[t - 1]);
                if (dh > bestHead) {
                    bestHead = dh;
                    tHead = t;
                }
                if (dn > bestNeck) {
                    bestNeck = dn;
                    tNeck = t;
                }
            }
            lagSum += tNeck - tHead;
            windows++;
        }
        float meanLag = lagSum / max(1, windows);
        float hMin = Float.MAX_VALUE, hMax = -Float.MAX_VALUE, nMin = Float.MAX_VALUE, nMax = -Float.MAX_VALUE;
        float uMin = Float.MAX_VALUE, uMax = -Float.MAX_VALUE;
        for (int t = 70; t < 240; t++) {
            hMin = min(hMin, headYaw[t]);
            hMax = max(hMax, headYaw[t]);
            nMin = min(nMin, neckYaw[t]);
            nMax = max(nMax, neckYaw[t]);
            uMin = min(uMin, upperNeckYaw[t]);
            uMax = max(uMax, upperNeckYaw[t]);
        }
        float headSwing = hMax - hMin, neckSwing = nMax - nMin, upperNeckSwing = uMax - uMin;
        float ratio = neckSwing / max(1e-4f, headSwing);
        float upperRatio = upperNeckSwing / max(1e-4f, headSwing);
        System.out.println("BodyFollowsHead: calmAccel=" + calmAccel + ", hitAccel=" + hitAccel + ", meanLag="
                + meanLag + ", headSwing=" + headSwing + ", neckSwing=" + neckSwing + ", ratio=" + ratio
                + ", upperNeckSwing=" + upperNeckSwing + ", upperRatio=" + upperRatio);
        if (hitAccel > 1.6f * calmAccel + 0.01f || meanLag < 1.0f || ratio < 0.15f || ratio > 0.85f
                || upperRatio < 0.25f || upperRatio > 0.95f)
            fail("Body does not follow head smoothly: calmAccel=" + calmAccel + ", hitAccel="
                    + hitAccel + ", meanLag=" + meanLag + ", headSwing=" + headSwing + ", neckSwing=" + neckSwing
                    + ", ratio=" + ratio + ", upperNeckSwing=" + upperNeckSwing + ", upperRatio=" + upperRatio);
    }

    /** Verifies pooled 60Hz compose & client interpolation throughput without snapshot aliasing. */
    @Test
    void testClientRenderThroughput() {
        Flight rig = new Flight();
        rig.expression(3, false, true, true);
        Vec3 pos = new Vec3(0, 84, 0);
        // Warmup JIT
        for (int i = 0; i < 120; i++) {
            pos = pos.add(0.28 * cos(i * 0.05), 0.06 * sin(i * 0.07), 0.32 * sin(i * 0.05));
            rig.advanceClient(pos, i * 3.5f, i, Move.TAIL.id, (i % 40) - 20, null, 0, i * 3.5f,
                    pos.add(6, -5, 6));
            rig.interpolateClient(pos, 0.5f);
        }
        var saved = rig.interpolateClient(pos, 0.4f).pose();
        Vector3f savedHead = saved.position(HEAD);
        Quaternionf savedTipRot = saved.rotation(TIP);
        Vector3f savedSilk = new Vector3f();
        saved.bend(5, 4, savedSilk);
        assertFalse(!savedSilk.isFinite() || savedSilk.lengthSquared() == 0,
                "Expected a moving whisker in the saved frame");
        var corpse = RenderPose.decode(saved.encode(), saved.scale());
        assertFalse(corpse == null || corpse.hasSilk()
                || java.util.Base64.getDecoder().decode(saved.encode()).length != PARTS * 7 * Float.BYTES,
                "Client silk must stay out of the corpse format");

        long t0 = System.nanoTime();
        for (int i = 120; i < 620; i++) {
            pos = pos.add(0.28 * cos(i * 0.05), 0.06 * sin(i * 0.07), 0.32 * sin(i * 0.05));
            rig.advanceClient(pos, i * 3.5f, i, Move.ECLIPSE.id, (i % 70) - 20, null, 0, i * 3.5f,
                    pos.add(6, -5, 6));
            var rf = rig.interpolateClient(pos, 0.5f);
            if (!rf.pose().position(TIP).isFinite() || !rf.pose().rotation(HEAD).isFinite())
                fail("Non-finite interpolated client pose at tick " + i);
        }
        double msPerTick = (System.nanoTime() - t0) / 1e6 / 500.0;
        Vector3f retainedSilk = new Vector3f();
        saved.bend(5, 4, retainedSilk);
        assertFalse(!savedSilk.equals(retainedSilk), "Later frames changed a deferred whisker snapshot");
        assertFalse(saved.position(HEAD).distance(savedHead) > 1e-6f
                || abs(saved.rotation(TIP).dot(savedTipRot)) < 0.999999f,
                "Later steps mutated a published RenderFrame");
        System.out.println("ClientRenderThroughput: clientMsPerTick=" + msPerTick);
    }
}
