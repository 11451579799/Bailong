package dev.jixue;

import static dev.jixue.DragonTerrain.*;

final class TerrainTest {
    private static int checks;

    private static void check(boolean ok) {
        if (!ok)
            throw new AssertionError("Terrain case " + (checks + 1));
        checks++;
    }

    static int run() {
        checks = 0;
        check(!strong(false, .72 * .72));
        check(strong(true, 0));
        check(strong(false, 1.35 * 1.35));
        check(eligible(false, false, 1.5f, 6));
        check(eligible(false, false, .3f, .3f));
        check(!eligible(true, false, 0, 0));
        check(!eligible(false, true, 0, 0));
        check(!eligible(false, false, -1, 0));
        check(!eligible(false, false, 50, 1200));
        check(!eligible(false, false, 1, 100));
        check(firstLayer(4.5, 3, true) == 2);
        check(firstLayer(-4.5, -3, true) == -3);
        check(firstLayer(.75, .1, true) == 1);
        check(firstLayer(.75, .1, false) == 0);
        check(firstLayer(-.75, -.1, true) == -2);
        check(firstLayer(-.75, -.1, false) == -1);
        check(belowSupport(110, 111, false, true));
        check(!belowSupport(111, 111, false, false));
        check(belowSupport(109, 111, true, false));
        check(!belowSupport(110, 111, true, false));
        check(!belowSupport(109, 111, true, true));
        check(belowSupport(108, 111, true, true));
        check(belowSupport(-14, -13, false, false));
        check(belowSupport(-64, Float.NEGATIVE_INFINITY, true, true));
        check(terrace(true, true, true, true, true));
        check(terrace(true, false, true, false, true));
        check(!terrace(false, true, true, true, true));
        check(!terrace(true, false, false, true, true));
        check(!terrace(true, true, true, false, false));
        check(PursuitPath.support(new double[] { 113, 111, 111, 101, 111 }, Float.NEGATIVE_INFINITY) == 111);
        check(PursuitPath.support(new double[] { 110, 110, 110, 110, 110 }, 114) == 113);
        check(PursuitPath.vertical(-3.65, .68, .38, true) > -.31);
        check(PursuitPath.vertical(-2, -1, 2, false) == .85);
        check(PursuitPath.vertical(-2, 18, 2, false) == -2);
        check(PursuitPath.vertical(1, 1, 3, false) == 1);
        for (double lateral : new double[] { -12, 0, 12 }) {
            var delta = new net.minecraft.world.phys.Vec3(lateral, -34, 7);
            for (int t = 14; t >= 0; t--) {
                var step = PursuitPath.diveStep(new net.minecraft.world.phys.Vec3(.35, -2.2, -.2), delta, t, 3.65);
                check(step.length() <= 3.651);
                delta = delta.subtract(step);
            }
            check(delta.length() < .01);
        }
        check(PursuitPath.diveStep(net.minecraft.world.phys.Vec3.ZERO,
                new net.minecraft.world.phys.Vec3(0, -20, 0), 0, 3.65).length() < 3.66);
        // A short claw windup after circling high must hit on the first wave,
        // even with the lateral drift measured at the end of the bank.
        var claw = new net.minecraft.world.phys.Vec3(-.8, -18.8, 5.7);
        for (int t = 9; t >= 0; t--) {
            var step = PursuitPath.diveStep(new net.minecraft.world.phys.Vec3(-.18, -1.35, .45), claw, t, 2.95);
            check(step.length() <= 2.951);
            claw = claw.subtract(step);
        }
        check(claw.length() < .01);
        check(fractureRadius(-1) == -1);
        int nextRadius = 0;
        var cells = new java.util.HashSet<Integer>();
        for (int tick = 0; tick < 20; tick++) {
            int r = fractureRadius(tick);
            if (r == -1)
                continue;
            check(r == nextRadius++ && r == (int) Battle.wave(tick));
            if (r < 3)
                continue;
            for (int ray = 0; ray < 6; ray++) {
                int x = fractureX(ray, r), z = fractureZ(ray, r), opposite = (ray + 3) % 6;
                check(x == -fractureX(opposite, r) && z == -fractureZ(opposite, r));
                check(x * x + z * z > 5 && x * x + z * z <= 81 && cells.add(32 * x + z));
            }
        }
        check(nextRadius == 10 && cells.size() == 42);
        int blocks = 0;
        for (int ray = 0; ray < 6; ray += 2)
            for (int side = -2; side <= 2; side++)
                for (int r = 6; r <= 9; r++) {
                    int x = ridgeX(ray, r, side), z = ridgeZ(ray, r, side), h = ridgeHeight(r, side);
                    if (side == 0 || h == 0)
                        continue;
                    check(x * x + z * z <= 100 && cells.add(32 * x + z));
                    check(h >= 1 && h <= 3 && (r != 6 || h == 1));
                    blocks += h;
                }
        check(blocks == 42 && cells.size() == 72);
        check(ridgeSite(1, -1, 8) && ridgeSite(-4, -1, -8));
        check(!ridgeSite(0, -1, 8) && !ridgeSite(6, -1, 0));
        check(ridgeSite(1, -2, 8) && ridgeSite(-3, -3, 7) && !ridgeSite(1, -4, 8));
        check(!ridgeSite(0, -3, 7) && !ridgeSite(1, 0, 8) && !ridgeSite(10, -1, 11));
        Budget b = new Budget();
        b.begin(4);
        b.edits = MAX_EDITS - 1;
        check(b.available());
        b.edits++;
        b.begin(4);
        check(!b.available());
        b.begin(5);
        check(b.available() && b.edits == 0);
        b.probes = MAX_PROBES;
        check(!b.available());
        b.begin(6);
        b.spent = MAX_NANOS;
        check(!b.available());
        System.out.println("TerrainTest passed " + checks);
        return checks;
    }

    public static void main(String[] args) {
        run();
    }
}
