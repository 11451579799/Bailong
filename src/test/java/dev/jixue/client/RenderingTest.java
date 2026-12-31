package dev.jixue.client;

import dev.jixue.combat.Battle;
import dev.jixue.flight.Flight;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RenderingTest {
    @Test
    void hitMeshesCannotEvictNormalLightingOrBurstUpload() {
        assertTrue(DragonRig.Rig.canUpload(true, 3, 0, 7));
        assertTrue(!DragonRig.Rig.canUpload(true, 4, 0, 0));
        assertTrue(DragonRig.Rig.canUpload(false, 5, 1, 0));
        assertTrue(!DragonRig.Rig.canUpload(false, 2, 2, 0));
        assertTrue(!DragonRig.Rig.canUpload(false, 0, 0, 8));
    }

    @Test
    void beamAxesPreserveOrientationAndThickness() {
        var axis = new org.joml.Vector3f();
        VoxelDraw.perpendicular(0, 1, 0, .25f, axis);
        assertTrue(axis.x == .25f && axis.y == 0 && axis.z == 0);
        VoxelDraw.perpendicular(.6f, 0, .8f, 1, axis);
        assertTrue(axis.x == -.8f && axis.y == 0 && axis.z == .6f);
    }

    @Test
    void voxelColorPacking() {
        // VoxelDraw color shading and packing
        assertTrue(VoxelDraw.shadeRgb(0xFFFFFF, 0.5f) == 0x808080);
        assertTrue(VoxelDraw.shadeRgb(0x64C8FF, 1.0f) == 0x64C8FF);
        assertTrue((VoxelDraw.packArgb(0x5EE6F5, 0.0) >>> 24) == 0);
        assertTrue((VoxelDraw.packArgb(0x5EE6F5, 1.0) >>> 24) == 255);
    }

    @Test
    void sectorScanlineParity() {
        // FrostFloor O(R) analytical sector scanline parity (fine 0.25 and coarse 0.50 cells)
        double[] bounds = new double[2];
        for (double invCell : new double[] { 4.0, 2.0 }) {
            for (double[] spec : new double[][] {
                    { 1.5, Battle.FROST_REACH, Math.toRadians(Battle.FROST_EDGE) },
                    { 3.0, 15.0, Battle.SWEEP }
            }) {
                double rIn = spec[0], rOut = spec[1], half = spec[2];
                double cosLim = Math.cos(half);
                double rInS = rIn * invCell, rOutS = rOut * invCell;
                int lim = (int) Math.ceil(rOutS);
                for (int row = -lim; row <= lim; row++) {
                    double z = row + 0.5;
                    boolean hasSpan = FrostFloor.sectorRowBounds(z, rInS, rOutS, half, bounds);
                    for (int col = -lim; col <= lim; col++) {
                        double x = col + 0.5;
                        double d2 = x * x + z * z;
                        boolean brute = d2 >= rInS * rInS && d2 <= rOutS * rOutS && z >= Math.sqrt(d2) * cosLim;
                        boolean fast = hasSpan && Math.abs(x) >= bounds[0] - 1e-6 && Math.abs(x) <= bounds[1] + 1e-6;
                        // Ignore exact floating-point boundary epsilon
                        if (brute != fast) {
                            double angErr = Math.abs(z - Math.sqrt(d2) * cosLim);
                            double rErr = Math.min(Math.abs(Math.sqrt(d2) - rInS), Math.abs(Math.sqrt(d2) - rOutS));
                            assertTrue(angErr < 1e-4 || rErr < 1e-4);
                        }
                    }
                }
            }
        }
    }

    @Test
    void irisShadowParts() {
        // Iris shadow pass keeps the skull, limbs, train, tip and one strip submission.
        assertTrue(!IrisCompat.isShaderPackInUse() && !IrisCompat.isRenderingShadowPass());
        assertTrue(IrisCompat.shouldDrawPartInShadow(Flight.HEAD));
        assertTrue(!IrisCompat.shouldDrawPartInShadow(Flight.PEARL));
        assertTrue(!IrisCompat.shouldDrawPartInShadow(3));
        assertTrue(IrisCompat.shouldDrawPartInShadow(Flight.TRAIN) && IrisCompat.shouldDrawPartInShadow(Flight.TIP));
        for (int i = 0; i < Flight.LINKS; i++)
            assertTrue(IrisCompat.shouldDrawPartInShadow(Flight.segment[i]) == (i == 0));
        for (int i = 7; i < 23; i++)
            assertTrue(IrisCompat.shouldDrawPartInShadow(i));
    }
}
