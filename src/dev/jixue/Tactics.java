package dev.jixue;

import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import dev.jixue.Battle.Move;

/** Single-flight policy. The worker only sees an immutable aggregate, never a world reference. */
final class Tactics {
    static volatile Advisor advisor;
    private static MinecraftServer owner;
    private static Pick pending;
    private static long epoch, next;
    private static boolean running;

    record Pick(UUID boss, int phase, long expires, Move move) {
    }

    interface Advisor {
        Move infer(Battle.State state) throws Exception;

        void report(String state);
    }

    static synchronized void start(MinecraftServer s, Advisor source) {
        if (s == null || s.isDedicatedServer() || s.isPublished())
            return;
        reset();
        owner = s;
        advisor = source;
    }

    static synchronized void stop(MinecraftServer s) {
        if (owner == s)
            reset();
    }

    static synchronized void reset() {
        epoch++;
        advisor = null;
        owner = null;
        running = false;
        pending = null;
    }

    static synchronized void request(MinecraftServer s, UUID boss, Battle.State state) {
        if (advisor == null || s != owner)
            return;
        if (s.isPublished()) {
            reset();
            return;
        }
        long now = System.nanoTime();
        if (running || now < next || state.range() > 28)
            return;
        if (pending != null) {
            if (pending.expires > now)
                return;
            pending = null;
            advisor.report("建议过期 · 本地接管");
            if (advisor == null)
                return;
        }
        long ticket = epoch;
        Advisor selected = advisor;
        running = true;
        next = now + 20_000_000_000L;
        Thread.ofVirtual().name("Jixue-tactics").start(() -> {
            Move m = null;
            String note = "战术建议未采用 · 本地接管";
            try {
                m = selected.infer(state);
                if (m != null)
                    note = "收到建议 · " + m.title;
            } catch (Exception e) {
                note = e instanceof PlanFailure ? e.getMessage() : "网络超时 · 本地接管";
            }
            synchronized (Tactics.class) {
                if (ticket != epoch)
                    return;
                running = false;
                if (m != null)
                    pending = new Pick(boss, state.phase(), System.nanoTime() + 11_000_000_000L, m);
                else
                    next = System.nanoTime() + 60_000_000_000L;
                selected.report(note);
            }
        });
    }

    static synchronized Move take(MinecraftServer s, UUID boss, Battle.State st) {
        if (owner != s || pending == null || !pending.boss.equals(boss))
            return null;
        Pick q = pending;
        pending = null;
        if (s.isPublished() || q.phase != st.phase() || q.expires < System.nanoTime() || !st.suitable(q.move)) {
            if (advisor != null)
                advisor.report("战况已变 · 采用本地策略");
            return null;
        }
        if (advisor != null)
            advisor.report("已采用 · " + q.move.title);
        return q.move;
    }
}

class PlanFailure extends Exception {
    PlanFailure(String reason) {
        super(reason);
    }
}
