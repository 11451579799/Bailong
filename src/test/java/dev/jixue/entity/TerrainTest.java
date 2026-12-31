package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.flight.PursuitPath;
import org.junit.jupiter.api.Test;
import static dev.jixue.entity.DragonTerrain.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class TerrainTest {
    @Test
    void strengthAndTerrainEligibility() {
        assertTrue(!strong(false, .72 * .72));
        assertTrue(strong(true, 0));
        assertTrue(strong(false, 1.35 * 1.35));
        assertTrue(eligible(false, false, 1.5f, 6));
        assertTrue(eligible(false, false, .3f, .3f));
        assertTrue(!eligible(true, false, 0, 0));
        assertTrue(!eligible(false, true, 0, 0));
        assertTrue(!eligible(false, false, -1, 0));
        assertTrue(!eligible(false, false, 50, 1200));
        assertTrue(!eligible(false, false, 1, 100));
        assertTrue(firstLayer(4.5, 3, true) == 2);
        assertTrue(firstLayer(-4.5, -3, true) == -3);
        assertTrue(firstLayer(.75, .1, true) == 1);
        assertTrue(firstLayer(.75, .1, false) == 0);
        assertTrue(firstLayer(-.75, -.1, true) == -2);
        assertTrue(firstLayer(-.75, -.1, false) == -1);
        assertTrue(belowSupport(110, 111, false, true));
        assertTrue(!belowSupport(111, 111, false, false));
        assertTrue(belowSupport(109, 111, true, false));
        assertTrue(!belowSupport(110, 111, true, false));
        assertTrue(!belowSupport(109, 111, true, true));
        assertTrue(belowSupport(108, 111, true, true));
        assertTrue(belowSupport(-14, -13, false, false));
        assertTrue(belowSupport(-64, Float.NEGATIVE_INFINITY, true, true));
        assertTrue(terrace(true, true, true, true, true));
        assertTrue(terrace(true, false, true, false, true));
        assertTrue(!terrace(false, true, true, true, true));
        assertTrue(!terrace(true, false, false, true, true));
        assertTrue(!terrace(true, true, true, false, false));
    }

    @Test
    void returnBiteContinuesBankingAcrossYawWrap() {
        for (int hand : new int[] {-1, 1}) {
            float target = 132 * hand;
            for (int swept = 0; swept < 228; swept += 6) {
                float heading = (360 - swept) * hand;
                float aim = PursuitPath.bankYaw(heading, target, hand);
                assertTrue(Math.IEEEremainder(aim - heading, 360) * hand < 0);
            }
            assertTrue(PursuitPath.bankYaw(target, target, hand) == target);
        }
    }

    @Test
    void rushDescendsBeforeTheMarkAndLevelsThroughTheBite() {
        for (double run : new double[] {10, 11, 13}) {
            double height = 4.2;
            for (double gap = run; gap > 0; gap -= 1.8) {
                double vy = PursuitPath.biteVelocity(height, gap, 1.8);
                assertTrue(vy <= 0 && vy >= -1.55);
                height += vy;
                if (gap <= PursuitPath.BITE_LEAD)
                    assertTrue(height < 1.6);
            }
            assertTrue(height >= PursuitPath.BITE_HEIGHT && height < 1.3);
        }
        assertTrue(PursuitPath.biteVelocity(12, 2, 3) == -1.55);
        assertTrue(PursuitPath.biteVelocity(PursuitPath.BITE_HEIGHT, -1, 2) == 0);
        assertTrue(PursuitPath.biteVelocity(.65, 0, 2) > 0);
    }

    @Test
    void supportAndDiveMotion() {
        assertTrue(PursuitPath.support(new double[] { 113, 111, 111, 101, 111 }, Float.NEGATIVE_INFINITY) == 111);
        assertTrue(PursuitPath.support(new double[] { 110, 110, 110, 110, 110 }, 114) == 113);
        assertTrue(PursuitPath.vertical(-3.65, .68, .38, true) > -.31);
        assertTrue(PursuitPath.vertical(-2, -1, 2, false) == .85);
        assertTrue(PursuitPath.vertical(-2, 18, 2, false) == -2);
        assertTrue(PursuitPath.vertical(1, 1, 3, false) == 1);
        for (double lateral : new double[] { -12, 0, 12 }) {
            var delta = new net.minecraft.world.phys.Vec3(lateral, -34, 7);
            for (int t = 14; t >= 0; t--) {
                var step = PursuitPath.diveStep(new net.minecraft.world.phys.Vec3(.35, -2.2, -.2), delta, t, 3.65);
                assertTrue(step.length() <= 3.651);
                delta = delta.subtract(step);
            }
            assertTrue(delta.length() < .01);
        }
        assertTrue(PursuitPath.diveStep(net.minecraft.world.phys.Vec3.ZERO,
                new net.minecraft.world.phys.Vec3(0, -20, 0), 0, 3.65).length() < 3.66);
        // A short claw windup after circling high must hit on the first wave,
        // even with the lateral drift measured at the end of the bank.
        var claw = new net.minecraft.world.phys.Vec3(-.8, -18.8, 5.7);
        for (int t = 9; t >= 0; t--) {
            var step = PursuitPath.diveStep(new net.minecraft.world.phys.Vec3(-.18, -1.35, .45), claw, t, 2.95);
            assertTrue(step.length() <= 2.951);
            claw = claw.subtract(step);
        }
        assertTrue(claw.length() < .01);
    }

    @Test
    void fractureCoverageAndEditBudget() {
        assertTrue(fractureRadius(-1) == -1);
        int nextRadius = 0;
        var cells = new java.util.HashSet<Integer>();
        for (int tick = 0; tick < 20; tick++) {
            int r = fractureRadius(tick);
            if (r == -1)
                continue;
            assertTrue(r == nextRadius++ && r == (int) Battle.wave(tick));
            if (r < 3)
                continue;
            for (int ray = 0; ray < 6; ray++) {
                int x = fractureX(ray, r), z = fractureZ(ray, r), opposite = (ray + 3) % 6;
                assertTrue(x == -fractureX(opposite, r) && z == -fractureZ(opposite, r));
                assertTrue(x * x + z * z > 5 && x * x + z * z <= 81 && cells.add(32 * x + z));
            }
        }
        assertTrue(nextRadius == 10 && cells.size() == 42);
        int blocks = 0;
        for (int ray = 0; ray < 6; ray += 2)
            for (int side = -2; side <= 2; side++)
                for (int r = 6; r <= 9; r++) {
                    int x = ridgeX(ray, r, side), z = ridgeZ(ray, r, side), h = ridgeHeight(r, side);
                    if (side == 0 || h == 0)
                        continue;
                    assertTrue(x * x + z * z <= 100 && cells.add(32 * x + z));
                    assertTrue(h >= 1 && h <= 3 && (r != 6 || h == 1));
                    blocks += h;
                }
        assertTrue(blocks == 42 && cells.size() == 72);
        assertTrue(ridgeSite(1, -1, 8) && ridgeSite(-4, -1, -8));
        assertTrue(!ridgeSite(0, -1, 8) && !ridgeSite(6, -1, 0));
        assertTrue(ridgeSite(1, -2, 8) && ridgeSite(-3, -3, 7) && !ridgeSite(1, -4, 8));
        assertTrue(!ridgeSite(0, -3, 7) && !ridgeSite(1, 0, 8) && !ridgeSite(10, -1, 11));
        Budget b = new Budget();
        b.begin(4);
        b.edits = MAX_EDITS - 1;
        assertTrue(b.available());
        b.edits++;
        b.begin(4);
        assertTrue(!b.available());
        b.begin(5);
        assertTrue(b.available() && b.edits == 0);
        b.probes = MAX_PROBES;
        assertTrue(!b.available());
        b.begin(6);
        b.spent = MAX_NANOS;
        assertTrue(!b.available());
    }
}
