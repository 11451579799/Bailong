package dev.jixue.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.jixue.Jixue;
import dev.jixue.flight.Flight;
import dev.jixue.flight.RenderPose;
import dev.jixue.flight.SilkFlow;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Baked dragon mesh cache, GPU-resident rig batching, culling, and reusable render scratch buffers. */
public final class DragonRig {
    private DragonRig() {
    }

    static final class RenderScratch {
        private static final ThreadLocal<RenderScratch> LOCAL = ThreadLocal.withInitial(RenderScratch::new);

        static RenderScratch get() {
            return LOCAL.get();
        }

        final Quaternionf rotation = new Quaternionf();
        final PoseStack.Pose partPose = new PoseStack.Pose();
        final PoseStack.Pose lidPose = new PoseStack.Pose();
        final PoseStack.Pose jointPose = new PoseStack.Pose();
        final Matrix4f inverse = new Matrix4f();
        final RigidBatch batch = new RigidBatch();
        final DragonVertices stream = new DragonVertices();
        final QuadInstance qi = new QuadInstance();
        final SilkScratch silk = new SilkScratch();
    }

    // Only positions are shared. UVs, normals and draw order still belong to each quad.
    record SilkMesh(float[] bind, int[] corners) {
        static SilkMesh bake(int part, BakedQuad[] quads, Matrix4f transform) {
            var ids = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<Vector3f>();
            ids.defaultReturnValue(-1);
            int[] corners = new int[quads.length * 4];
            var point = new Vector3f();
            int k = 0;
            for (BakedQuad quad : quads) {
                for (int j = 0; j < 4; j++) {
                    point.set(quad.position(j));
                    if (transform != null)
                        transform.transformPosition(point);
                    point.mul(Flight.ITEM_SCALE);
                    int index = ids.getInt(point);
                    if (index < 0) {
                        index = ids.size() * 4;
                        ids.put(new Vector3f(point), index);
                    }
                    corners[k++] = index;
                }
            }
            float[] bind = new float[ids.size() * 4];
            for (var entry : ids.object2IntEntrySet()) {
                int index = entry.getIntValue();
                Vector3f v = entry.getKey();
                bind[index] = v.x;
                bind[index + 1] = v.y;
                bind[index + 2] = v.z;
                bind[index + 3] = SilkFlow.weight(part, v);
            }
            return new SilkMesh(bind, corners);
        }
    }

    static final class SilkScratch {
        final Vector3f[] points = {new Vector3f(), new Vector3f(), new Vector3f(), new Vector3f()};
        final Vector3f normal = new Vector3f(), edge = new Vector3f();
        float[] bent = new float[0];

        void bend(int part, RenderPose pose, float[] bind) {
            if (bent.length < bind.length)
                bent = new float[bind.length];
            for (int i = 0; i < bind.length; i += 4) {
                edge.set(bind[i], bind[i+1], bind[i+2]);
                pose.bend(part, bind[i+3], edge);
                bent[i] = edge.x;
                bent[i+1] = edge.y;
                bent[i+2] = edge.z;
            }
        }
    }

    // Closed voxel solids only. Cache the actual rotated face planes, not the nearest cardinal normal.
    static final boolean CULL_SOLIDS = !Boolean.getBoolean("jixue.disableFaceCulling");

    // CPU submission remains available for cold meshes, unsupported passes and troubleshooting.
    static final class Rig implements SubmitNodeCollector.CustomGeometryRenderer {
        static final boolean ENABLED = !Boolean.getBoolean("jixue.disableGpuRig");
        // A failed upload affects only this resource generation, until reload or disconnect.
        private static Object failedGeneration;
        private final Object generation;

        static boolean available(Object generation) {
            return ENABLED && failedGeneration != generation;
        }

        private static int tick;
        static boolean canUpload(boolean flash, int variants, int matchingOverlay, int uploads) {
            // Four hit overlays share the temporary slots. Keep two slots for
            // ordinary light levels, even when the first frame is a hit.
            return uploads < 8 && matchingOverlay < 2 && variants < (flash ? 4 : 6);
        }

