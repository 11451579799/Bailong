package dev.jixue.combat;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle.Opening;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.world.entity.LivingEntity.SwingDescription;

/**
 * Pure, deterministic creative combat rules for the White Dragon encounter and signature relics.
 */
public final class CombatMechanics {
    // The two sides match Flight.HORNS and the detached branches in dragon_colors.py.
    public static final int TEMPEST = 1, GALE = 2, BOTH_HORNS = TEMPEST | GALE;
    public static final int HORN_HITS = 3;

    public static double sentinelEdge(boolean slam) { return slam ? .5 : -.12; }
    public static float sentinelReach(boolean slam) { return slam ? 5 : 5.75F; }
    public static int sentinelAimLock(boolean slam) { return slam ? 12 : 9; }
    public static int sentinelRecovery(boolean slam) { return slam ? 28 : 16; }

    public static boolean sentinelArc(double distance, double dot, boolean slam) {
        return distance <= sentinelReach(slam) && dot >= sentinelEdge(slam);
    }

    public static int exposedHorn(int severed, boolean left) {
        int preferred = left ? TEMPEST : GALE;
        return (severed & preferred) == 0 ? preferred : BOTH_HORNS & ~severed;
    }

    public static double galeStrength(int severed) {
        return (severed & GALE) == 0 ? 1.0 : .50;
    }

    public static boolean missingBolt(int severed, Move move, int age) {
        return move == Move.THUNDER && (severed & TEMPEST) != 0 && age >= 1 && age <= Battle.BOLT_INTERVAL;
    }

    public static float armorMultiplier(int phase, boolean head, boolean eye) {
        return phase < 3 || eye ? 1F : head ? .45F : .25F;
    }

    public static float hitMultiplier(boolean head, boolean eye, boolean broken, boolean resting) {
        return hitMultiplier(head, eye, broken, resting, false);
    }

    public static float hitMultiplier(boolean head, boolean eye, boolean broken, boolean resting, boolean repeatEye) {
        return hitMultiplier(head, eye, broken ? Opening.BREAK : resting ? Opening.MAJOR : Opening.NONE, repeatEye);
    }

    public static float hitMultiplier(boolean head, boolean eye, Opening opening, boolean repeatEye) {
        return switch (opening) {
        case BREAK -> eye ? (repeatEye ? 2.75F : 4.5F) : head ? 1.8F : 1.35F;
        case MAJOR -> eye ? 2.4F : head ? 1.35F : 1.15F;
        case MINOR -> eye ? 2.1F : head ? 1.2F : 1.1F;
        case NONE -> eye ? 1.8F : 1F;
        };
    }

    // Preserve the projectile's own damage. Scale only the weak-point bonus
    // with the first eight damage points so a Power crit cannot multiply twice.
    public static float projectileDamage(float raw, boolean head, boolean eye, boolean broken, boolean resting) {
        float bonus;
        if (eye)
            bonus = broken ? 1.25F : resting ? .95F : .8F;
        else if (head)
            bonus = broken ? .30F : resting ? .15F : 0F;
        else
            bonus = 0F;
        return raw + Math.min(8F, raw) * bonus;
    }

    // Only the remainder of the fall that crossed the duel threshold.
    // Eye hits still bypass scale armour and can kill. A fresh parry in
    // the duel earns full damage again.
    public static boolean braceForDuel(int phase, boolean duel, int stagger, float healthRatio) {
        return phase == 3 && !duel && stagger > 0 && Battle.lastStand(healthRatio);
    }

    // A smaller second hit in the same tick is discarded by vanilla's damage
    // cooldown. Fold a bounded share of the protection shortfall into one hit.
    public static float pressureBonus(float raw, float protectedDamage, float target, boolean consuming,
            boolean repeated, float scale) {
        float risk = consuming ? 3.5F : repeated ? 1.75F : 0F;
        float shortfall = (target + risk) * scale - protectedDamage;
        return Math.clamp(shortfall * 1.75F, 0F, raw * .60F);
    }

    // 1. Consecutive Perfect Shield Deflect (照返反噬)
    static final int PARRY_CHAIN_WINDOW_TICKS = 160;
    static final float PARRY_RIPOSTE_BASE_DAMAGE = 6.0F;
    static final float PARRY_RIPOSTE_CHAIN_DAMAGE = 10.0F;
    static final int PARRY_CHAIN_BONUS_STANCE = 16;

