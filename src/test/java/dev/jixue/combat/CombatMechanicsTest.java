package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import dev.jixue.entity.DragonLoot;
import dev.jixue.network.LightningBeam;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class CombatMechanicsTest {
    @Test
    void movementProtectionIsPerTargetAndCannotBeExtendedByPolling() {
        var tracker = new CombatMechanics.ExchangeTracker();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertTrue(!tracker.movementProtected(a, 0));
        tracker.protectMovement(a, 62);
        tracker.prune(64);
        for (int t = 62; t < 70; t++)
            assertTrue(tracker.movementProtected(a, t) && !tracker.movementProtected(b, t));
        assertTrue(!tracker.movementProtected(a, 70) && !tracker.underPressure(a, 70));
        tracker.protectMovement(a, 71);
        tracker.clear();
        assertTrue(!tracker.movementProtected(a, 71));
    }

    @Test
    void armorAndPressure() {
        for (int phase = 1; phase <= 3; phase++) {
            float body = CombatMechanics.armorMultiplier(phase, false, false);
            float head = CombatMechanics.armorMultiplier(phase, true, false);
            assertTrue(body == (phase == 3 ? .25F : 1F) && head == (phase == 3 ? .45F : 1F));
            assertTrue(CombatMechanics.armorMultiplier(phase, true, true) == 1F);
            for (int posture = 0; posture <= 2; posture++) {
                boolean broken = posture == 2, resting = posture > 0;
                float eyeHit = CombatMechanics.hitMultiplier(true, true, broken, resting);
                float headHit = head * CombatMechanics.hitMultiplier(true, false, broken, resting);
                float bodyHit = body * CombatMechanics.hitMultiplier(false, false, broken, resting);
                assertTrue(.75F * bodyHit < headHit && headHit < eyeHit && (!broken || eyeHit == 4.5F));
            }
        }

        for (boolean broken : new boolean[]{false, true}) {
            float arrowEye = CombatMechanics.projectileDamage(8, true, true, broken, true);
            float arrowHead = CombatMechanics.projectileDamage(8, true, false, broken, true);
            assertTrue(arrowEye > arrowHead && arrowHead > CombatMechanics.projectileDamage(8, false, false, broken, true));
            assertTrue(arrowEye < 8 * CombatMechanics.hitMultiplier(true, true, broken, true));
        }
        assertTrue(CombatMechanics.projectileDamage(4, true, true, false, false) == 4 * 1.8F);
        assertTrue(CombatMechanics.projectileDamage(8, true, true, true, true) == 18F);
        // The TAS hit the exposed eye with two Power V criticals for 21 and 23 raw.
        assertTrue(CombatMechanics.projectileDamage(21, true, true, true, true) == 31F);
        assertTrue(CombatMechanics.projectileDamage(23, true, true, true, true) == 33F);
        assertTrue(CombatMechanics.projectileDamage(23, false, false, true, true) == 23F);
        float followUp = CombatMechanics.hitMultiplier(true, true, true, true, true);
        assertTrue(followUp == 2.75F && 8 * followUp > CombatMechanics.projectileDamage(8, true, true, true, true));
        assertTrue(CombatMechanics.hitMultiplier(true, true, false, true, true) == 2.4F);
        float normal = CombatMechanics.pressureBonus(12, 2, 3, false, false, 1);
        float repeat = CombatMechanics.pressureBonus(12, 2, 3, false, true, 1);
        float eating = CombatMechanics.pressureBonus(12, 2, 3, true, false, 1);
        assertTrue(normal > 0 && normal < repeat && repeat < eating);
        assertTrue(eating == CombatMechanics.pressureBonus(12, 2, 3, true, true, 1));
        assertTrue(eating == 12F * .60F);
        assertTrue(CombatMechanics.pressureBonus(12, 2, 3, true, true, .5F) < eating);
        assertTrue(CombatMechanics.pressureBonus(12, 9, 3, true, true, 1) == 0);
        assertTrue(CombatMechanics.pressureBonus(0, 0, 3, true, true, 0) == 0);
    }

    @Test
    void parryEvadeReversalAndRide() {
        // Creative combat mechanics: chained parry, pearl disruption, aerial plunge, jump-evade
        var tracker = new CombatMechanics.ExchangeTracker();
        UUID player = UUID.randomUUID();
        assertTrue(!tracker.underPressure(player, 5));
        tracker.struck(player, 5);
        assertTrue(tracker.underPressure(player, 45) && !tracker.underPressure(player, 46));
        assertTrue(!tracker.underPressure(UUID.randomUUID(), 10));
        tracker.removeAbsentPlayers(player::equals);
        assertTrue(!tracker.underPressure(player, 10));
        var p1 = tracker.recordParry(player, 100);
        assertTrue(!p1.chained() && p1.chainCount() == 1 && p1.riposteDamage() == CombatMechanics.PARRY_RIPOSTE_BASE_DAMAGE
                && p1.bonusStance() == 0);
        var p2 = tracker.recordParry(player, 160);
        assertTrue(p2.chained() && p2.chainCount() == 2 && p2.riposteDamage() == CombatMechanics.PARRY_RIPOSTE_CHAIN_DAMAGE
                && p2.bonusStance() == CombatMechanics.PARRY_CHAIN_BONUS_STANCE
                && 42 + 42 + p2.bonusStance() == 100);
        var pExpired = tracker.recordParry(player, 160 + CombatMechanics.PARRY_CHAIN_WINDOW_TICKS + 1);
        assertTrue(!pExpired.chained() && pExpired.chainCount() == 1);

        assertTrue(CombatMechanics.isPearlChanneling(Move.THUNDER, -10));
        assertTrue(CombatMechanics.isPearlChanneling(Move.ECLIPSE, 20));
        assertTrue(!CombatMechanics.isPearlChanneling(Move.ECLIPSE, 48));
        assertTrue(!CombatMechanics.isPearlChanneling(Move.DASH, -10));
        assertTrue(CombatMechanics.triggersPearlDisruption(Move.STAR, -8, false, true, 6.0F));
        assertTrue(!CombatMechanics.triggersPearlDisruption(Move.STAR, -8, true, true, 12.0F));
        assertTrue(!CombatMechanics.triggersPearlDisruption(Move.STAR, -8, false, false, 12.0F));
        assertTrue(!CombatMechanics.triggersPearlDisruption(Move.STAR, -8, false, true, 5.9F));

        assertTrue(CombatMechanics.isAerialPlungeCrit(true, false, -0.25, 1.2F));
        assertTrue(!CombatMechanics.isAerialPlungeCrit(true, true, 0.0, 0.0F));
        assertTrue(!CombatMechanics.isAerialPlungeCrit(false, false, -0.25, 1.2F));

        assertTrue(CombatMechanics.isPerfectWaveJump(false, 1.1));
        assertTrue(!CombatMechanics.isPerfectWaveJump(true, 1.1));
        assertTrue(!CombatMechanics.isPerfectWaveJump(false, 0.2));
        assertTrue(tracker.tryJumpEvade(player, 200) && !tracker.tryJumpEvade(player, 220)
                && tracker.tryJumpEvade(player, 200 + CombatMechanics.EVADE_COOLDOWN_TICKS));

        assertTrue(CombatMechanics.isFrostAspect(Move.FROST) && CombatMechanics.isLightningAspect(Move.THUNDER));
        // M1: Mid-Air Lightning Reversal, Storm Pylon Tether, Spine Ride, Updraft & Frost-Thunder Shatter
        assertTrue(CombatMechanics.canCatchLightningReversal(Move.THUNDER, false, true));
        assertTrue(!CombatMechanics.canCatchLightningReversal(Move.THUNDER, true, true));
        assertTrue(!CombatMechanics.canCatchLightningReversal(Move.TAIL, false, true));
        assertTrue(!CombatMechanics.canCatchLightningReversal(Move.STAR, false, false));
        var first = new net.minecraft.world.entity.LivingEntity.SwingDescription(null, null, 6);
        var second = new net.minecraft.world.entity.LivingEntity.SwingDescription(null, null, 6);
        assertTrue(tracker.startReversal(player, true, first) && !tracker.startReversal(player, false, first));
        var revState = tracker.consumeReversal(player);
        assertTrue(!revState.canRelease(false, first) && !revState.canRelease(false, null));
        assertTrue(revState.canRelease(false, second) && !revState.canRelease(true, second));
        assertTrue(revState != null && revState.releaseDamage() == CombatMechanics.REVERSAL_MIRROR_DAMAGE
                && revState.remainingTicks == CombatMechanics.REVERSAL_MIRROR_WINDOW_TICKS);
        assertTrue(!tracker.startSpineRide(player, -1) && !tracker.startSpineRide(player, 10));
        assertTrue(tracker.startSpineRide(player, 4) && !tracker.spineRide(player).atSkull());
        assertTrue(tracker.hasRiders() && !tracker.spineRide(player).execute(true, first));
        var rider = new CombatMechanics.SpineRideState(9);
        for (int t = 1; t <= 46; t++) {
            rider.ticks = t;
            double progress = rider.advance(true, true, false, false);
            double slot = rider.partSlot - progress;
            if (Math.abs(slot - (9 - Math.max(0, t - 6) / 5.)) > .001)
                fail("Uneven climb at tick " + t);
        }
        assertTrue(rider.atSkull() && !rider.ready());
        var paused = new CombatMechanics.SpineRideState(6);
        for (int i = 0; i < 20; i++) {
            paused.ticks++;
            assertTrue(paused.advance(false, false, true, false) == 0 && paused.partSlot == 6);
        }
        assertTrue(paused.side == 1);
        for (int i = 0; i < 3; i++)
            paused.advance(false, true, false, true);
        assertTrue(paused.side == -1 && paused.advance(false, false, false, false) == .5);
        assertTrue(!rider.execute(true, first) && rider.ready() && !rider.execute(true, first));
        assertTrue(!rider.execute(false, second) && !rider.ready());
        assertTrue(!rider.execute(true, first) && rider.execute(true, second));
        tracker.spineRide(player).partSlot = 1;
        assertTrue(tracker.spineRide(player).atSkull() && tracker.endSpineRide(player) != null);
        assertTrue(tracker.startSpineRide(player, 9) && !tracker.startReversal(player, false, null));
        tracker.endSpineRide(player);
        assertTrue(tracker.startReversal(player, false, null) && !tracker.startSpineRide(player, 5));
        assertTrue(tracker.reversal(player).canRelease(false, first));
        tracker.removeAbsentPlayers(player::equals);
        assertTrue(tracker.spineRide(player) == null && tracker.reversal(player) == null);

        tracker.spawnUpdraft(10, 64, 10);
        var cols = tracker.tickUpdrafts();
        assertTrue(cols.size() == 1 && cols.getFirst().contains(11.5, 68.0, 10.5)
                && !cols.getFirst().contains(20.0, 68.0, 10.5));
        var updraft = cols.getFirst();
        assertTrue(updraft.lift(64, false, false, false) == 0 && updraft.lift(64, true, true, false) == 0);
        assertTrue(updraft.lift(64, true, false, true) == .44 && updraft.lift(64, true, false, false) == .56);
        assertTrue(updraft.lift(69, true, false, true) > 0 && updraft.lift(69, true, false, true) < .15);
        assertTrue(updraft.lift(70, true, false, true) == 0 && updraft.lift(70, true, false, false) > 0);
        tracker.spawnUpdraft(12, 64, 10, true);
        cols = tracker.tickUpdrafts();
        assertTrue(!cols.getFirst().charged && cols.getLast().charged);
        for (int i = 1; i < CombatMechanics.STORM_UPDRAFT_TICKS; i++)
            cols = tracker.tickUpdrafts();
        assertTrue(cols.size() == 1 && cols.getFirst() == updraft);
    }

    @Test
    void tethersAndSnareWindows() {
        assertTrue(CombatMechanics.tetherIntercepts(0, 0, 20, 0, 10, 2.5, 3.2));
        assertTrue(!CombatMechanics.tetherIntercepts(0, 0, 20, 0, 10, 5.0, 3.2));
        assertTrue(!CombatMechanics.tetherIntercepts(0, 0, 2, 0, 1, 0, 3.2)); // span too short
        assertTrue(!CombatMechanics.tetherIntercepts(0, 0, 50, 0, 25, 0, 3.2)); // span too long
        for (Move m : Move.values()) {
            assertTrue(!CombatMechanics.canSnare(false, false, m, -1));
            assertTrue(!CombatMechanics.canSnare(false, false, m, 0));
        }
        assertTrue(!CombatMechanics.canSnare(false, false, null, 0));
        assertTrue(!CombatMechanics.canSnare(false, true, Move.DASH, -1));
        assertTrue(!CombatMechanics.canSnare(false, true, Move.WAVE, 0));
        assertTrue(CombatMechanics.canSnare(false, true, Move.DASH, 10));
        assertTrue(CombatMechanics.canSnare(true, false, Move.WAVE, 0));
        assertTrue(!CombatMechanics.canSnare(true, false, Move.ECLIPSE, Battle.SLAM));
        assertTrue(CombatMechanics.tetherAvailable(Move.ECLIPSE, 35));
        assertTrue(Battle.gale(-21, 10) > .16 && Battle.gale(-21, 5) == 0 && Battle.gale(-21, 24) == 0);
        assertTrue(Battle.gale(-32, 10) == 0 && Battle.gale(-10, 10) == 0 && Battle.gale(0, 10) == 0);
        assertTrue(!CombatMechanics.tetherAvailable(Move.ECLIPSE, 36));
        assertTrue(!CombatMechanics.tetherAvailable(Move.ECLIPSE, Battle.AFTERSHOCK));
        assertTrue(CombatMechanics.tetherAvailable(Move.ECLIPSE, Battle.AFTERSHOCK + 1));
        assertTrue(CombatMechanics.tetherAvailable(Move.WAVE, 36));
    }

    @Test
    void lightningBeamRoundTrip() {
        var beam = new LightningBeam(new net.minecraft.world.phys.Vec3(-123456.5, 112.8, 0.5),
                new net.minecraft.world.phys.Vec3(-123434.5, 112.8, 0.5));
        var buffer = io.netty.buffer.Unpooled.buffer();
        try {
            LightningBeam.CODEC.encode(buffer, beam);
            assertTrue(LightningBeam.CODEC.decode(buffer).equals(beam) && !buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void frostShatter() {
        assertTrue(CombatMechanics.frostShatterDamage(6.0F, 1) == 6.0F
                && CombatMechanics.frostShatterDamage(6.0F, 3) == 11.0F);

        assertTrue(CombatMechanics.freezingTicks(Move.FROST) == 110 && CombatMechanics.freezingTicks(Move.HAIL) == 80);
        assertTrue(CombatMechanics.isFrostAspect(Move.TAIL) && CombatMechanics.freezingTicks(Move.TAIL) == 0);
        assertTrue(CombatMechanics.shattersMark(Move.DASH) && CombatMechanics.shattersMark(Move.THUNDER));
        assertTrue(!CombatMechanics.shattersMark(Move.FROST) && !CombatMechanics.shattersMark(Move.HAIL));
    }

    @Test
    void windupPostureAndPierce() {
        // Sovereign Combat Difficulty: windup crispness, posture recovery, guard break, pierce floor, lead
        assertTrue(Move.TAIL.windup(1, false) == 45
                && Move.TAIL.windup(2, false) == 40
                && Move.TAIL.windup(3, false) == 35
                && Move.TAIL.windup(3, true) < 35);
        assertTrue(Move.DASH.windup(3, true) < Move.DASH.windup(3, false));
        for (int phase = 1; phase <= 3; phase++) {
            int delay = 64 - 8 * (phase - 1);
            for (boolean ascended : new boolean[]{false, true}) {
                int balance = 60;
                for (int tick = 0; tick < delay + 20; tick++) {
                    int before = balance;
                    balance = CombatMechanics.applyPostureDecay(before, tick, phase, ascended, false, false);
                    if (tick < delay && balance != before || before - balance > 3)
                        fail("Abrupt stance recovery at " + tick);
                }
                assertTrue(balance == 60 - CombatMechanics.postureDecayPerSecond(phase, ascended));
                assertTrue(CombatMechanics.applyPostureDecay(60, delay, phase, ascended, true, false) == 60);
                assertTrue(CombatMechanics.applyPostureDecay(60, delay, phase, ascended, false, true) == 60);
                assertTrue(CombatMechanics.applyPostureDecay(1, delay, phase, ascended, false, false) == 0);
            }
        }

        assertTrue(CombatMechanics.breaksPassiveShield(Move.ECLIPSE, 1, false)
                && CombatMechanics.breaksPassiveShield(Move.TAIL, 2, false)
                && !CombatMechanics.breaksPassiveShield(Move.TAIL, 1, false)
                && CombatMechanics.breaksPassiveShield(Move.DASH, 1, true)
                && !CombatMechanics.breaksPassiveShield(Move.DASH, 1, false));
        assertTrue(CombatMechanics.guardBreakCooldownTicks(Move.ECLIPSE, 3, true)
                > CombatMechanics.guardBreakCooldownTicks(Move.WAVE, 1, false));

        float p1Pierce = CombatMechanics.elementalPierceFloor(Move.THUNDER, 1, false, false);
        float p3AscPierce = CombatMechanics.elementalPierceFloor(Move.ECLIPSE, 3, true, false);
        float disruptedPierce = CombatMechanics.elementalPierceFloor(Move.ECLIPSE, 3, true, true);
        assertTrue(p3AscPierce > p1Pierce && Math.abs(disruptedPierce - p3AscPierce * 0.5F) < 1e-4F);
        assertTrue(CombatMechanics.leadTicks(Move.HAIL, 3, true) > CombatMechanics.leadTicks(Move.HAIL, 1, false)
                && CombatMechanics.leadTicks(Move.RING, 3, true) == 0.0);
        assertTrue(CombatMechanics.UPDRAFT_HEIGHT >= 15.0);
    }

    @Test
    void targetPriority() {
        double base = CombatMechanics.targetPriorityScore(100, false, false, 20F);
        assertTrue(CombatMechanics.targetPriorityScore(100, false, false, 500F) < base);
        assertTrue(CombatMechanics.targetPriorityScore(100, false, false, 8F) > base);
        assertTrue(CombatMechanics.targetPriorityScore(144, false, true, 20F) < base);
        assertTrue(CombatMechanics.targetPriorityScore(121, true, false, 20F) < base);
    }

    @Test
    void legalBoardingPositionsAndExecutionBalance() {
        var tracker = new CombatMechanics.ExchangeTracker();
        var id = UUID.randomUUID();
        for (int i = 0; i < 16; i++) {
            boolean valid = i >= 2 && i <= 9;
            assertTrue(tracker.startSpineRide(id, i) == valid);
            if (!valid) continue;
            assertTrue(!tracker.startSpineRide(UUID.randomUUID(), 3));
            var ride = tracker.spineRide(id);
            assertTrue(!ride.ready() && !ride.atSkull());
            for (ride.ticks = 1; ride.ticks <= CombatMechanics.SPINE_RIDE_MAX_TICKS - 12; ride.ticks++)
                ride.advance(false, true, false, false);
            assertTrue(ride.atSkull());
            tracker.endSpineRide(id);
        }
        assertTrue(CombatMechanics.executionDamage(1000F, 2, 3, false, 0) == 18);
        assertTrue(CombatMechanics.afterExecution(90, 100, 3, false, false) == 99);
        assertTrue(CombatMechanics.afterExecution(50, 100, 3, false, false) == 78);
        assertTrue(CombatMechanics.afterExecution(0, 100, 3, false, true) == 0);
        assertTrue(CombatMechanics.afterExecution(0, 100, 0, false, true) == 0);
        assertTrue(CombatMechanics.afterExecution(80, 100, 1, false, false) == 115);
        assertTrue(CombatMechanics.hitMultiplier(true, true, Battle.Opening.MINOR, false) == 2.1F);
        assertTrue(CombatMechanics.hitMultiplier(true, false, Battle.Opening.MINOR, false) == 1.2F);
        assertTrue(CombatMechanics.executionDamage(1000F, 3, 0, false, 0) == CombatMechanics.EXECUTION_DAMAGE);
        assertTrue(Math.abs(CombatMechanics.executionDamage(1000F, 3, CombatMechanics.BOTH_HORNS, false, 0)
                - CombatMechanics.EXECUTION_DAMAGE * .45F) < 1e-4F);
        assertTrue(CombatMechanics.executionDamage(1000F, 3, CombatMechanics.BOTH_HORNS, true, 1) == 160F);
        assertTrue(CombatMechanics.executionStance(0, false) == CombatMechanics.EXECUTION_STANCE
                && CombatMechanics.executionStance(CombatMechanics.BOTH_HORNS, false) == CombatMechanics.EXECUTION_STANCE_DEPLETED
                && CombatMechanics.executionStance(CombatMechanics.BOTH_HORNS, true) == CombatMechanics.EXECUTION_STANCE);
    }

    @Test
    void personalLootRequiresMultiplePlayers() {
        var loot = new DragonLoot();
        var first = UUID.randomUUID();
        loot.credit(first);
        loot.credit(first);
        assertTrue(!loot.personal(true));
        loot.credit(UUID.randomUUID());
        assertTrue(loot.personal(true) && !loot.personal(false));
        loot.reset();
        assertTrue(!loot.personal(true));
    }
}
