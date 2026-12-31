package dev.jixue.world;

import dev.jixue.world.ModBlocks.Ruin;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import static dev.jixue.world.ModBlocks.Ruin.*;
import static java.lang.Math.*;

/** Immutable, deduplicated construction order. All coordinates are relative to the altar. */
public final class RuinLayout {
    static final int BATCH = 320;
    public static final int WHEEL_Y = 38, WHEEL_RADIUS = 23, WHEEL_START = 73, WHEEL_CLOSE = 144;
    static final int WHEEL_CROWN = 11, TOP = WHEEL_Y + WHEEL_RADIUS + WHEEL_CROWN;
    static final int CHAIN_START = 83;

    public record Cell(BlockPos offset, int carving, int tick, int fractureOrder) {}

    // Bridge decks and foundations lie below zero. Keep the four working seals and their sockets.
    public static boolean fragileWall(int x, int y, int z) {
        int major = max(abs(x), abs(z)), minor = min(abs(x), abs(z));
        return y >= 0 && y <= TOP && x*x + z*z >= 16*16 && !(major == 21 && minor == 0 && y <= 2);
    }

    // Shock fronts tear tapering gaps in the lower storeys. Higher tiers need a direct collision.
    public static int shockDelay(BlockPos offset, int x, int y, int z, boolean eclipse) {
        int dy = offset.getY() - y;
        if (dy < -2 || dy > (eclipse ? 9 : 4))
            return -1;
        int dx = abs(offset.getX() - x), dz = abs(offset.getZ() - z);
        int r2 = dx*dx + dz*dz;
        if (r2 > (eclipse ? 52*52 : 17*17))
            return -1;
        if (eclipse) {
            double cross = min(dx, abs(dx*.5 - dz*sqrt(3)/2));
            if (cross > 3.6 - .26 * max(0, dy))
                return -1;
        } else if (r2 + 9*dy*dy > 17*17)
            return -1;
        return (int) (sqrt(r2) / (eclipse ? 1.55 : .77)) + max(0, dy);
    }

    // Leave time for simulation and network work as a server approaches the 50 ms tick budget.
    static int batchSize(int normal, float mspt) {
        return mspt >= 47 ? normal / 4 : mspt >= 38 ? normal / 2 : normal;
    }

    // One slot per chunk collects nearby edits before relighting/remeshing.
    // x + 3z is also x - z modulo 4, preserving the old saved cursor order.
    static final int RISE_PERIOD = 8;
    static int riseTick(Cell cell, BlockPos altar, int period) {
        var p = cell.offset();
        int x = (altar.getX() + p.getX()) >> 4;
        int z = (altar.getZ() + p.getZ()) >> 4;
        return cell.tick + ((x + 3*z - cell.tick) & (period - 1));
    }

    // Stable counting sort keeps foundations ahead of their roofs, with one short-lived reference array.
    static Cell[] risePlan(BlockPos altar, int period) {
        var plan = cells();
        int[] next = new int[CloudseaSanctum.RISE_END + 1];
        for (Cell cell : plan)
            next[riseTick(cell, altar, period)]++;
        int start = 0;
        for (int i = 0; i < next.length; i++) {
            int size = next[i];
            next[i] = start;
            start += size;
        }
        var sorted = new Cell[plan.length];
        for (Cell cell : plan)
            sorted[next[riseTick(cell, altar, period)]++] = cell;
        return sorted;
    }

    // Group the retiring ledger independently of the rise order.
    // First seen at the top comes out first when retire() pops from the end.
    static void groupForRemoval(LongArrayList placed) {
        var sections = new Long2ObjectLinkedOpenHashMap<LongArrayList>();
        for (int i = placed.size() - 1; i >= 0; --i) {
            long pos = placed.getLong(i);
            sections.computeIfAbsent(SectionPos.blockToSection(pos), key -> new LongArrayList()).add(pos);
        }
        int write = placed.size();
        for (LongArrayList section : sections.values())
            for (int i = 0; i < section.size(); ++i)
                placed.set(--write, section.getLong(i));
    }

