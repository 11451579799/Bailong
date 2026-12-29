package dev.jixue.network;

import dev.jixue.Jixue;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;

/** A short-lived horizon bearing. No entity spawn, movement stream or chunk ticket. */
public record StormSignal(BlockPos center) implements CustomPacketPayload {
    public static final Type<StormSignal> TYPE = new Type<>(Jixue.id("storm_signal"));
    public static final StreamCodec<ByteBuf, StormSignal> CODEC = StreamCodec.of(
            (buf, signal) -> buf.writeLong(signal.center.asLong()), buf -> new StormSignal(BlockPos.of(buf.readLong())));

    @Override public Type<StormSignal> type() { return TYPE; }

    public static void broadcast(ServerLevel level, BlockPos center) {
        for (var player : level.players()) {
            double d = player.distanceToSqr(center.getX(), center.getY(), center.getZ());
            if (d > 64 * 64 && d < 300 * 300 && ServerPlayNetworking.canSend(player, TYPE))
                ServerPlayNetworking.send(player, new StormSignal(center));
        }
    }
}
