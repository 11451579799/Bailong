package dev.jixue.entity;

import net.minecraft.world.phys.Vec3;

/** Lead prediction and director sampling share the same tick and target identity. */
public final class TargetMotion {
    private Vec3 sample, drift = Vec3.ZERO;
    private int sampleTick, orbitBias, retreatTicks;

    public void invalidate() { sample = null; }
    public boolean sampled(int tick) { return sampleTick == tick; }
    public boolean circling() { return Math.abs(orbitBias) >= 12; }
    public boolean fleeing() { return retreatTicks >= 12; }
    public Vec3 drift() { return drift; }

    public void observe(Vec3 foe, Vec3 radial, boolean changed, int tickCount) {
        int dt = tickCount - sampleTick;
        if (changed || sample == null || dt > 12) {
            drift = Vec3.ZERO;
            orbitBias = retreatTicks = 0;
        } else if (dt < 4) {
            return;
        } else {
            Vec3 v = foe.subtract(sample).horizontal().scale(1.0 / dt);
            if (v.lengthSqr() > .36)
                v = Vec3.ZERO;
            drift = drift.lerp(v, .58);
            Vec3 dir = radial.normalize();
            double cross = dir.x * v.z - dir.z * v.x;
            orbitBias = Math.abs(cross) < .11 ? orbitBias / 2
                    : Math.clamp(orbitBias + (cross > 0 ? dt : -dt), -32, 32);
            retreatTicks = v.dot(dir) > .14 ? Math.min(32, retreatTicks + dt) : retreatTicks / 2;
        }
        sample = foe;
        sampleTick = tickCount;
    }

    public Vec3 lead(double ticks) {
        double horizon = Math.min(circling() ? ticks + 4 : ticks, 14);
        return drift.scale(Math.min(horizon, 3.8 / Math.max(.001, drift.length())));
    }
}
