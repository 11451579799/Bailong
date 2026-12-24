package dev.jixue;

import static java.lang.Math.*;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Custom 3D voxel-geometric renderers for SkyPearlEntity, StormWispEntity,
 * FrostAltarBlockEntity, StormPylonBlockEntity, and DragonTrophyBlockEntity.
 */
final class JixueRenderers {
    private static final double TAU = PI * 2.0;

    private JixueRenderers() {
    }

    // -------------------------------------------------------------------------
    // Shared crisp voxel-geometric mesh helpers (RenderTypes.lightning)
    // -------------------------------------------------------------------------

    private static void vertex(PoseStack.Pose pose, VertexConsumer out, Vec3 v, int argb) {
        out.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(argb);
    }

    static void doubleSided(PoseStack.Pose pose, VertexConsumer out, Vec3 a, Vec3 b, Vec3 c, Vec3 d,
            int start, int end) {
        if (((start | end) >>> 24) == 0)
            return;
        vertex(pose, out, a, start);
        vertex(pose, out, b, start);
        vertex(pose, out, c, end);
        vertex(pose, out, d, end);
        vertex(pose, out, d, end);
        vertex(pose, out, c, end);
        vertex(pose, out, b, start);
        vertex(pose, out, a, start);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer out, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int rgb,
            double sa, double ea) {
        doubleSided(pose, out, a, b, c, d, rgb | (int) round(clamp(sa, 0., 1.) * 255.) << 24,
                rgb | (int) round(clamp(ea, 0., 1.) * 255.) << 24);
    }

    private static void ribbon(PoseStack.Pose pose, VertexConsumer out, Vec3 a, Vec3 b, double w, int rgb, double alpha) {
        Vec3 diff = b.subtract(a);
        if (diff.lengthSqr() < 1e-6)
            return;
        Vec3 v = diff.normalize();
        Vec3 ref = abs(v.y) > 0.9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 u = v.cross(ref).normalize().scale(w * 0.5);
        Vec3 z = v.cross(u);
        quad(pose, out, a.add(u), a.subtract(u), b.subtract(u), b.add(u), rgb, alpha, alpha);
        quad(pose, out, a.add(z), a.subtract(z), b.subtract(z), b.add(z), rgb, alpha, alpha);
    }

    private static void octahedron(PoseStack.Pose pose, VertexConsumer out, Vec3 c, double r, double h, double rot,
            int coreRgb, int edgeRgb, double alpha) {
        Vec3 top = c.add(0, h, 0), bot = c.add(0, -h, 0);
        for (int i = 0; i < 4; i++) {
            double a0 = rot + i * PI * 0.5, a1 = rot + (i + 1) * PI * 0.5;
            Vec3 p0 = c.add(sin(a0) * r, 0, cos(a0) * r);
            Vec3 p1 = c.add(sin(a1) * r, 0, cos(a1) * r);
            quad(pose, out, p0, p1, top, top, i % 2 == 0 ? coreRgb : edgeRgb, alpha * 0.72, alpha * 0.95);
            quad(pose, out, p1, p0, bot, bot, i % 2 == 0 ? edgeRgb : coreRgb, alpha * 0.65, alpha * 0.85);
            ribbon(pose, out, p0, top, 0.025, 0xFFFFFF, alpha * 0.9);
        }
    }

    private static void ring(PoseStack.Pose pose, VertexConsumer out, Vec3 c, double r, double w, int sides,
            double tiltX, double spin, int rgb, double alpha) {
        double ct = cos(tiltX), st = sin(tiltX);
        Vec3 prev = null;
        for (int i = 0; i <= sides; i++) {
            double angle = spin + i * TAU / sides, dy = sin(angle) * r;
            Vec3 next = c.add(cos(angle) * r, dy * st, dy * ct);
            if (prev != null)
                ribbon(pose, out, prev, next, w, rgb, alpha);
            prev = next;
        }
    }

    private static void pillar(PoseStack.Pose pose, VertexConsumer out, Vec3 base, double height, double radius,
            double spin, int rgb, double alpha) {
        Vec3 lo = base.add(cos(spin) * radius, 0, sin(spin) * radius);
        Vec3 hi = lo.add(0, height, 0);
        for (int i = 1; i <= 4; i++) {
            double a = spin + i * PI * 0.5;
            Vec3 next = base.add(cos(a) * radius, 0, sin(a) * radius);
            Vec3 top = next.add(0, height, 0);
            quad(pose, out, lo, next, top, hi, rgb, alpha, alpha * 0.10);
            lo = next;
            hi = top;
        }
    }

    // -------------------------------------------------------------------------
    // Entity Renderers: SkyPearlEntity & StormWispEntity
    // -------------------------------------------------------------------------

    static final class OrbState extends EntityRenderState {
        double age;
        boolean wisp;
    }

    static final class OrbRenderer<T extends Entity> extends EntityRenderer<T, OrbState> {
        private final boolean wisp;

        OrbRenderer(EntityRendererProvider.Context ctx, boolean wisp) {
            super(ctx);
            this.wisp = wisp;
        }

        @Override
        public OrbState createRenderState() {
            return new OrbState();
        }

        @Override
        public void extractRenderState(T entity, OrbState state, float partial) {
            super.extractRenderState(entity, state, partial);
            state.age = entity.tickCount + partial;
            state.wisp = wisp;
        }

