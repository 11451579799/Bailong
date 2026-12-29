package dev.jixue.flight;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** One short, local pulse. Never displace collision or the server's attack sockets. */
public final class SpineImpact {
    private final float[] profile = new float[Flight.LINKS];
    private final Vector3f axis = new Vector3f();
    private int start, center;

    // Four bits of sequence make consecutive hits in the same direction distinct.
    // Store force in the magnitude of the three signed components.
    public static int pack(int previous, int slot, Vec3 direction, float damage) {
        Vec3 impulse = direction.normalize().scale(Math.min(126, 48 + damage * 7));
        return ((previous + 0x10000000) & 0xf0000000) | slot << 24
                | ((int)Math.round(impulse.x) & 255) << 16
                | ((int)Math.round(impulse.y) & 255) << 8 | ((int)Math.round(impulse.z) & 255);
    }

    void begin(int tick, int event) {
        center = Flight.PART_SPECS[event >>> 24 & 15].link();
        axis.set((byte)(event >> 16), (byte)(event >> 8), (byte)event).mul(.00265f);
        start = tick;
    }

    void apply(Vector3f[] positions, int tick, float partial, float scale) {
        float age = tick - start + partial;
        if (age <= 0 || age >= 14)
            return;
        int lo = Math.max(1, center - 10), hi = Math.min(Flight.LINKS - 1, center + 10);
        for (int i = lo; i <= hi; i++) {
            float d = Math.abs(Flight.arc[i] - Flight.arc[center]);
            float t = age - .66f*d;
            float falloff = Math.max(0, 1 - .042f*d*d);
            profile[i] = t <= 0 || t >= 10 ? 0 : scale * Math.min(1, .25f*i) * falloff * falloff
                    * (float)(Math.sin(Math.PI*t/5) * Math.exp(-.42*t));
        }
        for (int i = 7; i < Flight.PARTS; i++) {
            int ring = Flight.attach[i];
            if (ring >= lo && ring <= hi && i != Flight.HEAD)
                positions[i].fma(profile[ring], axis);
        }
    }
}
