package dev.jixue.network;

import dev.jixue.entity.WhiteDragon;
import dev.jixue.network.CombatFrame.*;
import java.util.List;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.phys.Vec3;

/** Per-entity cache. Never share a baseline across despawns, worlds or concurrent fights. */
public final class CombatSync {
    public int cast, clock, flash, contact, horns, cut, clouds, options, phase = 1, posture, stance, stagger;
    public float yaw, floor;
    public double x, z;
    private List<Vec3> marks = List.of();
    public Cue cue = new Cue(0, Vec3.ZERO);

    private int sequence;
    private boolean ready;
    private Beat lastBeat;
    private Aim lastAim;
    private Cue lastCue;
    private float rotation;
    private List<Vec3> source, rotated;

    private Vec3 lastSigilOrigin = Vec3.ZERO, lastSigilL1 = Vec3.ZERO, lastSigilL2 = Vec3.ZERO;
    private int lastSigilCount = -1;
    private boolean lastSigilLance;

    public void updateSigils(List<Vec3> targets, Vec3 launch, double ground, boolean lance,
            Vec3 lanceStart2, Vec3 lanceGoal2) {
        floor = (float) ground;
        int n = targets.size();
        if (n == lastSigilCount && lance == lastSigilLance
                && launch.x == lastSigilOrigin.x && ground == lastSigilOrigin.y && launch.z == lastSigilOrigin.z
                && (!lance || (lanceStart2.equals(lastSigilL1) && lanceGoal2.equals(lastSigilL2)))) {
            boolean same = true;
            for (int i = 0; i < n; i++) {
                Vec3 m = targets.get(i), s = marks.get(i);
                if (m.x - lastSigilOrigin.x != s.x || m.y - lastSigilOrigin.y != s.y || m.z - lastSigilOrigin.z != s.z) {
                    same = false;
                    break;
                }
            }
            if (same)
                return;
        }
        Vec3 origin = new Vec3(launch.x, ground, launch.z);
        var points = new Vec3[lance ? 4 : n];
        for (int i = 0; i < n; i++)
            points[i] = targets.get(i).subtract(origin);
        // Visual endpoints only, never wake hit candidates.
        if (lance) {
            points[2] = lanceStart2.subtract(origin);
            points[3] = lanceGoal2.subtract(origin);
            lastSigilL1 = lanceStart2;
            lastSigilL2 = lanceGoal2;
        }
        marks = List.of(points);
        lastSigilOrigin = origin;
        lastSigilCount = n;
        lastSigilLance = lance;
    }

    public List<Vec3> sigils(float angle) {
        if (angle == 0 || marks.isEmpty())
            return marks;
        if (source != marks || rotation != angle) {
            source = marks;
            rotation = angle;
            Vec3[] points = new Vec3[marks.size()];
            for (int i = 0; i < points.length; i++)
                points[i] = marks.get(i).yRot(angle);
            rotated = List.of(points);
        }
        return rotated;
    }

    public void publish(WhiteDragon dragon) {
        CombatFrame frame = capture(dragon.getId(), dragon.tickCount % 20 == 0);
        if (frame != null)
            PacketDistributor.sendToPlayersTrackingEntity(dragon, frame);
    }

    // Join at the published sequence, even if the next simulation tick is already in progress.
    // Pairing one observer must never consume a delta or reset the other observers' baseline.
    public CombatFrame pairing(int id) {
        if (lastBeat == null)
            return new CombatFrame(id, sequence, beat(), new Aim(yaw, x, z, floor, marks), cue);
        return new CombatFrame(id, sequence, lastBeat, lastAim, lastCue);
    }

    private Beat beat() {
        return new Beat(cast, clock, flash, contact, horns, cut, clouds, options, phase, posture, stance, stagger);
    }

    CombatFrame capture(int id, boolean refresh) {
        Beat beat = beat();
        // Both lists are immutable snapshots. Avoid rebuilding Aim on clock-only ticks.
        Aim aim = lastAim;
        if (aim == null || Float.compare(yaw, aim.yaw()) != 0 || Double.compare(x, aim.x()) != 0
                || Double.compare(z, aim.z()) != 0 || Float.compare(floor, aim.floor()) != 0
                || marks != aim.marks() && !marks.equals(aim.marks()))
            aim = new Aim(yaw, x, z, floor, marks);
        boolean full = refresh || lastBeat == null;
        boolean aiming = full || aim != lastAim, effect = full || !cue.equals(lastCue);
        if (!aiming && !effect && beat.equals(lastBeat))
            return null;
        lastBeat = beat;
        lastAim = aim;
        lastCue = cue;
        return new CombatFrame(id, ++sequence, beat, aiming ? aim : null, effect ? cue : null);
    }

    // After a gap hold the last complete pose until a full frame arrives. Signed subtraction handles wrap.
    public boolean accept(CombatFrame frame) {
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
