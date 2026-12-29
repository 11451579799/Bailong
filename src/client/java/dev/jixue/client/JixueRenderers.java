package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.entity.FrostSentinel;
import dev.jixue.flight.Descent;
import dev.jixue.world.AltarEntity;
import dev.jixue.world.CloudseaSanctum;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.PylonEntity;
import dev.jixue.world.RuinLayout;
import dev.jixue.world.TrophyEntity;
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
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;

/**
 * Custom 3D voxel-geometric renderers for SkyPearlEntity, StormWispEntity,
 * FrostAltarBlockEntity, StormPylonBlockEntity, and DragonTrophyBlockEntity.
 */
final class JixueRenderers {
    private static final double TAU = PI * 2.0;

    private JixueRenderers() {
    }

    private static final Identifier ICE = Identifier.withDefaultNamespace("textures/block/packed_ice.png");

    // Solid facets preserve the two crystal colors against snow and bright skies.
    private static void crystal(PoseStack pose, SubmitNodeCollector collector, float cy, float r, float h,
            double rotation, int tint, int edge) {
        collector.submitCustomGeometry(pose, RenderTypes.entityCutoutCull(ICE), (matrix, out) -> {
            float x = (float) sin(rotation), z = (float) cos(rotation);
            float inv = 1f / (float) sqrt(2 * h * h + r * r);
            for (int i = 0; i < 4; i++) {
                float ax = .5f + x * r, az = .5f + z * r;
                float bx = .5f + z * r, bz = .5f - x * r;
                float nx = (x + z) * h * inv, nz = (z - x) * h * inv;
                int color = 0xff000000 | ((i & 1) == 0 ? tint : edge);
                VoxelDraw.texFace(matrix, out, LightCoordsUtil.FULL_BRIGHT,
                        ax, cy, az, bx, cy, bz, .5f, cy+h, .5f, .5f, cy+h, .5f,
                        color, 0xfff0fcff, nx, r * inv, nz);
                VoxelDraw.texFace(matrix, out, LightCoordsUtil.FULL_BRIGHT,
                        bx, cy, bz, ax, cy, az, .5f, cy-h, .5f, .5f, cy-h, .5f,
                        color, 0xff504481, nx, -r * inv, nz);
                float oldX = x;
                x = z;
                z = -oldX;
            }
        });
    }

    private static void octahedron(PoseStack.Pose pose, VertexConsumer out, float cx, float cy, float cz,
            float r, float h, double rot, int coreRgb, int edgeRgb, double alpha) {
        float topY = cy + h, botY = cy - h;
        int cStart = VoxelDraw.packArgb(coreRgb, alpha * 0.72);
        int cEnd = VoxelDraw.packArgb(coreRgb, alpha * 0.95);
        int eStart = VoxelDraw.packArgb(edgeRgb, alpha * 0.72);
        int eEnd = VoxelDraw.packArgb(edgeRgb, alpha * 0.95);
        int cBotS = VoxelDraw.packArgb(coreRgb, alpha * 0.65);
        int cBotE = VoxelDraw.packArgb(coreRgb, alpha * 0.85);
        int eBotS = VoxelDraw.packArgb(edgeRgb, alpha * 0.65);
        int eBotE = VoxelDraw.packArgb(edgeRgb, alpha * 0.85);
        for (int i = 0; i < 4; i++) {
            double a0 = rot + i * PI * 0.5, a1 = rot + (i + 1) * PI * 0.5;
            float p0x = cx + (float) sin(a0) * r, p0z = cz + (float) cos(a0) * r;
            float p1x = cx + (float) sin(a1) * r, p1z = cz + (float) cos(a1) * r;
            boolean even = (i & 1) == 0;
            VoxelDraw.quad(pose, out, p0x, cy, p0z, p1x, cy, p1z, cx, topY, cz, cx, topY, cz,
                    even ? cStart : eStart, even ? cEnd : eEnd);
            VoxelDraw.quad(pose, out, p1x, cy, p1z, p0x, cy, p0z, cx, botY, cz, cx, botY, cz,
                    even ? eBotS : cBotS, even ? eBotE : cBotE);
            VoxelDraw.bar(pose, out, p0x, cy, p0z, cx, topY, cz, 0.015f, 0xFFFFFF, alpha * 0.9, alpha * 0.9);
        }
    }