        private static final Map<PartQuads, List<Mesh>> cache = new IdentityHashMap<>();
        private final RenderType type;
        // Each layer has one pipeline, texture set and sequential index buffer.
        // Preserve Iris' wrapper around the first draw (including OIT).
        private static Rig drawing;
        private PreparedRenderType state;
        private final GpuBufferSlice[] transforms = new GpuBufferSlice[Flight.PARTS];
        private final Mesh[] bones = new Mesh[Flight.PARTS];
        private int size, uploads;
        SubmitNodeCollector.CustomGeometryRenderer body;

        private static final class Mesh {
            final GpuBuffer buffer;
            final int indices, light, overlay;
            int used = tick;

            Mesh(PartQuads part, RenderType type, QuadInstance qi, int light, RigidBatch scratch) {
                this.light = light;
                this.overlay = qi.overlayCoords();
                // Use the active Iris builder so tangents, entity attributes and UV seams match CPU draws.
                try (var storage = new ByteBufferBuilder(65536)) {
                    var builder = new BufferBuilder(storage, type.primitiveTopology(), type.format());
                    scratch.upload.begin(builder, DragonVertices.enabled());
                    part.emit(new PoseStack.Pose(), scratch.upload, qi, null, scratch, 0);
                    scratch.upload.end();
                    try (var data = builder.buildOrThrow()) {
                        indices = data.drawState().indexCount();
                        buffer = RenderSystem.getDevice().createBuffer(() -> "Jixue ring",
                                GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
                    }
                }
            }
        }

        // Evict inactive palettes, reload generations and old light variants between frames.
        static void sweep(boolean all) {
            if (all)
                failedGeneration = null;
            tick++;
            if (!all && (tick & 15) != 0)
                return;
            var entries = cache.values().iterator();
            while (entries.hasNext()) {
                var variants = entries.next();
                variants.removeIf(mesh -> {
                    if (!all && tick - mesh.used <= 40)
                        return false;
                    mesh.buffer.close();
                    return true;
                });
                if (variants.isEmpty())
                    entries.remove();
            }
        }

        Rig(RenderType type, Object generation) {
            this.generation = generation;
            this.type = type;
        }

        @Override
        public void render(PoseStack.Pose pose, VertexConsumer consumer) {
            size = uploads = 0;
            body.render(pose, consumer);
        }

        boolean add(PartQuads part, PoseStack.Pose pose, QuadInstance qi, int light, RigidBatch scratch) {
            if (!available(generation) || size == bones.length)
                return false;
            var variants = cache.computeIfAbsent(part, ignored -> new ArrayList<>(2));
            Mesh mesh = null;
            int overlay = qi.overlayCoords();
            int sameOverlay = 0;
            for (int index = 0; index < variants.size(); index++) {
                Mesh candidate = variants.get(index);
                if (candidate.overlay != overlay)
                    continue;
                sameOverlay++;
                if (candidate.light == light) {
                    mesh = candidate;
                    break;
                }
            }
            if (mesh == null) {
                // Bound memory during rapid lighting changes. Never retire an in-flight draw here.
                // Retain slots for the normal lighting variants during a hit.
                // Don't upload an entire set of flash variants in a single frame.
                if (!canUpload(overlay != OverlayTexture.NO_OVERLAY, variants.size(), sameOverlay, uploads))
                    return false;
                try {
                    uploads++;
                    mesh = new Mesh(part, type, qi, light, scratch);
                    variants.add(mesh);
                } catch (RuntimeException ex) {
                    failedGeneration = generation;
                    System.getLogger("jixue").log(System.Logger.Level.WARNING, "Using CPU dragon meshes", ex);
                    return false;
                }
            }
            mesh.used = tick;
            RenderSystem.getSequentialBuffer(type.primitiveTopology()).requestIndexCount(mesh.indices);
            var stack = RenderSystem.getModelViewStack();
            stack.pushMatrix();
            try {
                stack.mul(pose.pose());
                if (size == 0)
                    state = type.prepare();
                else
                    transforms[size] = ((dev.jixue.mixin.RigTransformAccessor) (Object) type)
                            .jixue$writeTransform(RenderSystem.getModelViewMatrixCopy());
                bones[size++] = mesh;
            } finally {
                stack.popMatrix();
            }
            return true;
        }

