package dev.setsu;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Vector3f;
import java.io.*;

/** Evaluated Jixue.blend. Shared topology and signed, delta-coded XYZ samples. */
final class MaidenIdle {
    static final int TICKS = 160;
    private static final int FRAMES = 408;
    // Eyes at ~9.3 Blender units match the entity's 1.73-block eye height.
    private static final float SCALE = 1.73f / (9.3f * 2600f);
    private static final short[][] samples;
    private static final int[] indices, colors;
    private static final float[] u, v;
    // Low byte in the Blender export. Only eye catchlights receive minimum light.
    private static final int SPARK = 1, FACE = 2, SILVER = 4;
    private static final byte[] surfaces;
    private static final int vertices;

    static {
        try (var in = new DataInputStream(
                new BufferedInputStream(MaidenIdle.class.getResourceAsStream("maiden_idle.bin")))) {
            int format = in.readInt();
            vertices = in.readInt();
            int count = in.readInt();
            if (vertices < 1 || vertices > 65535 || count < 1 || count > 125000 || in.readInt() != FRAMES)
                throw new IOException("Invalid idle dimensions");
            indices = new int[3 * count];
            u = new float[indices.length];
            v = new float[indices.length];
            colors = new int[count];
            surfaces = new byte[count];
            for (int i = 0; i < count; i++) {
                int material = in.readInt();
                colors[i] = 0xff000000 | (material >>> 8);
                surfaces[i] = (byte) material;
                for (int k = i * 3; k < i * 3 + 3; k++) {
                    indices[k] = in.readUnsignedShort();
                    if (indices[k] >= vertices)
                        throw new IOException("Invalid idle vertex");
                    u[k] = in.readUnsignedShort() / 65535f;
                    v[k] = in.readUnsignedShort() / 65535f;
                }
            }
            samples = MotionTrack.idle(in, format, FRAMES, 3 * vertices);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    // Geometry is consumed synchronously inside the deferred draw callback.
    // Each render thread needs only one scratch buffer, even for several maidens.
    private static final ThreadLocal<float[]> positions = ThreadLocal.withInitial(() -> new float[3 * vertices]);
    private static final net.minecraft.resources.Identifier TEXTURE = Setsu.id("textures/entity/maiden_idle.png");

    static void submit(Portrait.Frame state, PoseStack pose, SubmitNodeCollector collector) {
        float frame = Math.clamp(state.frame, 0f, Math.nextDown((float)FRAMES));
        int i = (int)frame;
        float mix = frame-i;
        short[] a = samples[i], b = samples[i==191 || i==FRAMES-1 ? 0 : i+1];
        int idle = (int)state.idle;
        short[] c = samples[idle], d = samples[idle==191 ? 0 : idle+1];
        float t = state.idle-idle, blend = state.blend;
        int light = state.lightCoords, glint = LightCoordsUtil.lightCoordsWithEmission(light, 7);
        collector.submitCustomGeometry(pose, RenderTypes.entityCutoutCull(TEXTURE), (matrix, out) -> {
            float[] p = positions.get();
            for (int j = 0; j < p.length; j++) {
                float poseValue = a[j]+mix*(b[j]-a[j]);
                if (blend<1) {
                    float rest = c[j]+t*(d[j]-c[j]);
                    poseValue = rest+(poseValue-rest)*blend;
                }
                p[j] = poseValue*SCALE;
            }
            int y = vertices, z = 2 * y;
            var normal = new Vector3f();
            for (int f = 0; f < colors.length; f++) {
                int j = 3 * f, x0 = indices[j], x1 = indices[j + 1], x2 = indices[j + 2];
                normal.set(p[x1] - p[x0], p[y + x1] - p[y + x0], p[z + x1] - p[z + x0])
                        .cross(p[x2] - p[x0], p[y + x2] - p[y + x0], p[z + x2] - p[z + x0]);
                if (normal.lengthSquared() < 1e-20f)
                    continue;
                // Keep the lids and face in the same soft light. The small upward
                // fill on cloth and silver leaves the undersides in shadow.
                int surface = surfaces[f];
                float fill = (surface & FACE) != 0 ? .80f : (surface & SILVER) != 0 ? .42f : .57f;
                normal.normalize();
                if ((surface & FACE) != 0)
                    normal.y = Math.max(0, normal.y);
                normal.add(0, fill, .10f).normalize();
                // Minecraft's entity format uses quads. Collapse the second triangle.
                for (int corner = 0; corner < 4; corner++) {
                    int k = j + Math.min(corner, 2), x = indices[k];
                    out.addVertex(matrix, p[x], p[y + x], p[z + x]).setColor(colors[f])
                            .setUv(u[k], v[k]).setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight((surface & SPARK) != 0 ? glint : light).setNormal(matrix, normal.x, normal.y, normal.z);
                }
            }
        });
    }

    private MaidenIdle() {
    }
}
