package dev.jixue;

import dev.jixue.AttackCycle.Stage;
import dev.jixue.Battle.Move;
import dev.jixue.StrikeZone.Contact;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.SelfTest.check;

final class AttackTest {
    static void run() {
        for (Move move : Move.values())
            timing(move);
        transitions();
        contacts();
    }

    private static void timing(Move move) {
        AttackCycle attack = new AttackCycle();
        UUID one = new UUID(1, 1), two = new UUID(2, 2);
        attack.cancel();
        int wind = Battle.windupTicks(move, 3, true);
        attack.start(move, wind);
        for (int i = -wind; i < 0; i++) {
            check(attack.stage() == Stage.WINDUP && attack.clock() == i);
            check(attack.windupProgress() == 1. + (double) i / wind);
            attack.advanceWindup();
        }
        for (int i = 0; i < move.duration(); i++) {
            check(attack.stage() == Stage.ACTIVE && attack.clock() == i);
            check(attack.beginPulse() == move.pulse(i));
            check(attack.touched(one) != move.pulse(i) && !attack.touched(two));
            attack.touch(one);
            check(attack.advanceActive() == (i == move.duration() - 1));
        }
        attack.cancel();
        check(attack.stage() == Stage.READY && attack.move() == null && !attack.touched(one));
    }

    private static void transitions() {
        AttackCycle attack = new AttackCycle();
        check(attack.stage() == Stage.GAP && attack.remaining() == 16);
        for (int i = 0; i < 16; i++)
            attack.advanceCooldown();
        Battle.Chain chain = new Battle.Chain();
        var state = new Battle.State(2, 60, 100, 9, 1, false, 0, 0, null, false);
        Move tail = chain.next(state, 1, Move.TAIL, false, false, false, false, false, false);
        attack.start(tail, 1);
        attack.advanceWindup();
        attack.land();
        for (int i = 0; i < 8; i++)
            check(!attack.advanceActive());
        check(attack.advanceActive());
        attack.finish(chain, false, false, false, false);
        check(attack.lastHit() && attack.last() == Move.TAIL && attack.move() == null);
        check(attack.stage() == Stage.GAP && attack.remaining() == 2 && attack.echo() == 14);
        for (int i = 0; i < 2; i++) {
            attack.advanceEcho();
            attack.advanceCooldown();
        }
        check(attack.stage() == Stage.READY && attack.echo() == 12);
        Move next = chain.next(state, 2, null, false, false, false, false, false, false);
        attack.start(next, chain.windup(false));
        check(attack.echo() == 0 && next == Move.WAVE);
        attack.retarget();
        check(attack.countered() && !attack.lastHit());
        attack.cancel();
        attack.start(Move.ECLIPSE, 1);
        check(attack.tryDisrupt(true, 9) && !attack.tryDisrupt(true, 9));
        attack.advanceWindup();
        check(!attack.tryDisrupt(true, 9));
        attack.cancel();
        check(!attack.disrupted() && !attack.countered() && attack.echo() == 0);
        check(CombatMechanics.isPearlChanneling(Move.ECLIPSE, 30)
                && !CombatMechanics.isPearlChanneling(Move.ECLIPSE, 31));
        attack.recover(3);
        attack.delay(14);
        check(attack.resting() && attack.remaining() == 3);
        for (int i = 0; i < 3; i++)
            attack.advanceCooldown();
        check(attack.stage() == Stage.GAP && attack.remaining() == 14);
        attack.cancel();
        chain.reset();
        Move ring = chain.next(state, 3, Move.RING, false, false, false, false, false, false);
        attack.start(ring, 1);
        attack.advanceWindup();
        attack.counter();
        while (!attack.advanceActive()) {
            // Let the countered attack complete its remaining frames.
        }
        attack.finish(chain, false, false, true, true);
        check(attack.resting() && attack.remaining() == 35 && !chain.pending());
        for (int i = 0; i < 14; i++) {
            attack.advanceCooldown();
            attack.advanceEcho();
        }
        check(attack.echo() == 0 && attack.remaining() == 21);
        attack.cancel();
        check(attack.stage() == Stage.READY && !attack.resting() && attack.remaining() == 0);
    }

    private static Contact contact(Move move, int age, double x, double y, double z) {
        Vec3 head = new Vec3(0, 1, 6);
        var rush = new StrikeZone.Rush(head, head, Battle.rushWidth(move, 1), 10, Vec3.ZERO, new Vec3(0, 0, 6));
        var marks = List.of(new Vec3(0, 0, 12), new Vec3(6, 0, 12), new Vec3(-6, 0, 12));
        var zone = new StrikeZone(move, age, Vec3.ZERO, new Vec3(0, 0, 1), head, marks, rush);
        return StrikeZone.resolves(move, age) ? zone.contact(new Vec3(x, y, z)) : Contact.MISS;
    }

    private static void contacts() {
        check(contact(Move.TAIL, 0, 0, .64, 7) == Contact.HIT);
        check(contact(Move.TAIL, 0, 0, .65, 7) == Contact.JUMP_WINDOW);
        check(contact(Move.TAIL, 1, 0, 0, 7) == Contact.MISS);
        check(contact(Move.WAVE, 22, 0, 0, .8) == Contact.HIT);
        check(contact(Move.WAVE, 22, 0, 1, 1.8) == Contact.JUMP_WINDOW);
        check(contact(Move.FROST, 8, 0, 0, Battle.FROST_REACH) == Contact.HIT);
        check(contact(Move.FROST, 0, 0, 0, 8) == Contact.MISS);
        check(contact(Move.DASH, 9, 0, 0, 10) == Contact.MISS);
        check(contact(Move.DASH, 10, 0, 0, 10) == Contact.HIT);
        check(contact(Move.LANCE, 12, 0, 0, 6) == Contact.FIRST_BITE);
        check(contact(Move.LANCE, 12, 0, 0, 12) == Contact.HIT);
        check(contact(Move.LANCE, 14, 0, 0, 6) == Contact.MISS);
        check(contact(Move.LANCE, Battle.RETURN_BITE, 0, 0, 6.01) == Contact.MISS);
        check(contact(Move.LANCE, 28, -6, 0, 12) == Contact.HIT);
        check(contact(Move.LANCE, 28, 0, 0, 12) == Contact.MISS);
        check(contact(Move.RING, 10, 0, 0, 3.25) == Contact.HIT);
        check(contact(Move.HAIL, 12, 6, 0, 12) == Contact.HIT);
        check(contact(Move.THUNDER, 15, 6, 0, 12) == Contact.MISS);
        check(contact(Move.STAR, 0, 0, 0, 9) == Contact.HIT);
        check(contact(Move.STAR, 24, 0, 0, 9) == Contact.MISS);
        check(contact(Move.PETAL, 0, 3.95, 0, 12) == Contact.HIT);
        check(contact(Move.PETAL, 24, 3.95, 0, 12) == Contact.MISS);
        check(contact(Move.ECLIPSE, Battle.SLAM, 0, 0, .8) == Contact.HIT);
        check(contact(Move.ECLIPSE, Battle.AFTERSHOCK, 0, 1, 10) == Contact.JUMP_WINDOW);
    }
}