        void draw(OitStage stage, RenderPass pass) {
            if (size == 0)
                return;
            var topology = type.primitiveTopology();
            var indices = RenderSystem.getSequentialBuffer(topology);
            var info = new StagedVertexBuffer.ExecuteInfo(bones[0].buffer, null, indices.type(),
                    0, 0, bones[0].indices, topology);
            drawing = this;
            try {
                if (stage == null)
                    state.drawFromBuffer(info, pass);
                else
                    state.drawFromBufferOit(info, stage, pass);
            } finally {
                drawing = null;
            }
        }
    }

    // Still inside the active Iris draw scope. Only the local transform and
    // vertex stream vary between bones of this layer.
    public static void finishLayer(PreparedRenderType state, RenderPass pass) {
        Rig rig = Rig.drawing;
        if (rig == null || state != rig.state)
            return;
        for (int i = 1; i < rig.size; i++) {
            var mesh = rig.bones[i];
            pass.setUniform("DynamicTransforms", rig.transforms[i]);
            pass.setVertexBuffer(0, mesh.buffer.slice());
            pass.drawIndexed(mesh.indices, 1, 0, 0, 0);
        }
    }

    public static void executeRig(List<?> nodes, OitStage stage, RenderPass pass) {
        for (Object node : nodes)
            if (node instanceof CustomFeatureRenderer.Submit sub && sub.customGeometryRenderer() instanceof Rig rig)
                rig.draw(stage, pass);
    }

    record PartQuads(BakedQuad[] quads, Matrix4f localTransform, float[] planes, SilkMesh silk, float[] areas) {
        PartQuads(int part, BakedQuad[] quads, Matrix4f transform) {
            this(quads, transform, new float[quads.length * 4],
                    part >= 3 && part <= 6 ? SilkMesh.bake(part, quads, transform) : null,
                    part >= 0 && part < Flight.PARTS
                            && Flight.segment[Flight.attach[part]] == part && part != Flight.HEAD
                            ? new float[quads.length] : null);
            var u = new org.joml.Vector3f();
            var v = new org.joml.Vector3f();
            for (int i = 0; i < quads.length; i++) {
                BakedQuad q = quads[i];
                var a = q.position0();
                u.set(q.position1()).sub(a).cross(v.set(q.position3()).sub(a));
                if (u.lengthSquared() < 1e-16f)
                    continue;
                if (areas != null)
                    areas[i] = u.length();
                u.normalize();
                planes[i * 4] = u.x;
                planes[i * 4 + 1] = u.y;
                planes[i * 4 + 2] = u.z;
                planes[i * 4 + 3] = u.dot(a) - .0001f;
            }
        }

        // Bend in the same batch. Recompute the normal and culling plane
        // from the actual corners so the silhouette also works under Iris.
        void emitSilk(int part, RenderPose shape, PoseStack.Pose pose, DragonVertices out,
                QuadInstance instance, Matrix4f inverse, SilkScratch work) {
            work.bend(part, shape, silk.bind);
            var normal = work.normal;
            var edge = work.edge;
            var scratch = work.points;
            if (inverse != null)
                pose.pose().invertAffine(inverse);
            int k = 0;
            for (BakedQuad quad : quads) {
                for (int j = 0; j < 4; j++) {
                    int index = silk.corners[k++];
                    scratch[j].set(work.bent[index], work.bent[index+1], work.bent[index+2]);
                }
                normal.set(scratch[1]).sub(scratch[0]).cross(edge.set(scratch[3]).sub(scratch[0]));
                if (normal.lengthSquared() < 1e-16f)
                    continue;
                normal.normalize();
                if (inverse != null && normal.dot(inverse.m30(), inverse.m31(), inverse.m32()) < normal.dot(scratch[0]) - .0001f)
                    continue;
                pose.transformNormal(normal, normal);
                int light = instance.getLightCoordsWithEmission(0, quad.materialInfo().lightEmission());
                for (int j = 0; j < 4; j++)
                    pose.pose().transformPosition(scratch[j]);
                out.quad(quad, scratch[0], scratch[1], scratch[2], scratch[3],
                        instance.getColor(), instance.overlayCoords(), light, normal);
            }
        }

