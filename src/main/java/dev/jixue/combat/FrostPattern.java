package dev.jixue.combat;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** One event per pattern. Only the client expands the dots. Damage stays in StrikeZone. */
public record FrostPattern(Shape shape, Vec3 center, double radius, boolean electric, Vec3 axis, double length)
        implements CustomPacketPayload {
    public enum Shape { LANE, BREATH, SWEEP, RING, MARK, VORTEX, WAVE, ICE, SLAM, ROAR, FALL, BOLT, WHIP }
    public enum Style { FROST, SPARK, ICE, GUST, SNOW }

    public static final Type<FrostPattern> TYPE = new Type<>(Identifier.fromNamespaceAndPath("jixue", "frost_pattern"));
    private static final Shape[] SHAPES = Shape.values();
    public static final StreamCodec<ByteBuf, FrostPattern> CODEC = StreamCodec.of(FrostPattern::encode, FrostPattern::decode);
    private static final double RANGE = 32;

    public FrostPattern {
        if (!(radius >= 0 && radius <= 64 && length >= 0 && length <= 128)
                || !Double.isFinite(center.x + center.y + center.z) || !(axis.lengthSqr() <= 1.00001))
            throw new IllegalArgumentException("Invalid frost pattern");
    }

    @Override
    public Type<FrostPattern> type() {
        return TYPE;
    }

    private static boolean directional(Shape shape) {
        return shape == Shape.LANE || shape == Shape.BREATH || shape == Shape.SWEEP;
    }

    private static void encode(ByteBuf buf, FrostPattern p) {
        buf.writeByte(p.shape.ordinal());
        Vec3.STREAM_CODEC.encode(buf, p.center);
        buf.writeDouble(p.radius);
        buf.writeBoolean(p.electric);
        if (p.shape == Shape.WHIP)
            Vec3.STREAM_CODEC.encode(buf, p.axis);
        else if (directional(p.shape)) {
            buf.writeDouble(p.axis.x);
            buf.writeDouble(p.axis.z);
        }
        if (p.shape == Shape.LANE)
            buf.writeDouble(p.length);
    }

    private static FrostPattern decode(ByteBuf buf) {
        int id = buf.readUnsignedByte();
        if (id >= SHAPES.length)
            throw new IllegalArgumentException("Unknown frost pattern " + id);
        Shape shape = SHAPES[id];
        Vec3 center = Vec3.STREAM_CODEC.decode(buf);
        double radius = buf.readDouble();
        boolean electric = buf.readBoolean();
        Vec3 axis = shape == Shape.WHIP ? Vec3.STREAM_CODEC.decode(buf)
                : directional(shape) ? new Vec3(buf.readDouble(), 0, buf.readDouble()) : Vec3.ZERO;
        double length = shape == Shape.LANE ? buf.readDouble() : 0;
        return new FrostPattern(shape, center, radius, electric, axis, length);
    }

    public static void emit(ServerLevel level, Shape shape, Vec3 center, double radius) {
        new FrostPattern(shape, center, radius, false, Vec3.ZERO, 0).send(level);
    }

    public void send(ServerLevel level) {
        // Include the perimeter even when the center is outside vanilla's particle range.
        double reach = RANGE + Math.hypot(radius, length) + 1;
        for (var player : level.players())
            if (player.blockPosition().closerToCenterThan(center, reach) && ServerPlayNetworking.canSend(player, TYPE))
                ServerPlayNetworking.send(player, this);
    }

    public interface Dots {
        void add(Style style, Vec3 point);
    }

    public void draw(BlockPos viewer, Dots dots) {
        Dots visible = (style, point) -> {
            if (viewer.closerToCenterThan(point, RANGE))
                dots.add(style, point);
        };
        Style warning = electric ? Style.SPARK : Style.FROST;
        switch (shape) {
        case LANE -> {
            Vec3 side = new Vec3(axis.z, 0, -axis.x).scale(radius);
            for (double u = 0; u <= length; u += 1.4) {
                Vec3 mid = center.add(axis.scale(u));
                visible.add(warning, mid.add(side));
                visible.add(warning, mid.subtract(side));
            }
        }
        case BREATH -> {
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 ray = axis.yRot((float) Math.toRadians(sign * Battle.FROST_EDGE));
                for (int j = 2; j <= 17; j += 2)
                    visible.add(warning, center.add(ray.scale(j)));
            }
            for (int i = -35; i <= 35; i += 5)
                visible.add(warning, center.add(axis.yRot((float) Math.toRadians(i)).scale(radius)));
        }
        case SWEEP -> {
            for (int j = -16; j <= 16; j += 2) {
                Vec3 ray = axis.yRot((float) (Battle.SWEEP * j / 16));
                visible.add(warning, center.add(ray.scale(radius)));
                if (j % 4 == 0)
                    visible.add(warning, center.add(ray.scale(3)));
            }
        }
        case RING -> {
            circle(visible, warning, 0, 3.25, 14);
            circle(visible, warning, 0, radius, 36);
        }
        case MARK -> circle(visible, warning, 0, radius, 14);
        case VORTEX -> {
            for (int r = 4; r <= 12; r += 4) {
                circle(visible, Style.ICE, .4, r, 10);
                circle(visible, Style.SPARK, .6, r, 8);
                circle(visible, Style.GUST, .8, r, 4);
            }
        }
        case WAVE -> {
            circle(visible, Style.ICE, .25, radius, 18);
            circle(visible, Style.SPARK, .45, radius, 12);
        }
        case ICE -> circle(visible, Style.ICE, .4, radius, 14);
        case SLAM -> circle(visible, Style.ICE, .25, radius, 20);
        case ROAR -> circle(visible, Style.SNOW, 0, radius, 22);
        case FALL -> circle(visible, Style.ICE, .28, radius, 32);
        case WHIP -> {
            for (int i = -6; i <= 6; i++)
                visible.add(warning, center.add(axis.yRot(i * .17F).scale(radius * .88)));
        }
        case BOLT -> circle(visible, Style.SPARK, .22, .68, 4);
        }
    }

    // Only these fixed resolutions are sent by combat patterns. Initialize on first client draw.
    private static final class Rings {
        static final double[][] OFFSETS = new double[37][];

        static {
            for (int count : new int[] { 4, 8, 10, 12, 14, 18, 20, 22, 32, 36 }) {
                double[] xz = OFFSETS[count] = new double[2 * count];
                for (int i = 0; i < count; i++) {
                    double a = i * 2 * Math.PI / count;
                    xz[2 * i] = Math.cos(a);
                    xz[2 * i + 1] = Math.sin(a);
                }
            }
        }
    }

    private void circle(Dots dots, Style style, double y, double r, int count) {
        double[] xz = Rings.OFFSETS[count];
        for (int i = 0; i < xz.length; i += 2)
            dots.add(style, center.add(r * xz[i], y, r * xz[i + 1]));
    }
}