    private static void ring(PoseStack.Pose pose, VertexConsumer out, float cx, float cy, float cz,
            float r, float w, int sides, double tiltX, double spin, int rgb, double alpha) {
        double ct = cos(tiltX), st = sin(tiltX);
        double x = cos(spin) * r, y = sin(spin) * r;
        double cosStep = cos(TAU / sides), sinStep = sin(TAU / sides);
        for (int i = 0; i < sides; i++) {
            double nx = x * cosStep - y * sinStep, ny = y * cosStep + x * sinStep;
            VoxelDraw.bar(pose, out, cx + (float) x, cy + (float) (y * st), cz + (float) (y * ct),
                    cx + (float) nx, cy + (float) (ny * st), cz + (float) (ny * ct),
                    w * .5f, rgb, alpha, alpha);
            x = nx;
            y = ny;
        }
    }

    private static void pillar(PoseStack.Pose pose, VertexConsumer out, float bx, float by, float bz,
            float height, float radius, double spin, int rgb, double alpha) {
        int sArgb = VoxelDraw.packArgb(rgb, alpha);
        int eArgb = VoxelDraw.packArgb(rgb, 0.0);
        int sShade = VoxelDraw.packArgb(VoxelDraw.shadeRgb(rgb, 0.84f), alpha);
        int eShade = VoxelDraw.packArgb(VoxelDraw.shadeRgb(rgb, 0.84f), 0.0);
        float topY = by + height;
        float topR = radius * 0.62f;
        float lx = bx + (float) (cos(spin) * radius), lz = bz + (float) (sin(spin) * radius);
        float ltx = bx + (float) (cos(spin) * topR), ltz = bz + (float) (sin(spin) * topR);
        for (int i = 1; i <= 4; i++) {
            double a = spin + i * PI * 0.5;
            float nx = bx + (float) (cos(a) * radius), nz = bz + (float) (sin(a) * radius);
            float ntx = bx + (float) (cos(a) * topR), ntz = bz + (float) (sin(a) * topR);
            boolean even = (i & 1) == 0;
            VoxelDraw.quad(pose, out, lx, by, lz, nx, by, nz, ntx, topY, ntz, ltx, topY, ltz,
                    even ? sShade : sArgb, even ? eShade : eArgb);
            lx = nx;
            lz = nz;
            ltx = ntx;
            ltz = ntz;
        }
    }

    // -------------------------------------------------------------------------
    // Entity Renderers: SkyPearlEntity & StormWispEntity
    // -------------------------------------------------------------------------

    static final class SentinelState extends EntityRenderState {
        int beat, clip;
        float yaw, time, frame, step, stride;
    }

    static final class SentinelRenderer extends EntityRenderer<FrostSentinel, SentinelState> {
        SentinelRenderer(EntityRendererProvider.Context ctx) { super(ctx); }
        @Override public SentinelState createRenderState() { return new SentinelState(); }

        @Override public void extractRenderState(FrostSentinel mob, SentinelState s, float partial) {
            super.extractRenderState(mob, s, partial);
            s.beat = mob.poseTick();
            s.yaw = mob.getYRot(partial);
            s.time = mob.tickCount + partial;
            s.step = mob.walkAnimation.position(partial) * 2.2F;
            s.stride = min(1, mob.walkAnimation.speed(partial) * 2);
            float age = mob.poseAge(partial);
            if (s.beat == FrostSentinel.STUN) {
                s.clip = SentinelModel.STUN;
                s.frame = age;
            } else {
                // The server clears POSE on impact. Continue the same clip through recovery.
                boolean slam = mob.lastAttack() < 0;
                s.clip = slam ? SentinelModel.SLAM : SentinelModel.SWEEP;
                s.frame = FrostSentinel.windup(slam) - abs(s.beat)
                        + (s.beat == 0 ? age : partial);
                if (mob.lastAttack() == 0 || s.frame >= SentinelModel.LENGTH[s.clip])
                    s.clip = SentinelModel.IDLE;
            }
        }