        // Cull in local space before either the vanilla or Iris vertex consumer expands the quad.
        void emit(PoseStack.Pose pose, DragonVertices out, QuadInstance instance, Matrix4f inverse,
                RigidBatch batch, float focalPixels) {
            var matrix = pose.pose();
            float x = 0, y = 0, z = 0, cutoff = 0;
            if (inverse != null) {
                matrix.invertAffine(inverse);
                x = inverse.m30();
                y = inverse.m31();
                z = inverse.m32();
                if (areas != null && focalPixels > 0) {
                    // Uniform scale cancels in local space. Approximate projected area
                    // as area * facingDistance * focalPixels^2 / distance^3.
                    float r2 = x*x + y*y + z*z;
                    float focal2 = focalPixels * focalPixels;
                    if (r2 > focal2 / 6400f)
                        cutoff = .65f * (r2 - focal2 / 6400f) * (float)Math.sqrt(r2) / focal2;
                }
            }
            int color = instance.getColor(), overlay = instance.overlayCoords();
            int baseLight = instance.getLightCoordsWithEmission(0, 0);
            int ready = 0;
            boolean bulk = out.batching();
            for (int i = 0, k = 0; i < quads.length; i++, k += 4) {
                if (inverse != null) {
                    float facing = planes[k] * x + planes[k + 1] * y + planes[k + 2] * z - planes[k + 3];
                    if (facing < 0 || cutoff > 0 && areas[i] * facing < cutoff)
                        continue;
                }
                BakedQuad q = quads[i];
                Vector3f normal;
                if (bulk) {
                    // Iris' bulk serializer trusts the supplied face normal, including rotated voxel faces.
                    normal = pose.transformNormal(planes[k], planes[k + 1], planes[k + 2], batch.normals[0]);
                } else {
                    int dir = q.direction().ordinal();
                    normal = batch.normals[dir];
                    if ((ready & (1 << dir)) == 0) {
                        pose.transformNormal(q.direction().getUnitVec3f(), normal);
                        ready |= 1 << dir;
                    }
                }
                int emission = q.materialInfo().lightEmission();
                int light = emission == 0 ? baseLight : instance.getLightCoordsWithEmission(0, emission);
                out.quad(q, matrix.transformPosition(q.position0(), batch.a),
                        matrix.transformPosition(q.position1(), batch.b),
                        matrix.transformPosition(q.position2(), batch.c),
                        matrix.transformPosition(q.position3(), batch.d), color, overlay, light, normal);
            }
        }
    }

    // Scratch belongs to one deferred draw. Each rigid pose resets the direction mask.
    static final class RigidBatch {
        final DragonVertices upload = new DragonVertices();
        final Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), d = new Vector3f();
        final Vector3f[] normals = new Vector3f[6];

        RigidBatch() {
            for (int i = 0; i < normals.length; i++)
                normals[i] = new Vector3f();
        }
    }

    // One octagonal strip per pair of rings in the light pass. Transport
    // the radial axis along the interpolated curve to avoid twisting at vertical dives.
    static final class BodyShadow {
        private static final int SIDES = 8;
        private static final float D = .70710678f;
        private static final float[] COS = {1, D, 0, -D, -1, -D, 0, D};
        static final ThreadLocal<BodyShadow> LOCAL = ThreadLocal.withInitial(BodyShadow::new);
        private final Vector3f[] rings = new Vector3f[2 * SIDES];
        private final Vector3f center = new Vector3f(), prior = new Vector3f(), next = new Vector3f();
        private final Vector3f axis = new Vector3f(), radial = new Vector3f(), up = new Vector3f();
        private final Vector3f normal = new Vector3f(), edge = new Vector3f();
        private final Quaternionf rotation = new Quaternionf();

