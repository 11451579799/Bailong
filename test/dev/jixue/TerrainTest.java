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