    // 2. Pearl Disruption (破珠断法)
    static final float PEARL_DISRUPT_MIN_DAMAGE = 6.0F;
    public static final int PEARL_DISRUPT_STANCE = 28;
    public static final float PEARL_DISRUPTED_DAMAGE_SCALE = 0.75F;

    // 3. Aerial Plunge Crit & Perfect Jump-Evade (踏冰斩首 / 凌波闪避)
    public static final float PLUNGE_DAMAGE_MULTIPLIER = 1.25F;
    public static final int PLUNGE_BONUS_STANCE = 12;
    static final double EVADE_MIN_DY = 0.65;
    static final double EVADE_MAX_DY = 2.60;
    static final int EVADE_COOLDOWN_TICKS = 80;

    // 4. Mid-Air Lightning Reversal (凌空雷返 - Sekiro style)
    static final int REVERSAL_WINDOW_TICKS = 24;
    static final int REVERSAL_MIRROR_WINDOW_TICKS = 36;
    public static final float REVERSAL_RELEASE_DAMAGE = 18.0F;
    static final float REVERSAL_MIRROR_DAMAGE = 28.0F;
    public static final float REVERSAL_BACKFIRE_DAMAGE = 6.0F;

    // 5. Storm Pylon Tether Snare (引雷镇龙碑 · 锁龙雷链)
    public static final double PYLON_TETHER_MAX_SPAN = 36.0;
    static final double PYLON_TETHER_MIN_SPAN = 4.0;
    public static final double PYLON_SNARE_RADIUS = 3.2;
    public static final int PYLON_CHARGE_DURATION = 320;

    // 6. Spine Ride & Horn Sever Execution (乘风登龙 · 脊背处决)
    public static final int SPINE_RIDE_MAX_TICKS = 75;
    public static final float EXECUTION_DAMAGE = 28.0F;
    public static final int EXECUTION_STANCE = 35;
    public static final int EXECUTION_STANCE_DEPLETED = 28;

    public static float executionDamage(float maxHealth, int phase, int priorSevered, boolean duel, int duelBeat) {
        if (duel && duelBeat > 0)
            return Math.max(EXECUTION_DAMAGE, maxHealth * .16F);
        if (priorSevered == BOTH_HORNS && !duel)
            return Math.min(18F, EXECUTION_DAMAGE * armorMultiplier(phase, true, false));
        return EXECUTION_DAMAGE;
    }

    public static int executionStance(int priorSevered, boolean duel) {
        return priorSevered == BOTH_HORNS && !duel ? EXECUTION_STANCE_DEPLETED : EXECUTION_STANCE;
    }

    public static int afterExecution(int stance, int threshold, int horns, boolean duel, boolean broken) {
        if (broken)
            return stance;
        int total = stance + executionStance(horns, duel);
        return horns == BOTH_HORNS && !duel ? Math.min(threshold - 1, total) : total;
    }

    public static boolean rideSlot(int slot) { return slot >= 2 && slot <= 9; }

    // 7. Arena Updraft Columns (寒风上升气流柱 - tall enough to challenge the soaring sky dragon)
    static final int UPDRAFT_LIFETIME_TICKS = 165;
    static final int STORM_UPDRAFT_TICKS = 100;
    public static final double UPDRAFT_RADIUS = 3.2;
    public static final double UPDRAFT_HEIGHT = 16.0;
    public static final double BORROW_HEIGHT = 2.5;

    // 8. Sovereign Combat Difficulty: Posture Recovery, Passive Shield Break, Elemental Pierce & Predictive Lead
    static int postureDecayPerSecond(int phase, boolean ascended) {
        return 4 + 2 * Math.max(0, phase - 1) + (ascended ? 3 : 0);
    }

    // Later chains include longer flights. Only a direct head strike can
    // renew this grace period. Decay resumes in reach or when disengaged.
    public static int meleePressureTicks(int phase) {
        return 240 + 60 * (phase - 1);
    }

    public static boolean keepMeleePressure(int remaining, double rangeSq, boolean passive, boolean headInReach) {
        return remaining > 0 && !passive && rangeSq <= 24 * 24 && !headInReach;
    }

    public static int applyPostureDecay(int stance, int ticksSincePressure, int phase, boolean ascended,
            boolean resting, boolean exposed) {
        // A short disengagement is free. Longer retreats cost balance in small, visible steps.
        int elapsed = ticksSincePressure - (64 - 8 * (phase - 1));
        if (stance <= 0 || resting || exposed || elapsed < 0 || elapsed % 5 != 0)
            return stance;
        int quarter = elapsed / 5 % 4;
        int rate = postureDecayPerSecond(phase, ascended);
        int loss = (quarter + 1) * rate / 4 - quarter * rate / 4;
        return Math.max(0, stance - loss);
    }