    // Immutable geometry only. No world reads on the worker. Class
    // initialization publishes the completed arrays even after a fast summon.
    private static final java.util.concurrent.atomic.AtomicBoolean warming =
            new java.util.concurrent.atomic.AtomicBoolean();

    static void prepare() {
        if (warming.compareAndSet(false, true))
            java.util.concurrent.CompletableFuture.runAsync(RuinLayout::cells);
    }

    private static final class Plan {
        static final Cell[] CELLS = new RuinLayout().build();
        static final BlockPos[] LOWER = java.util.Arrays.stream(CELLS).map(Cell::offset)
                .filter(p -> p.getY() <= 10 && fragileWall(p.getX(), p.getY(), p.getZ()))
                .toArray(BlockPos[]::new);
        static final Cell[] FRACTURE = java.util.Arrays.stream(CELLS).filter(c -> c.fractureOrder >= 0)
                .sorted(Comparator.comparingInt(Cell::fractureOrder)).toArray(Cell[]::new);
        static final Cell[] RIM = java.util.Arrays.stream(CELLS).filter(c -> brokenDial(c.offset))
                .sorted(Comparator.comparingInt(c -> TOP - c.offset.getY())).toArray(Cell[]::new);
    }

    public static Cell[] cells() {
        return Plan.CELLS;
    }

    public static BlockPos[] lowerWalls() {
        return Plan.LOWER;
    }

    static Cell[] fracture() {
        return Plan.FRACTURE;
    }

    // At the first real impact, split opposite crescents out of the high bronze dials.
    // Only the raised rim, its hour marks and the crown can fail. Spare the inner gate.
    private static boolean brokenDial(BlockPos p) {
        int z = abs(p.getZ()), y = p.getY() - WHEEL_Y, x = p.getX() * Integer.signum(p.getZ());
        if (z < 47 || z > 51 || y < 6 || x < -3 || x > 25)
            return false;
        return y >= 18 - x / 2 + floorMod(x + z * 2, 3) || y >= 10 && x >= 13 && x <= 19;
    }

    public static Cell[] brokenRim() {
        return Plan.RIM;
    }

    public static int sealIndex(int x, int y, int z) {
        if (y != 1 || min(abs(x), abs(z)) != 0 || max(abs(x), abs(z)) != 21)
            return -1;
        return x == 0 ? (z < 0 ? 0 : 2) : (x < 0 ? 1 : 3);
    }

    private final Map<BlockPos, Cell> blocks = new LinkedHashMap<>();
    private int quarter, dx, dz, start, height, linkOrder = -1;

    private Cell[] build() {
        for (quarter = 0; quarter < 4; quarter++) {
            int main = quarter * 2;
            tower(main, 0, 45, shaft(main));
            wings(shaft(main), main % 4 == 0);
            if (main % 4 == 0)
                skyWheel();
            tower(main + 1, -27, 27, shaft(main + 1));
            dx = dz = start = 0;
            causeway();
            moonWalk();
            for (int side : new int[]{-1, 1})
                span(main, side);
        }
        return blocks.values().stream().sorted(Comparator.comparingInt(Cell::tick)
                .thenComparingInt(c -> c.offset.getY())).toArray(Cell[]::new);
    }

    private static int shaft(int i) {
        return switch (i & 3) {
            case 0 -> 37;
            case 2 -> 31;
            case 1 -> 21;
            default -> 24;
        };
    }

    private void put(int x, int y, int depth, Ruin tile) {
        int tick;
        if (linkOrder >= 0)
            tick = CHAIN_START + 2 * (9 - linkOrder);
        else if (dz == 0)
            // The causeways run out from the altar, then the outer galleries span the gaps.
            tick = start == 0 ? 3 + depth - 16 + max(0, y) : 22 + abs(x) + max(0, y) * 2;
        else
            tick = start + (int) round(CloudseaSanctum.LIFT * min(1, (y + 14.0) / (height + 14)));
        put(x, y, depth, tile, tick);
    }

