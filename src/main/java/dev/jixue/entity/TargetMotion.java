package dev.jixue.entity;

import dev.jixue.combat.Battle;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Lead prediction and director sampling share the same tick and target identity. */
public final class TargetMotion {
    static final int HOME_RANGE = 64, TRACK_RANGE = 88;

    // Intersect only X/Z. Preserve the full vertical search and the original candidate order.
    static AABB searchBox(AABB body, Vec3 home) {
        double x0 = Math.max(body.minX - TRACK_RANGE, home.x - HOME_RANGE);
        double x1 = Math.min(body.maxX + TRACK_RANGE, home.x + HOME_RANGE);
        double z0 = Math.max(body.minZ - TRACK_RANGE, home.z - HOME_RANGE);
        double z1 = Math.min(body.maxZ + TRACK_RANGE, home.z + HOME_RANGE);
        return x0 < x1 && z0 < z1
                ? new AABB(x0, body.minY - TRACK_RANGE, z0, x1, body.maxY + TRACK_RANGE, z1) : null;
    }

    private Vec3 sample, drift = Vec3.ZERO;
    private int sampleTick, orbitBias, retreatTicks;
    private double omega, arenaOmega;
    private Vec3 arena, firstHeading;
    private int winding;
    private boolean curved;

    public void invalidate() {
        sample = arena = null;
        drift = Vec3.ZERO;
        orbitBias = retreatTicks = winding = 0;
        omega = arenaOmega = 0;
        curved = false;
    }
    public boolean sampled(int tick) { return sampleTick == tick; }
    public boolean circling() { return Math.abs(orbitBias) >= 12 || onArenaArc(); }
    private boolean onArenaArc() { return arena != null && Math.abs(winding) >= 12; }
    public boolean sustainedOrbit() { return curved && Math.abs(winding) >= 88; }
    public boolean fleeing() { return retreatTicks >= 12; }
    int speed() { return (int) Math.min(200, Math.round(drift.length() * 200)); }
    public Vec3 drift() { return drift; }
    public double angularVelocity() { return onArenaArc() ? arenaOmega : omega; }

    public void observe(Vec3 foe, Vec3 radial, boolean changed, int tickCount) {
        observe(foe, radial, null, changed, tickCount);
    }

    public void observe(Vec3 foe, Vec3 radial, Vec3 center, boolean changed, int tickCount) {
        int dt = tickCount - sampleTick;
        if (changed || sample == null || dt > 12) {
            invalidate();
        } else if (dt < 4) {
            return;
        } else {
            Vec3 v = foe.subtract(sample).horizontal().scale(1.0 / dt);
            if (v.lengthSqr() > .36)
                v = Vec3.ZERO;
            // A moving head can sweep around a stationary player. For a sustained
            // orbit require consistent player travel and a real change of heading.
            Vec3 away = center == null ? radial : foe.subtract(center).horizontal();
            double range = away.horizontalDistance();
            Vec3 out = away.horizontal().normalize();
            double tangent = out.x * v.z - out.z * v.x;
            if (range < 3 || Math.abs(tangent) < .11 || Math.abs(v.dot(out)) > Math.abs(tangent)) {
                winding = 0;
                curved = false;
                arenaOmega = 0;
            } else {
                int hand = tangent > 0 ? 1 : -1;
                if (winding * hand <= 0) {
                    firstHeading = v.normalize();
                    winding = 0;
                    curved = false;
                    arenaOmega = 0;
                }
                winding = hand * Math.min(120, Math.abs(winding) + dt);
                curved |= firstHeading.dot(v.normalize()) < .90;
                arenaOmega = arenaOmega * .42 + tangent / range * .58;
            }
            drift = drift.lerp(v, .58);
            double radius = Math.max(4.0, radial.horizontalDistance());
            Vec3 dir = radial.horizontal().normalize();
            double cross = dir.x * v.z - dir.z * v.x;
            omega = omega * .42 + (cross / radius) * .58;
            orbitBias = Math.abs(cross) < .11 ? orbitBias / 2
                    : Math.clamp(orbitBias + (cross > 0 ? dt : -dt), -32, 32);
            retreatTicks = v.dot(dir) > .14 ? Math.min(32, retreatTicks + dt) : retreatTicks / 2;
        }
        arena = center;
        sample = foe;
        sampleTick = tickCount;
    }

    public Vec3 lead(double ticks) {
        double horizon = Math.min(circling() ? ticks + 4 : ticks, 14);
        return drift.scale(Math.min(horizon, 3.8 / Math.max(.001, drift.length())));
    }

    // Mark the inside of the bend while leaving the outside open. All three
    // impacts stay where they were drawn, even if the target turns back.
    Vec3 hailOffset(Vec3 mark, Vec3 center, boolean trailing) {
        Vec3 out = mark.subtract(onArenaArc() ? arena : center).horizontal().normalize();
        if (!trailing)
            return out.scale(-3.75);
        return new Vec3(out.z, 0, -out.x).scale(Math.copySign(3.75, angularVelocity()));
    }

    /** Rotate a circling target along its orbit and cut slightly inside instead of overshooting the tangent. */
    public Vec3 leadArc(Vec3 foe, Vec3 center, double ticks) {
        return arc(foe, center, ticks + 3, 5.5, .85);
    }

    // Only the announced follow-up gets a full time-of-flight forecast.
    // Aim once, at the point the dash wake will cross if the runner never turns.
    Vec3 intercept(Vec3 foe, int windup) {
        int horizon = windup + Battle.DASH_WAKE;
        // Preserve the normal cutoff. Only extra setup time buys a longer forecast.
        double stretch = Math.max(1, (double) horizon / (Battle.INTERCEPT_WINDUP + Battle.DASH_WAKE));
        return arc(foe, arena, horizon, Math.min(16, 10.5 * stretch), .85 * stretch);
    }

    private Vec3 arc(Vec3 foe, Vec3 center, double horizon, double maxShift, double maxTurn) {
        double speed = angularVelocity();
        if (center == null || !circling() || Math.abs(speed) < .005)
            return foe.add(lead(horizon - 3));
        if (onArenaArc())
            center = arena;
        double rx = foe.x - center.x, rz = foe.z - center.z;
        double dist = Math.hypot(rx, rz);
        if (dist < 3.0)
            return foe.add(lead(horizon - 3));
        double theta = Math.clamp(speed * horizon, -maxTurn, maxTurn);
        double cos = Math.cos(theta), sin = Math.sin(theta);
        double cut = Math.max(.93, 1 - 1.35 / dist);
        double nx = (rx * cos - rz * sin) * cut, nz = (rx * sin + rz * cos) * cut;
        double dx = center.x + nx - foe.x, dz = center.z + nz - foe.z;
        double shift = Math.hypot(dx, dz);
        if (shift > maxShift) {
            double k = maxShift / shift;
            dx *= k;
            dz *= k;
        }
        return new Vec3(foe.x + dx, foe.y, foe.z + dz);
    }
}
