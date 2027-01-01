package dev.jixue.network;

import dev.jixue.combat.Battle.Move;
import dev.jixue.entity.TargetMotion;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class CombatSyncTest {
    @Test
    void castIdsPreserveHornAndPhaseBits() {
        var sync = new CombatSync();
        sync.horns = sync.phase = 3;
        String[] ids = "- TAIL FROST DASH HAIL RING WAVE STAR LANCE THUNDER PETAL ECLIPSE SKYFALL CYCLONE REBOUND".split(" ");
        for (int id = 0; id < ids.length; id++) {
            sync.cast = id == 0 ? 0 : Move.valueOf(ids[id]).id;
            var beat = roundTrip(sync.capture(1, true)).beat();
            assertTrue(beat.cast() == id && beat.horns() == 3 && beat.phase() == 3);
        }
        sync.cast = 16;
        assertThrows(IllegalArgumentException.class, () -> sync.capture(1, true));
        sync.cast = 0;
        sync.phase = 4;
        assertThrows(IllegalArgumentException.class, () -> sync.capture(1, true));
    }

    @Test
    void recoversFromDroppedFramesAndJoins() {
        var source = new CombatSync();
        var cache = new CombatSync();
        source.x = 29_999_900.125;
        source.z = -29_999_900.875;
        source.yaw = 45;
        source.updateSigils(List.of(Vec3.ZERO, new Vec3(-4.5, .25, 10)), Vec3.ZERO, 0, false, Vec3.ZERO, Vec3.ZERO);
        source.floor = 105.5f;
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
        assertTrue(cache.accept(roundTrip(full)));
        assertTrue(cache.options == 63 && cache.contact == 3);
        assertTrue(!cache.accept(full) && cache.x == source.x && cache.z == source.z);
        assertTrue(cache.sigils(1).equals(source.sigils(1)) && cache.cue.equals(source.cue));
        assertTrue(source.capture(500, false) == null);
        source.clock++;
        var delta = roundTrip(source.capture(500, false));
        assertTrue(delta.aim() == null && delta.cue() == null && cache.accept(delta));
        assertTrue(!new CombatSync().accept(delta));
        source.updateSigils(List.of(new Vec3(5, 106.5, 0)), Vec3.ZERO, 105.5, false, Vec3.ZERO, Vec3.ZERO);
        source.capture(500, false);
        source.clock++;
        assertTrue(!cache.accept(roundTrip(source.capture(500, false))) && cache.clock == -75);
        assertTrue(cache.accept(roundTrip(source.capture(500, true))) && cache.clock == -74);
        assertTrue(cache.sigils(1).equals(source.sigils(1)) && !cache.accept(full));

        var newcomer = new CombatSync();
        CombatFrame joined = source.pairing(500);
        assertTrue(joined.aim() != null && joined.cue() != null);
        assertTrue(!cache.accept(joined) && newcomer.accept(roundTrip(joined)));
        assertTrue(source.capture(500, false) == null);
        source.clock++;
        var next = roundTrip(source.capture(500, false));
        assertTrue(next.aim() == null && next.cue() == null);
        assertTrue(cache.accept(next) && newcomer.accept(next));
        assertTrue(cache.clock == newcomer.clock && cache.sigils(0).equals(newcomer.sigils(0)));
        checkSequenceWrap(joined);
    }

    @Test
    void pairingNeverPublishesAnUnfinishedTick() {
        var source = new CombatSync();
        var early = new CombatSync();
        source.x = 15;
        source.clock = -12;
        assertTrue(early.accept(roundTrip(source.pairing(42))));
        assertTrue(early.x == 15 && early.clock == -12);
        source.x = 20;
        var first = roundTrip(source.capture(42, false));
        assertTrue(first.sequence() == 1 && first.aim() != null && first.cue() != null && early.accept(first));
        source.x = 999;
        source.clock++;
        var late = new CombatSync();
        assertTrue(late.accept(roundTrip(source.pairing(42))) && late.x == 20 && late.clock == -12);
        source.x = 20;
        var next = roundTrip(source.capture(42, false));
        assertTrue(next.aim() == null && early.accept(next) && late.accept(next));
        assertTrue(early.x == late.x && late.clock == -11);
    }

    private static void checkSequenceWrap(CombatFrame frame) {
        var receiver = new CombatSync();
        var before = new CombatFrame(500, Integer.MAX_VALUE, frame.beat(), frame.aim(), frame.cue());
        var after = new CombatFrame(500, Integer.MIN_VALUE, frame.beat(), null, null);
        assertTrue(receiver.accept(roundTrip(before)));
        assertTrue(receiver.accept(roundTrip(after)));
        assertTrue(!receiver.accept(before));
    }

    @Test
    void checkLance() {
        var source = new CombatSync();
        Vec3 origin = new Vec3(8, 20, 12);
        var targets = new java.util.ArrayList<>(List.of(origin, origin.add(2, 0, 3)));
        Vec3 end = origin.add(4, 1, 6);
        source.updateSigils(targets, origin, 20, true, origin, end);
        var full = source.capture(1, false);
        assertTrue(full.aim().marks().size() == 4 && targets.size() == 2);
        assertTrue(full.aim().marks().get(3).equals(new Vec3(4, 1, 6)));
        var rotated = source.sigils(.5f);
        source.updateSigils(targets, origin, 20, true, origin, end);
        assertTrue(source.capture(1, false) == null && rotated == source.sigils(.5f));
        source.updateSigils(targets, origin, 20, true, origin, end.add(1, 0, 0));
        var next = roundTrip(source.capture(1, false));
        assertTrue(next.cue() == null && next.aim().marks().get(3).equals(new Vec3(5, 1, 6)));
        assertTrue(!rotated.equals(source.sigils(.5f)) && full.aim().marks().get(3).equals(new Vec3(4, 1, 6)));
        targets.clear();
        source.updateSigils(targets, origin, 20, false, origin, end);
        assertTrue(roundTrip(source.capture(1, false)).aim().marks().isEmpty());
    }

    @Test
    void checkTargetMotion() {
        var motion = new TargetMotion();
        Vec3 radial = new Vec3(1, 0, 0);
        motion.observe(Vec3.ZERO, radial, true, 0);
        motion.observe(radial, radial, false, 3);
        assertTrue(!motion.sampled(3));
        for (int i = 1; i <= 3; i++)
            motion.observe(new Vec3(i, 0, i), radial, false, i * 4);
        assertTrue(motion.circling() && motion.fleeing() && motion.lead(20).length() <= 3.81);
        motion.observe(radial, radial, true, 13);
        assertTrue(!motion.circling() && !motion.fleeing() && motion.lead(20).equals(Vec3.ZERO));
        motion.invalidate();
        motion.observe(Vec3.ZERO, radial, false, 14);
        assertTrue(motion.sampled(14) && motion.drift().equals(Vec3.ZERO));
    }

    private static CombatFrame roundTrip(CombatFrame frame) {
        var buffer = Unpooled.buffer();
        try {
            CombatFrame.CODEC.encode(buffer, frame);
            if (frame.aim() == null && frame.cue() == null)
                assertTrue(buffer.readableBytes() <= 20);
            CombatFrame copy = CombatFrame.CODEC.decode(buffer);
            assertTrue(!buffer.isReadable() && frame.equals(copy));
            return copy;
        } finally {
            buffer.release();
        }
    }
}