    private void put(int x, int y, int depth, Ruin tile, int tick) {
        int a = dx + x, b = dz + depth;
        BlockPos p = switch (quarter) {
            case 0 -> new BlockPos(a, y, -b);
            case 1 -> new BlockPos(-b, y, -a);
            case 2 -> new BlockPos(-a, y, b);
            default -> new BlockPos(b, y, a);
        };
        int order = linkOrder;
        // Two opposite crowns shear along ragged planes, leaving their archways intact.
        if (dz == 45 && (quarter & 1) != 0
                && (y >= 19 + floorMod(2 * x + depth, 5) || abs(x) >= 8 && depth == -3))
            order = 10 + 53 - y;
        blocks.put(p, new Cell(p, tile.ordinal(), tick, order));
    }

    // Four square faces, with the carved band recessed between the two buttresses.
    private void sides(int x, int y, int r, Ruin tile) {
        put(x, y, r, tile);
        put(-r, y, x, tile);
        put(-x, y, -r, tile);
        put(r, y, -x, tile);
    }

    private void rim(int y, int r, Ruin tile) {
        for (int x = -r; x < r; x++)
            sides(x, y, r, tile);
    }

    public static int towerTop(int i) {
        return shaft(i) + ((i & 1) == 0 ? 22 : (i & 3) == 3 ? 7 : 14);
    }