        BodyShadow() {
            java.util.Arrays.setAll(rings, i -> new Vector3f());
        }

        private void joint(RenderPose pose, int link, Vector3f dst) {
            int part = Flight.segment[link];
            dst.set(Flight.pivotRef(part)).rotate(pose.rotation(part, rotation)).mul(pose.meshScale(part))
                    .add(pose.x(part), pose.y(part), pose.z(part));
        }

        void emit(DragonFrame frame, PoseStack.Pose base, DragonVertices out, BakedQuad material) {
            var pose = frame.spine;
            radial.set(1, 0, 0);
            joint(pose, 0, next);
            center.set(next);
            int from = SIDES, to = 0;
            for (int i = 0; i < Flight.LINKS; i++) {
                prior.set(center);
                center.set(next);
                if (i + 1 < Flight.LINKS)
                    joint(pose, i + 1, next);
                axis.set(next).sub(prior);
                if (axis.lengthSquared() < 1e-8f)
                    axis.set(0, 0, 1);
                axis.normalize();
                if (Math.abs(axis.dot(radial)) > .98f) {
                    if (Math.abs(axis.y) < .9f) radial.set(0, 1, 0);
                    else radial.set(1, 0, 0);
                }
                up.set(axis).cross(radial).normalize();
                radial.set(up).cross(axis);
                float radius = Flight.BODY_RAD[Math.max(i, 1)] * pose.scale() * 1.035f
                        * frame.remaining(Flight.segment[i], true);
                for (int j = 0; j < SIDES; j++) {
                    var v = rings[to + j].set(center).fma(radius * COS[j], radial)
                            .fma(radius * COS[(j + 6) & 7], up);
                    base.pose().transformPosition(v);
                }
                if (i > 0) {
                    for (int j = 0; j < SIDES; j++) {
                        int k = (j + 1) & 7;
                        var a = rings[from + j];
                        var b = rings[from + k];
                        var c = rings[to + k];
                        var d = rings[to + j];
                        normal.set(b).sub(a).cross(edge.set(d).sub(a));
                        if (normal.lengthSquared() < 1e-12f)
                            continue;
                        normal.normalize();
                        out.quad(material, a, b, c, d, -1, frame.overlay, frame.bodyLight, normal);
                    }
                }
                from = to;
                to ^= SIDES;
            }
        }

    }

    record BakedLayer(RenderType type, PartQuads[] parts, int[] main, int[] shadow) {
        BakedLayer(RenderType type, PartQuads[] parts) {
            this(type, parts, indices(parts, false), indices(parts, true));
        }

        // Preserve submission order, including layers containing only the eyelids.
        private static int[] indices(PartQuads[] parts, boolean shadow) {
            return java.util.stream.IntStream.range(0, Flight.PARTS)
                    .filter(i -> parts[i] != null || i == Flight.HEAD && (!shadow && parts[Flight.PARTS] != null
                            || parts[Flight.PARTS + 1] != null || parts[Flight.PARTS + 2] != null))
                    .filter(i -> !shadow || IrisCompat.shouldDrawPartInShadow(i)).toArray();
        }
    }

    /** Captures baked item quads and local transforms once on resource reload for single-batch submission. */
    private static final class QuadCapture implements SubmitNodeCollector {
        final List<RenderType> order = new ArrayList<>(2);
        final Map<RenderType, List<BakedQuad>> byType = new IdentityHashMap<>(2);
        Matrix4f transform;
        boolean unsupported;

        void reset() {
            byType.clear();
            transform = null;
            unsupported = false;
        }

        private void push(RenderType rt, BakedQuad q) {
            List<BakedQuad> list = byType.get(rt);
            if (list == null) {
                list = new ArrayList<>(16);
                byType.put(rt, list);
                if (!order.contains(rt))
                    order.add(rt);
            }
            list.add(q);
        }

