package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import dev.jixue.entity.FrostDome;
import dev.jixue.flight.PursuitPath;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class DirectorTest {
    private static Battle.State state(int phase, int range, Move last) {
        return new Battle.State(phase, 50, 90, range, 1, false, 10, 0, last, false);
    }

    @Test
    void repulseAndAirTime() {
        assertTrue(!CombatMechanics.repulse(224.9F, 1250) && CombatMechanics.repulse(225, 1250));
        assertTrue(CombatMechanics.galeActive(12, false, false, false, false));
        for (int i = 0; i < 5; i++)
            assertTrue(!CombatMechanics.galeActive(i == 0 ? 11 : 14, i == 1, i == 2, i == 3, i == 4));
        var air = new CombatDirector.AirTime();
        for (int t = 1; t <= 50; t++)
            assertTrue(!air.observe(t, true, false));
        assertTrue(air.observe(51, true, false) && !air.observe(52, false, true));
        assertTrue(!air.observe(53, true, false) && air.observe(83, true, true));
        assertTrue(FrostDome.exposed(false, false, false) && !FrostDome.exposed(true, false, false)
                && !FrostDome.exposed(false, true, false) && !FrostDome.exposed(false, false, true));
    }

    @Test
    void exchangeTracker() {
        var tracker = new CombatMechanics.ExchangeTracker();
        var id = java.util.UUID.randomUUID();
        assertTrue(tracker.release(id, 0, 1, false, false) == CombatMechanics.Return.FULL);
        assertTrue(tracker.release(id, 70, 1, false, false) == CombatMechanics.Return.HALF);
        assertTrue(tracker.release(id, 90, 2, false, false) == CombatMechanics.Return.REPEL);
        tracker.recordParry(id, 100);
        assertTrue(tracker.release(id, 110, 2, false, false) == CombatMechanics.Return.FULL);
        assertTrue(tracker.release(id, 220, 2, false, false) == CombatMechanics.Return.CHALLENGE);
        assertTrue(tracker.release(id, 260, 2, false, true) == CombatMechanics.Return.DOUBLE);
        assertTrue(tracker.release(id, 700, 3, true, false) == CombatMechanics.Return.CHALLENGE);
        assertTrue(tracker.release(java.util.UUID.randomUUID(), 701, 3, false, false) == CombatMechanics.Return.FULL);
        assertTrue(Move.REBOUND.wind == 28 && Move.SKYFALL.wind == 56 && Battle.DOME_TICKS == 220);
        assertTrue(PursuitPath.skyfallOffset(1, 0, 1).y == 48);
    }

    @Test
    void pressureAndRest() {
        var director = new CombatDirector();
        for (int i = 0; i < 32; i++)
            director.sample(true, false, false, false);
        for (int i = 1; i <= 12; i++)
            assertTrue(director.choose(state(1, 10, null), i, false, false, false) == Move.WAVE);
        director.retarget();
        for (int i = 0; i < 32; i++)
            director.sample(false, false, true, false);
        assertTrue(director.choose(state(1, 18, null), 2, false, false, false) == Move.DASH);
        director.retarget();
        for (int i = 0; i < 32; i++)
            director.sample(false, true, false, false);
        assertTrue(director.choose(state(2, 16, null), 2, true, false, false) == Move.STAR);
        assertTrue(director.choose(state(3, 16, null), 1, true, false, false) != Move.FROST);
        director.retarget();
        director.hit(false, true);
        director.hit(false, true);
        assertTrue(director.choose(state(1, 5, null), 4, false, false, false) == Move.RING);
        director.retarget();
        director.hit(true, false);
        for (int i = 0; i < 24; i++)
            director.sample(false, false, false, true);
        assertTrue(director.choose(state(1, 18, null), 4, false, false, false) == Move.HAIL);
        for (int phase = 1; phase <= 3; phase++) {
            director.reset();
            Move last = null, previous = null;
            int highest = 0, rests = 0;
            for (int i = 0; i < 90; i++) {
                var s = state(phase, 10, last);
                Move move = director.choose(s, i, false, false, true);
                assertTrue(s.suitable(move) && move != Move.ECLIPSE && move != previous);
                highest = Math.max(highest, move.tier());
                previous = last;
                last = move;
                if (director.finish(move, true, false, true))
                    rests++;
                assertTrue(director.pressure() >= 0 && director.pressure() <= 1);
            }
            assertTrue(highest == phase && rests >= 18 && rests <= 30);
        }
    }

    @Test
    void interceptRequiresPassiveTravelAndAlwaysShowsTheSecondLane() {
        var c = new Battle.Chain();
        for (int hits = 0; hits <= 2; hits++) {
            c.reset();
            for (int i = 0; i < 24; i++) {
                c.director.sample(false, true, false, false, i >= 21);
                if (i == 14 && hits >= 1 || i == 22 && hits >= 2)
                    c.director.hit(true, false);
                if (i < 21)
                    assertTrue(!c.director.passiveOrbit());
            }
            assertTrue(c.director.passiveOrbit() == (hits < 2));
            if (hits == 2)
                continue;
            assertTrue(c.next(state(2, 15, null), 1, null, false, false, false, false, true, false) == Move.HAIL);
            c.finish(false, false, false, false, false);
            assertTrue(c.pending());
            if (hits == 1)
                c.director.sample(false, false, false, false, false);
            Move chase = c.next(state(2, 15, Move.HAIL), 2, Move.FROST, false, false, false, false, true, false);
            if (hits == 1) {
                assertTrue(chase == Move.FROST && c.step() == Battle.Link.OPEN);
            } else {
                assertTrue(chase == Move.DASH && c.step() == Battle.Link.INTERCEPT && c.windup(true) >= 22);
                c.finish(false, false, false, false, false, true);
                assertTrue(!c.pending() && c.opening() == Battle.Opening.MINOR);
                assertTrue(!c.director.canIntercept());
            }
        }
        c.director.retarget();
        assertTrue(!c.director.passiveOrbit());
    }

    @Test
    void domeResetsPressureAndRepetitionButKeepsTheLesson() {
        var chain = new Battle.Chain();
        chain.lure(1);
        chain.finish(false, false, false, false, false);
        chain.director.finish(Move.HAIL, true, false, false);
        chain.director.sample(false, true, false, false, true);
        assertTrue(!chain.director.canIntercept());
        chain.reset();
        assertTrue(chain.taughtLure() && !chain.director.passiveOrbit() && chain.director.pressure() == 0);
        assertTrue(chain.next(state(2, 20, Move.HAIL), 3, null, true, false, false, false, false, false) == Move.SKYFALL);
        chain.finish(false, false, false, true, false);
        chain.director.sample(false, true, false, false, true);
        assertTrue(chain.next(state(2, 20, Move.SKYFALL), 4, null, false, false, false, false, true, false) == Move.HAIL);
    }

    @Test
    void cutoffWorksAtTheApproachBoundaryAndStillYieldsToACounter() {
        for (int range : new int[]{4, 24}) {
            var c = new Battle.Chain();
            c.director.sample(false, true, false, false, true);
            assertTrue(c.next(state(2, range, null), 1, null, false, false, false, false, true, false) == Move.HAIL);
            c.finish(true, false, false, false, false);
            assertTrue(c.next(state(2, range, Move.HAIL), 2, null, false, false, false, false, true, false) == Move.DASH);
            c.finish(false, true, false, false, false);
            assertTrue(!c.pending() && c.opening() == Battle.Opening.MAJOR && c.rest(false) == 44);
        }
    }

    @Test
    void chainResetAndThreats() {
        var chain = new Battle.Chain();
        for (int i = 0; i < 3; i++)
            chain.director.finish(Move.HAIL, true, false, false);
        assertTrue(chain.next(state(2, 12, null), 0, Move.FROST, false, false, false, false, false, false) == Move.FROST);
        chain.finish(true, false, true, false, true);
        assertTrue(!chain.pending() && chain.rest(false) == 40 && chain.director.pressure() == 0);
        assertTrue(Move.WAVE.spec.threat(1, false, false) == MoveSpec.Threat.SOLAR_GOLD);
        assertTrue(Move.DASH.spec.threat(1, false, false) == MoveSpec.Threat.ICE);
        assertTrue(Move.DASH.spec.threat(1, true, true) == MoveSpec.Threat.JADE);
        assertTrue(MoveSpec.values().length == Move.values().length);
        for (Move m : Move.values()) {
            assertTrue(m.pulse(m == Move.TAIL ? Battle.TAIL_IMPACT : 0) && !m.pulse(-1) && !m.pulse(m.duration()));
            assertTrue(Move.fromCast(m.ordinal() + 1) == m);
        }
    }
}
