package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.List;
import dev.jixue.combat.Battle;
import dev.jixue.flight.Flight;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RenderingTest {
    @Test
    void beamClosesAtBothEnds() {
        var points = new ArrayList<Vec3>();
        var out = (VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("addVertex"))
                        points.add(new Vec3((float) args[0], (float) args[1], (float) args[2]));
                    return proxy;
                });
        for (boolean lean : new boolean[]{false, true}) {
            var cue = new FrostArt.Cue(new FrostArt.FrameContext(37, 0, 0, 0, Vec3.ZERO, 0, lean, 0, false), null,
                    new FrostArt.CastContext(Battle.Move.THUNDER, 0, 1, Vec3.ZERO, List.of(), null),
                    new FrostArt.CombatContext(3, 0, 0, false, 0, true, false, false), null, null);
            var mesh = new FrostGeometry(cue, new PoseStack().last(), out) {};
            for (Vec3 end : List.of(new Vec3(0, 6, 0), new Vec3(-3, 2, 4))) {
                points.clear();
                mesh.beaconBeam(Vec3.ZERO, end, .28, 0xabcdef, 1);
                for (int i = 0; i < (lean ? 16 : 32); i += 16) {
                    assertTrue(points.get(i).equals(points.get(i + 13)));
                    assertTrue(points.get(i + 3).equals(points.get(i + 14)));
                    assertTrue(points.get(i).distanceTo(points.get(i + 1)) > .1);
                }
            }
        }
    }

    @Test
    void waveQuadsMatchShelterAtBothResolutions() {
        for (int scale : new int[] {2, 4}) {
            int bound = 18 * scale;
            for (int cut = 0; cut <= 7; cut++) {
                for (double radius : new double[] {.8, 3.1, Battle.wave(19.99)}) {
                    double inner = Math.max(0, radius - .94), outer = radius + .94;
                    int[][] pixels = new int[2 * bound][2 * bound];
                    var out = (VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                            VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class},
                            new java.lang.reflect.InvocationHandler() {
                                int vertex, left, row;
                                public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                                    if (method.getName().equals("addVertex")) {
                                        int x = bound + Math.round((float) args[1] * scale);
                                        switch (vertex++ % 4) {
                                            case 0 -> {
                                                left = x;
                                                row = bound + Math.round((float) args[3] * scale);
                                            }
                                            case 2 -> {
                                                for (int i = left; i < x; i++)
                                                    pixels[row][i]++;
                                            }
                                        }
                                    }
                                    return proxy;
                                }
                            });
                    var floor = new FrostFloor(null, out, Vec3.ZERO, 1, scale == 2);
                    floor.shelter(cut);
                    floor.band(inner, outer, 0xffffff, 1);
                    for (int row = -bound; row < bound; row++)
                        for (int col = -bound; col < bound; col++) {
                            double x = (col + .5) / scale, z = (row + .5) / scale, d = x*x + z*z;
                            boolean hit = d >= inner * inner && d < outer * outer && !Battle.shelter(cut, x, z);
                            assertTrue(pixels[row + bound][col + bound] == (hit ? 1 : 0));
                        }
                }
            }
        }
    }

    @Test
    void rigidQuadsKeepVertexOrderAndFaceAttributes() {
        var a = new Vector3f(.3f, -.5f, .1f);
        var b = new Vector3f(.3f, .7f, .1f);
        var c = new Vector3f(.8f, .7f, .6f);
        var d = new Vector3f(.8f, -.5f, .6f);
        long uv0 = UVPair.pack(.125f, .25f), uv1 = UVPair.pack(.125f, .5f);
        long uv2 = UVPair.pack(.75f, .5f), uv3 = UVPair.pack(.75f, .25f);
        var plain = new BakedQuad.MaterialInfo(null, null, null, null, null, -1, null, 0, true);
        var glow = new BakedQuad.MaterialInfo(null, null, null, null, null, -1, null, 12, true);
        var quads = new BakedQuad[] {
                new BakedQuad(a, b, c, d, uv0, uv1, uv2, uv3, Direction.EAST, plain),
                new BakedQuad(d, c, b, a, uv2, uv3, uv0, uv1, Direction.WEST, glow)
        };
        // Reversed winding shares all positions, but none of the UVs or lighting.
        var transform = new org.joml.Matrix4f().rotateY(.7f);
        var mesh = DragonRig.SilkMesh.bake(5, quads, transform);
        assertEquals(4 * 4, mesh.bind().length);
        for (int j = 0; j < 8; ++j) {
            int offset = mesh.corners()[j];
            var v = transform.transformPosition(quads[j / 4].position(j % 4), new Vector3f()).mul(Flight.ITEM_SCALE);
            assertEquals(v, new Vector3f(mesh.bind()[offset], mesh.bind()[offset+1], mesh.bind()[offset+2]));
            assertEquals(dev.jixue.flight.SilkFlow.weight(5, v), mesh.bind()[offset+3]);
        }
        var pose = new PoseStack.Pose();
        pose.rotate(new org.joml.Quaternionf().rotationXYZ(.2f, -.4f, .7f));
        pose.scale(.3f, .7f, 1.2f);
        var instance = new QuadInstance();
        instance.setColor(0x7941aec3);
        instance.setOverlayCoords(17);
        instance.setLightCoords(0x300020);
        var actual = new ArrayList<List<Object>>();
        var out = (VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(
                VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                    if (method.getName().equals("addVertex"))
                        actual.add(List.of(args));
                    return proxy;
                });
        var stream = new DragonVertices();
        stream.begin(out, false);
        new DragonRig.PartQuads(-1, quads, null).emit(pose, stream, instance, null, new DragonRig.RigidBatch(), 0);
        stream.end();
        assertEquals(8, actual.size());
        int index = 0;
        for (var q : quads) {
            var normal = pose.transformNormal(q.direction().getUnitVec3f(), new Vector3f());
            int light = instance.getLightCoordsWithEmission(0, q.materialInfo().lightEmission());
            for (int j = 0; j < 4; j++) {
                var v = pose.pose().transformPosition(q.position(j), new Vector3f());
                long uv = q.packedUV(j);
                assertEquals(List.of(v.x, v.y, v.z, instance.getColor(), UVPair.unpackU(uv), UVPair.unpackV(uv),
                        instance.overlayCoords(), light, normal.x, normal.y, normal.z), actual.get(index++));
            }
        }
    }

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
