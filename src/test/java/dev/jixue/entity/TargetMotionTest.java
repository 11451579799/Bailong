package dev.jixue.entity;

import dev.jixue.combat.Battle;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class TargetMotionTest {
    @Test
    void searchClipsOnlyHorizontalExtent() {
        var body = new AABB(39, 50, -51, 41, 54, -49);
        var box = TargetMotion.searchBox(body, Vec3.ZERO);
        assertTrue(box.equals(new AABB(-49, -38, -64, 64, 142, 39)));
        assertTrue(TargetMotion.searchBox(body, new Vec3(193, 0, 0)) == null);
    }

    @Test
    void tracksTheArenaEvenWhileTheHeadCrossesThePlayer() {
        var motion = new TargetMotion();
        var home = new Vec3(5, 90, 13);
        Vec3 pos = home;
        for (int tick = 0; tick <= 96; tick += 4) {
            pos = home.add(13 * Math.cos(.023 * tick), -11, 13 * Math.sin(.023 * tick));
            motion.observe(pos, new Vec3(1, 0, tick % 8 == 0 ? 8 : -8), home, false, tick);
            assertTrue(motion.sustainedOrbit() == (tick >= 88));
        }
        Vec3 mark = motion.leadArc(pos, pos, 17);
        assertTrue(mark.distanceTo(pos) <= 5.51 && mark.y == pos.y);
        assertTrue(mark.subtract(home).horizontalDistance() < 13);
        Vec3 side = motion.hailOffset(mark, pos, false), back = motion.hailOffset(mark, pos, true);
        assertTrue(Math.abs(side.dot(back)) < .01 && side.length() > 3.7 && back.length() > 3.7);
        assertTrue(side.dot(mark.subtract(home)) < 0 && motion.angularVelocity() > 0);
        motion.observe(home.add(13 * Math.cos(.023 * 92), -11, 13 * Math.sin(.023 * 92)),
                new Vec3(0, 0, 8), home, false, 100);
        assertTrue(!motion.sustainedOrbit());
        motion.observe(pos, pos, home, true, 104);
        assertTrue(!motion.circling() && motion.leadArc(pos, home, 18).equals(pos));
    }

    @Test
    void onlyTheAnnouncedCutoffReachesTheUnchangedRoute() {
        for (int hand : new int[]{-1, 1}) {
            var motion = new TargetMotion();
            double omega = .022 * hand;
            Vec3 runner = new Vec3(12, 0, 0);
            for (int tick = -100; tick <= 0; tick += 4) {
                Vec3 pos = runner.yRot((float) (tick * omega));
                motion.observe(pos, pos, Vec3.ZERO, false, tick);
            }
            assertTrue(motion.sustainedOrbit());
            Vec3 ordinary = motion.leadArc(runner, Vec3.ZERO, 12);
            // Turning and crossing the court can lengthen the tell before it is shown.
            for (int wind : new int[]{23, 26, 33, 39, 54}) {
                float angle = (float) ((wind + Battle.DASH_WAKE) * omega);
                Vec3 actual = runner.yRot(angle);
                Vec3 aim = motion.intercept(runner, wind);
                assertTrue(ordinary.distanceTo(runner) < 5.51 && ordinary.distanceTo(actual) > 2.2);
                assertTrue(aim.distanceTo(actual) < 1.15, "wind=" + wind);
                assertTrue(aim.distanceTo(runner) <= (wind <= 26 ? 10.5 : 16));
                assertTrue(aim.distanceTo(runner.yRot(-angle)) > 8);
            }
        }
    }

    @Test
    void straightStrafePausesAndTeleportsDoNotTriggerAChase() {
        var motion = new TargetMotion();
        for (int tick = 0; tick <= 240; tick += 4) {
            Vec3 pos = new Vec3((tick - 100) * .21, 0, 30);
            motion.observe(pos, pos, Vec3.ZERO, false, tick);
            assertTrue(!motion.sustainedOrbit());
        }
        motion.observe(new Vec3(8, 0, 3), Vec3.ZERO, Vec3.ZERO, false, 244);
        assertTrue(!motion.sustainedOrbit());
        motion.invalidate();
        assertTrue(!motion.circling() && motion.drift().lengthSqr() == 0);
    }

    @Test
    void leadArcFollowsOrbitAndCutsInside() {
        var motion = new TargetMotion();
        Vec3 center = Vec3.ZERO;
        double radius = 14.0, omega = 0.025;
        Vec3 lastPos = null;
        for (int step = 0; step <= 8; step++) {
            int tick = step * 4;
            double angle = step * 4 * omega;
            Vec3 pos = new Vec3(Math.sin(angle) * radius, 64, Math.cos(angle) * radius);
            motion.observe(pos, pos.subtract(center).horizontal(), false, tick);
            lastPos = pos;
        }
        assertTrue(motion.circling() && Math.abs(motion.angularVelocity()) > 0.015);
        Vec3 linear = lastPos.add(motion.lead(8));
        Vec3 arc = motion.leadArc(lastPos, center, 8);
        assertTrue(arc.horizontalDistance() < radius, "Arc lead should cut inside the circle");
        assertTrue(arc.horizontalDistance() < linear.horizontalDistance(),
                "Arc lead must stay closer to center than tangent extrapolation");
        assertTrue(arc.subtract(lastPos).horizontalDistance() <= 5.51);
    }
}
