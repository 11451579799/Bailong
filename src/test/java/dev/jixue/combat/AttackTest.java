package dev.jixue.combat;

import dev.jixue.combat.AttackCycle.Stage;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.StrikeZone.Contact;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AttackTest {
    @Test
    void obstructedDashCannotHitBeyondTravelOrRewardADodgeThere() {
        var axis = new Vec3(0, 0, 1);
        for (double length : new double[] {0, 4, 13}) {
            Vec3 head = axis.scale(length);
            var rush = new StrikeZone.Rush(head, head, 2.45, length, Vec3.ZERO, Vec3.ZERO);
            var zone = new StrikeZone(Move.DASH, 10, Vec3.ZERO, axis, head, List.of(), rush, 0);
            assertTrue(zone.dashWake(head) == (length > 0));
            assertTrue(zone.contact(head.add(axis)) == Contact.MISS);
            assertTrue(!zone.slippedPastOnMiss(head.add(axis), head.add(4, 0, 1)));
        }
        var attack = new AttackCycle();
        attack.cancel();
        attack.start(Move.DASH, 20);
        attack.preparePass(38);
        assertTrue(attack.clock() == -38 && attack.windupProgress() == 0);
    }

    @Test
    void timingForEveryMove() {
        for (Move move : Move.values())
            timing(move);
    }

    @Test
    void lureRestAndFollowUp() {
        var call = new Battle.Chain();
        assertTrue(call.lure(1) == Move.DASH && call.windup(true) == 38);
        call.finish(false, false, false, false, true);
        assertTrue(!call.pending() && call.rest(true) == 48);
        call.lure(2);
        call.finish(true, false, false, false, true);
        assertTrue(call.pending() && call.rest(false) == 0);
        call.lure(3);
        call.finish(true, true, false, false, false);
        assertTrue(!call.pending() && call.rest(false) == 48);
    }

    @Test
    void stormClouds() {
        var banks = new StormBanks();
        for (double time : new double[]{100, 1046.5, 123456789.}) {
            for (int clock : new int[]{-75, -54, -20, 22, 54}) {
                var sky = StormBanks.Sky.at(time, true, clock);
                assertTrue(sky.hitTile(Vec3.ZERO, new Vec3(0, 65, 0), 0, 0) == -1);
                for (int arm = 0; arm < 6; arm++) {
                    for (int j = 0; j < StormBanks.STEPS; j++) {
                        Vec3 at = sky.block(arm, j).base();
                        Vec3 below = at.add(0, -3, 0), above = at.add(0, 3, 0);
                        int tile = sky.hitTile(below, above, 0, 0);
                        assertTrue(tile >= 0 && tile / StormBanks.STEPS == arm);
                        assertTrue(sky.hitTile(below, above, 1 << arm, 0) == -1);
                        if (sky.storm() > 0)
                            assertTrue(sky.hitTile(below, above, 0, 1 << sky.spoke(arm) % 3) == -1);
                    }
                }
            }
        }
        assertTrue(banks.breakArm(3, 10, 32766, false) && !banks.breakArm(0, 11, 32767, false));
        assertTrue(StormBanks.burstAge(banks.state(), 32769.5) == 3.5 && StormBanks.tile(banks.state()) == 3);
        assertTrue(banks.breakArm(9, 20, 32776, true) && StormBanks.stored(banks.state()) == 1);
        assertTrue(banks.suppress(-10, 0) && StormBanks.quiet(banks.state(), -5));
        banks.begin();
        assertTrue(banks.suppress(-8, 0) && banks.suppress(0, 0) && !banks.suppress(1, 0));
        assertTrue(banks.breakArm(18, 25, 32781, false) && !banks.suppress(15, CombatMechanics.TEMPEST));
        assertTrue(banks.suppress(16, CombatMechanics.TEMPEST) && banks.suppress(30, CombatMechanics.TEMPEST));
        assertTrue(StormBanks.stored(banks.state()) == 0 && !banks.suppress(31, 0));
        banks.begin();
        assertTrue(!banks.suppress(-2, 0) && !StormBanks.quiet(banks.state(), 30));
        banks.tick(10 + StormBanks.REGROW);
        assertTrue(!StormBanks.missing(banks.state(), 0) && StormBanks.missing(banks.state(), 1));
        banks.tick(25 + StormBanks.REGROW);
        assertTrue(banks.state() == 0);
        for (int arm = 0; arm < 3; arm++)
            banks.breakArm(arm * StormBanks.STEPS, 420, 33176, false);
        assertTrue(StormBanks.stored(banks.state()) == 2);
    }

    @Test
    void eclipseChannels() {
        assertTrue(!Battle.eyeOpen(-67) && Battle.eyeOpen(-66) && Battle.eyeOpen(33) && !Battle.eyeOpen(34));
        assertTrue(Battle.CLOSE_EYE - Battle.OPEN_EYE >= 10 + 3 * 20 + 2 * 3 + 15);
        assertTrue(Battle.channelPower(0) == 1 && Battle.channelPower(1) == 2. / 3
                && Battle.channelPower(5) == 1. / 3 && Battle.channelPower(Battle.ALL_CHANNELS) == 0);
        Vec3 axis = new Vec3(0, 0, 1);
        for (int i = 0; i < 6; i++) {
            double a = Battle.ray(i, false);
            Vec3 along = new Vec3(Math.sin(a), 0, Math.cos(a));
            int cut = Battle.cutChannel(0, along.x, along.z);
            assertTrue(cut == 1 << i % 3 && Battle.cutRay(cut, (i + 3) % 6));
            int two = Battle.cutChannel(cut, along.x, along.z);
            assertTrue(Integer.bitCount(two) == 2 && Battle.cutChannel(two, along.x, along.z) == Battle.ALL_CHANNELS);
            assertTrue(!Battle.shelter(cut, along.x, along.z));
            for (int tick : new int[]{Battle.SLAM + 9, Battle.AFTERSHOCK}) {
                var open = new StrikeZone(Move.ECLIPSE, tick, Vec3.ZERO, axis, Vec3.ZERO, List.of(Vec3.ZERO), null, cut);
                var full = new StrikeZone(Move.ECLIPSE, tick, Vec3.ZERO, axis, Vec3.ZERO, List.of(Vec3.ZERO), null, 0);
                for (int j = 0; j < 6; j++) {
                    Vec3 position = new Vec3(Math.sin(Battle.ray(j, false)), 0, Math.cos(Battle.ray(j, false)))
                            .scale(Battle.wave(9));
                    assertTrue(full.contact(position) == Contact.HIT);
                    assertTrue(open.contact(position) == (i % 3 == j % 3 ? Contact.MISS : Contact.HIT));
                }
            }
            var outer = new StrikeZone(Move.ECLIPSE, 24, Vec3.ZERO, axis, Vec3.ZERO, List.of(Vec3.ZERO), null, cut);
            assertTrue(outer.contact(along.scale(7)) == Contact.HIT);
        }
    }

    private static void timing(Move move) {
        AttackCycle attack = new AttackCycle();
        UUID one = new UUID(1, 1), two = new UUID(2, 2);
        attack.cancel();
        int wind = move.windup(3, true);
        attack.start(move, wind);
        for (int i = -wind; i < 0; i++) {
            assertTrue(attack.stage() == Stage.WINDUP && attack.clock() == i);
            assertTrue(!attack.canChangePhase());
            assertTrue(attack.windupProgress() == 1. + (double) i / wind);
            attack.advanceWindup();
        }
        for (int i = 0; i < move.duration(); i++) {
            assertTrue(attack.stage() == Stage.ACTIVE && attack.clock() == i);
            assertTrue(!attack.canChangePhase());
            assertTrue(attack.mayFinish() == (i == move.duration() - 1 || move == Move.TAIL && i >= Battle.TAIL_END));
            assertTrue(attack.beginPulse() == move.pulse(i));
            if (move == Move.ECLIPSE) {
                assertTrue(attack.borrowLightning(one) == (i == Battle.SLAM));
                if (i == Battle.AFTERSHOCK - 1)
                    assertTrue(attack.borrowLightning(two) && !attack.borrowLightning(two));
            }
            assertTrue(attack.touched(one) == (i > 0 && !move.pulse(i)) && !attack.touched(two));
            attack.touch(one);
            assertTrue(attack.advanceActive() == (i == move.duration() - 1));
        }
        attack.cancel();
        assertTrue(attack.stage() == Stage.READY && attack.move() == null && !attack.touched(one));
    }

    @Test
    void interruptedPulsesCannotLeakIntoTheNextCast() {
        var cycle = new AttackCycle();
        UUID player = new UUID(0, 1);
        for (Move move : Move.values()) {
            cycle.cancel();
            cycle.start(move, 1);
            cycle.advanceWindup();
            if (move == Move.TAIL)
                for (int age = 0; age < Battle.TAIL_IMPACT; age++)
                    assertTrue(!cycle.beginPulse() && !cycle.advanceActive());
            assertTrue(cycle.beginPulse() && !cycle.touched(player));
            cycle.touch(player);
            cycle.land();
            cycle.cancel();
            assertTrue(cycle.move() == null && !cycle.touched(player) && cycle.stage() == Stage.READY);
        }
    }

    @Test
    void transitions() {
        AttackCycle attack = new AttackCycle();
        assertTrue(attack.stage() == Stage.GAP && attack.remaining() == 16 && attack.canChangePhase());
        for (int i = 0; i < 16; i++)
            attack.advanceCooldown();
        Battle.Chain chain = new Battle.Chain();
        var state = new Battle.State(2, 60, 100, 9, 1, false, 0, 0, null, false);
        Move tail = chain.next(state, 1, Move.TAIL, false, false, false, false, false, false);
        attack.start(tail, 1);
        attack.advanceWindup();
        attack.land();
        for (int i = 0; i < Battle.TAIL_END; i++)
            assertTrue(!attack.advanceActive());
        assertTrue(attack.advanceActive());
        attack.finish(chain, false, false, false, false);
        assertTrue(attack.lastHit() && attack.last() == Move.TAIL && attack.move() == null);
        assertTrue(attack.stage() == Stage.GAP && attack.remaining() == 2 && attack.echo() == 14);
        for (int i = 0; i < 2; i++) {
            attack.advanceEcho();
            attack.advanceCooldown();
        }
        assertTrue(attack.stage() == Stage.READY && attack.echo() == 12 && attack.canChangePhase());
        Move next = chain.next(state, 2, null, false, false, false, false, false, false);
        attack.start(next, chain.windup(false));
        assertTrue(attack.echo() == 0 && next == Move.WAVE);
        attack.retarget();
        assertTrue(attack.countered() && !attack.lastHit());
        attack.cancel();
        attack.start(Move.ECLIPSE, 1);
        assertTrue(attack.tryDisrupt(true, 9) && !attack.tryDisrupt(true, 9));
        attack.advanceWindup();
        assertTrue(!attack.tryDisrupt(true, 9));
        attack.cancel();
        assertTrue(!attack.disrupted() && !attack.countered() && attack.echo() == 0);
        assertTrue(CombatMechanics.isPearlChanneling(Move.ECLIPSE, 30)
                && !CombatMechanics.isPearlChanneling(Move.ECLIPSE, 31));
        attack.recover(3);
        attack.delay(14);
        assertTrue(attack.resting() && attack.remaining() == 3 && !attack.canChangePhase());
        for (int i = 0; i < 3; i++)
            attack.advanceCooldown();
        assertTrue(attack.stage() == Stage.GAP && attack.remaining() == 14);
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
        assertTrue(attack.resting() && attack.remaining() == 40 && !chain.pending());
        for (int i = 0; i < 14; i++) {
            attack.advanceCooldown();
            attack.advanceEcho();
        }
        assertTrue(attack.echo() == 0 && attack.remaining() == 26);
        attack.cancel();
        assertTrue(attack.stage() == Stage.READY && !attack.resting() && attack.remaining() == 0);
    }

    @Test
    void onlyCleanCountersLowerTheCheekDuringRecovery() {
        for (Move move : new Move[]{Move.HAIL, Move.RING, Move.FROST, Move.DASH, Move.LANCE}) {
            for (int scenario = 0; scenario < 3; scenario++) {
                var a = new AttackCycle();
                var chain = new Battle.Chain();
                a.cancel();
                a.start(chain.special(move, 1), 1);
                a.advanceWindup();
                a.credit(8);
                a.counter();
                if (scenario == 1)
                    a.land();
                if (scenario == 2)
                    a.retarget();
                assertTrue(!a.closeRecovery());
                while (!a.advanceActive()) {}
                a.finish(chain, false, false, false, false);
                assertTrue(a.remaining() == 44 && a.opening() == Battle.Opening.MAJOR);
                for (int i = 0; i < 44; i++) {
                    assertTrue(a.closeRecovery() == (scenario == 0 && !Battle.isRush(move)));
                    a.advanceCooldown();
                }
                assertTrue(!a.closeRecovery());
            }
        }
    }

    @Test
    void breakPriorityStartsAtTouchdownAndFallHasATimeLimit() {
        for (boolean ledge : new boolean[]{false, true}) {
            var a = new AttackCycle();
            a.cancel();
            a.credit(8);
            a.beginFall(68);
            for (int i = 0; i < (ledge ? AttackCycle.MAX_FALL_TICKS : 19); i++) {
                assertTrue(a.falling() && !a.canBoard(8) && !a.canStrikeWard(8) && a.remaining() == 68);
                a.advanceCooldown();
            }
            if (!ledge)
                a.touchDown();
            assertTrue(!a.falling() && a.canStrikeWard(8) && a.remaining() == 68);
            for (int i = 0; i < 12; i++) {
                assertTrue(a.canBoard(8) && !a.canBoard(9));
                a.advanceCooldown();
            }
            assertTrue(a.canBoard(9) && a.remaining() == 56);
        }
    }

    @Test
    void closeBreathMissExposesFlankWithoutAnotherRide() {
        for (int scenario = 0; scenario < 3; scenario++) {
            boolean near = scenario != 0, press = scenario == 2;
            var a = new AttackCycle();
            a.cancel();
            var chain = new Battle.Chain();
            a.start(chain.special(Move.FROST, 1), 1);
            a.advanceWindup();
            while (!a.advanceActive()) {}
            a.finish(chain, false, false, false, press);
            a.offerFlank(near ? 12 : 13, true, chain, false);
            assertTrue(chain.pending() == press);
            assertTrue(!a.canBoard() && a.opening() == (near && !press ? Battle.Opening.MINOR : Battle.Opening.NONE));
            assertTrue(a.closeRecovery() == (near && !press));
            if (near && !press)
                assertTrue(a.remaining() >= 32);
        }
    }

    @Test
    void onlyANearMissAfterSustainedPressureOffersTheExtraFlank() {
        for (int mode = 0; mode < 5; mode++) {
            var a = new AttackCycle();
            a.cancel();
            var chain = new Battle.Chain();
            if (mode != 1)
                for (int n = 0; n < 3; n++)
                    chain.director.finish(Move.HAIL, true, false, false);
            chain.director.sample(false, false, false, false, mode == 2);
            a.start(chain.special(Move.RING, 1), 1);
            a.advanceWindup();
            if (mode == 3)
                a.land();
            while (!a.advanceActive()) {}
            a.finish(chain, false, false, false, false);
            int rest = a.remaining();
            a.offerFlank(23, mode != 4, chain, false);
            assertTrue(a.closeRecovery() == (mode == 0 || mode == 3));
            if (mode == 3)
                assertTrue(a.remaining() == rest && a.opening() == Battle.Opening.NONE);
            assertTrue(!a.canBoard());
            if (mode == 0)
                assertTrue(a.remaining() >= 32 && a.opening() == Battle.Opening.MINOR);
        }
    }

    @Test
    void disruptingAHighSpellBringsTheCheekDownWithoutExtendingBoardingPriority() {
        var a = new AttackCycle();
        var chain = new Battle.Chain();
        a.cancel();
        a.start(chain.challenge(), 1);
        a.credit(8);
        assertTrue(a.tryDisrupt(true, 9));
        a.advanceWindup();
        while (!a.advanceActive()) {}
        a.finish(chain, false, false, false, false);
        int rest = a.remaining();
        a.allowApproach(48);
        assertTrue(a.closeRecovery() && a.remaining() == rest + 12);
        for (int i = 0; i < 12; i++) {
            assertTrue(a.priority() == 8 && !a.canBoard(2));
            a.advanceCooldown();
        }
        assertTrue(a.canBoard(2) && a.opening() == Battle.Opening.MAJOR);
    }

    @Test
    void duelPassRequiresCompletionBeforeAnOrdinaryDodgeCanEarnAShortReply() {
        for (int mode = 0; mode < 5; mode++) {
            var a = new AttackCycle();
            a.cancel();
            var chain = new Battle.Chain();
            var state = new Battle.State(3, 14, 0, 9, 1, false, 0, 0, null, false);
            a.start(chain.duel(state, 0), 1);
            assertTrue(a.move() == Move.DASH && a.opening() == Battle.Opening.NONE);
            a.advanceWindup();
            if (mode == 1)
                a.land();
            if (mode == 4) {
                a.counter();
                a.credit(12);
            }
            while (!a.advanceActive())
                assertTrue(a.opening() == Battle.Opening.NONE);
            a.finish(chain, false, false, false, false);
            a.offerFlank(mode == 2 ? 17 : 16, mode != 3, chain, false);
            assertTrue(a.canBoard() == (mode == 4));
            if (mode == 4)
                assertTrue(a.opening() == Battle.Opening.MAJOR && a.priority() == 12);
            else if (mode == 0)
                assertTrue(a.opening() == Battle.Opening.MINOR && a.remaining() == 26);
            else
                assertTrue(a.opening() == Battle.Opening.NONE && a.remaining() == 26);
        }
    }

    @Test
    void aStormThatDriftsOutsideTheGateCanReturnLowWithoutConcedingAnotherOpening() {
        for (int mode = 0; mode < 5; mode++) {
            var a = new AttackCycle();
            var chain = new Battle.Chain();
            a.cancel();
            a.start(mode == 4 ? chain.special(Move.RING, 1) : chain.challenge(), 1);
            chain.director.sample(false, false, false, false, mode == 3);
            a.advanceWindup();
            a.land();
            while (!a.advanceActive()) {}
            a.finish(chain, false, false, false, false);
            int rest = a.remaining();
            a.offerFlank(33, mode != 2, chain, mode != 1);
            assertTrue(a.closeRecovery() == (mode == 0));
            assertTrue(a.remaining() == rest && a.opening() == Battle.Opening.NONE);
            assertTrue(!a.canBoard() && !a.canStrikeWard(8));
        }
    }

    @Test
    void changingTargetAfterAHitDoesNotCountAsADodge() {
        for (Move move : new Move[]{Move.WAVE, Move.ECLIPSE}) {
            var a = new AttackCycle();
            var chain = new Battle.Chain();
            a.cancel();
            a.start(chain.special(move, 3), 1);
            a.advanceWindup();
            a.land();
            chain.resetLinks();
            a.retarget();
            while (!a.advanceActive()) {}
            a.finish(chain, false, false, false, false);
            if (move == Move.ECLIPSE) {
                // The ward's guaranteed melee window belongs to the whole party.
                a.offerWard(chain);
                assertTrue(a.canStrikeWard(3) && a.remaining() >= 48);
            } else {
                a.offerFlank(14, true, chain, false);
                assertTrue(a.opening() == Battle.Opening.NONE && !a.closeRecovery());
            }
        }
    }

    @Test
    void theWardAlwaysAnswersAStormOnFootButKeepsCounterPriority() {
        for (int mode = 0; mode < 3; mode++) {
            var a = new AttackCycle();
            a.cancel();
            var chain = new Battle.Chain();
            a.start(chain.challenge(), 1);
            assertTrue(!a.canStrikeWard(12));
            a.advanceWindup();
            if (mode == 1)
                a.land();
            if (mode == 2) {
                a.credit(17);
                a.counter();
            }
            while (!a.advanceActive()) {}
            assertTrue(!a.canStrikeWard(12));
            a.finish(chain, false, false, false, false);
            a.offerWard(chain);
            assertTrue(a.canStrikeWard(3) && !a.canStrikeWard(2.99F));
            if (mode == 2)
                assertTrue(a.opening() == Battle.Opening.MAJOR && a.priority() == 17);
            else
                assertTrue(a.closeRecovery() && a.remaining() >= 48 && !a.canBoard());
            while (a.resting())
                a.advanceCooldown();
            assertTrue(!a.canStrikeWard(12));
        }
        var fall = new AttackCycle();
        fall.cancel();
        fall.beginFall(68);
        assertTrue(!fall.canStrikeWard(8));
        fall.touchDown();
        assertTrue(fall.canStrikeWard(8));
    }

    @Test
    void earnedHeadPressureAndLowPassWindowsRequireEngagement() {
        assertTrue(CombatMechanics.meleePressureTicks(1) == 240);
        assertTrue(CombatMechanics.meleePressureTicks(2) == 300);
        assertTrue(CombatMechanics.meleePressureTicks(3) == 360);
        // The root can be close while the snout is high, or far while the skull is in reach.
        assertTrue(CombatMechanics.keepMeleePressure(1, 4, false, false));
        assertTrue(CombatMechanics.keepMeleePressure(160, 24 * 24, false, false));
        assertTrue(!CombatMechanics.keepMeleePressure(0, 4, false, false));
        assertTrue(!CombatMechanics.keepMeleePressure(100, 4, true, false));
        assertTrue(!CombatMechanics.keepMeleePressure(100, 4, false, true));
        assertTrue(!CombatMechanics.keepMeleePressure(100, 15 * 15, false, true));
        assertTrue(!CombatMechanics.keepMeleePressure(100, 25 * 25, false, false));
        for (int distance : new int[]{14, 16, 17}) {
            var a = new AttackCycle();
            a.cancel();
            var chain = new Battle.Chain();
            a.start(chain.special(Move.WAVE, 1), 1);
            a.advanceWindup();
            while (!a.advanceActive()) {}
            a.finish(chain, false, false, false, false);
            a.offerFlank(distance, true, chain, false);
            assertTrue(a.closeRecovery() == (distance <= 16));
            int rest = a.remaining();
            a.allowApproach(distance == 14 ? 40 : 12);
            assertTrue(a.remaining() == rest + (distance == 14 ? 28 : distance == 16 ? 9 : 0));
            assertTrue(!a.canBoard());
        }
    }

    @Test
    void priorityRunsInsideTheOpeningAndNeverGrantsASecondSeat() {
        var attack = new AttackCycle();
        attack.cancel();
        attack.credit(42);
        attack.credit(19);
        attack.recover(68);
        for (int i = 0; i < 12; i++) {
            assertTrue(attack.canBoard(42) && !attack.canBoard(19));
            attack.advanceCooldown();
        }
        assertTrue(attack.remaining() == 56 && attack.canBoard(19) && attack.canBoard(42));
        attack.board();
        assertTrue(!attack.canBoard(42) && !attack.canBoard(19));
        attack.cancel();
        attack.credit(19);
        attack.recover(68);
        attack.releasePriority();
        assertTrue(attack.canBoard(42) && attack.remaining() == 68);
        attack.cancel();
        assertTrue(attack.priority() < 0 && !attack.canBoard(42));
    }

    @Test
    void aLureTeachesOnceAndOnlyCounteredWindowsEnableBoarding() {
        var chain = new Battle.Chain();
        var attack = new AttackCycle();
        attack.cancel();
        for (int round = 0; round < 4; round++) {
            attack.start(chain.lure(1), 1);
            attack.advanceWindup();
            if (round == 2) {
                attack.credit(27);
                attack.counter();
            }
            if (round == 3) {
                var pos = new Vec3(0, 0, 5);
                var rush = new StrikeZone.Rush(pos, pos, 2.45, 10, Vec3.ZERO, pos);
                var zone = new StrikeZone(Move.DASH, 10, Vec3.ZERO, new Vec3(0, 0, 1), pos, List.of(), rush, 0);
                assertTrue(zone.dashWake(pos) && !zone.dashWake(pos.add(0, 0, 6))
                        && !zone.dashWake(pos.add(2.25, 0, 0)));
                assertTrue(!zone.slippedPastOnMiss(pos.add(6, 0, 0), pos.add(8, 0, 0)));
                assertTrue(!zone.slippedPastOnMiss(pos, pos.add(10, 0, 0)));
                attack.lock(pos);
                var dodge = pos.add(3, 0, 0);
                assertTrue(zone.contact(dodge) == Contact.MISS);
                attack.checkMiss(zone, UUID.randomUUID(), dodge);
            }
            while (!attack.advanceActive()) {}
            attack.finish(chain, false, false, false, false);
            assertTrue(attack.canBoard() == (round == 0 || round == 2));
            if (round == 3) assertTrue(attack.opening() == Battle.Opening.MINOR);
            if (round == 2) assertTrue(attack.canBoard(27) && !attack.canBoard(14));
            if (attack.canBoard()) {
                attack.board();
                assertTrue(!attack.canBoard());
            }
            while (attack.resting()) attack.advanceCooldown();
            assertTrue(!attack.canBoard() && attack.opening() == Battle.Opening.NONE);
        }
    }

    @Test
    void doubleWaveRequiresSeparateThreatsAndNoHit() {
        for (int n = 1; n <= 3; n++) {
            var attack = new AttackCycle();
            var chain = new Battle.Chain();
            attack.cancel();
            attack.start(chain.special(Move.WAVE, 1), 1);
            attack.advanceWindup();
            attack.jump();
            attack.jump();
            assertTrue(!attack.doubleJump());
            while (attack.clock() < 22) attack.advanceActive();
            if (n >= 2) attack.jump();
            if (n == 3) attack.land();
            assertTrue(attack.doubleJump() == (n == 2));
            while (!attack.advanceActive()) {}
            attack.finish(chain, false, false, false, false);
            assertTrue((attack.opening() == Battle.Opening.MINOR) == (n == 2));
        }
    }

    private static Contact contact(Move move, int age, double x, double y, double z) {
        Vec3 head = new Vec3(0, 1, 6);
        var rush = new StrikeZone.Rush(head, head, Battle.rushWidth(move, 1), 10, Vec3.ZERO, new Vec3(0, 0, 6));
        var marks = List.of(new Vec3(0, 0, 12), new Vec3(6, 0, 12), new Vec3(-6, 0, 12));
        var zone = new StrikeZone(move, age, Vec3.ZERO, new Vec3(0, 0, 1), head, marks, rush, 0);
        return StrikeZone.resolves(move, age) ? zone.contact(new Vec3(x, y, z)) : Contact.MISS;
    }

    @Test
    void landedJumpRemainsClearUntilNextCrest() {
        var cycle = new AttackCycle();
        cycle.cancel();
        cycle.start(Move.WAVE, 1);
        cycle.advanceWindup();
        var one = UUID.randomUUID();
        var two = UUID.randomUUID();
        for (int age = 0; age <= Battle.SECOND_CLAW; ++age) {
            cycle.beginPulse();
            if (age == 0 || age == Battle.SECOND_CLAW) {
                assertTrue(!cycle.touched(one));
                assertTrue(!cycle.evadeJump(one, true, true, 1));
                assertTrue(!cycle.evadeJump(one, true, false, .64));
                assertTrue(cycle.evadeJump(one, true, false, .65));
                assertTrue(!cycle.evadeJump(one, true, false, .65));
            }
            assertTrue(cycle.touched(one) && !cycle.touched(two));
            assertTrue(cycle.doubleJump() == (age == Battle.SECOND_CLAW));
            cycle.advanceActive();
        }
    }

    @Test
    void wakeDoesNotRearmTheMuzzle() {
        var one = UUID.randomUUID();
        var two = UUID.randomUUID();
        var head = new Vec3(0, 0, 5);
        var axis = new Vec3(0, 0, 1);
        var mark = new Vec3(0, 0, 12);
        var rush = new StrikeZone.Rush(head, head, 2.45, 14, Vec3.ZERO, mark);
        for (Move move : List.of(Move.LANCE, Move.DASH)) {
            var cycle = new AttackCycle();
            cycle.cancel();
            cycle.start(move, 1);
            cycle.advanceWindup();
            for (int age = 0; age < move.duration(); ++age) {
                cycle.beginPulse();
                var zone = new StrikeZone(move, age, Vec3.ZERO, axis, head, List.of(mark, mark, mark), rush, 0);
                if (age == 0 || move == Move.LANCE && age == Battle.RETURN_BITE) {
                    assertTrue(cycle.contact(zone, one, head) != Contact.MISS);
                    cycle.touch(one);
                } else if (move.pulse(age)) {
                    var edge = move == Move.DASH ? head.add(2.3, 0, 0) : head;
                    assertTrue(cycle.contact(zone, one, edge) == Contact.MISS);
                    assertTrue(cycle.contact(zone, two, edge) != Contact.MISS);
                    assertTrue(cycle.contact(zone, one, mark) == Contact.HIT);
                } else if (!cycle.touched(one))
                    assertTrue(cycle.contact(zone, one, head) == Contact.MISS);
                cycle.advanceActive();
            }
        }
    }

    @Test
    void skyfallCoreRemainsDangerousButTheOuterWaveCanBeJumped() {
        int impact = Battle.SKY_IMPACT;
        assertTrue(contact(Move.SKYFALL, impact - 1, 0, 0, 3) == Contact.MISS);
        assertTrue(contact(Move.SKYFALL, impact, 0, 1, Battle.SKY_CORE) == Contact.HIT);
        for (int age = impact; age < Move.SKYFALL.duration(); age++) {
            double radius = Battle.wave(age - impact);
            assertTrue(contact(Move.SKYFALL, age, 0, .64, radius) == Contact.HIT);
            if (age > impact)
                assertTrue(contact(Move.SKYFALL, age, 0, .65, radius) == Contact.JUMP_WINDOW);
        }
    }

    @Test
    void contacts() {
        assertTrue(contact(Move.TAIL, 0, 0, .64, 7) == Contact.MISS);
        for (int i = 0; i <= 6; i++) {
            int age = Battle.TAIL_IMPACT + i, radius = 3 + 2 * i;
            assertTrue(contact(Move.TAIL, age, 0, .64, radius) == Contact.HIT);
            assertTrue(contact(Move.TAIL, age, 0, .65, radius) == Contact.JUMP_WINDOW);
            assertTrue(contact(Move.TAIL, age - 1, 0, 0, radius) == Contact.MISS);
            assertTrue(contact(Move.TAIL, age + 1, 0, 0, radius) == Contact.MISS);
        }
        assertTrue(contact(Move.WAVE, 22, 0, 0, .8) == Contact.HIT);
        assertTrue(contact(Move.WAVE, 22, 0, 1, 1.8) == Contact.JUMP_WINDOW);
        assertTrue(contact(Move.FROST, 8, 0, 0, Battle.FROST_REACH) == Contact.HIT);
        assertTrue(contact(Move.FROST, 0, 0, 0, 8) == Contact.MISS);
        assertTrue(contact(Move.DASH, 9, 0, 0, 10) == Contact.MISS);
        assertTrue(contact(Move.DASH, 10, 0, 0, 10) == Contact.HIT);
        assertTrue(contact(Move.LANCE, 12, 0, 0, 6) == Contact.FIRST_BITE);
        assertTrue(contact(Move.LANCE, 12, 0, 0, 12) == Contact.HIT);
        assertTrue(contact(Move.LANCE, 14, 0, 0, 6) == Contact.MISS);
        assertTrue(contact(Move.LANCE, Battle.RETURN_BITE, 0, 0, 6.01) == Contact.MISS);
        assertTrue(contact(Move.LANCE, 28, -6, 0, 12) == Contact.HIT);
        assertTrue(contact(Move.LANCE, 28, 0, 0, 12) == Contact.MISS);
        assertTrue(contact(Move.RING, 10, 0, 0, 3.25) == Contact.HIT);
        for (int t = 1; t < Battle.HAIL_REPEAT; t++)
            assertTrue(contact(Move.HAIL, t, 6, 0, 12) == Contact.MISS);
        assertTrue(contact(Move.HAIL, Battle.HAIL_REPEAT, 6, 0, 12) == Contact.HIT);
        assertTrue(contact(Move.THUNDER, 15, 6, 0, 12) == Contact.MISS);
        assertTrue(contact(Move.STAR, 0, 0, 0, 9) == Contact.HIT);
        assertTrue(contact(Move.STAR, 24, 0, 0, 9) == Contact.MISS);
        assertTrue(contact(Move.PETAL, 0, 3.95, 0, 12) == Contact.HIT);
        assertTrue(contact(Move.PETAL, 24, 3.95, 0, 12) == Contact.MISS);
        assertTrue(contact(Move.ECLIPSE, Battle.SLAM, 0, 0, .8) == Contact.HIT);
        assertTrue(contact(Move.ECLIPSE, Battle.AFTERSHOCK, 0, 1, 10) == Contact.JUMP_WINDOW);
    }
}
