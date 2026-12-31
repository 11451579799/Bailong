package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.entity.FrostSentinel;
import java.io.DataInputStream;
import java.io.IOException;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Blockbench bind-space cubes. The five clips share a pivot hierarchy and a 20 Hz clock. */
final class SentinelModel {
    static final int IDLE = 0, WALK = 1, SWEEP = 2, SLAM = 3, STUN = 4;
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("jixue", "textures/entity/frost_sentinel.png");
    private static final float RAD = (float)(Math.PI / 180);
    static final float[] LENGTH;
    static final Bone ROOT;

    static {
        try (var in = new DataInputStream(SentinelModel.class.getResourceAsStream("/dev/jixue/sentinel.bin"))) {
            LENGTH = floats(in, 5);
            ROOT = read(in);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static float[] floats(DataInputStream in, int count) throws IOException {
        float[] values = new float[count];
        for (int i = 0; i < count; i++) values[i] = in.readFloat();
        return values;
    }

    private static Bone read(DataInputStream in) throws IOException {
        String name = in.readUTF();
        float x = in.readFloat(), y = in.readFloat(), z = in.readFloat();
        Cube[] cubes = new Cube[in.readUnsignedShort()];
        Bone[] children = new Bone[in.readUnsignedByte()];
        for (int i = 0; i < cubes.length; i++)
            cubes[i] = new Cube(in.readBoolean(), floats(in, 6 * 19));
        float[][] tracks = new float[LENGTH.length * 2][];
        for (int i = 0; i < tracks.length; i++)
            tracks[i] = floats(in, 4 * in.readUnsignedByte());
        for (int i = 0; i < children.length; i++) children[i] = read(in);
        return new Bone(name, x, y, z, cubes, tracks, children);
    }

    static float warningAlpha(int beat) {
        if (beat == 0 || beat == FrostSentinel.STUN) return 0;
        return Math.abs(beat) <= CombatMechanics.sentinelAimLock(beat < 0) ? .6F : .23F;
    }

    static int glowColor(int clip, float frame) {
        final int jade = 0xff38ffe0, amber = 0xffff9a1f, fire = 0xffff3b08;
        if (clip == STUN) return 0xff465868;
        if (clip != SLAM) return jade;
        if (frame < 8) return fade(frame / 8, jade, amber);
        if (frame < FrostSentinel.SLAM)
            return fade((frame - 8) / (FrostSentinel.SLAM - 8), amber, fire);
        return fade((frame - FrostSentinel.SLAM) / 8, fire, jade);
    }

    private static int fade(float t, int from, int to) {
        t = Math.clamp(t, 0f, 1f);
        return ARGB.srgbLerp(t * t * (3 - 2 * t), from, to);
    }

    record Cube(boolean glow, float[] faces) {
        void draw(PoseStack.Pose pose, VertexConsumer out, int light, int tint, int overlay) {
            for (int i = 0; i < faces.length; i += 19) {
                for (int j = 0; j < 4; j++) {
                    int p = i + 7 + j * 3;
                    out.addVertex(pose, faces[p], faces[p+1], faces[p+2]).setColor(tint)
                            .setUv(faces[i + (j == 0 || j == 3 ? 3 : 5)], faces[i + (j < 2 ? 6 : 4)])
                            .setOverlay(overlay).setLight(light)
                            .setNormal(pose, faces[i], faces[i+1], faces[i+2]);
                }
            }
        }
    }

    record Bone(String name, float x, float y, float z, Cube[] cubes, float[][] tracks, Bone[] children) {
        void transform(PoseStack stack, JixueRenderers.SentinelState s, Vector3f rot, Vector3f offset) {
            rot.zero();
            offset.zero();
            if (s.clip == IDLE) {
                sample(IDLE, s.time % LENGTH[IDLE], 1 - s.stride, rot, offset);
                sample(WALK, s.step % LENGTH[WALK], s.stride, rot, offset);
            } else {
                sample(s.clip, s.frame, 1, rot, offset);
            }
            if (s.clip == STUN && name.equals("core"))
                offset.x += .13F * (float)Math.sin(s.frame * 2.5);
            stack.translate(x + offset.x, y + offset.y, z + offset.z);
            stack.rotate(new Quaternionf().rotationZYX(rot.z * RAD, rot.y * RAD, rot.x * RAD));
            stack.translate(-x, -y, -z);
        }

        private void sample(int clip, float frame, float weight, Vector3f rot, Vector3f offset) {
            if (weight == 0) return;
            add(tracks[2 * clip], frame, weight, rot);
            add(tracks[2 * clip + 1], frame, weight, offset);
        }

        private static void add(float[] keys, float t, float weight, Vector3f v) {
            if (keys.length == 0) return;
            int i = 0;
            while (i + 4 < keys.length && keys[i + 4] <= t) i += 4;
            float f = i + 4 < keys.length ? (t - keys[i]) / (keys[i + 4] - keys[i]) : 0;
            if (f > 0) v.add(keys[i+5] * f * weight, keys[i+6] * f * weight, keys[i+7] * f * weight);
            weight *= 1 - f;
            v.add(keys[i+1] * weight, keys[i+2] * weight, keys[i+3] * weight);
        }

        void draw(PoseStack stack, VertexConsumer out, JixueRenderers.SentinelState s,
                  Vector3f rot, Vector3f offset, boolean emissive, int tint) {
            stack.pushPose();
            transform(stack, s, rot, offset);
            for (Cube cube : cubes) {
                // The additive eyes pass needs an opaque depth surface underneath.
                if (!emissive) cube.draw(stack.last(), out, s.lightCoords, cube.glow ? tint : -1,
                        hurtOverlay(s.hurt, cube.glow));
                else if (cube.glow) cube.draw(stack.last(), out, LightCoordsUtil.FULL_BRIGHT, tint, OverlayTexture.NO_OVERLAY);
            }
            for (Bone child : children) child.draw(stack, out, s, rot, offset, emissive, tint);
            stack.popPose();
        }
    }

    static int hurtOverlay(boolean hurt, boolean glow) {
        return hurt && !glow ? OverlayTexture.pack(0F, true) : OverlayTexture.NO_OVERLAY;
    }

    static void submit(PoseStack pose, SubmitNodeCollector collector, JixueRenderers.SentinelState s) {
        collector.submitCustomGeometry(pose, RenderTypes.entityCutoutCull(ATLAS), (m, out) -> draw(m, out, s, false));
        if (s.clip != STUN && !IrisCompat.isRenderingShadowPass())
            collector.submitCustomGeometry(pose, RenderTypes.eyes(ATLAS), (m, out) -> draw(m, out, s, true));
    }

    private static void draw(PoseStack.Pose base, VertexConsumer out, JixueRenderers.SentinelState s, boolean emissive) {
        PoseStack stack = new PoseStack();
        stack.last().set(base);
        stack.scale(.0625f, .0625f, .0625f);
        int tint = emissive || s.clip == STUN ? glowColor(s.clip, s.frame) : 0xff000000;
        ROOT.draw(stack, out, s, new Vector3f(), new Vector3f(), emissive, tint);
    }
}
