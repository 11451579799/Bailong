package dev.jixue;

import net.minecraft.world.phys.Vec3;

/** Aim ahead on the current arc instead of chasing a point that can stop under the dragon. */
final class PursuitPath {
    private PursuitPath() {
    }

    static final double PATROL_SPEED = .375;
    private static final double WIDTH = 20, DEPTH = 11, RISE = 3.8;
    static final double ENTRY_ANGLE = Math.atan2(WIDTH, 2 * DEPTH);

    static Vec3 patrolOffset(double t, double bearing) {
        double x = WIDTH * Math.sin(t), z = DEPTH * Math.sin(2 * t);
        double c = Math.cos(bearing), s = Math.sin(bearing);
        return new Vec3(c * x - s * z, 21 + RISE * Math.sin(1.5 * t), s * x + c * z);
    }

    // Use arc length so the dragon carries its speed through both lobes of the figure eight.
    private static double patrolRate(double t) {
        double x = WIDTH * Math.cos(t), y = 1.5 * RISE * Math.cos(1.5 * t), z = 2 * DEPTH * Math.cos(2 * t);
        return PATROL_SPEED / Math.sqrt(x * x + y * y + z * z);
    }

    static double nextPatrolPhase(double t) {
        return t + patrolRate(t + .5 * patrolRate(t));
    }

    static double coast(Vec3 path, Vec3 velocity, double speed, double radius) {
        double v = velocity.length(), distance = path.length();
        if (v <= speed || distance <= radius)
            return speed;
        double alignment = Math.clamp((path.dot(velocity) / (distance * v) - .42) / .48, 0, 1);
        double space = Math.clamp((distance - radius) / Math.max(1, 4 * v), 0, 1);
        // Blend the requested deceleration only. Never accelerate above entry speed.
        return speed + .76 * (v - speed) * alignment * space;
    }

    // Limit the combined effect of braking thrust and drag along the old course.
    // Interpolate the entire impulse so a reversal cannot turn lost speed into sideways speed.
    static Vec3 brake(Vec3 previous, Vec3 proposed, boolean powered) {
        double sq = previous.lengthSqr();
        if (sq < 1e-8)
            return proposed;
        double loss = sq - previous.dot(proposed);
        double speed = Math.sqrt(sq);
        double budget = speed * (powered ? .074 + .155 * speed : .032 + .080 * speed);
        return loss <= budget ? proposed : previous.lerp(proposed, budget / loss);
    }

    static Vec3 drift(Vec3 velocity) {
        double speed = velocity.horizontalDistance();
        return velocity.horizontal().scale(Math.min(4.0, 7.0 / Math.max(.01, speed)));
    }

    static Vec3 lead(Vec3 velocity, Vec3 path) {
        Vec3 v = velocity.horizontal(), p = path.horizontal();
        if (p.lengthSqr() < .01)
            return v;
        Vec3 dir = v.normalize(), target = p.normalize();
        double lateral = Math.clamp(dir.x * target.z - dir.z * target.x, -.65, .65);
        double lead = .42 * lateral;
        return new Vec3(dir.x - lead * dir.z, 0, dir.z + lead * dir.x);
    }

    static int direction(Vec3 offset, Vec3 velocity, float yaw) {
        Vec3 nose = velocity.horizontalDistanceSqr() > .0064 ? velocity : Vec3.directionFromRotation(0, yaw);
        return offset.x * nose.z - offset.z * nose.x < 0 ? -1 : 1;
    }

    static Vec3 ahead(Vec3 p, Vec3 foe, int hand, double radius, double height, boolean low) {
        Vec3 out = p.subtract(foe).horizontal();
        double distance = out.length();
        out = distance < .01 ? new Vec3(0, 0, 1) : out.scale(1 / distance);
        // Radial error draws a spiral in from long range. At the desired
        // radius there is still a full tangent, even for a stationary player.
        double lead = low ? 1.7 : 4.3;
        double radial = Math.clamp((radius - distance) * .92, -12.0, lead * .83);
        return new Vec3(p.x + radial * out.x - hand * lead * out.z, foe.y + height,
                p.z + radial * out.z + hand * lead * out.x);
    }
}