    /** Heavy slams and storms shatter a passively held shield (Perfect Deflect & Reversal remain completely safe). */
    public static boolean breaksPassiveShield(Move move, int phase, boolean ascended) {
        return move != null && move.breaksGuard(phase, ascended);
    }

    public static int guardBreakCooldownTicks(Move move, int phase, boolean ascended) {
        return 38 + 8 * Math.max(0, phase - 1) + (ascended ? 12 : 0) + (move == Move.ECLIPSE ? 14 : 0);
    }

    /**
     * Elemental frost-lightning pressure floor so late-game Protection IV armor still feels real boss threat
     * without double-punishing lightly armored players. Reduced by half when Pearl Disruption is active.
     */
    public static float elementalPierceFloor(Move move, int phase, boolean ascended, boolean pearlDisrupted) {
        if (move == null)
            return 0F;
        float base = move == Move.ECLIPSE ? 4.5F : isStormCast(move) ? 3.0F : 2.2F;
        float scaled = (base + 1.0F * Math.max(0, phase - 1)) * (ascended ? 1.30F : 1.0F);
        return pearlDisrupted ? scaled * 0.50F : scaled;
    }

    /** Ticks of horizontal target-velocity lead for predictive telegraphs (still fully locked before strike). */
    public static double leadTicks(Move move, int phase, boolean ascended) {
        if (move == null)
            return 0.0;
        double base = switch (move) {
        case HAIL -> 5.0;
        case THUNDER -> 4.0;
        case DASH, LANCE -> 3.0;
        default -> 0.0;
        };
        if (base <= 0.0)
            return 0.0;
        return Math.min(10.0, base + 1.4 * Math.max(0, phase - 1) + (ascended ? 1.8 : 0.0));
    }

    /** Lower scores win within the player or non-player group. */
    public static double targetPriorityScore(double distSq, boolean isCurrentQuarry, boolean isRecentAttacker,
            float maxHealth) {
        double score = distSq;
        if (isCurrentQuarry)
            score -= 48.0;
        if (isRecentAttacker)
            score -= 220.0;
        if (maxHealth < 16.0F)
            score += 24.0;
        score -= Math.min(180.0, Math.max(0.0, maxHealth - 20.0) * 1.4);
        return score;
    }

    /** Result of a single Perfect Shield Deflect exchange. */
    public record ParryOutcome(int chainCount, float riposteDamage, int bonusStance, boolean chained) {
    }

    /** Active mid-air lightning reversal charge held by a player. */
    public static final class ReversalState {
        public int remainingTicks;
        public boolean borrowed, returned;
        final boolean mirrorBoosted;
        private final SwingDescription catchSwing;

        ReversalState(boolean mirrorBoosted, SwingDescription catchSwing) {
            remainingTicks = mirrorBoosted ? REVERSAL_MIRROR_WINDOW_TICKS : REVERSAL_WINDOW_TICKS;
            this.mirrorBoosted = mirrorBoosted;
            this.catchSwing = catchSwing;
        }

        public boolean canRelease(boolean onGround, SwingDescription swing) {
            // Vanilla creates a fresh description for each swing, even with the same hand and weapon.
            return !onGround && remainingTicks > 0 && swing != null && swing != catchSwing;
        }

        public float releaseDamage() {
            return mirrorBoosted ? REVERSAL_MIRROR_DAMAGE : REVERSAL_RELEASE_DAMAGE;
        }
    }

    /** Active spine-ride grapple state tracking a player running up the dragon's 16-part back. */
    public static final class SpineRideState {
        public int partSlot, ticks;
        public int reelTicks, reelSide, side;
        private int step, lean;
        private boolean armed;
        private SwingDescription arrival;

        SpineRideState(int partSlot) {
            this.partSlot = partSlot;
        }

        boolean atSkull() {
            return partSlot <= 1;
        }

        public double advance(boolean duel, boolean forward, boolean left, boolean right) {
            // A short deliberate lean commits the side. Releasing the key
            // holds the choice while the player lines up a swing.
            if (left != right) {
                lean = left ? Math.max(0, lean) + 1 : Math.min(0, lean) - 1;
                if (Math.abs(lean) >= 3)
                    side = Integer.signum(lean);
            } else
                lean = 0;
            int duration = duel ? 5 : 6;
            if (ticks <= 6 || atSkull())
                return 0;
            if (forward && ++step >= duration) {
                partSlot--;
                step = 0;
            }
            return (double) step / duration;
        }

