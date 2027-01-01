package dev.jixue.entity;

import dev.jixue.combat.AttackCycle;
import dev.jixue.flight.Flight;
import dev.jixue.flight.PursuitPath;
import dev.jixue.world.CloudseaSanctum;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LandingTest {
    private static final Vec3 CENTER = new Vec3(.5, 111, 22.5);
    private static final Vec3 NORTH = CENTER.add(0, 0, -7);

    @Test
    void aDistantHailBreakClearsTheMoonGateBeforeDescending() {
        for (double height : new double[]{11, 13, 15.5, 16}) {
            checkGate(height, Flight.STANDARD, new Vec3(2, .52, -3.464));
            checkGate(height, Flight.ASCENDED, new Vec3(3.464, .52, -2));
        }
    }

    private static void checkGate(double height, float scale, Vec3 goal) {
        // Trace relative to the altar at the interrupted hail. The broken
        // bronze lintel obstructs the full head, not just its centre line.
        Vec3 pos = new Vec3(-4.4, height, -26.13);
        Vec3 step = new Vec3(.54, -.23, -.16);
        double radius = 1.95 * Flight.SIZE * scale / 2;
        var lintel = new AABB(-2.5, 7, -9.5, 1.5, 10, -6.5);
        var blocks = List.of(Shapes.create(lintel));
        boolean braked = false;
        for (int tick = 0; tick < AttackCycle.MAX_FALL_TICKS && pos.y > goal.y + .45; ++tick) {
            step = PursuitPath.fallStep(step, goal.subtract(pos), true);
            var box = new AABB(-radius, 0, -radius, radius, 2.25 * Flight.SIZE * scale, radius).move(pos);
            var path = DragonSteering.descentPath(box, step, goal.subtract(pos));
            double dy = path == null ? step.y : Shapes.collide(Direction.Axis.Y, path, blocks, step.y);
            braked |= dy > step.y;
            assertTrue(dy <= 0);
            step = step.with(Direction.Axis.Y, dy);
            assertFalse(box.move(step).intersects(lintel), "gate hit from " + height + " at scale " + scale);
            pos = pos.add(step);
        }
        assertTrue(braked && pos.y <= goal.y + .45 && pos.distanceTo(goal) < 1, "stranded at " + pos);
    }

    @Test
    void theWardRequiresACrosshairHitInsideMeleeReach() {
        var head = new AABB(-1, -1, 2.95, 1, 1, 6);
        assertEquals(new Vec3(0, 0, 2.95), DragonDamage.contact(head, Vec3.ZERO, new Vec3(0, 0, 3)));
        assertNull(DragonDamage.contact(head, Vec3.ZERO, new Vec3(0, 0, 2.9)));
        assertNull(DragonDamage.contact(head, Vec3.ZERO, new Vec3(3, 0, 0)));
        Vec3 inside = new Vec3(0, 0, 3);
        assertSame(inside, DragonDamage.contact(head, inside, Vec3.ZERO));
    }

    @Test
    void executionReturnsTowardCourtWithoutSteeringAVoluntaryDrop() {
        Vec3 inward = new Vec3(1, 0, 0);
        Vec3 rim = inward.scale(18);
        assertEquals(-.55, SpineRiding.dismountVelocity(inward, true, Vec3.ZERO).x, 1e-6);
        assertEquals(-.35, SpineRiding.dismountVelocity(inward, false, rim).x, 1e-6);
        for (Vec3 look : new Vec3[] {inward, inward.scale(-1), new Vec3(0, -1, 0)}) {
            Vec3 launch = SpineRiding.dismountVelocity(look, true, rim);
            assertEquals(.9, launch.x, 1e-6);
            assertEquals(.72, launch.y, 1e-6);
        }
    }

    @Test
    void returnFindsLowerCoursesWithoutDroppingTheApproachOrCrowdingTheWinner() {
        Vec3 winner = new Vec3(3.7, 109, 15.57);
        for (int layer : new int[] {-2, -3, -4}) {
            Vec3 target = CourtLanding.RETURN.choose(NORTH, CENTER, winner, 1.85f, (spot, dy) ->
                    dy == layer && CloudseaSanctum.loadBearing((int) Math.floor(spot.x), dy,
                            (int) Math.floor(spot.z) - 22, true));
            assertNotNull(target);
            assertEquals(CENTER.y, target.y);
            assertTrue(target.subtract(CENTER).horizontalDistance() <= 7.21);
            assertTrue(target.subtract(winner).horizontalDistance() >= 6.8);
        }
    }

    @Test
    void preferClearPavementAndRejectUnsupportedLanes() {
        Vec3 target = CourtLanding.RETURN.choose(NORTH, CENTER, CENTER, 1.85f,
                (spot, dy) -> dy == -2 || dy == -1 && spot.x > 4);
        assertNotNull(target);
        assertTrue(target.x > 4);
        assertNull(CourtLanding.RETURN.choose(NORTH, CENTER, CENTER, 1.85f, (spot, dy) -> dy < -4));
    }

    @Test
    void returnUsesSurvivingTilesBetweenBrokenRadialApproaches() {
        Vec3 winner = CENTER.add(4, 0, -2);
        Vec3 clear = CENTER.add(-4, 0, -4);
        Vec3 crowded = CENTER.add(4, 0, -4);
        assertEquals(clear, CourtLanding.RETURN.choose(NORTH, CENTER, winner, 1.55f,
                (spot, dy) -> dy == -1 && (spot.equals(clear) || spot.equals(crowded))));
    }

    @Test
    void combatStillRequiresPavementAndClawReach() {
        for (CourtLanding attack : new CourtLanding[] {CourtLanding.FALL, CourtLanding.CLAW}) {
            assertNull(attack.choose(NORTH, CENTER, CENTER, 1.85f, (spot, dy) -> dy == -3));
            assertEquals(NORTH, attack.choose(NORTH, CENTER, NORTH, 1.85f, (spot, dy) -> dy == -1));
        }
        assertNull(CourtLanding.CLAW.choose(NORTH, CENTER, CENTER.add(30, 0, 0), 1.85f, (spot, dy) -> true));
    }
}
