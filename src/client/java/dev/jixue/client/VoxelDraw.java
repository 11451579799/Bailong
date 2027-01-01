package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Vector3f;

/**
 * Zero-allocation primitive-float 3D voxel geometry emitter for Minecraft combat VFX and relic renderers.
 *
 * <p>{@code RenderTypes.lightning()} already disables backface culling, so every additive voxel face
 * is emitted single-pass (4 vertices per quad) rather than double-sided, cutting both vertex submission
 * and fragment overdraw in half while eliminating thousands of per-frame {@code Vec3} allocations.
 */
final class VoxelDraw {
    private VoxelDraw() {
    }

    /** Scaled perpendicular to a unit direction, using Z as reference near vertical. */
    static void perpendicular(float vx, float vy, float vz, float scale, Vector3f out) {
        boolean vertical = Math.abs(vy) > 0.91f;
        float x = vertical ? vy : -vz, y = vertical ? -vx : 0f, z = vertical ? 0f : vx;
        float factor = scale / (float) Math.sqrt(x * x + y * y + z * z);
        out.set(x * factor, y * factor, z * factor);
    }

    static int shadeRgb(int rgb, float factor) {
        int r = Math.clamp(Math.round(((rgb >>> 16) & 0xFF) * factor), 0, 255);
        int g = Math.clamp(Math.round(((rgb >>> 8) & 0xFF) * factor), 0, 255);
        int b = Math.clamp(Math.round((rgb & 0xFF) * factor), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static int shaded(int argb, float factor) {
        return (argb & 0xff000000) | shadeRgb(argb, factor);
    }

    static int packArgb(int rgb, double alpha) {
        int a = (int) Math.round(Math.clamp(alpha, 0.0, 1.0) * 255.0);
        return (rgb & 0xFFFFFF) | (a << 24);
    }

    static void quad(PoseStack.Pose pose, VertexConsumer out,
            float ax, float ay, float az, float bx, float by, float bz,
            float cx, float cy, float cz, float dx, float dy, float dz,
            int startArgb, int endArgb) {
        if (((startArgb | endArgb) >>> 24) == 0)
            return;
        emitQuad(pose, out, POINT.get(), ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, startArgb, endArgb);
    }

    private static void emitQuad(PoseStack.Pose pose, VertexConsumer out, Vector3f point,
            float ax, float ay, float az, float bx, float by, float bz,
            float cx, float cy, float cz, float dx, float dy, float dz, int startArgb, int endArgb) {
        vertex(pose, out, point, ax, ay, az).setColor(startArgb);
        vertex(pose, out, point, bx, by, bz).setColor(startArgb);
        vertex(pose, out, point, cx, cy, cz).setColor(endArgb);
        vertex(pose, out, point, dx, dy, dz).setColor(endArgb);
    }

    // The vanilla pose overload constructs a temporary vector per vertex. Only scalars escape.
    private static final ThreadLocal<Vector3f> POINT = ThreadLocal.withInitial(Vector3f::new);

    private static VertexConsumer vertex(PoseStack.Pose pose, VertexConsumer out, Vector3f point,
            float x, float y, float z) {
        pose.pose().transformPosition(x, y, z, point);
        return out.addVertex(point.x, point.y, point.z);
    }

    static void solidQuad(PoseStack.Pose pose, VertexConsumer out,
            float ax, float ay, float az, float bx, float by, float bz,
            float cx, float cy, float cz, float dx, float dy, float dz,
            int argb) {
        quad(pose, out, ax, ay, az, bx, by, bz, cx, cy, cz, dx, dy, dz, argb, argb);
    }

    /** Axis-aligned 6-face Minecraft directional-shaded 3D voxel cuboid (zero allocations). */
    static void box(PoseStack.Pose pose, VertexConsumer out,
            float cx, float cy, float cz, float hx, float hy, float hz,
            int rgb, double alpha) {
        int aTop = packArgb(rgb, alpha);
        if ((aTop >>> 24) == 0 || hx <= 1e-4f || hy <= 1e-4f || hz <= 1e-4f)
            return;
        int aNS = shaded(aTop, 0.86f);
        int aEW = shaded(aTop, 0.74f);
        int aBot = shaded(aTop, 0.60f);
        float x0 = cx - hx, x1 = cx + hx;
        float y0 = cy - hy, y1 = cy + hy;
        float z0 = cz - hz, z1 = cz + hz;
        solidQuad(pose, out, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, aTop); // +Y
        solidQuad(pose, out, x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0, aBot); // -Y
        solidQuad(pose, out, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, aNS);  // -Z
        solidQuad(pose, out, x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, aNS);  // +Z
        solidQuad(pose, out, x0, y0, z0, x0, y1, z0, x0, y1, z1, x0, y0, z1, aEW);  // -X
        solidQuad(pose, out, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, aEW);  // +X
    }

    /** Oriented 6-face Minecraft directional-shaded 3D voxel prism (zero allocations). */
    static void orientedBox(PoseStack.Pose pose, VertexConsumer out,
            float cx, float cy, float cz,
            float axx, float axy, float axz,
            float ayx, float ayy, float ayz,
            float azx, float azy, float azz,
            float hx, float hy, float hz,
            int rgb, double alpha) {
        int aTop = packArgb(rgb, alpha);
        if ((aTop >>> 24) == 0 || hx <= 1e-4f || hy <= 1e-4f || hz <= 1e-4f)
            return;
        int aSide1 = shaded(aTop, 0.85f);
        int aSide2 = shaded(aTop, 0.72f);
        int aBot = shaded(aTop, 0.60f);
        float vx = axx * hx, vy = axy * hx, vz = axz * hx;
        float ux = ayx * hy, uy = ayy * hy, uz = ayz * hy;
        float wx = azx * hz, wy = azy * hz, wz = azz * hz;
        float c000x = cx - vx - ux - wx, c000y = cy - vy - uy - wy, c000z = cz - vz - uz - wz;
        float c100x = cx + vx - ux - wx, c100y = cy + vy - uy - wy, c100z = cz + vz - uz - wz;
        float c110x = cx + vx + ux - wx, c110y = cy + vy + uy - wy, c110z = cz + vz + uz - wz;
        float c010x = cx - vx + ux - wx, c010y = cy - vy + uy - wy, c010z = cz - vz + uz - wz;
        float c001x = cx - vx - ux + wx, c001y = cy - vy - uy + wy, c001z = cz - vz - uz + wz;
        float c101x = cx + vx - ux + wx, c101y = cy + vy - uy + wy, c101z = cz + vz - uz + wz;
        float c111x = cx + vx + ux + wx, c111y = cy + vy + uy + wy, c111z = cz + vz + uz + wz;
        float c011x = cx - vx + ux + wx, c011y = cy - vy + uy + wy, c011z = cz - vz + uz + wz;
        solidQuad(pose, out, c010x, c010y, c010z, c110x, c110y, c110z, c111x, c111y, c111z, c011x, c011y, c011z, aTop);
        solidQuad(pose, out, c000x, c000y, c000z, c001x, c001y, c001z, c101x, c101y, c101z, c100x, c100y, c100z, aBot);
        solidQuad(pose, out, c000x, c000y, c000z, c100x, c100y, c100z, c110x, c110y, c110z, c010x, c010y, c010z, aSide1);
        solidQuad(pose, out, c001x, c001y, c001z, c011x, c011y, c011z, c111x, c111y, c111z, c101x, c101y, c101z, aSide1);
        solidQuad(pose, out, c000x, c000y, c000z, c010x, c010y, c010z, c011x, c011y, c011z, c001x, c001y, c001z, aSide2);
        solidQuad(pose, out, c100x, c100y, c100z, c101x, c101y, c101z, c111x, c111y, c111z, c110x, c110y, c110z, aSide2);
    }

    /** Spinning End-Crystal / Conduit style 3D voxel cube (zero allocations). */
    static void spinningCube(PoseStack.Pose pose, VertexConsumer out,
            float cx, float cy, float cz, float halfSize, double rotY, double tiltX,
            int rgb, double alpha) {
        float cyr = (float) Math.cos(rotY), syr = (float) Math.sin(rotY);
        float cxr = (float) Math.cos(tiltX), sxr = (float) Math.sin(tiltX);
        orientedBox(pose, out, cx, cy, cz,
                cyr, 0f, -syr,
                syr * sxr, cxr, cyr * sxr,
                syr * cxr, -sxr, cyr * cxr,
                halfSize, halfSize, halfSize, rgb, alpha);
    }

    /** Single-pass 4-sided 3D square voxel bar connecting point a to point b (zero allocations). */
    static void bar(PoseStack.Pose pose, VertexConsumer out,
            float ax, float ay, float az, float bx, float by, float bz,
            float halfThick, int rgb, double alphaStart, double alphaEnd) {
        int s1 = packArgb(rgb, alphaStart), e1 = packArgb(rgb, alphaEnd);
        if (((s1 | e1) >>> 24) == 0 || halfThick <= 1e-4f)
            return;
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        float lenSq = dx * dx + dy * dy + dz * dz;
        if (lenSq < 1e-6f)
            return;
        float invLen = 1f / (float) Math.sqrt(lenSq);
        float vx = dx * invLen, vy = dy * invLen, vz = dz * invLen;
        var point = POINT.get();
        perpendicular(vx, vy, vz, halfThick, point);
        float ux = point.x, uy = point.y, uz = point.z;
        // w = v x u (already length halfThick since v is unit and orthogonal to u)
        float wx = vy * uz - vz * uy;
        float wy = vz * ux - vx * uz;
        float wz = vx * uy - vy * ux;
        int shadow = shadeRgb(rgb, 0.78f);
        int s2 = (s1 & 0xff000000) | shadow, e2 = (e1 & 0xff000000) | shadow;
        float a0x = ax + ux + wx, a0y = ay + uy + wy, a0z = az + uz + wz;
        float a1x = ax - ux + wx, a1y = ay - uy + wy, a1z = az - uz + wz;
        float a2x = ax - ux - wx, a2y = ay - uy - wy, a2z = az - uz - wz;
        float a3x = ax + ux - wx, a3y = ay + uy - wy, a3z = az + uz - wz;
        float b0x = bx + ux + wx, b0y = by + uy + wy, b0z = bz + uz + wz;
        float b1x = bx - ux + wx, b1y = by - uy + wy, b1z = bz - uz + wz;
        float b2x = bx - ux - wx, b2y = by - uy - wy, b2z = bz - uz - wz;
        float b3x = bx + ux - wx, b3y = by + uy - wy, b3z = bz + uz - wz;
        emitQuad(pose, out, point, a0x, a0y, a0z, a1x, a1y, a1z, b1x, b1y, b1z, b0x, b0y, b0z, s1, e1);
        emitQuad(pose, out, point, a1x, a1y, a1z, a2x, a2y, a2z, b2x, b2y, b2z, b1x, b1y, b1z, s2, e2);
        emitQuad(pose, out, point, a2x, a2y, a2z, a3x, a3y, a3z, b3x, b3y, b3z, b2x, b2y, b2z, s1, e1);
        emitQuad(pose, out, point, a3x, a3y, a3z, a0x, a0y, a0z, b0x, b0y, b0z, b3x, b3y, b3z, s2, e2);
    }

    /** Zero-allocation textured packed_ice voxel slab/cube for EclipseIce (cutout-culled, outward normals). */
    static void texturedBox(PoseStack.Pose pose, VertexConsumer out, int packedLight,
            float cx, float cy, float cz, float dx, float dz,
            float width, float h, float leanOffset, int tint, int cap, boolean drawBottom) {
        if (width <= 1e-4f || h <= 1e-4f)
            return;
        float halfW = width * 0.5f;
        float sx = dz * halfW, sz = -dx * halfW;
        float fx = dx * halfW, fz = dz * halfW;
        float upx = dx * leanOffset, upz = dz * leanOffset;
        float ax = cx - sx - fx, az = cz - sz - fz;
        float bx = cx - sx + fx, bz = cz - sz + fz;
        float dcx = cx + sx + fx, dcz = cz + sz + fz;
        float ddx = cx + sx - fx, ddz = cz + sz - fz;
        float cut = leanOffset > 0f ? Math.min(h * 0.23f, width * 0.42f) : 0f;
        float ex = ax + upx, ey = cy + h - cut, ez = az + upz;
        float ffx = bx + upx, ffy = cy + h, ffz = bz + upz;
        float gx = dcx + upx, gy = cy + h, gz = dcz + upz;
        float kx = ddx + upx, ky = cy + h - cut, kz = ddz + upz;
        // The front, rear and cap tilt independently on chipped slabs.
        float front = 1, rear = 1, top = 1, frontY = 0, rearY = 0, slope = 0;
        if (leanOffset != 0) {
            float lean = leanOffset / h, backLean = leanOffset / (h - cut);
            float rise = cut / width;
            front = invHypot(lean);
            rear = invHypot(backLean);
            top = invHypot(rise);
            frontY = -lean * front;
            rearY = backLean * rear;
            slope = -rise * top;
        }
        texFace(pose, out, packedLight, ax, cy, az, bx, cy, bz, ffx, ffy, ffz, ex, ey, ez, tint, cap, -dz, 0f, dx);
        texFace(pose, out, packedLight, bx, cy, bz, dcx, cy, dcz, gx, gy, gz, ffx, ffy, ffz, tint, cap, dx * front, frontY, dz * front);
        texFace(pose, out, packedLight, dcx, cy, dcz, ddx, cy, ddz, kx, ky, kz, gx, gy, gz, tint, cap, dz, 0f, -dx);
        texFace(pose, out, packedLight, ddx, cy, ddz, ax, cy, az, ex, ey, ez, kx, ky, kz, tint, cap, -dx * rear, rearY, -dz * rear);
        texFace(pose, out, packedLight, ex, ey, ez, ffx, ffy, ffz, gx, gy, gz, kx, ky, kz, cap, cap, dx * slope, top, dz * slope);
        if (drawBottom)
            texFace(pose, out, packedLight, ddx, cy, ddz, dcx, cy, dcz, bx, cy, bz, ax, cy, az, tint, tint, 0f, -1f, 0f);
    }

    private static float invHypot(float slope) {
        return 1f / (float) Math.sqrt(1 + slope * slope);
    }

    static void texFace(PoseStack.Pose pose, VertexConsumer out, int light,
            float ax, float ay, float az, float bx, float by, float bz,
            float cx, float cy, float cz, float dx, float dy, float dz,
            int bottom, int top, float nx, float ny, float nz) {
        var point = POINT.get();
        pose.transformNormal(nx, ny, nz, point);
        nx = point.x;
        ny = point.y;
        nz = point.z;
        vertex(pose, out, point, ax, ay, az).setColor(bottom).setUv(0f, 1f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vertex(pose, out, point, bx, by, bz).setColor(bottom).setUv(1f, 1f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vertex(pose, out, point, cx, cy, cz).setColor(top).setUv(1f, 0f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        vertex(pose, out, point, dx, dy, dz).setColor(top).setUv(0f, 0f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
    }
}