        @Override
        public OrderedSubmitNodeCollector order(int order) {
            return this;
        }

        @Override
        public void submitItem(PoseStack poseStack, ItemDisplayContext ctx, int light, int overlay, int outline,
                int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
            if (foil != ItemStackRenderState.FoilType.NONE || (tints != null && tints.length > 0)) {
                unsupported = true;
                return;
            }
            Matrix4f m = poseStack.last().pose();
            boolean identity = (m.properties() & Matrix4f.PROPERTY_IDENTITY) != 0;
            if (byType.isEmpty()) {
                transform = identity ? null : new Matrix4f(m);
            } else if (transform == null ? !identity : !transform.equals(m, 1e-5f)) {
                unsupported = true;
                return;
            }
            for (BakedQuad q : quads.all()) {
                RenderType rt = q.materialInfo().itemRenderType();
                if (rt == null) {
                    unsupported = true;
                    return;
                }
                push(rt, q);
            }
        }

        @Override
        public void submitShadow(PoseStack pose, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        }

        @Override
        public void submitNameTag(PoseStack pose, Vec3 pos, int yOff, Component text, boolean seeThrough, int light,
                CameraRenderState cam) {
        }

        @Override
        public void submitText(PoseStack pose, float x, float y, FormattedCharSequence text, boolean dropShadow,
                Font.DisplayMode mode, int light, int color, int bgColor, int outline) {
        }

        @Override
        public void submitTextBackground(PoseStack pose, float x, float y, float w, float h, int color,
                Font.DisplayMode mode, int light) {
        }

        @Override
        public void submitFlame(PoseStack pose, EntityRenderState state, Quaternionf rotation) {
        }

        @Override
        public void submitLeash(PoseStack pose, EntityRenderState.LeashState state) {
        }

        @Override
        public <S> void submitModel(Model<? super S> model, S state, PoseStack pose, RenderType type, int light,
                int overlay, int tintedColor, UvMapping uv, int outline) {
            unsupported = true;
        }

        @Override
        public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack pose, RenderType type,
                int light, int overlay, int tintedColor, ModelFeatureRenderer.CrumblingOverlay crumbling) {
            unsupported = true;
        }

        @Override
        public void submitMovingBlock(PoseStack pose, MovingBlockRenderState state, int outline) {
            unsupported = true;
        }

        @Override
        public void submitBlockModel(PoseStack pose, RenderType type, List<BlockStateModelPart> parts, int[] tints,
                int light, int overlay, int outline) {
            unsupported = true;
        }

        @Override
        public void submitBreakingBlockModel(PoseStack pose, List<BlockStateModelPart> parts, int light,
                boolean glowing) {
            unsupported = true;
        }

        @Override
        public void submitShapeOutline(PoseStack pose, VoxelShape shape, RenderType type, int color, float width,
                boolean depthTest) {
            unsupported = true;
        }

        @Override
        public void submitCustomGeometry(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer r) {
            unsupported = true;
        }

        @Override
        public void submitQuadParticleGroup(QuadParticleRenderState state) {
        }

