package dev.jixue.entity;

import dev.jixue.world.CloudseaSanctum;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LandingTest {
    private static final Vec3 CENTER = new Vec3(.5, 111, 22.5);
    private static final Vec3 NORTH = CENTER.add(0, 0, -7);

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
