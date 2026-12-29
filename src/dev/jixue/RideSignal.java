package dev.jixue;

import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/** The dragon's shared RIDING flag cannot identify the local rider in multiplayer. */
record RideSignal(boolean active) implements CustomPacketPayload {
    static final Type<RideSignal> TYPE = new Type<>(Jixue.id("spine_ride"));
    static final StreamCodec<ByteBuf, RideSignal> CODEC = StreamCodec.of(
            (buf, signal) -> buf.writeBoolean(signal.active), buf -> new RideSignal(buf.readBoolean()));

    @Override public Type<RideSignal> type() { return TYPE; }

    static void send(ServerPlayer rider, boolean active) {
        if (ServerPlayNetworking.canSend(rider, TYPE))
            ServerPlayNetworking.send(rider, new RideSignal(active));
    }
}
