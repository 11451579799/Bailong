package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle.Opening;
import net.minecraft.world.phys.Vec3;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** One server-side attack at a time. The visual echo can outlive its recovery or gap. */
public final class AttackCycle {
    public enum Stage { READY, WINDUP, ACTIVE, RECOVERY, GAP }

    private Stage stage = Stage.GAP;
    private int remaining = 16;
    private int windup, echo, gapAfterRecovery, fallLeft;
    private Move move, last;
    private boolean landed, lastHit, countered, disrupted;
    private Opening opening = Opening.NONE;
    private boolean boarded, dodged;
    private int creator = -1, sharedAt;
    private int waveJumps;
    private Vec3 lockPosition;

    private final Set<UUID> touched = new HashSet<>();
    // A pulse resets "touched", but the column can only be tapped once per cast.
    private final Set<UUID> borrowed = new HashSet<>();

    public Stage stage() { return stage; }
    public Move move() { return move; }
    public Move last() { return last; }
    public boolean lastHit() { return lastHit; }
    public boolean countered() { return countered; }
    public boolean disrupted() { return disrupted; }
    public boolean resting() { return stage == Stage.RECOVERY; }
    public Opening opening() { return resting() ? opening : Opening.NONE; }
    public boolean canBoard() { return fallLeft == 0 && opening().boarding() && !boarded; }
    public boolean boarded() { return boarded; }
    public void board() { boarded = true; }

    // The first player who earned this opening gets the first 12 ticks.
    // Count down inside the original recovery, without adding stun time.
    public void credit(int player) {
        if (creator < 0)
            creator = player;
    }
    public int creator() { return creator; }
    public int priority() { return canBoard() && remaining > sharedAt ? creator : -1; }
    public boolean canBoard(int player) { return canBoard() && (priority() < 0 || player == priority()); }
    public void releasePriority() { creator = -1; }

    public void lock(Vec3 target) { lockPosition = target; }
    public void checkDodge(StrikeZone zone, Vec3 target) {
        if (!dodged && lockPosition != null && zone.slippedPast(lockPosition, target))
            dodged = true;
    }

    public void jump() {
        if (move == Move.TAIL)
            dodged = true;
        if (move == Move.WAVE)
            waveJumps |= clock() < 22 ? 1 : 2;
    }

    public boolean doubleJump() { return waveJumps == 3 && !landed; }
    private void resetDefense() {
        lockPosition = null;
        waveJumps = 0;
        dodged = false;
    }
    // An HP threshold must not erase an announced strike or its earned recovery.
    public boolean canChangePhase() { return stage == Stage.READY || stage == Stage.GAP; }
    public int remaining() { return remaining; }
    public int echo() { return echo; }

    /** Frame to simulate next. The synced entity clock stays on the last frame actually shown. */
    public int clock() {
        return switch (stage) {
        case WINDUP -> -remaining;
        case ACTIVE -> move.duration() - remaining;
        default -> 0;
        };
    }

    public void preparePass(int ticks) {
        assert stage == Stage.WINDUP && windup == remaining;
        remaining = windup = Math.max(ticks, windup);
    }

    public double windupProgress() {
        assert stage == Stage.WINDUP;
        return 1. - (double) remaining / windup;
    }

    public void start(Move next, int ticks) {
        if (stage != Stage.READY || ticks < 1)
            throw new IllegalStateException("Invalid attack start");
        move = Objects.requireNonNull(next);
        resetDefense();
        boarded = false;
        creator = -1;
        opening = Opening.NONE;
        stage = Stage.WINDUP;
        remaining = windup = ticks;
        echo = 0;
        landed = countered = disrupted = false;
        touched.clear();
        borrowed.clear();
    }

    public boolean borrowLightning(UUID player) {
        return move == Move.ECLIPSE && Battle.columnOpen(clock()) && borrowed.add(player);
    }

    public void retarget() {
        resetDefense();
        landed = lastHit = false;
        countered = move != null;
        if (move != null)
            creator = -1;
    }

