package dev.jixue.flight;

import dev.jixue.math.Easing;
import java.nio.ByteBuffer;
import java.util.Base64;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A frame owns its transforms and optional silk tail, independent of the solver's reusable buffers. */
public final class RenderPose {
    private static final int STRIDE = 7;
    private static final int BONE_FLOATS = Flight.PARTS * STRIDE;
    private static final int BONE_BYTES = BONE_FLOATS * Float.BYTES;
    private final float[] data;
    private final float scale;

    public boolean hasSilk() {
        return data.length > BONE_FLOATS;
    }

    public Vector3f bend(int part, Vector3f point) {
        if (hasSilk() && part >= 3 && part <= 6)
            bend(part, SilkFlow.weight(part, point), point);
        return point;
    }

    public void bend(int part, float node, Vector3f point) {
        SilkFlow.deform(data, BONE_FLOATS, part, node, point);
    }

    RenderPose(Flight.Pose source) {
        this(source, false);
    }

    RenderPose(Flight.Pose source, float[] from, float[] to, float t) {
        this(source, true);
        for (int i = 0; i < SilkFlow.SIZE; i++)
            data[BONE_FLOATS + i] = from[i] + (to[i] - from[i]) * t;
    }

    private RenderPose(Flight.Pose source, boolean withSilk) {
        this(source.scale(), withSilk);
        for (int i = 0, k = 0; i < Flight.PARTS; i++, k += STRIDE) {
            Vector3f p = source.p()[i];
            Quaternionf r = source.r()[i];
            data[k] = p.x;
            data[k + 1] = p.y;
            data[k + 2] = p.z;
            data[k + 3] = r.x;
            data[k + 4] = r.y;
            data[k + 5] = r.z;
            data[k + 6] = r.w;
        }
    }

    private RenderPose(float scale, boolean withSilk) {
        data = new float[BONE_FLOATS + (withSilk ? SilkFlow.SIZE : 0)];
        this.scale = scale;
    }

    // Corpse persistence includes only bone transforms. Silk is a client-only effect.
    public String encode() {
        var bytes = ByteBuffer.allocate(BONE_BYTES);
        bytes.asFloatBuffer().put(data, 0, BONE_FLOATS);
        return Base64.getEncoder().encodeToString(bytes.array());
    }

    public static RenderPose decode(String encoded, float scale) {
        if (encoded.length() != 4 * ((BONE_BYTES + 2) / 3))
            return null;
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException badData) {
            return null;
        }
        if (bytes.length != BONE_BYTES)
            return null;
        var result = new RenderPose(scale, false);
        ByteBuffer.wrap(bytes).asFloatBuffer().get(result.data);
        for (int i = 0; i < result.data.length; i += STRIDE) {
            float norm = 0;
            for (int j = 0; j < STRIDE; j++) {
                float value = result.data[i + j];
                if (!Float.isFinite(value) || Math.abs(value) > 256)
                    return null;
                if (j >= 3)
                    norm += value * value;
            }
            if (Math.abs(norm - 1f) > .01f)
                return null;
        }
        return result;
    }

    public RenderPose relativeTo(Vec3 offset) {
        RenderPose shifted = new RenderPose(scale, hasSilk());
        System.arraycopy(data, 0, shifted.data, 0, data.length);
        for (int k = 0; k < BONE_FLOATS; k += STRIDE) {
            shifted.data[k] -= (float) offset.x;
            shifted.data[k + 1] -= (float) offset.y;
            shifted.data[k + 2] -= (float) offset.z;
        }
        return shifted;
    }

    // Only the extracted client frame is touched. Rotate all skull children
    // around the same socket, then taper the transform along the front rings.
    public void react(float kick, float arch) {
        Vector3f pivot = Flight.joint(this, Flight.HEAD, Flight.HEAD);
        Vector3f forward = Flight.skullForward(this), up = Flight.skullUp(this);
        Vector3f axis = forward.cross(up, new Vector3f()).normalize();
        Quaternionf turn = new Quaternionf(), rot = new Quaternionf();
        Vector3f point = new Vector3f();
        for (int i = 0, k = 0; i < Flight.PARTS; i++, k += STRIDE) {
            int ring = i <= 6 || i == Flight.HEAD ? 0 : Flight.attach[i];
            if (ring >= 34)
                continue;
            float weight = (float) Easing.smooth(1 - ring / 14.);
            float archWeight = (float) Math.sin(Math.PI * ring / 34.);
            float hit = kick * weight;
            turn.rotationAxis(hit * .19f, axis).rotateY(.095f * hit);
            point.set(x(i), y(i), z(i)).sub(pivot).rotate(turn).add(pivot)
                    .fma(.53f * hit * scale, up).fma(-.61f * hit * scale, forward);
            data[k] = point.x;
            data[k + 1] = point.y + archWeight * archWeight * arch * scale;
            data[k + 2] = point.z;
            rotation(i, rot).premul(turn);
            data[k + 3] = rot.x;
            data[k + 4] = rot.y;
            data[k + 5] = rot.z;
            data[k + 6] = rot.w;
        }
    }

    public RenderPose settle(RenderPose rest, float t) {
        if (t <= 0) return this;
        if (t >= 1) return rest;
        RenderPose blend = new RenderPose(scale, false);
        Quaternionf a = new Quaternionf(), b = new Quaternionf();
        for (int i = 0, k = 0; i < Flight.PARTS; i++, k += STRIDE) {
            for (int j = k; j < k + 3; j++)
                blend.data[j] = data[j] + (rest.data[j] - data[j]) * t;
            rotation(i, a).slerp(rest.rotation(i, b), t);
            blend.data[k + 3] = a.x;
            blend.data[k + 4] = a.y;
            blend.data[k + 5] = a.z;
            blend.data[k + 6] = a.w;
        }
        return blend;
    }

    public float scale() { return scale; }
    public float meshScale(int part) { return Flight.meshScale(scale, part); }
    public float x(int part) { return data[part * STRIDE]; }
    public float y(int part) { return data[part * STRIDE + 1]; }
    public float z(int part) { return data[part * STRIDE + 2]; }

    public Quaternionf rotation(int part, Quaternionf out) {
        int k = part * STRIDE + 3;
        return out.set(data[k], data[k + 1], data[k + 2], data[k + 3]);
    }

    public Quaternionf rotation(int part) { return rotation(part, new Quaternionf()); }
    Vector3f position(int part) { return new Vector3f(x(part), y(part), z(part)); }

    // Only the camera that is actually inside a coil needs room.
    // Do not mutate the shared pose or rebuild one vector per mesh.
    public void clearView(float[] weights, double eyeX, double eyeY, double eyeZ, boolean riding) {
        var point = new Vector3f();
        var rot = new Quaternionf();
        for (int link = 0; link < Flight.LINKS; link++) {
            int part = Flight.segment[link];
            point.set(Flight.localPivot[part]).rotate(rotation(part, rot)).mul(meshScale(part))
                    .add(x(part), y(part), z(part));
            double dx = point.x - eyeX, dy = point.y - eyeY, dz = point.z - eyeZ;
            double r = Flight.WORLD_RAD[link] * scale + (riding ? .25 : link <= 5 ? .45 : 1.45);
            double d2 = dx * dx + dy * dy + dz * dz;
            double blend = riding ? 1.1 : 1.5;
            weights[link] = d2 >= (r + blend) * (r + blend) ? 1
                    : (float) Easing.smooth((Math.sqrt(d2) - r) / blend);
        }
    }
}
