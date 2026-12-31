package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle.State;
import dev.jixue.combat.MoveSpec.Warning;
import java.util.Arrays;

/** One director per encounter. Samples contain observations only, never held-item intent. */
public final class CombatDirector {
    private static final Move[] MOVES = Move.values();
    private final Move[] recent = new Move[6];
    private double shield, orbit, kite, greedy, high, ranged, pressure;
    private int activeSamples;
    private boolean sustained;

    static final class AirTime {
        private int consecutive, lastLaunch = -200, repeatedUntil, lastTick = -1;

        boolean observe(int now, boolean aloft, boolean launched) {
            consecutive = !aloft ? 0 : now == lastTick + 1 ? consecutive + 1 : 1;
            lastTick = now;
            if (launched) {
                if (now - lastLaunch >= 6 && now - lastLaunch <= 120)
                    repeatedUntil = now + 60;
                lastLaunch = now;
            }
            return aloft && (consecutive > 50 || now < repeatedUntil);
        }
    }

    public void retarget() {
        shield = orbit = kite = greedy = high = ranged = 0;
        activeSamples = 0;
        sustained = false;
    }

    void reset() {
        retarget();
        Arrays.fill(recent, null);
        pressure = 0;
    }

    // Four-tick samples. Recent hits linger for about a second, movement for roughly three.
    void sample(boolean blocking, boolean circling, boolean retreating, boolean aloft) {
        sample(blocking, circling, retreating, aloft, false);
    }

    public void sample(boolean blocking, boolean circling, boolean retreating, boolean aloft, boolean sustained) {
        this.sustained = sustained;
        activeSamples = (activeSamples << 1) & 0xFFFFFF;
        shield += ((blocking ? 1 : 0) - shield) * .12;
        orbit += ((circling ? 1 : 0) - orbit) * .12;
        kite += ((retreating && !circling ? 1 : 0) - kite) * .12;
        high += ((aloft ? 1 : 0) - high) * .12;
        greedy *= .90;
        ranged *= .90;
    }

    public void hit(boolean projectile, boolean close) {
        if (projectile || close)
            activeSamples |= 1;
        if (projectile)
            ranged = Math.min(1, ranged + .55);
        else if (close)
            greedy = Math.min(1, greedy + .55);
    }

    // At most one four-tick sample with a hit in the last 4.8 seconds.
    // Neither strafing for one tell nor firing a single arrow flips the decision.
    public boolean passiveOrbit() {
        return sustained && Integer.bitCount(activeSamples) <= 1;
    }

    boolean canIntercept() {
        return passiveOrbit() && pressure < .7 && recent[0] != Move.HAIL
                && recent[1] != Move.HAIL && recent[2] != Move.HAIL;
    }

    double pressure() { return pressure; }

    // Count resolved beats including forced follow-ups. Spend accumulated pressure on recovery.
    boolean finish(Move move, boolean hit, boolean countered, boolean ascended) {
        System.arraycopy(recent, 0, recent, 1, recent.length - 1);
        recent[0] = move;
        if (countered) {
            pressure = 0;
            return false;
        }
        double load = .21 + (hit ? .09 : 0) + (move.duration() >= 30 ? .07 : 0);
        pressure = Math.min(1, pressure + load * (ascended ? .89 : 1));
        if (pressure < .94 && move != Move.ECLIPSE)
            return false;
        pressure = 0;
        return true;
    }

    private double repetition(Move move) {
        double cost = 0;
        for (int i = 0; i < recent.length; i++) {
            if (recent[i] == move)
                cost += (6 - i) * 8;
            else if (i < 2 && recent[i] != null && move.spec.warning == Warning.LANE
                    && recent[i].spec.warning == Warning.LANE)
                cost += 36;
        }
        return cost;
    }

    Move choose(State s, int turn, boolean circling, boolean fleeing, boolean ascended) {
        Move best = null;
        double highScore = Double.NEGATIVE_INFINITY;
        double guard = Math.max(shield, s.blocking() ? .4 : 0);
        double flank = Math.max(orbit, circling ? .8 : 0);
        double passiveOrbit = passiveOrbit() ? 1 : 0;
        double retreat = Math.max(kite, fleeing ? .8 : 0);
        double rangedThreat = Math.max(high, ranged);
        for (Move m : MOVES) {
            // The eclipse is reserved for the announced challenge and the gated funnel combo.
            if (!s.suitable(m) || m == Move.ECLIPSE || m == Move.CYCLONE || m == Move.REBOUND
                    || s.needsSky() && m.lowPass())
                continue;
            double score = switch (m) {
                case FROST -> 18 + 18 * flank + (turn == 0 && s.range() >= 6 && s.range() <= 16 ? 20 : 0);
                case TAIL -> (s.range() <= 11 ? 21 : 9) + 12 * greedy;
                case RING -> (s.incoming() > 8 || s.range() <= 6 ? 30 : 11) + 28 * greedy;
                case HAIL -> (s.party() > 1 || s.range() > 16 ? 23 : 10) + 29 * rangedThreat;
                case DASH -> -6 + 58 * retreat + 16 * passiveOrbit;
                case WAVE -> (s.range() < 6 ? 31 : 13) + 24 * guard;
                case LANCE -> -3 + 37 * retreat + 12 * ranged + 28 * passiveOrbit;
                case THUNDER -> -8 + 26 * rangedThreat + 10 * retreat + 18 * passiveOrbit;
                case SKYFALL -> 16 + 17 * retreat;
                case STAR -> 15 + 38 * flank;
                case PETAL -> s.speed() < 15 ? 23 : 15;
                case ECLIPSE, CYCLONE, REBOUND -> throw new AssertionError();
            };
            if (m.spec.breaksGuard(s.phase(), ascended))
                score += 32 * guard;
            if (m.tier() == s.phase() && s.phase() > 1)
                score += ascended ? 10 : 6;
            if (m.lowPass())
                score -= 20 * high;
            score -= repetition(m);
            score += Math.floorMod(Integer.rotateLeft((turn + 31 * m.ordinal()) * 0x9e3779b9, 13), 12);
            if (score > highScore) {
                best = m;
                highScore = score;
            }
        }
        // At extreme range in phase one only hail can reach. The caller closes distance first.
        return best != null ? best : Move.HAIL;
    }
}