        @Override
        public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState cam,
                boolean alwaysOnTop) {
        }
    }

    // Resolve a handful of the rigid paper model overrides per altar tick.
    // Publish one complete cache only, shared by the dragon and its remains.
    private static final class MeshBake {
        private final DragonPalette palette;
        private final String suffix;
        private final ItemStack skin = new ItemStack(Items.PAPER);
        private final QuadCapture capture = new QuadCapture();
        private final PoseStack identity = new PoseStack();
        private final Map<RenderType, PartQuads[]> layers = new IdentityHashMap<>();
        private final ItemStackRenderState[] parts = new ItemStackRenderState[Flight.PARTS];
        private final ItemStackRenderState[] horns = new ItemStackRenderState[2];
        private final float[] reach = new float[parts.length];
        private ItemStackRenderState lids;
        private int index;
        private boolean fallback;

        MeshBake(DragonPalette palette) {
            this.palette = palette;
            suffix = palette == DragonPalette.JADE ? "_jade" : "";
            skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_parts" + suffix));
        }

        boolean advance(ItemModelResolver items, Entity context, int budget) {
            while (index < parts.length + 3 && budget-- > 0) {
                int i = index++;
                var part = new ItemStackRenderState();
                if (i < parts.length) {
                    skin.set(DataComponents.CUSTOM_MODEL_DATA,
                            new CustomModelData(List.of((float)i), List.of(), List.of(), List.of()));
                    parts[i] = part;
                } else if (i == parts.length) {
                    skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_lids" + suffix));
                    lids = part;
                } else {
                    int side = i - parts.length - 1;
                    skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_horn_" + side + suffix));
                    horns[side] = part;
                }
                items.updateForNonLiving(part, skin, ItemDisplayContext.NONE, context);
                if (i < parts.length)
                    reach[i] = partReachOf(part);
                if (fallback)
                    continue;
                capture.reset();
                identity.setIdentity();
                part.submit(identity, capture, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
                fallback = capture.unsupported;
                for (var entry : capture.byType.entrySet()) {
                    var layer = layers.computeIfAbsent(entry.getKey(), rt -> new PartQuads[parts.length + 3]);
                    layer[i] = new PartQuads(i, entry.getValue().toArray(BakedQuad[]::new), capture.transform);
                }
            }
            return index == parts.length + 3;
        }

        BakedLayer[] finish() {
            return fallback || layers.isEmpty() ? null
                    : capture.order.stream().map(type -> new BakedLayer(type, layers.get(type))).toArray(BakedLayer[]::new);
        }
    }


    private static float partReachOf(ItemStackRenderState part) {
        AABB b = part.getModelBoundingBox();
        var c = b.getCenter().scale(Flight.ITEM_SCALE);
        double dx = b.getXsize(), dy = b.getYsize(), dz = b.getZsize();
        double r = Math.sqrt(dx * dx + dy * dy + dz * dz) * (.5 * Flight.ITEM_SCALE) + .35;
        double reach = Math.sqrt(c.x * c.x + c.y * c.y + c.z * c.z) + r;
        return Double.isFinite(reach) ? (float) reach : 6.0f;
    }


    // The living dragon and its remains share the same immutable geometry for
    // one resource reload. The hand-off must not rebuild all the quad batches.
    static final class DragonMeshes {
        final Object generation = new Object();
        ItemStackRenderState[] cachedParts;
        ItemStackRenderState cachedLids;
        ItemStackRenderState[] cachedHorns;
        BakedLayer[] cachedBatch;
        float[] cachedReach;
        DragonPalette pack, rendered;

        private MeshBake pending;

        ItemStackRenderState[] resolveParts(ItemModelResolver items, Entity context, int budget) {
            if (pack == null)
                pack = JixueClient.packPalette();
            DragonPalette selected = JixueClient.preference().resolve(pack);
            if (cachedParts != null && rendered == selected)
                return cachedParts;
            if (pending == null || pending.palette != selected)
                pending = new MeshBake(selected);
            if (!pending.advance(items, context, budget))
                return null;
            cachedParts = pending.parts;
            cachedLids = pending.lids;
            cachedHorns = pending.horns;
            cachedReach = pending.reach;
            cachedBatch = pending.finish();
            rendered = selected;
            JixueClient.setActiveJade(selected == DragonPalette.JADE);
            pending = null;
            return cachedParts;
        }
    }

    static java.lang.ref.WeakReference<DragonRenderer<?>> current = new java.lang.ref.WeakReference<>(null);

    // flight.bin is immutable, independent of the world and render resources.
    // Only its decode runs in the background. Model baking stays on the client.
    private static final class RigLoad {
        static final java.util.concurrent.CompletableFuture<Integer> PARTS =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> Flight.PARTS);
    }

    static void prepareDragon(Entity context) {
        if (!RigLoad.PARTS.isDone())
            return;
        var renderer = current.get();
        if (renderer != null)
            renderer.resolveParts(context, 4);
    }

}
