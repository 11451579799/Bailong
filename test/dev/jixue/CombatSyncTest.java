package dev.jixue;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.SelfTest.check;

final class CombatSyncTest {
    static void run() {
        var source = new CombatSync();
        var cache = new CombatSync();
        source.x = 29_999_900.125;
        source.z = -29_999_900.875;
        source.floor = 105.5f;
        source.yaw = 45;
        source.marks = List.of(Vec3.ZERO, new Vec3(-4.5, .25, 10));
        source.cue = new CombatFrame.Cue(456, new Vec3(1, 2, 3));
        source.cast = 11;
        source.clock = -76;
        source.horns = source.phase = source.posture = source.contact = 3;
        source.clouds = 0x7effffff;
        source.options = 63;
        source.cut = 7;
        source.stance = 100;
        source.stagger = 92;
        source.flash = 32;
        CombatFrame full = source.capture(500, false);
        check(cache.accept(roundTrip(full)));
        check(cache.options == 63 && cache.contact == 3);
        check(!cache.accept(full) && cache.x == source.x && cache.z == source.z);
        check(cache.sigils(1).equals(source.sigils(1)) && cache.cue.equals(source.cue));
        check(source.capture(500, false) == null);
        source.clock++;
        var delta = roundTrip(source.capture(500, false));
        check(delta.aim() == null && delta.cue() == null && cache.accept(delta));
        check(!new CombatSync().accept(delta));
        source.marks = List.of(new Vec3(5, 1, 0));
        source.capture(500, false);
        source.clock++;
        check(!cache.accept(roundTrip(source.capture(500, false))) && cache.clock == -75);
        check(cache.accept(roundTrip(source.capture(500, true))) && cache.clock == -74);
        check(cache.sigils(1).equals(source.sigils(1)) && !cache.accept(full));
    }

    private static CombatFrame roundTrip(CombatFrame frame) {
        var buffer = Unpooled.buffer();
        try {
            CombatFrame.CODEC.encode(buffer, frame);
            if (frame.aim() == null && frame.cue() == null)
                check(buffer.readableBytes() <= 20);
            CombatFrame copy = CombatFrame.CODEC.decode(buffer);
            check(!buffer.isReadable() && frame.equals(copy));
            return copy;
        } finally {
            buffer.release();
        }
    }
}