    private void tower(int i, int x0, int z0, int h) {
        dx = x0;
        dz = z0;
        start = CloudseaSanctum.delay(i);
        boolean grand = (i & 1) == 0, broken = (i & 3) == 3;
        height = towerTop(i);
        int r = grand ? 4 : 3;
        // Hollow piers descend into the valley. Leave arched openings below the stone collars.
        for (int y = -14; y <= 6; y++) {
            int w = y < 1 ? r + 2 : r + 1;
            for (int j = -w; j < w; j++) {
                int edge = abs(j);
                if (y < -3 && edge < (y < -10 ? w : w - 1) || y >= 0 && y < 5 && edge < (y == 4 ? 1 : 2))
                    continue;
                sides(j, y, w, y == 6 ? KEY_FRET : y == 5 ? COPPER : edge == w ? ASHLAR : y < -2 ? SLATE : STONE);
            }
        }
        for (int x = -r-1; x <= r+1; x++)
            for (int z = -r-1; z <= r+1; z++)
                put(x, -1, z, max(abs(x), abs(z)) == r + 1 ? COPPER : STONE);
        for (int y = 7; y < h; y++) {
            for (int x = -r; x < r; x++) {
                int edge = abs(x);
                // Slot windows behind the paired ribs; keep the corners and collars solid.
                if (edge == r - 1 && y >= 9 && y < h - 4)
                    continue;
                Ruin tile = edge == r ? ASHLAR : edge == r - 1 ? SLATE : STONE;
                if (edge == 0)
                    tile = y % 6 == 3 ? STUD : KEY_FRET;
                sides(x, y, r, tile);
            }
            for (int hand : new int[]{-1, 1})
                sides(hand * (r - 1), y, r + 1, y == 7 || y == h - 3 ? COPPER : y % 9 == 0 ? GOLD : IVORY);
        }
        // An intermediate belt of dougong brackets casts a deep shadow above each entry.
        for (int j = -r; j <= r; j++) {
            sides(j, 7, r + 1, abs(j) == r ? GOLD : TIMBER);
            if (abs(j) % 2 == 0)
                sides(j, 7, r + 2, COPPER);
            sides(j, 8, r + 2, abs(j) == r ? GOLD : TILE);
        }
        sides(0, 5, r + 2, MASK);
        sides(0, 6, r + 2, GOLD);
        // An inlaid lozenge on the tall pylons, visible above the inner gate.
        if (grand) {
            int mid = (h - 1) / 2;
            for (int j = -5; j <= 5; j++) {
                int w = (5 - abs(j)) / 2;
                for (int x = -w; x <= w; x++)
                    sides(x, mid + j, r, abs(x) == w ? COPPER : SLATE);
                if (j % 2 == 0)
                    sides(0, mid + j, r + 1, j == 0 ? MASK : GOLD);
            }
            for (int hand : new int[]{-1, 1}) {
                sides(hand, mid, r + 1, GOLD);
                sides(2 * hand, mid, r + 1, STUD);
                sides(hand, mid - 1, r + 1, COPPER);
                sides(hand, mid + 1, r + 1, COPPER);
            }
        }
        rim(h - 2, r + 1, GOLD);
        rim(h - 1, r + 1, KEY_FRET);
        rim(h, r + 1, TILE);
        // Bronze dragon masks with angular horns and a projecting gold snout.
        for (int k = -1; k <= 1; k++) {
            sides(k, h - 6, r + 1, k == 0 ? MASK : COPPER);
            sides(k, h - 5, r + 1, k == 0 ? GOLD : LANTERN);
            sides(k, h - 4, r + 1, COPPER);
        }
        for (int hand : new int[]{-1, 1}) {
            sides(2 * hand, h - 3, r + 1, GOLD);
            sides(hand, h - 7, r + 1, GOLD);
        }
        sides(0, h - 6, r + 2, STUD);
        if (broken) {
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++)
                    put(x, h - 1, z, STONE);
            for (int j = -r; j < r; j++) {
                int n = (j + r) * 7 % 5;
                for (int y = 0; y <= n; y++)
                    sides(j, h + y, r, y == n ? SNOW_STONE : STONE);
            }
            finial(h, 7);
        } else {
            gallery(h, r);
            roof(h + 5, r + 3, grand ? 3 : 0);
            if (grand) {
                gallery(h + 9, r - 1);
                roof(h + 14, r + 2, 0);
            }
            finial(h + (grand ? 18 : 10), 4);
            if (i == 5) {
                // A bronze saddle set into the northwest roof slope of the southeast tower.
                for (int x = 1; x <= 4; x++)
                    for (int z = 1; z <= 4; z++) {
                        int d = max(x, z);
                        for (int y = h + 5 + (6 - d) * 2 / 3; y <= 31; y++)
                            put(x, y, -z, y < 31 ? TILE : x == 3 && z == 3 ? STUD : d == 4 ? GOLD : COPPER);
                    }
            }
        }
    }

    // A bronze sky wheel behind each of the two high towers. The two halves meet at the zenith.
    private void skyWheel() {
        int r = WHEEL_RADIUS;
        for (int x = -r - 3; x <= r + 3; x++) {
            for (int y = -r - 3; y <= r + 3; y++) {
                double d = hypot(x, y) - r;
                if (abs(d) > 2.45)
                    continue;
                double arc = atan2(abs(x), -y);
                int tick = wheelTick(arc);
                Ruin edge = abs(d) > 1.28 ? GOLD : COPPER;
                put(x, WHEEL_Y + y, 4, edge, tick);
                if (abs(d) < .72)
                    put(x, WHEEL_Y + y, 5, KEY_FRET, tick);
                if (abs(d) <= 1.25)
                    put(x, WHEEL_Y + y, 3, abs(d) < .6 ? KEY_FRET : SLATE, tick + 1);
            }
        }
        // A second, openwork jade orbit projects into the court. Eight gold bridges
        // meet its rim at the inner tips of the main dial, leaving crescents of sky.
        for (int x = -18; x <= 18; x++)
            for (int y = -18; y <= 18; y++) {
                int d2 = x*x + y*y;
                if (d2 < 16*16 || d2 > 18*18)
                    continue;
                int tick = wheelTick(atan2(abs(x), -y)) + 3;
                int cross = min(min(abs(x), abs(y)), abs(abs(x) - abs(y)));
                Ruin tile = cross == 0 ? STUD : cross <= 2 ? GOLD : d2 < 17*17 ? COPPER : KEY_FRET;
                put(x, WHEEL_Y + y, 2, tile, tick);
                if (cross <= 1)
                    put(x, WHEEL_Y + y, 3, GOLD, tick);
            }
        // Eight long gilt points alternate with eight short ivory hour marks.
        for (int i = -7; i <= 8; i++) {
            double a = i * PI / 8;
            int tick = wheelTick(abs(a));
            boolean major = (i & 1) == 0;
            int length = !major ? 4 : i == 8 ? WHEEL_CROWN : i == 0 ? 5 : 8;
            for (int j = major ? -5 : -2; j <= length; j++) {
                int w = major ? max(0, 3 - abs(j) / 2) : 0;
                for (int k = -w; k <= w; k++) {
                    int x = (int) round((r + j) * sin(a) + k * cos(a));
                    int y = WHEEL_Y + (int) round(-(r + j) * cos(a) + k * sin(a));
                    Ruin tile = !major ? IVORY : abs(k) == w ? GOLD : COPPER;
                    put(x, y, 3, tile, tick + abs(j) / 2);
                    if (major && abs(j) + abs(k) <= 4)
                        put(x, y, 6, abs(j) + abs(k) >= 3 ? GOLD : k == 0 ? STUD : COPPER, tick + 2);
                    if (major && abs(j) + abs(k) <= 3)
                        put(x, y, 2, abs(j) + abs(k) == 3 ? GOLD : k == 0 ? LANTERN : TILE, tick + 2);
                }
            }
        }
    }

    private static int wheelTick(double arc) {
        return WHEEL_START + (int) round((WHEEL_CLOSE - WHEEL_START) * arc / PI);
    }

    // Swept wings with stepped corbels, gilded tips and weighted silk pennants.
    private void wings(int h, boolean high) {
        int reach = high ? 19 : 13;
        for (int side : new int[]{-1, 1}) {
            for (int j = 5; j <= reach; j++) {
                int x = j * side, curl = max(0, j - reach + 5);
                int top = h - 5 + curl * curl / 6;
                int bottom = top - 2 - max(0, reach - 2 - j) / 2;
                for (int y = bottom; y <= top; y++)
                    put(x, y, 0, y == bottom ? GOLD : y == top ? TILE : SLATE);
                for (int z = -3; z <= 3; z++) {
                    int y = top - abs(z) / 2;
                    put(x, y, z, j == reach || z == 0 ? GOLD : TILE);
                    put(x, y - 1, z, abs(z) == 3 ? KEY_FRET : TIMBER);
                }
                if (j == reach) {
                    for (int k = 1; k <= 4; k++) {
                        put(x + side * ((k-1)/2), top + k, 0, k == 4 ? STUD : GOLD);
                        if (k == 2)
                            put(x + side, top + k, 0, GOLD);
                    }
                }
            }
            int center = reach - 4;
            for (int u = -1; u <= 1; u++) {
                int x = side * (center + u);
                int tail = (high ? 16 : 12) - 2 * abs(u);
                for (int k = 0; k <= tail; k++) {
                    int crest = abs(k - 5) + 2 * abs(u);
                    Ruin tile = k == 0 || k == tail - 1 || crest == 2 ? GOLD
                            : k == tail ? STUD : crest == 0 ? MASK : SILK;
                    put(x, h - 8 - k, -3, tile, 96 + k + (high ? 10 : 0));
                }
            }
        }
    }

    private void gallery(int h, int r) {
        rim(h, r, GOLD);
        for (int x = -r; x < r; x++) {
            for (int y = 1; y <= 3; y++)
                sides(x, h + y, r, ((x + r) & 1) == 0 ? TIMBER : y == 3 ? COPPER : y == 2 ? LANTERN : SLATE);
            if (((x + r) & 1) == 0)
                sides(x, h + 3, r + 1, TIMBER);
        }
        rim(h + 4, r + 1, KEY_FRET);
        rim(h + 5, r + 2, TIMBER);
        for (int y = -5; y <= 3; y++)
            sides(r + 1, h + y, r + 1, y == -5 || y == 3 ? GOLD : SILK);
    }

    private void roof(int h, int outer, int inner) {
        for (int r = outer; r > inner; r--) {
            for (int x = -r; x < r; x++) {
                int corner = abs(x);
                int curl = max(0, r + corner - (outer * 2 - 2));
                int y = h + (outer - r) * 2 / 3 + curl;
                sides(x, y, r, corner == r ? GOLD : TILE);
                if (curl > 0)
                    sides(x, y - 1, r, TIMBER);
            }
        }
        if (inner == 0)
            put(0, h + (outer - 1) * 2 / 3, 0, GOLD);
        // Lift each hip into an outward-hooked ridge with a suspended bell.
        sides(outer, h + 3, outer, COPPER);
        sides(outer + 1, h + 3, outer, GOLD);
        sides(outer + 1, h + 3, outer + 1, GOLD);
        sides(outer + 1, h + 4, outer + 1, IVORY);
        sides(outer + 2, h + 4, outer + 1, GOLD);
        sides(outer + 2, h + 5, outer + 1, STUD);
        for (int y = -1; y <= 0; y++)
            sides(outer, h + y, outer, IRON);
        sides(outer, h - 2, outer, LANTERN);
    }

    private void finial(int h, int n) {
        for (int j = 0; j <= n; j++)
            put(0, h + j, 0, j == n ? STUD : j == 0 || j == n - 2 ? GOLD : COPPER);
    }

    private void causeway() {
        // A choice of two lanes round each breakwater. The center seal faces the altar.
        for (int z = 16; z <= 39; z++) {
            int w = z >= 19 && z <= 24 ? 4 : 2;
            for (int x = -w; x <= w; x++)
                put(x, -1, z, abs(x) == w ? ASHLAR : x == 0 ? COPPER : STONE);
            if (z == 20 || z == 30 || z == 38)
                for (int y = -10; y <= -2; y++)
                    for (int s : new int[]{-1, 1})
                        put(s * 2, y, z, SLATE);
            if (z >= 25 && z % 5 < 3)
                for (int s : new int[]{-1, 1})
                    put(s * w, 0, z, z % 5 == 0 ? KEY_FRET : STONE);
        }
        for (int j = -1; j <= 1; j++)
            for (int y = 0; y < 4; y++)
                put(j, y, 22, y == 3 ? KEY_FRET : y == 0 ? STONE : ASHLAR);
        put(0, 0, 21, COPPER);
        put(0, 1, 21, SEAL);
        put(0, 2, 21, GOLD);
        put(0, 4, 22, TILE);
        for (int s : new int[]{-1, 1}) {
            for (int y = 0; y < 5; y++)
                put(s * 3, y, 35, y == 3 ? LANTERN : y == 4 ? TILE : ASHLAR);
            for (int j = 0; j < 3; j++)
                for (int y = 0; y < 2 + j; y++)
                    put(s * (2 + j), y, 31 + s * 2, y == j + 1 ? COPPER : STONE);
        }
    }

    // The inner walk links all four seals, with a second exit to each diagonal tower.
    // Only the floor is continuous. Leave the outside shoulder open to low flying attacks.
    private void moonWalk() {
        for (int x = 5; x <= 28; x++)
            for (int z = 5; z <= 28; z++) {
                int near = min(x, z), far = max(x, z);
                int r2 = x*x + z*z;
                boolean ring = r2 >= 19*19 && r2 <= 23*23;
                boolean landing = near >= 10 && far <= 18 && far - near <= 4 && r2 >= 16*16;
                boolean fork = near >= 19 && near <= 21 || near >= 16 && far - near <= 3 && far <= 21;
                if (!ring && !landing && !fork)
                    continue;
                int tick = 4 + near + max(0, far - 21);
                Ruin tile;
                if (fork)
                    tile = far <= 21 ? (x == z ? COPPER : STONE) : near == 20 ? COPPER : ASHLAR;
                else if (landing) {
                    int diamond = abs(x - 15) + abs(z - 15);
                    tile = diamond == 0 ? STUD : diamond == 1 ? GOLD : diamond == 2 ? SLATE : STONE;
                } else
                    tile = r2 < 20*20 || r2 > 22*22 ? ASHLAR : abs(r2 - 21*21) <= 20 ? COPPER : STONE;
                put(x, -1, z, tile, tick);
            }
        // A low chevron at each turn shelters a retreat to the tower.
        for (int x = 13; x <= 14; x++) {
            for (int y = -5; y <= 2; y++) {
                if (y == -1 || y < -1 && x != 13)
                    continue;
                Ruin tile = y < 1 ? SLATE : y == 1 ? COPPER : x == 13 ? STUD : KEY_FRET;
                put(x, y, 14, tile, 22 + y);
                if (x == 13)
                    put(14, y, x, tile, 22 + y);
            }
        }
    }

    // Broken battlements below a continuous, sagging iron chain between tower collars.
    private void span(int main, int side) {
        int small = (main - side + 8) % 8;
        start = 6;
        for (int j = 0; j <= 27; j++) {
            double f = j / 27.0;
            int x = side * j, z = 45 - (int) round(18 * f);
            // Tie the gallery eaves into each tower face, high enough to keep every landing clear.
            if (j == 5 || j == 6 || j == 23) {
                for (int d = -1; d <= 1; d++) {
                    put(x, 8, z + d, COPPER);
                    put(x, 9, z + d, TILE);
                }
                put(x, 7, z, KEY_FRET);
            }
            if (j == 7 || j == 8) {
                // Landings wrap the corners to the open side doors of the main tower.
                for (int d = -1; d <= 6; d++)
                    put(x, -1, 45 - d, d == -1 || j == 8 ? ASHLAR : STONE);
            }
            if (j > 6 && j < 23) {
                for (int d = -3; d <= 2; d++)
                    put(x, -1, z + d, d == -3 || d == 2 ? ASHLAR : STONE);
                int h = j <= 8 ? 0 : j < 11 || j > 18 ? 4 : (j + main) % 3;
                for (int y = 0; y < h; y++)
                    put(x, y, z + 2, y == h - 1 ? KEY_FRET : STONE);
                // A recessed arcade frames the sky below the chains. The inner lane stays open.
                int arch = min(abs(j - 10), abs(j - 19));
                int roof = 9 + (arch == 0 ? 1 : 0);
                for (int y = arch == 0 ? -12 : min(8, 4 + arch); y <= roof; y++) {
                    Ruin tile = y == roof ? TILE : y == 8 ? KEY_FRET : y == 4 || y == 7 ? GOLD : y > 0 ? TIMBER : SLATE;
                    put(x, y, z, tile);
                    if (arch == 0 || y >= 8)
                        for (int d : new int[]{-1, 1})
                            put(x, y, z + d, y == 3 ? LANTERN : y == 8 ? COPPER : tile);
                }
                if (arch == 4) {
                    put(x, 7, z, GOLD);
                    put(x, 6, z, LANTERN);
                }
            }
            int y = (int) round(shaft(main) * (1-f) + shaft(small) * f - 6 - 21 * f * (1-f));
            if (j >= 5 && j <= 23) {
                linkOrder = abs(j - 14);
                int edge = j % 6;
                Ruin tile = edge == 0 ? GOLD : IRON;
                if (edge < 3) {
                    put(x, y - 1, z, tile);
                    put(x, y + 1, z, tile);
                } else {
                    put(x, y, z - 1, tile);
                    put(x, y, z + 1, tile);
                }
                if (edge % 3 != 1)
                    put(x, y, z, tile);
                linkOrder = -1;
            }
        }
    }
}