        public boolean ready() {
            return armed;
        }

        public boolean execute(boolean close, SwingDescription swing) {
            if (!atSkull() || !close) {
                armed = false;
                return false;
            }
            if (!armed) {
                arrival = swing;
                armed = true;
            }
            return swing != null && swing != arrival;
        }
    }

    /** Transient swirling frost updraft column enabling vertical aerial maneuvers. */
    public static final class UpdraftColumn {
        public final double x, y, z;
        int remainingTicks;
        public boolean charged;

        UpdraftColumn(double x, double y, double z, int ticks) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.remainingTicks = ticks;
        }

        public boolean contains(double px, double py, double pz) {
            return inside(px - x, py - y, pz - z);
        }

        public static boolean inside(double dx, double dy, double dz) {
            return dx * dx + dz * dz <= UPDRAFT_RADIUS * UPDRAFT_RADIUS && dy >= -.5 && dy <= UPDRAFT_HEIGHT;
        }

        // Holding jump opts into flight. Ease off near the top so the player
        // can step across to a passing neck without overshooting it.
        public double lift(double py, boolean jump, boolean crouch, boolean duel) {
            return liftAt(py - y, jump, crouch, duel);
        }

        public static double liftAt(double height, boolean jump, boolean crouch, boolean duel) {
            if (!jump || crouch)
                return 0;
            double remaining = (duel ? 5.5 : UPDRAFT_HEIGHT) - height;
            return Math.clamp(remaining * .24, 0, duel ? .44 : .56);
        }
    }

    public static boolean galeActive(double height, boolean broken, boolean resting, boolean boarding, boolean duel) {
        return height >= 12 && !broken && !resting && !boarding && !duel;
    }

    public static boolean repulse(float lost, float max) {
        return lost >= max * 18 / 100;
    }

    public enum Return { FULL, HALF, CHALLENGE, REPEL, DOUBLE }

    static final class Adaptation {
        private int count, last;

        Return release(int tick, int phase, boolean ward, boolean returned) {
            if (returned)
                return Return.DOUBLE;
            if (tick - last > 360)
                count = 0;
            last = tick;
            if (++count >= 3)
                return Return.REPEL;
            if (ward || phase >= 2 && count == 2)
                return Return.CHALLENGE;
            return count == 1 ? Return.FULL : Return.HALF;
        }
    }

    /** Tracks per-player parry chains, jump-evades, mid-air lightning reversals, spine rides, and updrafts. */
    public static final class ExchangeTracker {
        private static final int PRESSURE_TICKS = 40;
        private final Map<UUID, Adaptation> adaptation = new HashMap<>();
        private final Map<UUID, CombatDirector.AirTime> air = new HashMap<>();

        public boolean aloft(UUID id, int now, boolean flying, boolean launched) {
            return air.computeIfAbsent(id, key -> new CombatDirector.AirTime()).observe(now, flying, launched);
        }

        public Return release(UUID id, int tick, int phase, boolean ward, boolean returned) {
            return adaptation.computeIfAbsent(id, key -> new Adaptation()).release(tick, phase, ward, returned);
        }

        public void vary(UUID id) { adaptation.remove(id); }

        public void clearStorm() {
            reversals.clear();
            updrafts.clear();
            air.clear();
            adaptation.clear();
        }

        // Direct hits and successful counters take priority over incidental motion.
        // Never suppress damage or the next telegraphed attack with this timer.
        private static final int CONTROL_RECOVERY = 8;
        private final Object2IntOpenHashMap<UUID> protectedUntil = new Object2IntOpenHashMap<>();

        public boolean movementProtected(UUID target, int tick) {
            return tick < protectedUntil.getInt(target);
        }

        public void protectMovement(UUID target, int tick) {
            protectedUntil.put(target, tick + CONTROL_RECOVERY);
        }

        private final Object2IntOpenHashMap<UUID> lastStrike = new Object2IntOpenHashMap<>();
        private final Object2IntOpenHashMap<UUID> lastParryTick = new Object2IntOpenHashMap<>();
        private final Object2IntOpenHashMap<UUID> parryStreak = new Object2IntOpenHashMap<>();
        private final Object2IntOpenHashMap<UUID> lastEvadeTick = new Object2IntOpenHashMap<>();
        private final Map<UUID, ReversalState> reversals = new HashMap<>();
        private final Map<UUID, SpineRideState> spineRides = new HashMap<>();
        private final List<UpdraftColumn> updrafts = new ArrayList<>();

        public void clear() {
            protectedUntil.clear();
            lastStrike.clear();
            lastParryTick.clear();
            parryStreak.clear();
            lastEvadeTick.clear();
            clearStorm();
            spineRides.clear();
        }

        public boolean underPressure(UUID player, int tick) {
            int last = lastStrike.getOrDefault(player, -1);
            return last >= 0 && tick - last <= PRESSURE_TICKS;
        }

        public void struck(UUID player, int tick) {
            lastStrike.put(player, tick);
        }

        public void prune(int nowTick) {
            protectedUntil.values().removeIf((int until) -> nowTick >= until);
            lastStrike.values().removeIf((int t) -> nowTick - t > PRESSURE_TICKS);
            lastParryTick.values().removeIf((int t) -> nowTick - t > PARRY_CHAIN_WINDOW_TICKS * 2);
            parryStreak.keySet().retainAll(lastParryTick.keySet());
            lastEvadeTick.values().removeIf((int t) -> nowTick - t > EVADE_COOLDOWN_TICKS * 2);
        }

        public ParryOutcome recordParry(UUID playerId, int nowTick) {
            vary(playerId);
            int prev = lastParryTick.getOrDefault(playerId, Integer.MIN_VALUE / 2);
            int streak = (nowTick - prev <= PARRY_CHAIN_WINDOW_TICKS)
                    ? Math.min(4, parryStreak.getOrDefault(playerId, 0) + 1)
                    : 1;
            lastParryTick.put(playerId, nowTick);
            parryStreak.put(playerId, streak);
            boolean chained = streak >= 2;
            float dmg = chained ? PARRY_RIPOSTE_CHAIN_DAMAGE : PARRY_RIPOSTE_BASE_DAMAGE;
            int bonusStance = chained ? PARRY_CHAIN_BONUS_STANCE : 0;
            return new ParryOutcome(streak, dmg, bonusStance, chained);
        }

        public boolean tryJumpEvade(UUID playerId, int nowTick) {
            int prev = lastEvadeTick.getOrDefault(playerId, Integer.MIN_VALUE / 2);
            if (nowTick - prev < EVADE_COOLDOWN_TICKS)
                return false;
            lastEvadeTick.put(playerId, nowTick);
            return true;
        }

        public void removeAbsentPlayers(Predicate<UUID> absent) {
            air.keySet().removeIf(absent);
            adaptation.keySet().removeIf(absent);
            if (!lastStrike.isEmpty())
                lastStrike.keySet().removeIf(absent);
            if (!reversals.isEmpty())
                reversals.keySet().removeIf(absent);
            if (!spineRides.isEmpty())
                spineRides.keySet().removeIf(absent);
        }

        public boolean startReversal(UUID playerId, boolean mirrorBoosted, SwingDescription swing) {
            if (reversals.containsKey(playerId) || spineRides.containsKey(playerId))
                return false;
            reversals.put(playerId, new ReversalState(mirrorBoosted, swing));
            return true;
        }

        public ReversalState reversal(UUID playerId) {
            return reversals.get(playerId);
        }

        public ReversalState consumeReversal(UUID playerId) {
            return reversals.remove(playerId);
        }

        public boolean startSpineRide(UUID playerId, int slot) {
            if (!spineRides.isEmpty() || !rideSlot(slot) || reversals.containsKey(playerId))
                return false;
            spineRides.put(playerId, new SpineRideState(slot));
            return true;
        }

        public SpineRideState spineRide(UUID playerId) {
            return spineRides.get(playerId);
        }

        public boolean hasRiders() {
            return !spineRides.isEmpty();
        }

        public SpineRideState endSpineRide(UUID playerId) {
            return spineRides.remove(playerId);
        }

        public void spawnUpdraft(double x, double y, double z) {
            spawnUpdraft(x, y, z, false);
        }

        public void spawnUpdraft(double x, double y, double z, boolean charged) {
            if (updrafts.size() >= 4)
                updrafts.removeFirst();
            var column = new UpdraftColumn(x, y, z, charged ? STORM_UPDRAFT_TICKS : UPDRAFT_LIFETIME_TICKS);
            column.charged = charged;
            updrafts.add(column);
        }

        public List<UpdraftColumn> tickUpdrafts() {
            if (updrafts.isEmpty())
                return List.of();
            Iterator<UpdraftColumn> it = updrafts.iterator();
            while (it.hasNext()) {
                if (--it.next().remainingTicks <= 0)
                    it.remove();
            }
            return updrafts;
        }
    }

    /** True when the dragon is channeling storm energy through its Pearl (破珠断法 window). */
    public static boolean isPearlChanneling(Move move, int clock) {
        return clock < 0 ? isStormCast(move) : move == Move.ECLIPSE && clock < 31;
    }

    static boolean triggersPearlDisruption(Move move, int clock, boolean disruptedAlready,
            boolean weakpointOrPearl, float dealtDamage) {
        return !disruptedAlready && weakpointOrPearl && dealtDamage >= PEARL_DISRUPT_MIN_DAMAGE
                && isPearlChanneling(move, clock);
    }

    public static boolean isAerialPlungeCrit(boolean weakpoint, boolean onGround, double verticalVel, float fallDistance) {
        return weakpoint && !onGround && verticalVel < -0.08 && fallDistance > 0.45F;
    }

    // StrikeZone has already established horizontal overlap with a jumpable attack.
    public static boolean isPerfectWaveJump(boolean onGround, double dyAboveGround) {
        return !onGround && dyAboveGround >= EVADE_MIN_DY && dyAboveGround <= EVADE_MAX_DY;
    }

    /** True when an airborne player can catch an incoming lightning move for Mid-Air Lightning Reversal. */
    public static boolean canCatchLightningReversal(Move move, boolean onGround, boolean activelyCatching) {
        return !onGround && activelyCatching && (move == Move.REBOUND || isStormCast(move));
    }

    public static boolean isStormCast(Move move) {
        return move == Move.THUNDER || move == Move.STAR || move == Move.PETAL || move == Move.ECLIPSE;
    }

    public static boolean canSnare(boolean linked, boolean calledEndpoint, Move move, int age) {
        // Naturally charged pylons are resources. Only a deliberate lure
        // through one of the two tips, or a seal-wired pair, can spend them.
        return (linked || calledEndpoint && move == Move.DASH && age >= 0)
                && tetherAvailable(move, age);
    }

    // During the vertical dive the four conductors feed the ground fractures instead of a cross-line.
    public static boolean tetherAvailable(Move move, int age) {
        return move != Move.ECLIPSE || age < 36 || age > Battle.AFTERSHOCK;
    }

    // The seal can catch a committed run, including the turn before the second bite.
    public static boolean sealWindow(Move move) {
        return Battle.isRush(move);
    }

    public static boolean validTetherSpan(double dx, double dz) {
        double lenSq = dx * dx + dz * dz;
        return lenSq >= PYLON_TETHER_MIN_SPAN * PYLON_TETHER_MIN_SPAN
                && lenSq <= PYLON_TETHER_MAX_SPAN * PYLON_TETHER_MAX_SPAN;
    }

    /**
     * Checks whether a point (px, pz) intercepts the horizontal tether line between two charged
     * Storm Pylons (ax, az) and (bx, bz) within {@code radius}.
     */
    public static boolean tetherIntercepts(double ax, double az, double bx, double bz, double px, double pz, double radius) {
        double dx = bx - ax, dz = bz - az;
        if (!validTetherSpan(dx, dz))
            return false;
        double lenSq = dx * dx + dz * dz;
        double t = Math.clamp(((px - ax) * dx + (pz - az) * dz) / lenSq, 0.0, 1.0);
        double cx = ax + dx * t, cz = az + dz * t;
        double ex = px - cx, ez = pz - cz;
        return ex * ex + ez * ez <= radius * radius;
    }

    /** Elemental Frost-Thunder Shatter burst damage scaling with Frost Mark stacks (1..3). */
    public static float frostShatterDamage(float baseBonus, int stacks) {
        int clamped = Math.clamp(stacks, 1, 3);
        return Math.max(2.0F, baseBonus + 2.5F * (clamped - 1));
    }

    public static boolean isFrostAspect(Move move) {
        return move == Move.FROST || move == Move.HAIL || move == Move.TAIL;
    }

    // Vanilla adds one frozen tick per tick. Exposure, not a single hit, causes full freezing.
    public static int freezingTicks(Move move) {
        return switch (move) {
            case FROST -> 110;
            case HAIL -> 80;
            default -> 0;
        };
    }

    public static boolean shattersMark(Move move) {
        return isLightningAspect(move) || move == Move.DASH;
    }

    static boolean isLightningAspect(Move move) {
        return isStormCast(move) || move == Move.LANCE || move == Move.RING;
    }

    private CombatMechanics() {
    }
}
