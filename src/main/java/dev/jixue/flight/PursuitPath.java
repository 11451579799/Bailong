package dev.jixue.flight;

import static dev.jixue.math.Easing.smooth;

import dev.jixue.combat.Battle;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Aim ahead on the current arc instead of chasing a point that can stop under the dragon. */
public final class PursuitPath {
    private PursuitPath() {
    }

    public static final double PATROL_SPEED = .375;
    public static final int STAGGER_RISE_TICKS = 8;
    private static final double WIDTH = 20, DEPTH = 11, RISE = 3.8;
    public static final double ENTRY_ANGLE = Math.atan2(WIDTH, 2 * DEPTH);

    public static final int ENTRY_TICKS = 220;

    // Once blocked inside the ordinary attack envelope, use the opener's
    // wind-up to clear the lip instead of pushing into the wall indefinitely.
    public static boolean closingForDuel(double range, boolean sight, boolean wall) {
        return range > 24 || sight && range > 15 && !wall;
    }

    public static boolean reverseSweep(float heading, float aim) {
        // Keep the ordinary stroke on a head-on approach.
        return Math.IEEEremainder(heading - aim, 360) < -25;
    }

    public static Vec3 riteOffset(int phase, int remaining, double bearing, int hand) {
        double age = Battle.DOME_TICKS - remaining;
        double rise = smooth(age / 85);
        double crown = Math.sin(Math.PI * smooth((age - 65) / 85));
        // Integrate a gradual slowdown into the rain orbit. A sharp rate change
        // here leaves the fan circling a nearly stationary head.
        double rate = phase == 3 ? .049 : .057;
        double time = age - (phase == 3 ? 110 : 130);
        double braking = Math.clamp(time + 20, 0, 40);
        double angle = bearing + hand * (rate * age - (rate - .022) * (braking * braking / 80 + Math.max(0, time - 20)));
        double radius = 18 - 9 * rise + 5 * crown;
        double height = 10 + 31 * rise + 9 * crown;
        if (phase == 3) {
            // Skim the inner court as the chains break, bank out and pull up before the rain.
            double bank = smooth(age / 44);
            double climb = smooth((age - 38) / 82);
            radius = 14 - 5 * bank + 4 * Math.sin(Math.PI * climb);
            height = 12 - 6 * bank + 40 * climb + 5 * crown;
        }
        double rain = smooth((Battle.DOME_RAIN - remaining) / 20.) * smooth(remaining / 20.);
        height += 1.25 * rain * Math.sin((remaining - 30) * Math.PI / 34);
        return new Vec3(radius * Math.cos(angle), height, radius * Math.sin(angle));
    }

    public static Vec3 skyfallOffset(double progress, double bearing, int hand) {
        double angle = bearing + hand * (4.6 * progress);
        double radius = 14 - 12 * smooth(progress);
        return new Vec3(radius * Math.cos(angle), 16 + 32 * smooth(progress * 1.15), radius * Math.sin(angle));
    }

    private static final double LAP_RATE = Math.PI * 2 / 124;

