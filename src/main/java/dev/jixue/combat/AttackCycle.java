package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** One server-side attack at a time. The visual echo can outlive its recovery or gap. */
public final class AttackCycle {
    public enum Stage { READY, WINDUP, ACTIVE, RECOVERY, GAP }

    private Stage stage = Stage.GAP;
    private int remaining = 16;
    private int windup, echo, gapAfterRecovery;
    private Move move, last;
    private boolean landed, lastHit, countered, disrupted;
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

    public double windupProgress() {
        assert stage == Stage.WINDUP;
        return 1. - (double) remaining / windup;
    }

    public void start(Move next, int ticks) {
        if (stage != Stage.READY || ticks < 1)
            throw new IllegalStateException("Invalid attack start");
        move = Objects.requireNonNull(next);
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
        landed = lastHit = false;
        countered = move != null;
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
        if (remaining == 1 || move == Move.TAIL && landed && clock() >= 8)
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
        chain.finish(landed, countered || disrupted, frosted, escaped, openLane);
        if (!stormReady)
            chain.holdStorm();
        last = move;
        lastHit = landed;
        move = null;
        echo = 14;
        int rest = chain.rest(ascended);
        if (rest > 0)
            recover(rest);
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
        remaining = gapAfterRecovery = 0;
    }

    public void recover(int ticks) {
        assert move == null && ticks > 0;
        stage = Stage.RECOVERY;
        remaining = ticks;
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
