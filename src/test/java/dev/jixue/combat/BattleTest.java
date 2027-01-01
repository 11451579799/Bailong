package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import dev.jixue.entity.DragonTerrain;
import dev.jixue.flight.Flight;
import dev.jixue.flight.PursuitPath;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BattleTest {
    private static Move local(Battle.State state, int turn) {
        return new CombatDirector().choose(state, turn, false, false, false);
    }

    private static Battle.State duel(int phase, int range, Move last) {
        return new Battle.State(phase, 100, 100, range, 1, false, 0, 0, last, false);
    }

    private static Move choose(Battle.Chain c, int phase, Move last, Move suggestion) {
        return c.next(duel(phase, 9, last), 2, suggestion, false, false, false, false, false, false);
    }

    @Test
    void strikeZonesAndRingResponses() {
        assertTrue(Battle.tail(10, 10, -.17));
        assertTrue(!Battle.tail(2, 2, -.17) && !Battle.tail(10, 10, .89));
        assertTrue(!Battle.tail(10, -10, 0) && !Battle.tail(16, 16, 0));
        assertTrue(local(duel(1, 12, null), 0) == Battle.Move.FROST);
        var s = new Battle.State(2, 64, 85, 10, 1, true, 2, 11, Battle.Move.DASH, false);
        assertTrue(Battle.phase(.8F) == 1 && Battle.phase(.5F) == 2 && Battle.phase(.3F) == 3);
        var cone = new StrikeZone(Move.FROST, 8, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO, java.util.List.of(), null, 0);
        assertTrue(cone.contact(new Vec3(0, 0, 11)) == StrikeZone.Contact.HIT);
        assertTrue(cone.contact(new Vec3(11, 0, 1)) == StrikeZone.Contact.MISS);
        assertTrue(cone.contact(new Vec3(0, 0, 18)) == StrikeZone.Contact.MISS);
        assertTrue(!Battle.ring(2) && Battle.ring(6) && !Battle.ring(13));
        assertTrue(Presentation.ringResponse(Move.RING, -4, 3.25) == Presentation.Response.CENTRE
                && Presentation.ringResponse(Move.RING, 5, 12) == Presentation.Response.OUTSIDE
                && Presentation.ringResponse(Move.RING, -2, 12.01) == Presentation.Response.SAFE);
        assertTrue(Presentation.ringResponse(Move.PETAL, -4, Battle.INNER) == Presentation.Response.EXIT
                && Presentation.ringResponse(Move.PETAL, 17, Battle.INNER) == Presentation.Response.SAFE
                && Presentation.ringResponse(Move.PETAL, 17, 6) == Presentation.Response.CENTRE
                && Presentation.ringResponse(Move.PETAL, 17, 10) == Presentation.Response.OUTSIDE);
        assertTrue(!s.suitable(Battle.Move.DASH) && local(s, 1) != null);
    }

    @Test
    void spellAnchorsAndDescent() {
        assertTrue(PursuitPath.orbitHeight(1, false, -1) == 4 && PursuitPath.orbitHeight(3, true, 1) == 50);
        for (int phase = 1; phase <= 3; phase++) {
            for (double gap : new double[] { 0, 3.5, 12.5, 21 }) {
                Vec3 p = new Vec3(gap, 112, 0);
                Vec3 target = new Vec3(0, 111, 0);
                Vec3 frost = PursuitPath.spellAnchor(p, target, 80, 111, true, phase, false);
                Vec3 ring = PursuitPath.spellAnchor(p, target, 80, 111, false, phase, true);
                assertTrue(frost.y >= (phase == 1 ? 120 : 128) && frost.horizontalDistance() >= 12 && frost.horizontalDistance() <= Battle.FROST_REACH);
                assertTrue(ring.y >= (phase == 1 ? 120 : 131) && Battle.ring(ring.horizontalDistance()));
            }
            for (Move previous : new Move[] { Move.DASH, Move.WAVE, Move.TAIL, Move.LANCE, Move.ECLIPSE }) {
                var state = duel(phase, 9, previous);
                assertTrue(!local(state, 3).lowPass());
                assertTrue(!new Battle.Chain().next(state, 4, Move.TAIL, false, false, false,
                        false, false, false).lowPass());
            }
        }
        assertTrue(PursuitPath.descentSpeed(24, 14) > 1.5 && PursuitPath.descentSpeed(1, 10) == 0);
    }

    @Test
    void approachSlowsBeforeContactAndNeverAcceleratesPastTheCap() {
        assertTrue(PursuitPath.arrive(Vec3.ZERO).lengthSqr() == 0);
        Vec3 near = PursuitPath.arrive(new Vec3(0, -3, 4));
        assertTrue(Math.abs(near.length() - .9) < 1e-6 && near.y < 0 && near.z > 0);
        assertTrue(Math.abs(PursuitPath.arrive(new Vec3(0, 30, 40)).length() - 1.8) < 1e-6);
    }

    @Test
    void aHighBreakBrakesBeforeTheCourtInsteadOfCoastingOutOfReach() {
        // Outbound hail, lateral ring and an interrupted high storm from survival traces.
        checkFall(new Vec3(-23, 6.7, 16.4), new Vec3(.38, .27, .78), new Vec3(-5, .52, 5));
        checkFall(new Vec3(16.6, 13, -17), new Vec3(-.59, .16, -.76), new Vec3(7, .52, 0));
        checkFall(new Vec3(11.9, 41.8, 15.7), new Vec3(-.45, .60, .78), new Vec3(0, .52, 4));
        checkFall(new Vec3(-5.5, 9, -7.3), new Vec3(-.56, .17, -1.11), new Vec3(-6, .52, -3));
        Vec3 slide = PursuitPath.fallStep(new Vec3(1, 0, 0), new Vec3(-20, -1, 0), true);
        assertTrue(slide.x > .8 && slide.y < 0);
        assertTrue(PursuitPath.fallStep(Vec3.ZERO, new Vec3(15, 0, 12), false).equals(Vec3.ZERO));
    }

    private static void checkFall(Vec3 pos, Vec3 velocity, Vec3 goal) {
        boolean airborne = true;
        for (int tick = 0; tick < 42; ++tick) {
            Vec3 step = PursuitPath.fallStep(velocity, goal.subtract(pos), airborne);
            assertTrue(step.horizontalDistance() <= 1.81 && step.y >= -2.6);
            if (airborne)
                assertTrue(step.subtract(velocity).horizontalDistance() <= .391);
            else
                assertTrue(step.horizontalDistance() <= velocity.horizontalDistance());
            pos = pos.add(step);
            velocity = step;
            if (pos.y <= goal.y + .45)
                airborne = false;
            if (tick == 25)
                assertTrue(!airborne, "missed the existing descent budget");
        }
        assertTrue(pos.subtract(goal).horizontalDistance() < 1.5, "missed fixed touchdown " + pos);
    }

    @Test
    void landingAndBraking() {
        var slide = new net.minecraft.world.phys.Vec3(20, 4, 0);
        var zero = net.minecraft.world.phys.Vec3.ZERO;
        assertTrue(PursuitPath.fallTarget(slide, zero, 0, Flight.ASCENDED).equals(slide));
        for (float scale : new float[] {Flight.STANDARD, Flight.ASCENDED}) {
            assertTrue(Math.abs(PursuitPath.fallTarget(slide.add(0, 26, 0), zero, 0, scale).x - 5.5 * scale) < .001);
            assertTrue(Math.abs(PursuitPath.fallTarget(zero, zero, 0, scale).horizontalDistance() - 5.5 * scale) < .001);
            var tower = zero.add(-9.79, 27, 8.09);
            var west = zero.add(-19, 0, 0);
            var spot = PursuitPath.courtLanding(tower, zero, west, scale,
                    p -> Math.abs(p.x) < 7.5 && Math.abs(p.z) < 7.5);
            assertTrue(spot != null && spot.y == 0 && spot.x < 0 && spot.z > 0);
            assertTrue(spot.distanceTo(west) > scale * 5.5 && spot.distanceTo(tower.horizontal()) < 6);
            assertTrue(PursuitPath.courtLanding(spot, zero, west, scale, p -> true).distanceTo(spot) < .001);
            assertTrue(PursuitPath.courtLanding(tower, zero, west, scale, p -> false) == null);
            var near = PursuitPath.courtLanding(tower, zero, spot, scale, p -> p.lengthSqr() < 64);
            assertTrue(near.distanceTo(spot) >= scale * 5.5);
        }
        assertTrue(PursuitPath.clawVault(2) == 0 && PursuitPath.clawVault(22) == 0);
        assertTrue(PursuitPath.clawVault(12) > 10);
        for (int t = 2; t < 22; t++)
            assertTrue(Math.abs(PursuitPath.clawVault(t + 1) - PursuitPath.clawVault(t)) < 1.7);
        var perch = PursuitPath.recoveryLanding(new Vec3(22, 6, 0), zero, 1, 111, false);
        assertTrue(perch.y == 111.62 && perch.x == 3.8 && perch.z == 2.2);
        assertTrue(PursuitPath.recoveryLanding(zero, zero, -1, 111, false).x == 2.2);
        for (int hand : new int[]{-1, 1}) {
            Vec3 target = new Vec3(-9, 113, 4);
            var cheek = PursuitPath.recoveryLanding(target.add(22, 12, 0), target, hand, 111, true);
            assertTrue(cheek.y == perch.y && (cheek.z - target.z) * hand > 0);
            assertTrue(cheek.subtract(target).horizontalDistance() < 3);
            Vec3 inward = PursuitPath.recoveryLanding(zero, target, hand, 111, true);
            assertTrue(inward.horizontalDistance() < target.horizontalDistance() - 2);
            assertTrue(inward.subtract(target).horizontalDistance() < 3);
        }
        var rush = new net.minecraft.world.phys.Vec3(1.6, 0, 0);
        assertTrue(PursuitPath.brake(rush, rush.scale(-1), false, 1.4).x
                > PursuitPath.brake(rush, rush.scale(-1), false, 1.2).x);
    }

    @Test
    void countersAndFaults() {
        assertTrue(Battle.inBiteLane(10, 0, 5, 2.75) && !Battle.inBiteLane(10, 0, 5, -2.76));
        assertTrue(Battle.inBiteLane(-6, 8, -3, 4) && !Battle.inBiteLane(-6, 8, 3, -4));
        assertTrue(!Battle.inBiteLane(0, 10, 0, 10.1) && !Battle.inBiteLane(0, 0, 0, 0));
        assertTrue(!Battle.exposed(Move.LANCE, 9.99) && Battle.exposed(Move.LANCE, 10));
        assertTrue(Battle.exposed(Move.LANCE, 18) && !Battle.exposed(Move.LANCE, 19));
        assertTrue(!Battle.breaksReturn(Move.DASH, 12, true, 7) && !Battle.breaksReturn(Move.LANCE, 11, false, 7));
        assertTrue(!Battle.breaksReturn(Move.LANCE, 12, true, 2.99F) && Battle.breaksReturn(Move.LANCE, 12, true, 3));
        assertTrue(Move.ECLIPSE.pulse(Battle.AFTERSHOCK) && Battle.AFTERSHOCK < Move.ECLIPSE.duration()
                && !Move.ECLIPSE.pulse(Battle.AFTERSHOCK - 1) && Battle.AFTERSHOCK - Battle.FAULT_WARNING >= 20);
        assertTrue(!Battle.faultHit(0, 2.49, 0) && Battle.faultHit(0, 2.5, 0) && Battle.faultHit(0, 14, 0));
        assertTrue(!Battle.faultHit(0, 14.01, 0) && !Battle.faultHit(1.16, 8, 0) && Battle.faultHit(1.15, 8, 0));
        assertTrue(!Battle.faultHit(0, 8, .65) && Battle.faultHit(0, 8, -1.17) && !Battle.faultHit(0, 8, -2.5));
        for (int i = 0; i < 6; i++) {
            double gap = Battle.ray(i, true);
            assertTrue(!Battle.faultHit(Math.sin(gap) * 5, Math.cos(gap) * 5, 0));
            for (int r = 3; r <= 9; r++)
                assertTrue(Battle.faultHit(DragonTerrain.fractureX(i, r), DragonTerrain.fractureZ(i, r), -.17));
        }
    }

    @Test
    void tempo() {
        var c = new Battle.Chain();
        var stationary = duel(2, 9, null);
        var runner = new Battle.State(2, 60, 100, 12, 1, false, 45, 0, Move.FROST, false);
        assertTrue(stationary.openLane(true, false, false) && !stationary.openLane(false, false, false));
        assertTrue(!runner.openLane(true, false, false) && runner.openLane(true, false, true));
        assertTrue(!runner.openLane(true, true, true) && !duel(3, 22, null).openLane(true, false, true));
        for (int phase = 1; phase <= 3; phase++) {
            for (Move first : new Move[]{Move.FROST, Move.RING, Move.HAIL, Move.TAIL}) {
                c.reset();
                assertTrue(choose(c, phase, null, first) == first);
                c.finish(false, false, false, false, true);
                if (phase == 1 && (first == Move.TAIL || first == Move.HAIL)) {
                    assertTrue(!c.pending());
                    continue;
                }
                assertTrue(c.pending() && c.gap(false) == 2);
                Move second = choose(c, phase, first, null);
                assertTrue(c.step() == Battle.Link.PRESS && second != first && second.tier() <= phase);
                // One decision tick and a full tell, but no free 32-tick meal on an open lane.
                assertTrue(c.windup(true) >= 18 && 2 + 1 + c.windup(false) < 32);
                c.finish(true, false, true, false, true);
                assertTrue(!c.pending() && c.rest(true) >= 19);
            }
        }
        c.reset();
        choose(c, 2, null, Move.FROST);
        c.finish(false, false, false, false, true);
        c.next(runner, 2, null, false, false, false, false, true, false);
        assertTrue(c.step() == Battle.Link.OPEN);
        c.reset();
        choose(c, 3, null, Move.RING);
        c.finish(false, true, false, false, true);
        assertTrue(!c.pending() && c.opening() == Battle.Opening.MAJOR && c.rest(true) == 40);
        choose(c, 3, Move.RING, Move.WAVE);
        c.finish(false, false, false, false, true);
        assertTrue(!c.pending() && c.opening() == Battle.Opening.NONE && c.rest(true) == 16);
        c.reset();
        choose(c, 1, null, Move.TAIL);
        c.finish(false, false, false, false, false);
        assertTrue(c.opening() == Battle.Opening.NONE && c.rest(false) == 22);
        choose(c, 1, Move.TAIL, Move.RING);
        c.finish(false, false, false, false, false);
        assertTrue(c.gap(false) == 5);
        // Running clear buys time. Heavy commitments leave a melee opening without automatic boarding.
        c.reset();
        for (int i = 0; i < 4; i++)
            c.director.finish(Move.HAIL, false, false, false);
        choose(c, 2, null, Move.FROST);
        c.finish(false, false, false, false, false);
        assertTrue(!c.pending() && c.opening() == Battle.Opening.NONE && c.rest(false) == 22 && c.rest(true) == 18);
        assertTrue(choose(c, 2, null, Move.SKYFALL) == Move.SKYFALL);
        c.finish(false, false, false, false, false);
        assertTrue(c.opening() == Battle.Opening.MINOR && c.rest(false) == 40 && c.rest(true) == 36);
        assertTrue(c.challenge() == Move.ECLIPSE);
        c.finish(false, false, false, false, false);
        assertTrue(c.opening() == Battle.Opening.MINOR && c.rest(false) == 40 && c.rest(true) == 36);
    }

    @Test
    void crownAndClaws() {
        assertTrue(CombatMechanics.exposedHorn(0, true) == 1 && CombatMechanics.exposedHorn(0, false) == 2);
        assertTrue(CombatMechanics.exposedHorn(1, true) == 2 && CombatMechanics.exposedHorn(2, false) == 1);
        assertTrue(CombatMechanics.exposedHorn(3, true) == 0 && CombatMechanics.exposedHorn(3, false) == 0);
        for (int mask = 0; mask <= 3; mask++) {
            int beats = 0;
            for (int t = 0; t < Move.THUNDER.duration(); t++)
                if (Move.THUNDER.pulse(t) && !CombatMechanics.missingBolt(mask, Move.THUNDER, t))
                    beats++;
            assertTrue(beats == (mask % 2 == 0 ? 3 : 2));
            assertTrue(!CombatMechanics.missingBolt(mask, Move.THUNDER, 30));
            assertTrue(!CombatMechanics.missingBolt(mask, Move.STAR, 15));
            assertTrue(Presentation.warningTicks(Move.THUNDER, 10, mask) == (mask % 2 == 0 ? 5 : 0));
            assertTrue(Presentation.warningTicks(Move.THUNDER, 21, mask) == 9);
            assertTrue(CombatMechanics.galeStrength(mask) == (mask < 2 ? 1.0 : .5));
        }
        for (int response = 0; response < 3; response++) {
            var c = new Battle.Chain();
            assertTrue(choose(c, 2, null, Move.WAVE) == Move.WAVE);
            c.finish(true, false, false, false, true);
            assertTrue(c.pending());
            Move end = c.next(duel(2, 9, Move.WAVE), 3, null, false, false, false,
                    response == 0, response == 1, response == 2);
            assertTrue(end == (response == 0 ? Move.THUNDER : response == 1 ? Move.TAIL : Move.DASH));
            assertTrue(c.step() == Battle.Link.HEAVY && c.windup(false) >= 30 && c.windup(true) >= 26);
            c.finish(true, false, false, false, true);
            assertTrue(!c.pending() && c.rest(true) >= 32);
        }
        for (int stop = 0; stop < 4; stop++) {
            var c = new Battle.Chain();
            choose(c, stop == 0 ? 1 : 3, null, Move.WAVE);
            c.finish(stop != 1, stop == 2, false, stop == 3, true);
            assertTrue(!c.pending() && c.rest(false) > 0);
        }
    }

    @Test
    void chainsAndDuel() {
        assertTrue(Battle.phase(.66F) == 2 && Battle.phase(Math.nextUp(.66F)) == 1);
        assertTrue(Battle.phase(.33F) == 3 && Battle.phase(Math.nextUp(.33F)) == 2);
        var c = new Battle.Chain();
        for (boolean escaped : new boolean[]{false, true}) {
            c.reset();
            assertTrue(choose(c, 2, null, Move.FROST) == Move.FROST && !c.pending());
            c.finish(true, false, true, false, false);
            assertTrue(c.pending() && c.gap(false) == 2 && c.rest(false) == 0);
            assertTrue(choose(c, 2, Move.FROST, Move.WAVE) == Move.HAIL);
            assertTrue(c.step() == Battle.Link.FENCE && c.windup(true) >= Move.HAIL.lead && c.windup(true) < c.windup(false));
            c.finish(false, false, true, escaped, false);
            assertTrue(choose(c, 2, Move.HAIL, null) == (escaped ? Move.DASH : Move.THUNDER));
            c.finish(true, false, true, false, false);
            assertTrue(!c.pending() && c.rest(true) > 0 && c.rest(true) < c.rest(false));
        }
        c.reset();
        choose(c, 2, null, Move.FROST);
        c.finish(false, false, true, false, false);
        assertTrue(!c.pending());
        choose(c, 2, Move.FROST, Move.TAIL);
        c.finish(true, true, true, false, false);
        assertTrue(!c.pending() && c.rest(true) == 40);
        c.reset();
        choose(c, 1, null, Move.TAIL);
        c.finish(true, false, true, false, false);
        assertTrue(choose(c, 1, Move.TAIL, null) == Move.WAVE && c.step() == Battle.Link.LANDING);
        c.reset();
        assertTrue(choose(c, 1, null, Move.DASH) == Move.DASH);
        c.finish(true, false, false, false, false);
        assertTrue(choose(c, 1, Move.DASH, null) == Move.TAIL);
        c.finish(true, false, false, false, false);
        assertTrue(!c.pending() && c.rest(false) > 0);
        for (int reason = 0; reason < 3; reason++) {
            c.reset();
            assertTrue(choose(c, 1, null, Move.DASH) == Move.DASH);
            c.finish(false, false, false, false, false);
            assertTrue(c.next(duel(1, 9, Move.DASH), 2, null, false, reason == 0, reason == 1, reason == 2,
                    false, false) == Move.HAIL);
        }
        c.reset();
        Move airborne = null;
        for (Move spell : new Move[] { Move.FROST, Move.HAIL, Move.RING }) {
            assertTrue(c.next(duel(1, 20, airborne), 3, spell, false, false, false, false, false, false) == spell);
            c.finish(false, false, false, false, false);
            airborne = spell;
        }
        assertTrue(c.next(duel(1, 20, airborne), 4, null, false, false, false, false, false, false) == Move.WAVE);
        assertTrue(c.step() == Battle.Link.OPEN && c.windup(false) == Move.WAVE.wind);
        c.reset();
        assertTrue(c.next(duel(2, 9, null), 1, null, false, true, false, false, false, false) == Move.DASH);
        c.finish(false, false, false, false, false);
        assertTrue(choose(c, 2, Move.DASH, null) == Move.LANCE);
        assertTrue(c.next(duel(3, 9, null), 2, null, true, false, false, false, false, false) == Move.STAR);
        c.finish(true, false, false, false, false);
        assertTrue(choose(c, 3, Move.STAR, null) == Move.PETAL);
        c.finish(false, false, false, false, false);
        assertTrue(choose(c, 3, Move.PETAL, null) == Move.ECLIPSE);
        c.finish(true, false, false, false, false);
        assertTrue(!c.pending() && c.rest(false) >= 40);
        assertTrue(c.next(duel(3, 8, null), 3, null, false, false, false, true, false, false) == Move.WAVE);
        assertTrue(c.challenge() == Move.ECLIPSE && c.windup(true) >= 42);
        c.finish(false, true, false, false, true);
        assertTrue(!c.pending() && c.rest(true) >= 32);
        c.reset();
        choose(c, 3, null, Move.PETAL);
        c.finish(true, false, false, false, false);
        assertTrue(c.pending());
        c.holdStorm();
        assertTrue(!c.pending());
        assertTrue(Battle.wardHealth(0, 820, false, 0) == 820 * .14F && Battle.wardHealth(0, 820, true, 1) == 0);
        assertTrue(Battle.wardHealth(0, 1250, false, 0) == 175 && Battle.wardHealth(160, 1000, false, 0) == 160);
        assertTrue(Battle.wardHealth(60, 820, true, 0) == 60);
        assertTrue(Battle.wardHealth(0, 820, true, 0) == 820 * .04F);
        assertTrue(Battle.wardHealth(0, 1250, true, 0) == 50);
        assertTrue(Battle.nextPhase(1, .1F) == 2 && Battle.nextPhase(2, .33F) == 3);
        assertTrue(Battle.nextPhase(1, .66F) == 2 && Battle.nextPhase(2, .34F) == 2);
        assertTrue(Battle.lastStand(.14F) && !Battle.lastStand(.141F));
        assertTrue(!CombatMechanics.braceForDuel(3, false, 34, 81.968F / 480));
        assertTrue(CombatMechanics.braceForDuel(3, false, 21, 40.568F / 480));
        assertTrue(CombatMechanics.braceForDuel(3, false, 1, .001F));
        assertTrue(!CombatMechanics.braceForDuel(3, false, 0, .08F));
        assertTrue(!CombatMechanics.braceForDuel(3, true, 68, .08F));
        assertTrue(!CombatMechanics.braceForDuel(2, false, 68, .08F));
        Move[] duel = {Move.DASH, Move.TAIL, Move.LANCE, Move.WAVE};
        for (int beat = 0; beat < 8; beat++) {
            assertTrue(c.duel(duel(3, 9, beat == 0 ? null : duel[(beat - 1) & 3]), beat) == duel[beat & 3]);
            assertTrue(c.windup(true) >= 18 && c.windup(true) <= 32 && c.step() == Battle.Link.DUEL);
            if (duel[beat & 3] == Move.TAIL)
                assertTrue(c.windup(true) >= 30);
            c.finish(true, false, false, false, true);
            assertTrue(!c.pending() && c.rest(true) == (beat % 4 == 0 ? 26 : 14));
        }
        c.reset();
        choose(c, 3, null, Move.STAR);
        c.finish(false, false, false, true, false);
        assertTrue(!c.pending());
        for (int phase = 1; phase <= 3; phase++) {
            c.reset();
            Move prev = null;
            int rams = 0;
            for (int i = 0; i < 24; i++) {
                Move m = c.next(duel(phase, 18, prev), i, null, false, false, false, false, false, false);
                assertTrue(m.tier() <= phase && m != prev);
                if (m == Move.DASH || m == Move.LANCE)
                    rams++;
                prev = m;
                c.finish(false, false, false, false, false);
            }
            assertTrue(rams * 5 <= 24);
        }
    }
}