    public boolean tryDisrupt(boolean weakpoint, float damage) {
        if (!CombatMechanics.triggersPearlDisruption(move, clock(), disrupted, weakpoint, damage))
            return false;
        disrupted = true;
        return true;
    }

    public boolean touched(UUID id) { return touched.contains(id); }
    public void touch(UUID id) { touched.add(id); }
    public void land() { landed = true; }
    public void counter() { countered = true; }

    // The target set spans a whole pulse, including the moving frames after the initial contact.
    public boolean beginPulse() {
        assert stage == Stage.ACTIVE;
        if (!move.pulse(clock()))
            return false;
        touched.clear();
        return true;
    }

    public void advanceWindup() {
        assert stage == Stage.WINDUP;
        if (--remaining == 0) {
            stage = Stage.ACTIVE;
            remaining = move.duration();
        }
    }

    /** Returns true when the caller must finish this cast, including an early landing after a tail hit. */
    public boolean advanceActive() {
        assert stage == Stage.ACTIVE;
        if (remaining == 1 || move == Move.TAIL && landed && clock() >= Battle.TAIL_END)
            return true;
        remaining--;
        return false;
    }

    void finish(Battle.Chain chain, boolean frosted, boolean escaped, boolean ascended, boolean openLane) {
        finish(chain, frosted, escaped, ascended, openLane, true);
    }

    public void finish(Battle.Chain chain, boolean frosted, boolean escaped, boolean ascended, boolean openLane,
            boolean stormReady) {
        assert stage == Stage.ACTIVE;
        chain.finish(landed, countered || disrupted, frosted, escaped, openLane, dodged || doubleJump());
        opening = chain.opening();
        if (!stormReady)
            chain.holdStorm();
        last = move;
        lastHit = landed;
        move = null;
        echo = 14;
        int rest = chain.rest(ascended);
        if (rest > 0)
            recover(rest, opening);
        else
            delay(chain.gap(ascended));
    }

    public void cancel() {
        move = null;
        echo = 0;
        landed = countered = disrupted = false;
        touched.clear();
        borrowed.clear();
        stage = Stage.READY;
        opening = Opening.NONE;
        boarded = false;
        creator = -1;
        resetDefense();
        remaining = gapAfterRecovery = fallLeft = 0;
    }

    public void recover(int ticks) { recover(ticks, Opening.BREAK); }

    public void beginFall(int ticks) {
        recover(ticks);
        // A blocked descent must still time out. A normal descent keeps the whole grounded window.
        fallLeft = 26;
    }

    public boolean falling() { return fallLeft > 0; }
    public void touchDown() { fallLeft = 0; }

    // Only expose a missed, completed exchange. A queued return bite still gets its own tell.
    public void offerFlank(boolean nearby, Battle.Chain chain) {
        if (!nearby || lastHit || chain.pending() || opening != Opening.NONE || chain.step() == Battle.Link.DUEL)
            return;
        if (last == Move.TAIL || last == Move.DASH || last == Move.FROST || last == Move.LANCE)
            recover(Math.max(remaining, 32), Opening.MINOR);
    }

    private void recover(int ticks, Opening result) {
        opening = result;
        assert move == null && ticks > 0;
        stage = Stage.RECOVERY;
        remaining = ticks;
        sharedAt = ticks - 12;
    }

    public void delay(int ticks) {
        assert move == null && ticks >= 0;
        // A break earned during the entry roar takes priority over the post-entry delay.
        if (resting()) {
            gapAfterRecovery = ticks;
            return;
        }
        stage = ticks > 0 ? Stage.GAP : Stage.READY;
        remaining = ticks;
    }

    public void advanceCooldown() {
        assert resting() || stage == Stage.GAP;
        if (fallLeft > 0) {
            fallLeft--;
            return;
        }
        if (--remaining == 0) {
            stage = Stage.READY;
            if (gapAfterRecovery > 0) {
                delay(gapAfterRecovery);
                gapAfterRecovery = 0;
            }
        }
    }

    public void advanceEcho() {
        if (echo > 0)
            echo--;
    }
}
