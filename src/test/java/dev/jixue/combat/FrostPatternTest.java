package dev.jixue.combat;

import dev.jixue.combat.FrostPattern.Shape;
import dev.jixue.combat.FrostPattern.Style;
import dev.jixue.flight.Flight;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class FrostPatternTest {
    @Test
    void codecAndVisiblePointsForEachShape() {
        Vec3 center = new Vec3(29999910.125, 65, -132.25);
        Vec3 forward = new Vec3(.6, 0, .8);
        for (Shape shape : Shape.values()) {
            Vec3 axis = switch (shape) {
            case LANE, BREATH, SWEEP -> forward;
            case WHIP -> new Vec3(0, .8, .6);
            default -> Vec3.ZERO;
            };
            double radius = switch (shape) {
            case LANE -> Battle.rushWidth(Battle.Move.DASH, Flight.STANDARD);
            case BREATH -> Battle.FROST_REACH;
            case SWEEP -> 15;
            default -> 12;
            };
            var pattern = new FrostPattern(shape, center, radius, true, axis, shape == Shape.LANE ? 10 : 0);
            var buffer = Unpooled.buffer();
            try {
                FrostPattern.CODEC.encode(buffer, pattern);
                assertTrue(buffer.readableBytes() == (shape == Shape.LANE || shape == Shape.WHIP ? 58 : axis == Vec3.ZERO ? 34 : 50));
                assertTrue(pattern.equals(FrostPattern.CODEC.decode(buffer)) && !buffer.isReadable());
            } finally {
                buffer.release();
            }
            var points = new ArrayList<Vec3>();
            var styles = new ArrayList<Style>();
            pattern.draw(BlockPos.containing(center), (style, pos) -> {
                points.add(pos);
                styles.add(style);
            });
            int expected = switch (shape) {
            case LANE -> 16;
            case BREATH -> 31;
            case SWEEP -> 26;
            case RING -> 50;
            case MARK, ICE -> 14;
            case VORTEX -> 66;
            case WAVE -> 30;
            case SLAM -> 20;
            case ROAR -> 22;
            case FALL -> 32;
            case BOLT -> 4;
            case WHIP -> 13;
            };
            assertTrue(points.size() == expected);
            assertTrue(points.stream().allMatch(p -> p.distanceTo(center) <= Math.hypot(radius, pattern.length()) + 1));
            if (shape == Shape.RING) {
                for (int i = 0; i < expected; i++) {
                    double a = i < 14 ? i * 2 * Math.PI / 14 : (i - 14) * 2 * Math.PI / 36;
                    double r = i < 14 ? 3.25 : radius;
                    assertTrue(points.get(i).equals(center.add(r * Math.cos(a), 0, r * Math.sin(a))));
                }
            }
            if (shape == Shape.VORTEX) {
                assertTrue(styles.stream().filter(s -> s == Style.ICE).count() == 30);
                assertTrue(styles.stream().filter(s -> s == Style.SPARK).count() == 24);
                assertTrue(styles.stream().filter(s -> s == Style.GUST).count() == 12);
            }
            if (shape == Shape.LANE)
                assertTrue(points.getFirst().equals(center.add(new Vec3(.8, 0, -.6).scale(radius))));
            if (shape == Shape.WAVE)
                assertTrue(points.getFirst().equals(center.add(radius, .25, 0))
                        && points.get(18).equals(center.add(radius, .45, 0)));
            BlockPos edge = BlockPos.containing(center.add(34, 0, 0));
            var clipped = new ArrayList<Vec3>();
            pattern.draw(edge, (style, pos) -> clipped.add(pos));
            assertTrue(clipped.equals(points.stream().filter(p -> edge.closerToCenterThan(p, 32)).toList()));
        }
        var early = new FrostPattern(Shape.MARK, center, 2.85, false, Vec3.ZERO, 0);
        early.draw(BlockPos.containing(center), (style, pos) -> assertTrue(style == Style.FROST));
    }
}
