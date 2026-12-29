package dev.jixue.combat;

import dev.jixue.math.Easing;
import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;

/** The six rotating banks share their world clock and block geometry with the server.
 * No entities, block placements or per-tick transform packets for the individual slabs. */
public final class StormBanks {
    public static final int ARMS = 6, STEPS = 9, REGROW = 300;
    public static final double STEP = PI / 3;
    private final int[] returns = new int[ARMS];
    private int gaps, stored, silenced, burst;

    // Low six bits are missing arms, followed by two stored charges and the
    // current thunder's three suppressed pulses. The upper bits identify the
    // struck tile and the time of impact. Only transitions are synced.
    public int state() { return gaps | stored << 6 | silenced << 8 | burst; }
    public static int tile(int state) { return (state >>> 11 & 63) - 1; }
    public static double burstAge(int state, double time) {
        return tile(state) < 0 ? Double.POSITIVE_INFINITY : (time - (state >>> 17) + 32768) % 32768;
    }
    public static int stored(int state) { return state >> 6 & 3; }
    public static boolean missing(int state, int arm) { return (state & (1 << arm)) != 0; }
    static int bolt(int age) { return age <= 0 ? 1 : age <= 15 ? 2 : age <= 30 ? 4 : 0; }
    public static boolean quiet(int state, int age) { return (state >> 8 & bolt(age)) != 0; }

    public void tick(int tick) {
        if (gaps != 0)
            for (int arm = 0; arm < ARMS; arm++)
                if (tick >= returns[arm])
                    gaps &= ~(1 << arm);
        if (burst != 0 && !missing(gaps, tile(burst) / STEPS))
            burst = 0;
    }

    public boolean breakArm(int tile, int tick, long time, boolean eclipse) {
        int arm = tile / STEPS;
        if (missing(gaps, arm))
            return false;
        burst = (tile + 1) << 11 | (int) time << 17;
        gaps |= 1 << arm;
        returns[arm] = tick + REGROW;
        if (!eclipse)
            stored = min(2, stored + 1);
        return true;
    }

    public void begin() { silenced = 0; }

    // Reserve at the start of a telegraph. Commit only on its actual pulse:
    // interruptions and an already severed left horn must never waste a shot.
    public boolean suppress(int age, int horns) {
        int bit = bolt(age);
        if (bit == 0 || CombatMechanics.missingBolt(horns, Battle.Move.THUNDER, age))
            return false;
        if (stored > 0)
            silenced |= bit;
        if ((silenced & bit) == 0)
            return false;
        if (age >= 0 && age % 15 == 0)
            stored--;
        return true;
    }

    public record Sky(double time, double storm, double release, double drift, int shift) {
        public static Sky at(double time, boolean eclipse, double clock) {
            double storm = eclipse ? Presentation.cyclone(clock) : 0;
            double release = storm > 0 ? Easing.smooth((clock - Battle.SLAM) / 18) : 0;
            double base = time * .006 % (2 * PI);
            int shift = (int) round((base - clock * .006) / STEP);
            return new Sky(time, storm, release, base + (shift * STEP - base) * storm, shift);
        }

        public int spoke(int arm) { return floorMod(arm + shift, ARMS); }

        public Block block(int arm, int j) {
            double u = (j + .5) / STEPS;
            double a = arm * STEP + drift + 1.52 * u + .36 * u * u;
            double r = 16 + 40 * u + 12 * release - 4 * storm;
            double wave = sin(arm * 4.1 + u * 7 + time * .013);
            double y = 44 - 6 * u + round(2.5 * wave) - storm * (4 + 4 * u) + release * 5;
            return new Block(sin(a), cos(a), r, y, (4.4 + 9 * u + 1.8 * wave) * 1.1, 3.2 + u * 4 + wave, wave);
        }

        // Transform an actual travelled segment, never a projected shot through a roof.
        public int hitTile(Vec3 from, Vec3 to, int state, int cut) {
            double best = Double.POSITIVE_INFINITY;
            int touched = -1;
            for (int arm = 0; arm < ARMS; arm++) {
                if (missing(state, arm) || storm > 0 && Battle.cutRay(cut, spoke(arm)))
                    continue;
                for (int j = 0; j < STEPS; j++) {
                    Block b = block(arm, j);
                    double t = b.entry(from, to);
                    if (t < best) {
                        touched = arm * STEPS + j;
                        best = t;
                    }
                }
            }
            return touched;
        }
    }

    public record Block(double dx, double dz, double r, double y, double width, double height, double wave) {
        public Vec3 base() { return new Vec3(dx * r, y, dz * r); }

        // Local radial/tangent slabs. The underside and sides are the same as
        // VoxelDraw.texturedBox with zero lean. Allow a quarter block for the arrow.
        double entry(Vec3 a, Vec3 b) {
            double lo = 0, hi = 1;
            for (int i = 0; i < 3; i++) {
                double start = local(a, i), v = local(b, i) - start;
                double extent = .5 * (i == 0 ? height : width) + .25;
                if (abs(v) < 1e-8) {
                    if (abs(start) > extent)
                        return Double.POSITIVE_INFINITY;
                } else {
                    double near = (-extent - start) / v, far = (extent - start) / v;
                    lo = max(lo, min(near, far));
                    hi = min(hi, max(near, far));
                    if (lo > hi)
                        return Double.POSITIVE_INFINITY;
                }
            }
            return lo;
        }

        private double local(Vec3 p, int i) {
            return i == 0 ? p.y - y - .5 * height : i == 1 ? p.x * dx + p.z * dz - r : p.x * dz - p.z * dx;
        }
    }
}