        @Override
        public void submit(OrbState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                double bob = 0.45 + 0.08 * sin(s.age * 0.16);
                Vec3 center = new Vec3(0, bob, 0);
                int primary = s.wisp ? 0xC494FF : 0x76F7E8;
                int accent = s.wisp ? 0x62E6FF : 0xF5D270;
                octahedron(matrix, out, center, s.wisp ? 0.34 : 0.28, s.wisp ? 0.44 : 0.34, s.age * 0.09, primary,
                        accent, 0.92);
                ring(matrix, out, center, s.wisp ? 0.72 : 0.58, 0.045, 8, 0.45, s.age * 0.12, accent, 0.88);
                ring(matrix, out, center, s.wisp ? 0.54 : 0.44, 0.032, 8, -0.85, -s.age * 0.15, primary, 0.80);
            });
            super.submit(s, pose, collector, camera);
        }
    }

    // -------------------------------------------------------------------------
    // BlockEntity Renderers: Frost Altar, Storm Pylon, Dragon Trophy
    // -------------------------------------------------------------------------

    static final class AltarState extends BlockEntityRenderState {
        int ritualTicks;
        boolean ascended;
        double time;
    }

    static final class AltarRenderer implements BlockEntityRenderer<ModBlocks.AltarEntity, AltarState> {
        AltarRenderer(BlockEntityRendererProvider.Context ctx) {
        }

        @Override
        public AltarState createRenderState() {
            return new AltarState();
        }

        @Override
        public void extractRenderState(ModBlocks.AltarEntity be, AltarState s, float partial, Vec3 camPos,
                ModelFeatureRenderer.CrumblingOverlay overlay) {
            BlockEntityRenderState.extractBase(be, s, overlay);
            s.ritualTicks = be.ritualTicks();
            s.ascended = be.isAscendedRitual();
            s.time = (be.getLevel() != null ? be.getLevel().getGameTime() : 0L) + partial;
        }

        @Override
        public void submit(AltarState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            if (s.ritualTicks <= 0)
                return;
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                double prog = clamp((100.0 - s.ritualTicks + s.time % 1.) / 100.0, 0., 1.);
                Vec3 orb = new Vec3(0.5, 1.35 + prog * 3.8, 0.5);
                int mainCol = s.ascended ? 0xC990FF : 0x6BF2E8;
                int gold = 0xF5D270;
                octahedron(matrix, out, orb, 0.30 + 0.18 * prog, 0.45 + 0.25 * prog, s.time * 0.14, mainCol, gold,
                        0.95);
                ring(matrix, out, orb, 0.9 + 0.7 * prog, 0.055, 8, 0.35, s.time * 0.16, gold, 0.90);
                ring(matrix, out, new Vec3(0.5, 1.05, 0.5), 1.4 + 3.4 * prog, 0.075, 12, 0.0, -s.time * 0.06, mainCol,
                        0.85);
                pillar(matrix, out, new Vec3(0.5, 1.0, 0.5), 14.0 * prog, 0.24 + 0.22 * prog, s.time * 0.12, mainCol,
                        0.68 * prog);
            });
        }
    }

    static final class PylonState extends BlockEntityRenderState {
        int chargeTicks;
        double time;
    }

    static final class PylonRenderer implements BlockEntityRenderer<ModBlocks.PylonEntity, PylonState> {
        PylonRenderer(BlockEntityRendererProvider.Context ctx) {
        }

        @Override
        public PylonState createRenderState() {
            return new PylonState();
        }

        @Override
        public void extractRenderState(ModBlocks.PylonEntity be, PylonState s, float partial, Vec3 camPos,
                ModelFeatureRenderer.CrumblingOverlay overlay) {
            BlockEntityRenderState.extractBase(be, s, overlay);
            s.chargeTicks = be.chargeTicks();
            s.time = (be.getLevel() != null ? be.getLevel().getGameTime() : 0L) + partial;
        }

        @Override
        public void submit(PylonState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            if (s.chargeTicks <= 0)
                return;
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                double fade = clamp(s.chargeTicks / 24.0, 0., 1.);
                Vec3 crown = new Vec3(0.5, 1.35, 0.5);
                pillar(matrix, out, new Vec3(0.5, 1.0, 0.5), 10.5, 0.28, s.time * 0.10, 0x62E6FF, 0.62 * fade);
                pillar(matrix, out, new Vec3(0.5, 1.0, 0.5), 10.5, 0.11, -s.time * 0.14, 0xFFFFFF, 0.88 * fade);
                ring(matrix, out, crown, 0.85, 0.05, 8, 0.2, s.time * 0.15, 0xF5D270, 0.90 * fade);
            });
        }
    }

    static final class TrophyState extends BlockEntityRenderState {
        double time;
    }

    static final class TrophyRenderer implements BlockEntityRenderer<ModBlocks.TrophyEntity, TrophyState> {
        TrophyRenderer(BlockEntityRendererProvider.Context ctx) {
        }

        @Override
        public TrophyState createRenderState() {
            return new TrophyState();
        }

        @Override
        public void extractRenderState(ModBlocks.TrophyEntity be, TrophyState s, float partial, Vec3 camPos,
                ModelFeatureRenderer.CrumblingOverlay overlay) {
            BlockEntityRenderState.extractBase(be, s, overlay);
            s.time = (be.getLevel() != null ? be.getLevel().getGameTime() : 0L) + partial;
        }

        @Override
        public void submit(TrophyState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                Vec3 center = new Vec3(0.5, 1.25 + 0.08 * sin(s.time * 0.08), 0.5);
                octahedron(matrix, out, center, 0.22, 0.28, s.time * 0.05, 0x7AFDEC, 0xF5D270, 0.94);
                ring(matrix, out, center, 0.56, 0.032, 8, 0.55, s.time * 0.06, 0xF5D270, 0.86);
                ring(matrix, out, center, 0.44, 0.025, 8, -0.75, -s.time * 0.08, 0x8AF4FF, 0.78);
            });
        }
    }
}
