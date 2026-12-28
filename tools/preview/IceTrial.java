package dev.jixue;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Offline advice only. The dragon still chooses, aims and executes each move. */
public final class IceTrial implements Tactics.Advisor {
    private final boolean bloom;
    private volatile boolean star;
    private boolean petal;
    private WhiteDragon dragon;
    private volatile boolean breath;
    private boolean hail;
    private boolean sideView;
    private int tick = -1;

    public IceTrial(boolean bloom) {
        this.bloom = bloom;
    }

    public int start(ServerPlayer p) {
        Tactics.start(p.level().getServer(), this);
        if (!Jixue.summonDragon(p, true))
            throw new IllegalStateException("Cannot start ice trial");
        dragon = Jixue.find(p.level(), p.position());
        if (bloom)
            dragon.setHealth(.29f * dragon.getMaxHealth());
        return dragon.getId();
    }

    public Battle.Move infer(Battle.State state) {
        if (bloom)
            return star ? Battle.Move.PETAL : Battle.Move.STAR;
        return breath ? Battle.Move.HAIL : Battle.Move.FROST;
    }

    public void report(String state) {}

    public boolean inspect(ServerPlayer p, long elapsed) {
        if (!p.isAlive() || !dragon.isAlive() || elapsed > 85_000_000_000L)
            throw new IllegalStateException("Incomplete: breath=" + breath + " hail=" + hail + " star=" + star + " petal=" + petal);
        if (tick == dragon.tickCount)
            return false;
        tick = dragon.tickCount;
        var move = Battle.Move.fromCast(dragon.casting());
        if (bloom) {
            if (move == null)
                return false;
            int t = dragon.clock();
            // Step out after lock so the wide view includes both sides of the ring.
            if (!sideView && move == Battle.Move.PETAL && t < 0) {
                Vec3 side = Vec3.directionFromRotation(0, dragon.aim() + 90);
                p.teleportTo(p.getX() + 6 * side.x, p.getY(), p.getZ() + 6 * side.z);
                sideView = true;
            }
            if (t == -Presentation.warningLead(move) || t == 0 || t == Battle.SECOND_BLOOM)
                System.out.printf("BLOOM %s age=%d seconds=%.2f%n", move, t, elapsed / 1e9);
            if (t == Battle.SECOND_BLOOM) {
                star |= move == Battle.Move.STAR;
                petal |= move == Battle.Move.PETAL;
            }
            if (star && petal)
                System.out.println("DUEL_PASS bloom star=true petal=true");
            return star && petal;
        }
        if (move != Battle.Move.FROST && move != Battle.Move.HAIL)
            return false;
        int clock = dragon.clock();
        // Stage the camera off the centreline after targeting so both ends
        // of the stream are visible. The spell still runs on the server.
        if (!sideView && move == Battle.Move.FROST && clock < 0) {
            Vec3 side = Vec3.directionFromRotation(0, dragon.aim() + 90);
            p.teleportTo(p.getX() + 22 * side.x, p.getY(), p.getZ() + 22 * side.z);
            sideView = true;
        }
        if (clock == -Presentation.warningLead(move) || clock == 0 || clock == 12)
            System.out.printf("ICE %s age=%d seconds=%.2f%n", move, clock, elapsed / 1e9);
        if (clock >= move.duration() - 2) {
            breath |= move == Battle.Move.FROST;
            hail |= move == Battle.Move.HAIL;
        }
        if (breath && hail)
            System.out.println("DUEL_PASS ice breath=true hail=true");
        return breath && hail;
    }

    public Vec3 focus(WhiteDragon d, Vec3 camera) {
        var move = Battle.Move.fromCast(d.casting());
        if (bloom && move != null && !d.sigils(0).isEmpty()) {
            if (move == Battle.Move.STAR || move == Battle.Move.RING || move == Battle.Move.WAVE)
                return d.castOrigin();
            if (move == Battle.Move.PETAL || move == Battle.Move.THUNDER)
                return d.castOrigin().add(d.sigils(0).getFirst()).add(0, .2, 0);
        }
        if (move == Battle.Move.FROST) {
            Vec3 centre = d.castOrigin().add(Vec3.directionFromRotation(0, d.aim()).scale(10));
            return centre.lerp(d.position(), .34);
        }
        if (move == Battle.Move.HAIL && !d.sigils(0).isEmpty()) {
            var mark = d.castOrigin().add(d.sigils(0).getLast());
            return mark.add(0, .45, 0);
        }
        return DuelTrace.focus(d, camera);
    }

    public void stop(MinecraftServer server) {
        Tactics.stop(server);
    }
}
