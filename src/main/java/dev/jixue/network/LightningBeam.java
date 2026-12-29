package dev.jixue.network;

import dev.jixue.Jixue;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Send the two endpoints once. The client and vanilla fallback share the same particle spacing. */
public record LightningBeam(Vec3 start, Vec3 end) implements CustomPacketPayload {
    public static final Type<LightningBeam> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Jixue.MOD_ID, "lightning_beam"));
    public static final StreamCodec<ByteBuf, LightningBeam> CODEC = StreamCodec.composite(
            Vec3.STREAM_CODEC, LightningBeam::start, Vec3.STREAM_CODEC, LightningBeam::end, LightningBeam::new);
    private static final double RANGE = 32.0;

    @Override
    public Type<LightningBeam> type() {
        return TYPE;
    }

    public static void send(ServerLevel level, Vec3 a, Vec3 b) {
        var beam = new LightningBeam(a, b);
        Vec3 midpoint = a.lerp(b, 0.5);
        double radius = RANGE + a.distanceTo(b) * 0.5;
        for (var player : level.players()) {
            if (!player.blockPosition().closerToCenterThan(midpoint, radius))
                continue;
            if (ServerPlayNetworking.canSend(player, TYPE))
                ServerPlayNetworking.send(player, beam);
            else
                beam.draw(player.blockPosition(), (type, p, count, jitter, speed) ->
                        level.sendParticles(player, type, false, false, p.x, p.y, p.z, count, jitter, jitter, jitter, speed));
        }
    }

    public interface Particles {
        void add(ParticleOptions type, Vec3 pos, int count, double jitter, double speed);
    }

    public void draw(BlockPos viewer, Particles particles) {
        int steps = Math.clamp((int) Math.ceil(start.distanceTo(end) * 1.6), 6, 28);
        for (int i = 0; i <= steps; i++) {
            Vec3 p = start.lerp(end, (double) i / steps);
            if (!viewer.closerToCenterThan(p, RANGE) || viewer.closerToCenterThan(p, 2.5))
                continue;
            particles.add(ParticleTypes.ELECTRIC_SPARK, p, 1, i == 0 || i == steps ? 0.0 : 0.18, 0.02);
            if (i % 4 == 0 && !viewer.closerToCenterThan(p, 5))
                particles.add(ParticleTypes.END_ROD, p, 1, 0.06, 0.01);
        }
    }
}
