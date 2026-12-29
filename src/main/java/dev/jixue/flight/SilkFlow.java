package dev.jixue.flight;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Four head ornaments. Node zero is sewn to the skull, four follow at 60 Hz.
 * Coordinates stay in the part's bind frame, shared by mesh and FX anchors. */
public final class SilkFlow {
    static final int NODES = 5, SIZE = 4 * NODES * 3;
    private static final Vector3f[] axes = new Vector3f[4];
    private static final float[] factors = new float[4];
    private final float[] offsets = new float[SIZE], velocities = new float[SIZE];
    private final Vector3f lag = new Vector3f(), tip = new Vector3f();

    static {
        for (int part = 3; part <= 6; part++) {
            Vector3fc root = Flight.pivotRef(part);
            Vector3f[] points = part < 5 ? Flight.LOCKS[part - 3] : Flight.WHISKERS[part - 5];
            Vector3f far = points[0];
            for (Vector3f point : points)
                if (point.distanceSquared(root) > far.distanceSquared(root))
                    far = point;
            axes[part - 3] = new Vector3f(far).sub(root).normalize();
            // The final whisker landmark is about four fifths down the curve.
            factors[part - 3] = (part < 5 ? 4f : 3.2f) / far.distance(root);
        }
    }

    public static float weight(int part, Vector3fc local) {
        return Math.min(NODES - 1, local.distance(Flight.pivotRef(part)) * factors[part - 3]);
    }

    static void deform(float[] shape, int offset, int part, float node, Vector3f point) {
        int lo = Math.min((int)node, NODES - 2);
        int k = offset + ((part - 3) * NODES + lo) * 3;
        float t = node - lo;
        point.add(shape[k] + (shape[k+3] - shape[k]) * t,
                shape[k+1] + (shape[k+4] - shape[k+1]) * t,
                shape[k+2] + (shape[k+5] - shape[k+2]) * t);
    }

    void advance(Quaternionf[] previous, Quaternionf[] current, Vector3fc acceleration, Vector3fc speed) {
        for (int part = 3; part <= 6; part++) {
            Vector3f axis = axes[part - 3];
            // Rotation lag plus the negative acceleration of the moving socket.
            tip.set(axis).rotate(previous[part]);
            current[part].transformInverse(tip);
            tip.sub(axis);
            current[part].transformInverse(lag.set(acceleration).mul(-1.85f).fma(-.16f, speed));
            lag.fma(part < 5 ? 6f : 10f, tip);
            lag.fma(-lag.dot(axis), axis);
            float limit = part < 5 ? .32f : .62f;
            if (lag.lengthSquared() > limit * limit)
                lag.normalize(limit);
            int base = (part - 3) * NODES * 3;
            // Tail-to-root traversal samples the previous substep at every node.
            for (int j = NODES - 1; j > 0; j--) {
                float gain = .14f + .08f * j;
                int k = base + j * 3;
                follow(k, lag.x * gain);
                follow(k + 1, lag.y * gain);
                follow(k + 2, lag.z * gain);
            }
        }
    }

    private void follow(int k, float drive) {
        float target = .78f * offsets[k - 3] + drive;
        velocities[k] = .57f * velocities[k] + .155f * (target - offsets[k]);
        offsets[k] += velocities[k];
    }

    void snapshot(float[] dest) {
        System.arraycopy(offsets, 0, dest, 0, SIZE);
    }
}
