package dev.jixue.flight;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import static dev.jixue.flight.Flight.*;

/** Unfiltered, whole-tick trajectories used by the physics tests. */
final class FlightTrial {
    final Flight rig = new Flight();
    private Vec3 last;
    private float yaw;
    private final Pose start = new Pose(vectors(PARTS), rotations(PARTS));
    private Vector3f[] incoming = vectors(PARTS), outgoing = vectors(PARTS);

    void step(Vec3 origin, float heading, int age, int cast, int clock, FlightCollider.Collider collider) {
        step(origin, heading, age, cast, clock, collider, 0);
    }

    void step(Vec3 origin, float heading, int age, int cast, int clock, FlightCollider.Collider collider, int posture) {
        rig.aimYaw = heading;
        boolean reset = last == null || origin.distanceToSqr(last) > 64;
        if (reset) {
            rig.resetSolver(origin, heading, age, cast, clock);
            rig.subStep(origin, heading, age, cast, clock, 1f, collider, posture);
        }
        // Preserve the tick boundary before the next three substeps recycle it.
        for (int i = 0; i < PARTS; i++) {
            start.p()[i].set(rig.pose.p()[i]);
            start.r()[i].set(rig.pose.r()[i]);
        }
        if (!reset) {
            float turn = (float) Math.IEEEremainder(heading - yaw, 360);
            for (int i = 1; i <= 3; i++) {
                float f = i / 3f;
                rig.subStep(last.lerp(origin, f), yaw + turn * f, age - 1 + f, cast, clock - (1f - f),
                        SUB_DT, collider, posture);
            }
        }
        last = origin;
        yaw = heading;
        var swap = incoming;
        incoming = outgoing;
        outgoing = swap;
        var delta = new Vector3f();
        for (int i = 0; i < PARTS; i++) {
            delta.set(rig.pose.p()[i]).sub(start.p()[i]);
            float d2 = delta.lengthSquared();
            if (reset || d2 > 25) {
                incoming[i].zero();
                outgoing[i].zero();
                continue;
            }
            var v = outgoing[i].set(incoming[i]).lerp(delta, .72f);
            float max = (float) Math.sqrt(d2) * 1.12f;
            if (v.dot(delta) <= 0)
                v.set(delta).mul(.5f);
            else if (v.lengthSquared() > max * max && max > 1e-6f)
                v.normalize(max);
        }
    }

    Pose sample(float t) {
        float t2 = t * t, t3 = t2 * t;
        float h00 = 2 * t3 - 3 * t2 + 1, h10 = t3 - 2 * t2 + t, h01 = -2 * t3 + 3 * t2, h11 = t3 - t2;
        var p = vectors(PARTS);
        var r = rotations(PARTS);
        for (int i = 0; i < PARTS; i++) {
            Vector3f a = start.p()[i], b = rig.pose.p()[i], va = incoming[i], vb = outgoing[i];
            p[i].set(h00 * a.x + h10 * va.x + h01 * b.x + h11 * vb.x,
                    h00 * a.y + h10 * va.y + h01 * b.y + h11 * vb.y,
                    h00 * a.z + h10 * va.z + h01 * b.z + h11 * vb.z);
            start.r()[i].slerp(rig.pose.r()[i], t, r[i]);
        }
        var tmp = new Vector3f();
        bindHead(p, r, tmp);
        bindTrain(p, r, tmp);
        return new Pose(p, r);
    }
}
