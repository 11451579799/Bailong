package dev.jixue;

import dev.jixue.Battle.Move;
import dev.jixue.moves.MoveSpec;
import static dev.jixue.SelfTest.check;

final class DirectorTest {
    private static Battle.State state(int phase, int range, Move last) {
        return new Battle.State(phase, 50, 90, range, 1, false, 10, 0, last, false);
    }

    static void run() {
        check(!CombatMechanics.repulse(224.9F, 1250) && CombatMechanics.repulse(225, 1250));
        check(CombatMechanics.galeActive(12, false, false, false, false));
        for (int i = 0; i < 5; i++)
            check(!CombatMechanics.galeActive(i == 0 ? 11 : 14, i == 1, i == 2, i == 3, i == 4));
        var air = new CombatDirector.AirTime();
        for (int t = 1; t <= 50; t++)
            check(!air.observe(t, true, false));
        check(air.observe(51, true, false) && !air.observe(52, false, true));
        check(!air.observe(53, true, false) && air.observe(83, true, true));
        check(FrostDome.exposed(false, false, false) && !FrostDome.exposed(true, false, false)
                && !FrostDome.exposed(false, true, false) && !FrostDome.exposed(false, false, true));
        var tracker = new CombatMechanics.ExchangeTracker();
        var id = java.util.UUID.randomUUID();
        check(tracker.release(id, 0, 1, false, false) == CombatMechanics.Return.FULL);
        check(tracker.release(id, 70, 1, false, false) == CombatMechanics.Return.HALF);
        check(tracker.release(id, 90, 2, false, false) == CombatMechanics.Return.REPEL);
        tracker.recordParry(id, 100);
        check(tracker.release(id, 110, 2, false, false) == CombatMechanics.Return.FULL);
        check(tracker.release(id, 220, 2, false, false) == CombatMechanics.Return.CHALLENGE);
        check(tracker.release(id, 260, 2, false, true) == CombatMechanics.Return.DOUBLE);
        check(tracker.release(id, 700, 3, true, false) == CombatMechanics.Return.CHALLENGE);
        check(tracker.release(java.util.UUID.randomUUID(), 701, 3, false, false) == CombatMechanics.Return.FULL);
        check(Move.REBOUND.wind == 28 && Move.SKYFALL.wind == 56 && Battle.DOME_TICKS == 220);
        check(PursuitPath.skyfallOffset(1, 0, 1).y == 48);
        var director = new CombatDirector();
        for (int i = 0; i < 32; i++)
            director.sample(true, false, false, false);
        for (int i = 1; i <= 12; i++)
            check(director.choose(state(1, 10, null), i, false, false, false) == Move.WAVE);
        director.retarget();
        for (int i = 0; i < 32; i++)
            director.sample(false, false, true, false);
        check(director.choose(state(1, 18, null), 2, false, false, false) == Move.DASH);
        director.retarget();
        for (int i = 0; i < 32; i++)
            director.sample(false, true, false, false);
        check(director.choose(state(2, 16, null), 2, true, false, false) == Move.STAR);
        director.retarget();
        director.hit(false, true);
        director.hit(false, true);
        check(director.choose(state(1, 5, null), 4, false, false, false) == Move.RING);
        director.retarget();
        director.hit(true, false);
        for (int i = 0; i < 24; i++)
            director.sample(false, false, false, true);
        check(director.choose(state(1, 18, null), 4, false, false, false) == Move.HAIL);
        for (int phase = 1; phase <= 3; phase++) {
            director.reset();
            Move last = null, previous = null;
            int highest = 0, rests = 0;
            for (int i = 0; i < 90; i++) {
                var s = state(phase, 10, last);
                Move move = director.choose(s, i, false, false, true);
                check(s.suitable(move) && move != Move.ECLIPSE && move != previous);
                highest = Math.max(highest, move.tier());
                previous = last;
                last = move;
                if (director.finish(move, true, false, true))
                    rests++;
                check(director.pressure() >= 0 && director.pressure() <= 1);
            }
            check(highest == phase && rests >= 18 && rests <= 30);
        }
        var chain = new Battle.Chain();
        for (int i = 0; i < 3; i++)
            chain.director.finish(Move.HAIL, true, false, false);
        check(chain.next(state(2, 12, null), 0, Move.FROST, false, false, false, false, false, false) == Move.FROST);
        chain.finish(true, false, true, false, true);
        check(!chain.pending() && chain.rest(false) == 40 && chain.director.pressure() == 0);
        check(Move.WAVE.spec.threat(1, false, false) == MoveSpec.Threat.SOLAR_GOLD);
        check(Move.DASH.spec.threat(1, false, false) == MoveSpec.Threat.ICE);
        check(Move.DASH.spec.threat(1, true, true) == MoveSpec.Threat.JADE);
        check(MoveSpec.values().length == Move.values().length);
        for (Move m : Move.values()) {
            check(m.pulse(0) && !m.pulse(-1) && !m.pulse(m.duration()));
            check(Move.fromCast(m.ordinal() + 1) == m);
        }
    }
}
