package dev.jixue;

import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.world.phys.Vec3;
import dev.jixue.CombatFrame.*;

/** Per-entity cache. Never share a baseline across despawns, worlds or concurrent fights. */
final class CombatSync {
    int cast, clock, flash, contact, horns, cut, clouds, options, phase = 1, posture, stance, stagger;
    float yaw, floor;
    double x, z;
    List<Vec3> marks = List.of();
    Cue cue = new Cue(0, Vec3.ZERO);

    private int sequence;
    private boolean ready;
    private Beat lastBeat;
    private Aim lastAim;
    private Cue lastCue;
    private float rotation;
    private List<Vec3> source, rotated;

    List<Vec3> sigils(float angle) {
        if (angle == 0 || marks.isEmpty())
            return marks;
        if (source != marks || rotation != angle) {
            source = marks;
            rotation = angle;
            rotated = marks.stream().map(point -> point.yRot(angle)).toList();
        }
        return rotated;
    }

    void publish(WhiteDragon dragon) {
        CombatFrame frame = capture(dragon.getId(), dragon.tickCount % 20 == 0);
        if (frame != null)
            for (var player : PlayerLookup.tracking(dragon))
                if (ServerPlayNetworking.canSend(player, CombatFrame.TYPE))
                    ServerPlayNetworking.send(player, frame);
    }

    void resync() { lastBeat = null; }

    CombatFrame capture(int id, boolean refresh) {
        Beat beat = new Beat(cast, clock, flash, contact, horns, cut, clouds, options, phase, posture, stance, stagger);
        Aim aim = new Aim(yaw, x, z, floor, marks);
        boolean full = refresh || lastBeat == null;
        boolean aiming = full || !aim.equals(lastAim), effect = full || !cue.equals(lastCue);
        if (!aiming && !effect && beat.equals(lastBeat))
            return null;
        lastBeat = beat;
        lastAim = aim;
        lastCue = cue;
        return new CombatFrame(id, ++sequence, beat, aiming ? aim : null, effect ? cue : null);
    }

    // After a gap hold the last complete pose until a full frame arrives. Signed subtraction handles wrap.
    boolean accept(CombatFrame frame) {
        int advance = frame.sequence() - sequence;
        if (ready && advance <= 0)
            return false;
        if ((!ready || advance != 1) && (frame.aim() == null || frame.cue() == null))
            return false;
        sequence = frame.sequence();
        ready = true;
        Beat beat = frame.beat();
        cast = beat.cast();
        clock = beat.clock();
        flash = beat.flash();
        contact = beat.contact();
        horns = beat.horns();
        cut = beat.cut();
        clouds = beat.clouds();
        options = beat.options();
        phase = beat.phase();
        posture = beat.posture();
        stance = beat.stance();
        stagger = beat.stagger();
        if (frame.aim() != null) {
            Aim aim = frame.aim();
            yaw = aim.yaw();
            x = aim.x();
            z = aim.z();
            floor = aim.floor();
            marks = aim.marks();
        }
        if (frame.cue() != null)
            cue = frame.cue();
        return true;
    }
}