    // Launch, circle the inner faces of all eight towers, bank over the southeast roof and dive.
    // Matched tangents at the joins let the real acceleration controller track a continuous curve.
    public static Vec3 entrance(double tick) {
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

    public static Vec3 patrolOffset(double t, double bearing) {
        double x = WIDTH * Math.sin(t), z = DEPTH * Math.sin(2 * t);
        double c = Math.cos(bearing), s = Math.sin(bearing);
        return new Vec3(c * x - s * z, 28 + RISE * Math.sin(1.5 * t), s * x + c * z);
    }

    // Use arc length so the dragon carries its speed through both lobes of the figure eight.
    private static double patrolRate(double t) {
        double x = WIDTH * Math.cos(t), y = 1.5 * RISE * Math.cos(1.5 * t), z = 2 * DEPTH * Math.cos(2 * t);
        return PATROL_SPEED / Math.sqrt(x * x + y * y + z * z);
    }

    public static double nextPatrolPhase(double t) {
        return t + patrolRate(t + .5 * patrolRate(t));
    }

    public static double coast(Vec3 path, Vec3 velocity, double speed, double radius) {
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

    public static Vec3 brake(Vec3 previous, Vec3 proposed, boolean powered, double inertia) {
        double sq = previous.lengthSqr();
        if (sq < 1e-8)
            return proposed;
        double loss = sq - previous.dot(proposed);
        double speed = Math.sqrt(sq);
        double budget = speed / inertia * (powered ? .074 + .155 * speed : .032 + .080 * speed);
        return loss <= budget ? proposed : previous.lerp(proposed, budget / loss);
    }

    // Along the path, gravity trades height for speed. Lift pays part of the
    // climbing cost and hover control takes over as airspeed goes to zero.
    public static double slopeDrag(double verticalFraction, double speed, double gravity) {
        return gravity * verticalFraction * (verticalFraction < 0 ? 1 : .62) * smooth((speed - .08) / .20);
    }

    // Bound lateral acceleration, giving faster flight a wider turning circle.
    // Rotate the requested horizontal velocity without spending speed on the
    // turn limit. Low-speed pivots and deliberate braking retain full authority.
    public static Vec3 bank(Vec3 previous, Vec3 next, double inertia) {
        double speed = previous.horizontalDistance();
        if (speed < .35 || previous.x * next.x + previous.z * next.z <= 0)
            return next;
        double side = (previous.x * next.z - previous.z * next.x) / speed;
        double limit = (.12 + .14 * (1 - smooth((speed - .35) / .48))) / Math.sqrt(inertia);
        if (Math.abs(side) <= limit)
            return next;
        double across = Math.copySign(limit, side) / speed;
        double along = Math.sqrt(next.horizontalDistanceSqr() - limit * limit) / speed;
        return new Vec3(previous.x * along - previous.z * across, next.y, previous.z * along + previous.x * across);
    }

    public static Vec3 drift(Vec3 velocity) {
        double speed = velocity.horizontalDistance();
        return velocity.horizontal().scale(Math.min(4.0, 7.0 / Math.max(.01, speed)));
    }

    // A fixed point and a ten-block braking radius let the head settle
    // before the opening expires, even after a long pass.
    public static Vec3 arrive(Vec3 offset) {
        return offset.scale(1.8 / Math.max(10, offset.length()));
    }

    // The landing is fixed when balance breaks. Bleed speed before banking
    // towards it, then let gravity and ground friction finish the slide.
    public static Vec3 fallStep(Vec3 velocity, Vec3 remaining, boolean airborne) {
        double height = Math.max(0, -remaining.y);
        double fall = Math.max(-Math.min(height * .45, 2.6), velocity.y - .24);
        Vec3 coast = velocity.horizontal();
        if (!airborne)
            return (coast.lengthSqr() < .0004 ? Vec3.ZERO : coast.scale(.76)).add(0, fall, 0);
        double range = remaining.horizontalDistance();
        Vec3 target = remaining.horizontal();
        if (height > 1.8) {
            // Arrive with a ten-block braking radius, bounded impulse and a
            // shallow glide over the parapet. Never pull back after contact.
            target = arrive(target);
            Vec3 force = target.subtract(coast).scale(.52);
            if (force.lengthSqr() > .39 * .39)
                force = force.normalize().scale(.39);
            Vec3 next = coast.add(force);
            if (next.dot(coast) < 0 && coast.lengthSqr() > .08 * .08)
                next = coast.scale(.24);
            if (range > 6)
                fall = Math.max(fall, -Math.max(.24, (height - 4) * 1.35 / (range - 4)));
            return next.add(0, fall, 0);
        }
        // Low breaks retain the original forward inertia and never reverse.
        target = target.dot(coast) < 0 ? Vec3.ZERO : target.scale(Math.min(.12, 1.85 / Math.max(.01, range)));
        return coast.lerp(target, .095).add(0, fall, 0);
    }

    // Lift the chin before pushing forward. Keep the landing bearing even if
    // the player has moved behind the neck during the opening.
    public static Vec3 pushOff(float heading, int remaining) {
        double t = (STAGGER_RISE_TICKS + 1.0 - remaining) / STAGGER_RISE_TICKS;
        double push = smooth(t);
        return Vec3.directionFromRotation(0, heading).scale(.88 * push).add(0, .16 + .25 * push, 0);
    }

    // Follow the moving arc itself and close the position error over several
    // ticks. Seeking a moving point at full speed causes repeated overshoots.
    public static Vec3 spiralVelocity(Vec3 offset, Vec3 tangent) {
        Vec3 desired = tangent.add(offset.scale(.085));
        return desired.lengthSqr() > 1.62 * 1.62 ? desired.normalize().scale(1.62) : desired;
    }

    // Preserve the push-off tangent while the guidance target changes. Blend
    // requested thrust only, so neither velocity nor the combat clock is reset.
    public static Vec3 leaveGround(Vec3 velocity, Vec3 desired, int age) {
        double speed = velocity.length();
        if (speed < .05 || age >= 10)
            return desired;
        double cruise = Math.min(1.18, Math.max(speed, desired.length()));
        Vec3 ahead = velocity.scale(cruise / speed);
        return ahead.lerp(desired, smooth(age / 10.));
    }

    // End a duel pass side-on, in reach of the last dodging lane. Fix this
    // point once: the recovery must not chase a player who chose to retreat.
    public static Vec3 recoveryLanding(Vec3 p, Vec3 target, int hand, double floor, boolean close) {
        Vec3 out = p.subtract(target).horizontal();
        out = out.lengthSqr() < .01 ? new Vec3(0, 0, 1) : out.normalize();
        double along = close ? 2.5 : 3.8, side = hand * (close ? 1.5 : 2.2);
        return new Vec3(target.x + out.x * along - out.z * side, floor + .62,
                target.z + out.z * along + out.x * side);
    }

    // Slide to a stop beside the player. Leave space for the muzzle in front
    // of the root, and enough room to see which eye is exposed.
    public static Vec3 fallTarget(Vec3 projected, Vec3 foe, float heading, float scale) {
        Vec3 out = projected.subtract(foe).horizontal();
        double distance = out.length();
        double flank = 5.5 * scale;
        if (distance < flank) {
            Vec3 away = distance < .01 ? Vec3.directionFromRotation(0, heading).scale(-1) : out.scale(1 / distance);
            return foe.add(away.scale(flank)).with(Direction.Axis.Y, projected.y);
        }
        double reach = Math.clamp((projected.y - foe.y - 4) * 3, 0, 24);
        if (reach == 0)
            return projected;
        return projected.subtract(out.scale(Math.min(distance - flank, reach) / distance));
    }

    // The diagonal turrets can catch one corner of the dragon even when its
    // centre is over the floor. Try the inner lanes once, before a fall or
    // claw warning. Keep the muzzle beside the player.
    public static Vec3 courtLanding(Vec3 projected, Vec3 center, Vec3 foe, float scale,
            java.util.function.Predicate<Vec3> clear) {
        Vec3 radial = projected.subtract(center).horizontal();
        if (radial.lengthSqr() > 20 * 20)
            return null;
        Vec3 direct = center.add(radial);
        if (radial.lengthSqr() <= 14 * 14 && clear.test(direct))
            return direct;
        Vec3 lane = radial.lengthSqr() < .01 ? new Vec3(0, 0, 7.2) : radial.normalize().scale(7.2);
        Vec3 best = null;
        double shortfall = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            int step = (i % 2 == 0 ? -1 : 1) * ((i + 1) / 2);
            Vec3 spot = center.add(lane.yRot((float) (step * Math.PI / 4)));
            double room = Math.max(0, scale * 5.5 - spot.subtract(foe).horizontalDistance());
            // Increasing angles visit the closest alternatives first. Prefer
            // space for a counterattack even if the next lane is a little farther.
            if (room < shortfall - .001 && clear.test(spot)) {
                if (room == 0)
                    return spot;
                shortfall = room;
                best = spot;
            }
        }
        return best;
    }

    // The second claw lands on the first mark at tick 22. A single arch has
    // zero vertical speed at both contacts and at the crest.
    public static double clawVault(int age) {
        if (age <= 2 || age >= Battle.SECOND_CLAW)
            return 0;
        double s = Math.sin((age - 2) * Math.PI / (Battle.SECOND_CLAW - 2));
        return 10.5 * s * s;
    }

    // Track the slope of the vault and bleed off position error over several
    // ticks. The last approach is still governed by the existing impact clock.
    public static double clawSpeed(int age, double height, double scale) {
        double now = clawVault(age) * scale;
        double slope = clawVault(age + 1) * scale - now;
        double correction = (now - height) / Math.clamp(Battle.SECOND_CLAW - age, 1, 3);
        return Math.clamp(slope + correction, -1.9, 1.9);
    }

    // Correct crosswind progressively during the committed dive. The impact
    // frame itself still has one movement step; never warp through an obstacle.
    public static Vec3 diveStep(Vec3 driven, Vec3 toMark, int remaining, double limit) {
        int steps = Math.max(1, remaining + 1);
        // Spend more of the descent before the final contact. The weights
        // taper over the last four steps. The last step consumes the remainder.
        double guide = .27 + .73 * Math.min(1, 3.0 / steps);
        double weight = Math.min(1, .25 * steps);
        double total = steps >= 4 ? steps - 1.5 : .125 * steps * (steps + 1);
        Vec3 step = driven.lerp(toMark.scale(weight / total), guide);
        return step.lengthSqr() <= limit * limit ? step : step.normalize().scale(limit);
    }

    public static Vec3 lead(Vec3 velocity, Vec3 path) {
        Vec3 v = velocity.horizontal(), p = path.horizontal();
        if (p.lengthSqr() < .01)
            return v;
        Vec3 dir = v.normalize(), target = p.normalize();
        double lateral = Math.clamp(dir.x * target.z - dir.z * target.x, -.65, .65);
        double lead = .42 * lateral;
        return new Vec3(dir.x - lead * dir.z, 0, dir.z + lead * dir.x);
    }

    public static int direction(Vec3 offset, Vec3 velocity, float yaw) {
        Vec3 nose = velocity.horizontalDistanceSqr() > .0064 ? velocity : Vec3.directionFromRotation(0, yaw);
        return offset.x * nose.z - offset.z * nose.x < 0 ? -1 : 1;
    }

    // Move between the eaves and the top of the cloud deck. The low pass still crosses tether height.
    public static double orbitHeight(int phase, boolean ascended, double wave) {
        if (phase == 1)
            return 10 + 6 * wave;
        return (phase == 2 ? 25 : 32) + (ascended ? 2 : 0) + (phase == 2 ? 12 : 16) * wave;
    }

    // Fix the footprint once, independently of the arcing path overhead.
    // A close target gets a visible length of breath and room to sidestep.
    public static Vec3 spellAnchor(Vec3 dragon, Vec3 target, float heading, double ground, boolean breath,
            int phase, boolean ascended) {
        Vec3 out = dragon.subtract(target).horizontal();
        double distance = out.length();
        out = distance < .01 ? Vec3.directionFromRotation(0, heading).scale(-1) : out.scale(1 / distance);
        double radius = breath ? Math.clamp(distance, 12.5, 15) : Math.clamp(distance, 6.5, 9);
        double height = phase == 1 ? 9 : orbitHeight(phase, ascended, 0) - (breath ? 8 : 5);
        return new Vec3(target.x + radius * out.x, ground + height, target.z + radius * out.z);
    }

    // A return aimed across the first lane is initially more than half a turn away.
    // Sweep the thrust around the outside shoulder before the second bite.
    // The fixed return mark stays authoritative even if the player moves.
    public static Vec3 returnBank(Vec3 offset, Vec3 forward, Vec3 outside, int age) {
        int start = Battle.RETURN_LOCK - 2;
        double progress = Math.clamp((age - start) / (double) (Battle.RETURN_BITE - start - 1), 0, 1);
        double angle = Math.PI * progress;
        Vec3 tangent = forward.scale(.70 * Math.cos(angle)).add(outside.scale(.56 * Math.sin(angle)));
        Vec3 desired = offset.scale(.28).add(tangent);
        return desired.lengthSqr() > 1.35 * 1.35 ? desired.normalize().scale(1.35) : desired;
    }

    // Keep banking on the chosen side until the short arc also points that way.
    public static float bankYaw(float heading, float target, int hand) {
        double opposite = Math.IEEEremainder(target - heading, 360) * hand;
        return opposite > 90 ? heading - hand * 90 : target;
    }

    public static final double BITE_HEIGHT = 1.05, BITE_LEAD = 2.5;

    // The muzzle arrives ahead of the pivot. Spend the remaining approach on
    // descent, then level out through the mark. The steering integrator limits thrust.
    public static double biteVelocity(double height, double remaining, double speed) {
        return biteVelocity(height, remaining, speed, BITE_HEIGHT);
    }

    public static double biteVelocity(double height, double remaining, double speed, double targetHeight) {
        double ticks = Math.max(1.8, (remaining - BITE_LEAD) / Math.max(1.35, speed));
        return Math.clamp((targetHeight - height) / ticks, -1.55, .42);
    }

    // Start a sustained descent in time to enter a short-range windup from an overhead spell.
    public static double descentSpeed(double gap, int ticks) {
        return Math.clamp((gap - 2) / Math.max(6, ticks - 4), 0, 1.95);
    }

    // A single pillar or the trough of our own impact must not redefine the flight plane.
    // The scratch array belongs to the dragon. There are only five samples per probe.
    public static float support(double[] heights, float previous) {
        java.util.Arrays.sort(heights);
        float median = (float) (Math.rint(heights[2] * 4) * .25);
        return previous == Float.NEGATIVE_INFINITY ? median : Math.clamp(median, previous - 1f, previous + 2f);
    }

    // Brake downward momentum before it is offered to terrain destruction or vanilla collision.
    public static double vertical(double requested, double clearance, double minimum, boolean contact) {
        double room = clearance - minimum;
        double limit = room < 0 ? Math.min(.85, -room * .44)
                : contact ? -room : -Math.min(room, Math.sqrt(.54 * room));
        return Math.max(limit, requested);
    }

    public static Vec3 ahead(Vec3 p, Vec3 foe, int hand, double radius, double height, boolean low) {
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
