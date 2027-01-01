package dev.jixue.network;

import dev.jixue.combat.Battle.Move;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** Absolute tick state plus optional changes to the slower telegraph and effect channels. */
public record CombatFrame(int entity, int sequence, Beat beat, Aim aim, Cue cue) implements CustomPacketPayload {
    public static final Type<CombatFrame> TYPE = new Type<>(Identifier.fromNamespaceAndPath("jixue", "combat_frame"));
    public static final StreamCodec<ByteBuf, CombatFrame> CODEC = StreamCodec.of(CombatFrame::write, CombatFrame::read);

    record Beat(int cast, int clock, int flash, int contact, int horns, int cut, int clouds, int options,
            int phase, int posture, int stance, int stagger) {
        Beat {
            if ((cast & ~Move.CAST_MASK) != 0 || (phase & ~3) != 0)
                throw new IllegalArgumentException("Invalid cast or phase");
        }
    }
    record Aim(float yaw, double x, double z, float floor, List<Vec3> marks) {
        Aim {
            marks = List.copyOf(marks);
            if (marks.size() > 6)
                throw new IllegalArgumentException("Too many sigils");
        }
    }
    public record Cue(int packed, Vec3 offset) {}

    @Override
    public Type<CombatFrame> type() { return TYPE; }

    private static void vector(ByteBuf b, Vec3 v) {
        b.writeFloat((float) v.x).writeFloat((float) v.y).writeFloat((float) v.z);
    }

    private static Vec3 vector(ByteBuf b) {
        return new Vec3(b.readFloat(), b.readFloat(), b.readFloat());
    }

    private static void write(ByteBuf b, CombatFrame frame) {
        VarInt.write(b, frame.entity);
        VarInt.write(b, frame.sequence);
        Beat t = frame.beat;
        b.writeShort(t.cast | t.horns << 4 | t.cut << 6 | t.phase << 9 | t.posture << 11 | (t.options & 32) << 10
                | (frame.aim != null ? 1 << 13 : 0) | (frame.cue != null ? 1 << 14 : 0));
        b.writeShort(t.clock).writeByte(t.flash).writeByte(t.contact << 5 | (t.options & 31));
        b.writeByte(t.stance).writeByte(t.stagger);
        VarInt.write(b, t.clouds);
        if (frame.aim != null) {
            Aim a = frame.aim;
            b.writeFloat(a.yaw).writeDouble(a.x).writeDouble(a.z).writeFloat(a.floor).writeByte(a.marks.size());
            for (Vec3 mark : a.marks)
                vector(b, mark);
        }
        if (frame.cue != null) {
            VarInt.write(b, frame.cue.packed);
            vector(b, frame.cue.offset);
        }
    }

    private static CombatFrame read(ByteBuf b) {
        int id = VarInt.read(b), seq = VarInt.read(b), bits = b.readUnsignedShort();
        int clock = b.readShort(), flash = b.readUnsignedByte(), options = b.readUnsignedByte();
        int stance = b.readUnsignedByte(), stagger = b.readUnsignedByte();
        Beat beat = new Beat(bits & Move.CAST_MASK, clock, flash, options >>> 5, bits >>> 4 & 3, bits >>> 6 & 7,
                VarInt.read(b), (options & 31) | (bits >>> 10 & 32), bits >>> 9 & 3, bits >>> 11 & 3, stance, stagger);
        Aim aim = null;
        if ((bits & 8192) != 0) {
            float yaw = b.readFloat();
            double x = b.readDouble(), z = b.readDouble();
            float floor = b.readFloat();
            int count = b.readUnsignedByte();
            if (count > 6)
                throw new IllegalArgumentException("Invalid sigil count");
            List<Vec3> marks = new ArrayList<>(count);
            for (int i = 0; i < count; i++)
                marks.add(vector(b));
            aim = new Aim(yaw, x, z, floor, marks);
        }
        Cue cue = (bits & 16384) != 0 ? new Cue(VarInt.read(b), vector(b)) : null;
        return new CombatFrame(id, seq, beat, aim, cue);
    }
}
