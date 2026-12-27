package dev.jixue;

import net.minecraft.world.phys.Vec3;

/** Aim ahead on the current arc instead of chasing a point that can stop under the dragon. */
final class PursuitPath {
    private PursuitPath() {
    }

    static final double PATROL_SPEED = .375;
    private static final double WIDTH = 20, DEPTH = 11, RISE = 3.8;
    static final double ENTRY_ANGLE = Math.atan2(WIDTH, 2 * DEPTH);

    static final int ENTRY_TICKS = 220;
    static final int BREAK_FREE_TICKS = 60, ASCENT_TICKS = 72;

    // Relative to the altar (or the quarry's position at the start of a field encounter).
    // Both paths hold a readable silhouette before the roar at 24 ticks remaining.
    static Vec3 riteOffset(int phase, int remaining, double bearing, int hand) {
        boolean ascent = phase == 3;
        double gather = ease(((ascent ? ASCENT_TICKS : BREAK_FREE_TICKS) - remaining) / (ascent ? 38. : 27.));
        double release = ease((26 - remaining) / 24.);
        double angle = bearing + hand * ((ascent ? 1.65 : .92) * gather + .92 * release);
        double radius = 16 - (ascent ? 7 : 5) * gather + 5 * release;
        double height = ascent ? 16 + 13 * gather - 11 * release : 16 - 11 * gather + 14 * release;
        return new Vec3(radius * Math.cos(angle), height, radius * Math.sin(angle));
    }

    private static double ease(double u) {
        u = Math.clamp(u, 0., 1.);
        return u * u * (3 - 2 * u);
    }
    private static final double LAP_RATE = Math.PI * 2 / 124;

    // Launch, circle the inner faces of all eight towers, bank over the southeast roof and dive.
    // Matched tangents at the joins let the real acceleration controller track a continuous curve.
    static Vec3 entrance(double tick) {
        if (tick < 36)
            return curve(new Vec3(0, 48, 0), new Vec3(14, 47, -5),
                    new Vec3(27, 37, -8), new Vec3(27, 34, 8), Math.clamp(tick / 36, 0, 1));
        if (tick < 160) {
            double a = LAP_RATE * (tick - 36);
            return new Vec3(27 * Math.cos(a), 34 - 8 * Math.sin(a * .5) - 1.8 * Math.sin(2*a),
                    27 * Math.sin(a) + 8 * Math.pow(Math.cos(.5*a), 8));
        }
        if (tick < 194)
            return curve(new Vec3(27, 34, 8), new Vec3(27, 34, 23.5),
                    new Vec3(24, 31, 30), new Vec3(17, 30, 29), (tick - 160) / 34);
        return curve(new Vec3(17, 30, 29), new Vec3(11.65, 29.24, 28.24),
                new Vec3(-3, 7, 13), new Vec3(-8, 10, -2), Math.clamp((tick - 194) / 26, 0, 1));
    }

    private static Vec3 curve(Vec3 a, Vec3 b, Vec3 c, Vec3 d, double t) {
        double u = 1 - t;
        return a.scale(u*u*u).add(b.scale(3*u*u*t)).add(c.scale(3*u*t*t)).add(d.scale(t*t*t));
    }

    static Vec3 patrolOffset(double t, double bearing) {
        double x = WIDTH * Math.sin(t), z = DEPTH * Math.sin(2 * t);
        double c = Math.cos(bearing), s = Math.sin(bearing);
        return new Vec3(c * x - s * z, 28 + RISE * Math.sin(1.5 * t), s * x + c * z);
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
        return brake(previous, proposed, powered, 1);
    }

    static Vec3 brake(Vec3 previous, Vec3 proposed, boolean powered, double inertia) {
        double sq = previous.lengthSqr();
        if (sq < 1e-8)
            return proposed;
        double loss = sq - previous.dot(proposed);
        double speed = Math.sqrt(sq);
        double budget = speed / inertia * (powered ? .074 + .155 * speed : .032 + .080 * speed);
        return loss <= budget ? proposed : previous.lerp(proposed, budget / loss);
    }

    static Vec3 drift(Vec3 velocity) {
        double speed = velocity.horizontalDistance();
        return velocity.horizontal().scale(Math.min(4.0, 7.0 / Math.max(.01, speed)));
    }

    // A high break has time to bank inwards. Let a low pass slide along its existing course.
    static Vec3 fallTarget(Vec3 projected, Vec3 foe) {
        Vec3 toward = foe.subtract(projected).horizontal();
        double distance = toward.length();
        double reach = Math.clamp((projected.y - foe.y - 5) * .7, 0, 16);
        if (distance <= 7 || reach == 0)
            return projected;
        return projected.add(toward.scale(Math.min(distance - 7, reach) / distance));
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

    // Move between the eaves and the top of the cloud deck. The low pass still crosses tether height.
    static double orbitHeight(int phase, boolean ascended, double wave) {
        return 21 + 2 * (phase - 1) + (ascended ? 2 : 0) + 5 * wave;
    }

    // Start a sustained descent in time to enter a short-range windup from an overhead spell.
    static double descentSpeed(double gap, int ticks) {
        return Math.clamp((gap - 2) / Math.max(6, ticks - 4), 0, 1.95);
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
