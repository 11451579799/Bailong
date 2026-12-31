package dev.jixue.world;

import com.google.gson.JsonParser;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.world.ModBlocks.Ruin;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class RuinLayoutTest {
    @Test
    void carvingIndicesMatchRegisteredBlocksAndTag() throws IOException {
        var palette = Ruin.values();
        assertEquals(16, palette.length);
        try (var stream = getClass().getResourceAsStream("/data/jixue/tags/block/ruin_blocks.json")) {
            assertNotNull(stream);
            var tag = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("values");
            assertEquals(palette.length, tag.size());
            for (int i = 0; i < palette.length; ++i)
                assertEquals("jixue:" + palette[i].path, tag.get(i).getAsString(), "carving " + i);
        }
    }

    @Test
    void riseFractureAndWalkableLanes() {
        var cells = RuinLayout.cells();
        var palette = Ruin.values();
        var used = new HashSet<Long>();
        var seals = new HashSet<Integer>();
        int last = -1, cursor = 0;
        for (var c : cells) {
            var p = c.offset();
            if (c.tick() < last || !used.add(p.asLong()) || c.carving() < 0 || c.carving() >= palette.length
                    || p.getX() * p.getX() + p.getZ() * p.getZ() < 16 * 16)
                fail("invalid ruin block: " + c);
            last = c.tick();
            if (palette[c.carving()] == Ruin.SEAL)
                seals.add(RuinLayout.sealIndex(p.getX(), p.getY(), p.getZ()));
        }
        assertEquals(Set.of(0, 1, 2, 3), seals);
        assertTrue(last <= CloudseaSanctum.RISE_END);
        checkRiseScheduling(cells);
        assertTrue(RuinLayout.batchSize(320, 20) == 320 && RuinLayout.batchSize(320, 41) == 160
                && RuinLayout.batchSize(320, 50) == 80 && RuinLayout.batchSize(24, 55) == 6);
        var ledger = new it.unimi.dsi.fastutil.longs.LongArrayList();
        for (var c : cells)
            ledger.add(c.offset().offset(-13, 111, 22).asLong());
        var original = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(ledger);
        RuinLayout.groupForRemoval(ledger);
        var seenSections = new HashSet<Long>();
        long previousSection = Long.MIN_VALUE;
        for (int i = 0; i < ledger.size(); i++) {
            long pos = ledger.getLong(i);
            long section = net.minecraft.core.SectionPos.blockToSection(pos);
            if (!original.remove(pos) || section != previousSection && !seenSections.add(section))
                fail("Retirement duplicated a block or reopened a section");
            previousSection = section;
        }
        assertTrue(original.isEmpty());
        for (int sign : new int[]{-1, 1}) {
            assertTrue(used.contains(net.minecraft.core.BlockPos.asLong(0, 72, sign * 48)));
            assertTrue(used.contains(net.minecraft.core.BlockPos.asLong(23, 38, sign * 48)));
        }
        var doomed = new HashSet<Long>();
        int order = -1;
        for (var c : RuinLayout.fracture()) {
            if (c.fractureOrder() < order || c.offset().getY() < 6 || !used.contains(c.offset().asLong()))
                fail("Invalid crown fracture " + c);
            order = c.fractureOrder();
            doomed.add(c.offset().asLong());
        }
        assertTrue(doomed.contains(net.minecraft.core.BlockPos.asLong(-12, 19, -37)));
        assertTrue(doomed.contains(net.minecraft.core.BlockPos.asLong(45, 53, 0)));
        int top = RuinLayout.TOP;
        var rim = RuinLayout.brokenRim();
        assertTrue(rim.length > 128 && rim.length < 1500);
        for (var c : rim) {
            var p = c.offset();
            if (p.getY() > top || p.getY() < 44 || Math.abs(p.getZ()) < 47
                    || !used.contains(p.asLong()) || doomed.contains(p.asLong()))
                fail("Unsafe celestial wheel fracture " + p);
            top = p.getY();
        }
        assertTrue(!doomed.contains(net.minecraft.core.BlockPos.asLong(0, 59, -45)));
        assertTrue(!RuinLayout.fragileWall(21, 1, 0) && RuinLayout.fragileWall(-14, 1, -38)
                && !RuinLayout.fragileWall(-14, -1, -38));
        assertTrue(RuinLayout.fragileWall(45, 53, 0) && RuinLayout.fragileWall(-12, 19, -37));
        assertTrue(!RuinLayout.fragileWall(0, 0, -21) && !RuinLayout.fragileWall(11, 1, 0));
        int shattered = 0;
        for (var wall : RuinLayout.lowerWalls()) {
            if (wall.getY() < 0 || RuinLayout.sealIndex(wall.getX(), wall.getY(), wall.getZ()) >= 0)
                fail("Protected court cell in shock front " + wall);
            if (RuinLayout.shockDelay(wall, 0, 0, 0, true) >= 0)
                shattered++;
        }
        assertTrue(shattered > 60 && shattered < RuinLayout.lowerWalls().length / 2);
        var parapet = new net.minecraft.core.BlockPos(0, 3, -22);
        assertTrue(RuinLayout.shockDelay(parapet, 0, 0, 0, false) < 0);
        assertTrue(RuinLayout.shockDelay(parapet, 0, 0, -16, false) >= 0);
        assertTrue(RuinLayout.shockDelay(parapet, 0, 0, 0, true) > RuinLayout.shockDelay(parapet.below(), 0, 0, 0, true));
        for (int tick = 0; tick <= CloudseaSanctum.RISE_END; tick++) {
            int remaining = RuinLayout.BATCH;
            while (cursor < cells.length && cells[cursor].tick() <= tick && remaining-- > 0)
                cursor++;
        }
        assertTrue(cursor == cells.length);
        // A player can run from the inner court to all eight tower interiors without jumping.
        var floor = new HashSet<net.minecraft.core.BlockPos>();
        for (var cell : cells) {
            var p = cell.offset();
            if (p.getY() == -1 && !used.contains(p.above().asLong()) && !used.contains(p.above(2).asLong()))
                floor.add(p);
        }
        var queue = new ArrayDeque<net.minecraft.core.BlockPos>();
        var origin = new net.minecraft.core.BlockPos(0, -1, -16);
        assertTrue(floor.remove(origin));
        queue.add(origin);
        while (!queue.isEmpty()) {
            var p = queue.removeFirst();
            for (var q : List.of(p.north(), p.south(), p.east(), p.west()))
                if (floor.remove(q))
                    queue.addLast(q);
        }
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4, radius = CloudseaSanctum.radius(i);
            var foot = new net.minecraft.core.BlockPos((int) Math.round(-Math.sin(a) * radius), -1,
                    (int) Math.round(-Math.cos(a) * radius));
            if (floor.contains(foot))
                fail("unreachable tower " + i + " at " + foot);
            assertTrue(used.contains(foot.asLong()) && !used.contains(foot.above().asLong())
                    && !used.contains(foot.above(2).asLong()));
        }
        // Keep construction and collapse within their pre-walk budgets.
        assertTrue(cells.length <= 27_838 && RuinLayout.fracture().length <= 3_811);
        // A pair of clear lanes between successive seals, and the two exits of each lookout.
        assertTrue(RuinLayout.fragileWall(14, 1, 14) && !RuinLayout.fragileWall(14, -1, 14));
        for (int sx : new int[]{-1, 1})
            for (int sz : new int[]{-1, 1}) {
                for (int n = 5; n <= 15; n++) {
                    int outside = (int) Math.round(Math.sqrt(22*22 - n*n));
                    for (int lane = outside - 1; lane <= outside; lane++) {
                        for (var p : List.of(new BlockPos(n * sx, -1, lane * sz),
                                new BlockPos(lane * sx, -1, n * sz)))
                            if (!used.contains(p.asLong()) || used.contains(p.above().asLong())
                                    || used.contains(p.above(2).asLong()) || used.contains(p.above(3).asLong()))
                                fail("blocked inner walk " + p);
                    }
                }
                for (int n = 20; n <= 27; n++) {
                    for (var p : List.of(new BlockPos(20 * sx, -1, n * sz), new BlockPos(n * sx, -1, 20 * sz)))
                        if (!used.contains(p.asLong()) || used.contains(p.above().asLong()) || used.contains(p.above(2).asLong()))
                            fail("blocked tower exit " + p);
                }
                assertTrue(used.contains(BlockPos.asLong(17 * sx, 38, 47 * sz)));
            }
        assertTrue(RuinLayout.sealIndex(21, 0, 0) < 0 && RuinLayout.sealIndex(21, 1, 1) < 0);
    }

    private static void checkRiseScheduling(RuinLayout.Cell[] cells) {
        int originalTouches = 0, stagedTouches = 0;
        int period = RuinLayout.RISE_PERIOD;
        for (int x = 0; x < 16; x += 3)
            for (int z = 1; z < 16; z += 3) {
                var altar = new net.minecraft.core.BlockPos(x - 16, 111, z);
                var staged = RuinLayout.risePlan(altar, period);
                var remaining = new HashSet<>(java.util.Arrays.asList(cells));
                int prior = -1;
                for (var cell : staged) {
                    int tick = RuinLayout.riseTick(cell, altar, period);
                    var p = altar.offset(cell.offset());
                    int slot = (p.getX() >> 4) - (p.getZ() >> 4);
                    if (RuinLayout.riseTick(cell, altar, 4) != cell.tick() + ((slot - cell.tick()) & 3))
                        fail("Saved rise cursor shifted");
                    if (tick < prior || tick < cell.tick() || tick >= cell.tick() + period || !remaining.remove(cell))
                        fail("Bad rise order " + cell);
                    prior = tick;
                }
                assertTrue(remaining.isEmpty());
                originalTouches += sectionTouches(altar, RuinLayout.risePlan(altar, 4), 4);
                stagedTouches += sectionTouches(altar, staged, period);
            }
        assertTrue(stagedTouches * 3 < originalTouches * 2);
    }

    private static int sectionTouches(net.minecraft.core.BlockPos altar, RuinLayout.Cell[] plan, int period) {
        int cursor = 0, touches = 0;
        var sections = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int tick = 0; tick <= CloudseaSanctum.RISE_END; tick++) {
            sections.clear();
            for (int n = 0; n < RuinLayout.BATCH && cursor < plan.length; ++n) {
                var cell = plan[cursor];
                if (RuinLayout.riseTick(cell, altar, period) > tick)
                    break;
                sections.add(net.minecraft.core.SectionPos.asLong(altar.offset(cell.offset())));
                cursor++;
            }
            touches += sections.size();
        }
        assertTrue(cursor == plan.length);
        return touches;
    }

    @Test
    void sealWindowsAndNavigation() {
        assertTrue(CombatMechanics.sealWindow(Move.DASH) && CombatMechanics.sealWindow(Move.LANCE));
        assertTrue(!CombatMechanics.sealWindow(Move.ECLIPSE) && !CombatMechanics.sealWindow(null));
        assertTrue(CloudseaSanctum.loadBearing(8, -2, -6, true));
        assertTrue(CloudseaSanctum.loadBearing(-6, -1, 7, false));
        assertTrue(!CloudseaSanctum.loadBearing(-6, -1, 7, true));
        assertTrue(CloudseaSanctum.loadBearing(0, -1, 10, true) && CloudseaSanctum.loadBearing(11, 0, 0, true));
        assertTrue(!CloudseaSanctum.loadBearing(16, -2, 16, true) && !CloudseaSanctum.loadBearing(0, 1, 0, false));
        assertTrue(CloudseaSanctum.turn(0, 1, 360).key().equals("nav.jixue.forward"));
        assertTrue(CloudseaSanctum.turn(1, 0, 0).key().equals("nav.jixue.left"));
        assertTrue(CloudseaSanctum.turn(-1, 0, 0).key().equals("nav.jixue.right"));
        assertTrue(CloudseaSanctum.turn(0, -1, 0).key().equals("nav.jixue.back"));
        assertTrue(CloudseaSanctum.turn(0, -1, -179).key().equals("nav.jixue.forward"));
        assertTrue(BambooGrove.course(0, 0) == 0 && BambooGrove.course(2, -2) == 0);
        assertTrue(BambooGrove.course(4, 0) == -1 && BambooGrove.course(7, 0) == -2);
        for (int n : new int[]{-11, 11}) {
            assertTrue(BambooGrove.course(n, 0) == -1 && BambooGrove.course(0, n) == -1);
            assertTrue(CloudseaSanctum.loadBearing(0, -3, n, true) && CloudseaSanctum.loadBearing(n, -4, 0, false));
        }
        assertTrue(CloudseaSanctum.floorY(63, 319) == -1 && CloudseaSanctum.floorY(64, 319) == 65);
        assertTrue(CloudseaSanctum.floorY(120, 319) == 121 && CloudseaSanctum.floorY(250, 319) == -1);
    }

    @Test
    void pylonIndexMatchesReference() {
        var index = new PylonIndex();
        var reference = java.util.concurrent.ConcurrentHashMap.<BlockPos>newKeySet();
        for (int i = -64; i <= 64; i++) {
            var pos = new BlockPos(i * 13, 80, i % 3 * 28);
            index.add(pos);
            reference.add(pos);
        }
        BlockPos edge = new BlockPos(-64, 80, 0);
        for (boolean insert : new boolean[] { false, true, false }) {
            if (insert) {
                index.add(edge);
                reference.add(edge);
            } else {
                index.remove(edge);
                reference.remove(edge);
            }
            for (double x : new double[] { -128.5, -128, -.5, 0, 63.5, 128 })
                for (double radius : new double[] { 4, 40, 56, 64, 130 }) {
                    Vec3 center = new Vec3(x, 80.5, .5);
                    var actual = new ArrayList<BlockPos>();
                    for (var pos : index.candidates(center, radius))
                        if (Vec3.atCenterOf(pos).distanceToSqr(center) <= radius * radius)
                            actual.add(pos);
                    var expected = new ArrayList<BlockPos>();
                    for (var pos : reference)
                        if (Vec3.atCenterOf(pos).distanceToSqr(center) <= radius * radius)
                            expected.add(pos);
                    assertTrue(actual.equals(expected));
                }
        }
    }

    @Test
    void gateClearance() {
        // Relative to terrace floor. Allow four ticks of takeoff delay before horizontal steering.
        double speed = WindEye.GATE_LIFT, y = -5;
        double distance = Math.hypot(FrostPass.GATE_X, FrostPass.GATE_Z - 3);
        int first = (int)((distance - 19) / WindEye.GATE_SPEED);
        int last = (int)Math.ceil((distance - 11) / WindEye.GATE_SPEED) + 4;
        double lowest = Double.POSITIVE_INFINITY;
        for (int tick = 1; tick <= last; tick++) {
            y += speed;
            speed = (speed - (speed > 0 ? .08 : .01)) * .98;
            if (tick >= first)
                lowest = Math.min(lowest, y);
        }
        assertTrue(lowest > 13.5);
    }
}