        @Override public void submit(SentinelState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            pose.pushPose();
            pose.rotate(new org.joml.Quaternionf().rotationY((float)toRadians(-s.yaw)));
            SentinelModel.submit(pose, collector, s);
            if (s.beat != 0 && s.beat != FrostSentinel.STUN && !IrisCompat.isRenderingShadowPass())
                collector.submitCustomGeometry(pose, RenderTypes.lightning(), (m, out) -> {
                    boolean slam = s.beat < 0;
                    double extent = acos(CombatMechanics.sentinelEdge(slam));
                    float radius = CombatMechanics.sentinelReach(slam);
                    int tint = slam ? 0xff5411 : 0x16bfdb;
                    float charge = s.frame / FrostSentinel.windup(slam);
                    for (int i = -22; i <= 22; i++) {
                        float x = radius * (float)sin(i * extent / 22);
                        float z = radius * (float)cos(i * extent / 22);
                        if (i % 4 == 0 || abs(i) == 22)
                            VoxelDraw.box(m, out, x, .085F, z, .074F, .085F, .074F, tint, .78);
                        if (i == 22) break;
                        float u = radius * (float)sin((i + 1) * extent / 22);
                        float v = radius * (float)cos((i + 1) * extent / 22);
                        VoxelDraw.bar(m, out, x, .06F, z, u, .06F, v, .032F, tint, .72, .72);
                        VoxelDraw.bar(m, out, x * charge, .08F, z * charge, u * charge, .08F, v * charge,
                                .018F + .028F * charge, slam ? 0xffb52b : 0x57efff, .76, .76);
                    }
                });
            pose.popPose();
            super.submit(s, pose, collector, camera);
        }
    }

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
            if (IrisCompat.isRenderingShadowPass())
                return;
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                float bob = (float) (0.45 + 0.08 * sin(s.age * 0.16));
                int primary = s.wisp ? 0xC494FF : 0x76F7E8;
                int accent = s.wisp ? 0x62E6FF : 0xF5D270;
                octahedron(matrix, out, 0f, bob, 0f, s.wisp ? 0.34f : 0.28f, s.wisp ? 0.44f : 0.34f, s.age * 0.09,
                        primary, accent, 0.92);
                ring(matrix, out, 0f, bob, 0f, s.wisp ? 0.72f : 0.58f, 0.045f, 8, 0.45, s.age * 0.12, accent, 0.88);
                ring(matrix, out, 0f, bob, 0f, s.wisp ? 0.54f : 0.44f, 0.032f, 8, -0.85, -s.age * 0.15, primary, 0.80);
            });
            super.submit(s, pose, collector, camera);
        }
    }

    // -------------------------------------------------------------------------
    // BlockEntity Renderers: Frost Altar, Storm Pylon, Dragon Trophy
    // -------------------------------------------------------------------------

    // One altar update starts the whole sequence. Geometry is local to the altar, even outside the camera frustum.
    private static void raiseCourt(PoseStack.Pose m, VertexConsumer out, double age) {
        int gold = 0xffc452, jade = 0x41efdf;
        if (age < 39) {
            double fade = Easing.smooth((39 - age) / 14);
            float r = (float) (1.5 + age * 1.37);
            ring(m, out, .5f, 1.18f, .5f, r, .25f, 48, 0, 0, jade, .65 * fade);
            ring(m, out, .5f, 1.1f, .5f, r * .85f, .09f, 48, 0, 0, gold, .9 * fade);
        }
        for (int i = 0; i < CloudseaSanctum.TOWERS; i++) {
            double u = (age - CloudseaSanctum.delay(i)) / CloudseaSanctum.LIFT;
            if (u <= 0 || u >= 1.16)
                continue;
            double power = Easing.smooth(6 * u) * Easing.smooth((1.16 - u) * 5);
            double a = i * PI / 4, r = CloudseaSanctum.radius(i);
            float x = (float) (.5 - sin(a) * r), z = (float) (.5 - cos(a) * r);
            float h = (float) max(.5, min(1, u) * (RuinLayout.towerTop(i) + 14) - 12);
            pillar(m, out, x, 0, z, h + 42, 2.8f, a, jade, .32 * power);
            pillar(m, out, x, h, z, 29, .62f, a, gold, .92 * power);
            ring(m, out, x, h, z, 8, .24f, 8, 0, u * PI, gold, .8 * power);
            ring(m, out, x, h + 1, z, 8.6f, .1f, 8, 0, -u * PI, jade, .68 * power);
        }

        double step = (age - RuinLayout.WHEEL_START) / (RuinLayout.WHEEL_CLOSE - RuinLayout.WHEEL_START);
        if (step <= 0)
            return;
        double t = age - RuinLayout.WHEEL_CLOSE, a = min(1, step) * PI;
        double fade = Easing.smooth((25 - t) / 23);
        for (int side : new int[]{-1, 1}) {
            float z = .5f + side * 46, y = RuinLayout.WHEEL_Y + .5f;
            for (int hand : new int[]{-1, 1}) {
                float x = .5f, h = y - RuinLayout.WHEEL_RADIUS;
                for (int j = 1; j <= 40; j++) {
                    double angle = a * j / 40;
                    float nx = .5f + hand * (float) sin(angle) * RuinLayout.WHEEL_RADIUS;
                    float nh = y - (float) cos(angle) * RuinLayout.WHEEL_RADIUS;
                    VoxelDraw.bar(m, out, x, h, z, nx, nh, z, .19f, gold, fade, fade);
                    x = nx;
                    h = nh;
                }
                if (t < 0) {
                    octahedron(m, out, x, h, z, 1.5f, 3.2f, age * .18, 0xffffdd, jade, .97);
                    pillar(m, out, x, h, z, 19, .64f, 0, jade, .72);
                    pillar(m, out, x, h, z, -13, .34f, 0, gold, .82);
                }
            }
            if (t >= 0) {
                float high = y + RuinLayout.WHEEL_RADIUS;
                ring(m, out, .5f, high, z, (float) (1 + t * 1.8), .45f, 36, PI/2, 0, jade, fade);
                pillar(m, out, .5f, high, z, 62, 1.8f, t * .11, gold, fade);
                pillar(m, out, .5f, high, z, -50, .52f, t * .11, jade, fade);
            }
        }
    }

    private static void blessing(PoseStack pose, SubmitNodeCollector collector, double t) {
        collector.submitCustomGeometry(pose, RenderTypes.lightning(), (m, out) -> {
            ring(m, out, .5f, 1.12f, .5f, .91f, .021f, 24, .12, t * .018, 0x76e8d1, .58);
            ring(m, out, .5f, 1.18f, .5f, .79f, .013f, 12, -.12, -t * .021, 0xffdb91, .64);
            for (int j = 0; j < 32; j++) {
                double h = (j * .618 + t * .008) % 1, a = t * .032 + j * 2.4;
                float r = (float)(.93 - .47 * h + .12 * sin(3 * a));
                VoxelDraw.box(m, out, .5f + r * (float)cos(a), (float)(.72 + h * 1.55), .5f + r * (float)sin(a),
                        .026f, .026f, .026f, j % 4 == 0 ? 0xffdf9d : 0xacfff8, sin(h * PI));
            }
        });
    }

    private static final Identifier TUFF = Identifier.withDefaultNamespace("textures/block/tuff.png");

    // The four inlays follow the actual two steps down to the broken rim, then climb the pylon plinths.
    private static void unseal(PoseStack.Pose m, VertexConsumer out, double age) {
        double fade = Easing.smooth((Descent.SPAWN-age)/16.);
        for (int i = 0; i < 4; i++) {
            int dx = i == 0 ? 1 : i == 2 ? -1 : 0;
            int dz = i == 1 ? 1 : i == 3 ? -1 : 0;
            float lastY = .18f;
            for (int j = 1; j <= 22; j++) {
                double light = Easing.smooth((age - 34 - i*6 - j) / 6.) * fade;
                if (light <= 0)
                    break;
                float r = j * .5f;
                float y = (r < 4 ? 0 : r < 4.5 ? -.5f : r < 7 ? -1 : r < 7.5 ? -1.5f
                        : r < 9 ? -2 : r < 9.5 ? -1.5f : r < 10.5 ? -1 : 1) + .16f;
                float x = .5f + r*dx, z = .5f + r*dz;
                float ax = x-.5f*dx, az = z-.5f*dz;
                VoxelDraw.bar(m, out, ax,lastY,az,x,y,z,.030f,0x56ffdc,light*.64,light*.64);
                if (j == 6 || j == 12 || j == 20)
                    ring(m,out,x,y,z,.31f,.04f,4,0,0,0xffda86,light);
                lastY = y;
            }
        }
        // Fine lines of rime advance first. The fractured moon is made whole only in light.
        double frost = Easing.smooth(age/40.) * fade;
        for (int i = 0; i < 8; i++) {
            float dx = (float)cos(i*PI/4), dz = (float)sin(i*PI/4);
            float r = (float)frost * 2.6f;
            float x = .5f+r*dx, z = .5f+r*dz;
            VoxelDraw.bar(m,out,.5f,.175f,.5f,x,.175f,z,.035f,0x9befff,.85*frost,.6*frost);
            for (int side = -1; side <= 1; side += 2)
                VoxelDraw.bar(m,out,x-.4f*r*dx,.175f,z-.4f*r*dz,x-.21f*r*(dx+side*dz),.175f,
                        z-.21f*r*(dz-side*dx),.026f,0xd7ffff,.88*frost,.35*frost);
        }
        double moon = Easing.smooth((age-77)/26.)*fade;
        if (moon > 0) {
            ring(m,out,.5f,2.5f,-6.88f,5.25f,.09f,32,PI/2,0,0x5df8db,.86*moon);
            ring(m,out,.5f,2.5f,-6.87f,5.49f,.036f,32,PI/2,0,0xffd088,moon);
        }
    }

    private static void fragments(PoseStack.Pose m, VertexConsumer out, double age) {
        for (int i = 0; i < 42; i++) {
            double t = (age - 56 - i % 13)/32.;
            if (t <= 0 || t >= 1)
                continue;
            double angle = i*2.4 + .025*sin(32*t+i) + t*t*.47;
            float dx = (float)cos(angle), dz = (float)sin(angle), r = 4.7f + i%6;
            float w = (float)(.11 + .085*(i%4)) * (float)sin(PI*t);
            float y = (float)(-1.5 + (3 + i%5)*t*t*1.6 + .065*sin(44*t));
            VoxelDraw.texturedBox(m,out,LightCoordsUtil.FULL_BRIGHT,.5f+dx*r,y,.5f+dz*r,dx,dz,
                    w, w*1.25f, w*.33f, 0xff798b84, 0xffcaf3df, true);
        }
    }

    static final class AltarState extends BlockEntityRenderState {
        boolean grove;
        int duration;
        boolean blessed;
        int ritualTicks;
        boolean ascended;
        double time, rise;
    }

    static final class AltarRenderer implements BlockEntityRenderer<AltarEntity, AltarState> {
        AltarRenderer(BlockEntityRendererProvider.Context ctx) {
        }

        @Override
        public boolean shouldRenderOffScreen() {
            // The wheel can fill the player's view with the altar behind them.
            return true;
        }

        @Override
        public AltarState createRenderState() {
            return new AltarState();
        }

        @Override
        public void extractRenderState(AltarEntity be, AltarState s, float partial, Vec3 camPos,
                ModelFeatureRenderer.CrumblingOverlay overlay) {
            s.blessed = be.getBlockState().getValue(ModBlocks.BLESSED);
            BlockEntityRenderState.extractBase(be, s, overlay);
            s.ritualTicks = be.ritualTicks();
            s.grove = be.grove();
            s.duration = be.duration();
            if (s.grove && s.ritualTicks > 0 && be.getLevel() != null && be.getBlockPos().closerToCenterThan(camPos, 80))
                RainCourt.offer(be.getBlockPos(), be.getLevel().getGameTime() - (s.duration - s.ritualTicks));
            s.ascended = be.isAscendedRitual();
            s.time = (be.getLevel() != null ? be.getLevel().getGameTime() : 0L) + partial;
            s.rise = be.raisedAt < 0 ? -1 : s.time - be.raisedAt;
        }

        @Override
        public void submit(AltarState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            if (IrisCompat.isRenderingShadowPass())
                return;
            if (s.blessed)
                blessing(pose, collector, s.time);
            double rise = s.rise;
            if (rise >= 0 && rise < RuinLayout.WHEEL_CLOSE + 25)
                collector.submitCustomGeometry(pose, RenderTypes.lightning(),
                        (matrix, out) -> raiseCourt(matrix, out, rise));
            if (s.ritualTicks <= 0)
                return;
            double age = s.duration - s.ritualTicks + s.time % 1.;
            if (s.grove) {
                collector.submitCustomGeometry(pose, RenderTypes.lightning(), (m,out) -> unseal(m,out,age));
                if (age > 56)
                    collector.submitCustomGeometry(pose, RenderTypes.entityCutoutCull(TUFF), (m,out) -> fragments(m,out,age));
                return;
            }
            float prog = (float) clamp(age / 100., 0., 1.);
            float orbY = 1.35f + prog * 3.8f;
            int mainCol = s.ascended ? 0xAD69FE : 0x24D9C7;
            int gold = 0xF5D270;
            crystal(pose, collector, orbY, .30f + .18f * prog, .45f + .25f * prog, s.time * .14, mainCol, gold);
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                ring(matrix, out, 0.5f, orbY, 0.5f, 0.9f + 0.7f * prog, 0.055f, 8, 0.35, s.time * 0.16, gold, 0.42);
                ring(matrix, out, 0.5f, 1.05f, 0.5f, 1.4f + 3.4f * prog, 0.075f, 12, 0.0, -s.time * 0.06, mainCol,
                        0.46);
                pillar(matrix, out, 0.5f, 1.0f, 0.5f, 14.0f * prog, 0.16f + 0.14f * prog, s.time * 0.12, mainCol,
                        0.28 * prog);
            });
        }
    }

    static final class PylonState extends BlockEntityRenderState {
        int chargeTicks;
        double time;
    }

    static final class PylonRenderer implements BlockEntityRenderer<PylonEntity, PylonState> {
        PylonRenderer(BlockEntityRendererProvider.Context ctx) {
        }

        @Override
        public PylonState createRenderState() {
            return new PylonState();
        }

        @Override
        public void extractRenderState(PylonEntity be, PylonState s, float partial, Vec3 camPos,
                ModelFeatureRenderer.CrumblingOverlay overlay) {
            BlockEntityRenderState.extractBase(be, s, overlay);
            s.chargeTicks = be.chargeTicks();
            s.time = (be.getLevel() != null ? be.getLevel().getGameTime() : 0L) + partial;
        }

        @Override
        public void submit(PylonState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            if (s.chargeTicks <= 0 || IrisCompat.isRenderingShadowPass())
                return;
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                double fade = Easing.smooth(s.chargeTicks / 20.0);
                double pulse = 0.88 + 0.12 * sin(s.time * 0.24);
                float h = (float) (10.5 * (0.35 + 0.65 * fade));
                float outerR = (float) (0.25 * (0.85 + 0.15 * fade) * (0.94 + 0.06 * sin(s.time * 0.30)));
                float coreR = (float) (0.10 * (0.85 + 0.15 * fade));
                pillar(matrix, out, 0.5f, 1.0f, 0.5f, h, outerR, s.time * 0.10, 0x62E6FF, 0.30 * fade * pulse);
                pillar(matrix, out, 0.5f, 1.0f, 0.5f, h, coreR, -s.time * 0.14, 0xFFFFFF, 0.47 * fade * pulse);
                ring(matrix, out, 0.5f, 1.35f, 0.5f, 0.85f, 0.05f, 8, 0.2, s.time * 0.15, 0xF5D270, 0.48 * fade);
            });
        }
    }

    static final class TrophyState extends BlockEntityRenderState {
        boolean blessed;
        double time;
    }

    static final class TrophyRenderer implements BlockEntityRenderer<TrophyEntity, TrophyState> {
        TrophyRenderer(BlockEntityRendererProvider.Context ctx) {
        }

        @Override
        public TrophyState createRenderState() {
            return new TrophyState();
        }

        @Override
        public void extractRenderState(TrophyEntity be, TrophyState s, float partial, Vec3 camPos,
                ModelFeatureRenderer.CrumblingOverlay overlay) {
            s.blessed = be.getBlockState().getValue(ModBlocks.BLESSED);
            BlockEntityRenderState.extractBase(be, s, overlay);
            s.time = (be.getLevel() != null ? be.getLevel().getGameTime() : 0L) + partial;
        }

        @Override
        public void submit(TrophyState s, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            if (IrisCompat.isRenderingShadowPass())
                return;
            if (s.blessed)
                blessing(pose, collector, s.time);
            float cy = (float) (1.13 + .055 * sin(s.time * .08));
            crystal(pose, collector, cy, .22f, .29f, s.time * .05, 0xBC82FF, 0x66EFE0);
            collector.submitCustomGeometry(pose, RenderTypes.lightning(), (matrix, out) -> {
                ring(matrix, out, 0.5f, cy, 0.5f, 0.56f, 0.032f, 8, 0.55, s.time * 0.06, 0xF5C05D, 0.44);
                ring(matrix, out, 0.5f, cy, 0.5f, 0.44f, 0.025f, 8, -0.75, -s.time * 0.08, 0x88DDFF, 0.37);
            });
        }
    }
}
