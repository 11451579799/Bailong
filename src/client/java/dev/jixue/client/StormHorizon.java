package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.Jixue;
import dev.jixue.combat.FrostPattern;
import dev.jixue.combat.Presentation;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import org.joml.Vector3f;
import static java.lang.Math.*;

/** Camera-relative weather. The render callback only consumes extracted values. */
final class StormHorizon {
    private static final int LIGHT = LightCoordsUtil.FULL_BRIGHT;

    private record Lash(FrostPattern swing, long tick) {}
    private record Frame(RainCourt.Frame rain, List<Lash> arcs, Vec3 distant, double time,
                         float radius, double shade, boolean shaders, boolean nativeSky) {}
    private static final ContextKey<Frame> FRAME = new ContextKey<>(Jixue.id("storm_horizon"));
    private static final List<Lash> lashes = new java.util.ArrayList<>();

    static void reset() {
        lashes.clear();
        RainCourt.reset();
    }

    static void lash(FrostPattern swing, long tick) {
        lashes.add(new Lash(swing, tick));
    }

    private static void arc(PoseStack.Pose m, VertexConsumer out, FrostPattern p, Vec3 camera, double age) {
        Vec3 base = p.center().subtract(camera).add(0, -.35, 0);
        Vec3 prev = base;
        double fade = min(1, (9 - age) / 4);
        for (int i = 1; i <= 32; i++) {
            double t = i / 32., r = p.radius() * t;
            float sweep = (float) (1.1 - .29 * age + .9 * (1 - t) + .16 * sin(10*t - age));
            Vec3 point = base.add(p.axis().yRot(sweep).scale(r)).add(0,
                    .48 * sin(9*t - age) + (i % 2 == 0 ? .065 : -.065), 0);
            int tint = i % 5 == 0 ? 0xffcb57 : i % 2 == 0 ? 0x83feff : 0xf4ffff;
            VoxelDraw.bar(m, out, (float)prev.x, (float)prev.y, (float)prev.z,
                    (float)point.x, (float)point.y, (float)point.z, .036f, tint, fade, fade);
            if (i % 3 == 0)
                VoxelDraw.box(m, out, (float)point.x, (float)point.y, (float)point.z,
                        .085f, .09f, .085f, 0x5fbdff, fade);
            prev = point;
        }
    }

    private static final Vector3f INK = new Vector3f(.016f, .073f, .081f);
    private static final Vector3f STORM_SKY = new Vector3f(.038f, .067f, .17f);

    static void extract(ExtractLevelRenderStateEvent event) {
        var state = event.getRenderState();
        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var rain = RainCourt.extract(partialTick);
        long now = event.getLevel().getGameTime();
        if (!lashes.isEmpty())
            lashes.removeIf(l -> now < l.tick || now - l.tick >= 9);
        Vec3 distant = BossAtmosphere.distant();
        float ink = (float) RainCourt.ink();
        float shade = (float) Presentation.skyCover(BossAtmosphere.stormCover(), ink);
        if (rain == null && lashes.isEmpty() && distant == null && shade <= 0) {
            state.setRenderData(FRAME, null);
            return;
        }

        var mc = Minecraft.getInstance();
        boolean shaders = IrisCompat.isShaderPackInUse();
        boolean nativeSky = mc.options.improvedFog().get() && !shaders;
        if (shade > 0) {
            var sky = state.skyRenderState;
            if (sky.skyColor != null)
                sky.skyColor = new Vector3f(sky.skyColor).lerp(STORM_SKY, shade).lerp(INK, ink);
            sky.rainBrightness *= 1 - .98f * shade;
            if (nativeSky) {
                // 26.4 composites the sky (and OIT clouds) into distance fog. Keep its depth intact.
                sky.starBrightness *= 1 - shade;
                int tint = net.minecraft.util.ARGB.srgbLerp(shade, 0xffffffff, 0xff52638a);
                state.cloudColor = net.minecraft.util.ARGB.multiply(state.cloudColor, tint);
            }
        }
        float radius = max(28, min(112, mc.options.getEffectiveRenderDistance() * 11));
        state.setRenderData(FRAME, new Frame(rain, List.copyOf(lashes), distant, now + (double) partialTick,
                radius, shade, shaders, nativeSky));
    }

    static void submit(SubmitCustomGeometryEvent event) {
        var state = event.getLevelRenderState();
        var frame = state.getRenderData(FRAME);
        var camera = state.cameraRenderState.pos;
        if (frame == null || camera == null || IrisCompat.isRenderingShadowPass())
            return;
        var pose = event.getPoseStack();
        var collector = event.getSubmitNodeCollector();
        if (frame.rain != null)
            RainCourt.submit(frame.rain, camera, pose, collector);
        if (!frame.arcs.isEmpty()) {
            EffectBatch.GLOW.submit(collector, pose, (m, out) -> {
                for (Lash lash : frame.arcs)
                    arc(m, out, lash.swing, camera, frame.time - lash.tick);
            });
        }
        // Some Iris packs interpret emissive entity materials as additive light.
        // Cloud cover and the distant silhouette must absorb daylight.
        var type = RenderTypes.entityTranslucent(StormClouds.SNOW);
        if (frame.shade > .01 && !frame.nativeSky) {
            var dome = frame.shaders ? type : RenderTypes.entityTranslucentEmissive(StormClouds.SNOW);
            collector.submitCustomGeometry(pose, dome,
                    (m, out) -> twilight(m, out, frame.radius, frame.shade));
        }
        if (frame.distant == null || frame.shade > .1)
            return;
        Vec3 offset = frame.distant.subtract(camera);
        double gain = Presentation.horizon(offset.length());
        if (gain < .01)
            return;
        // Project inside view distance at the same angular size. Foreground depth still occludes it.
        float scale = (float) min(1, frame.radius / (offset.length() + 65));
        pose.pushPose();
        pose.translate(offset.x * scale, offset.y * scale, offset.z * scale);
        pose.scale(scale, scale, scale);
        pose.rotate(new org.joml.Quaternionf().rotationY((float) atan2(-offset.x, -offset.z)));
        collector.submitCustomGeometry(pose, type,
                (m, out) -> tempest(m, out, frame.time, gain));
        pose.popPose();
    }

    // Sky skirt for shader packs that replace vanilla celestial colours or disabled Improved Fog.
    // Alpha falls to zero at the horizon. Neither fog nor the world lightmap is modified.
    private static void twilight(PoseStack.Pose m, VertexConsumer out, float r, double shade) {
        int low = VoxelDraw.packArgb(0x344d89, 0);
        int high = VoxelDraw.packArgb(0x202758, .94 * shade);
        int zenith = VoxelDraw.packArgb(0x0f1438, .98 * shade);
        for (int j = 0; j < 24; j++) {
            double angle = j * PI / 12;
            float x = r * (float) sin(angle), z = r * (float) cos(angle);
            float u = r * (float) sin(angle + PI / 12), v = r * (float) cos(angle + PI / 12);
            float y = r * .29f;
            VoxelDraw.texFace(m, out, LIGHT, u,0,v, x,0,z, x,y,z, u,y,v, low, high, 0,-1,0);
            VoxelDraw.texFace(m, out, LIGHT, u,y,v, x,y,z, 0,r,0, 0,r,0, high, zenith, 0,-1,0);
        }
    }

    private static void tempest(PoseStack.Pose m, VertexConsumer out, double t, double alpha) {
        double bolt = t % 118;
        for (int arm = 0; arm < 6; arm++) {
            for (int j = 0; j < 10; j++) {
                double a = arm * PI / 3 + t * .007 + j * .215;
                double r = 13 + j * 5.4, h = 146 + 3 * sin(a * 3) + j * 1.15;
                int tint = j < 2 ? 0x466ab0 : j % 3 == 1 ? 0x293565 : 0x192447;
                block(m,out,r * sin(a),h,r * cos(a),9 + j * 1.45,6 + j * .64,a,
                        tint, j < 2 ? 0x96edff : 0x6176ab, alpha * (.97 - .043 * j));
            }
        }
        if (bolt < 9) {
            double x = 23 * sin(floor(t / 118) * 2.4);
            for (int i = 0; i < 19; i++) {
                x += 1.35 * sin(i * 4 + floor(bolt / 3));
                block(m,out,x,146 - 6.1 * i,20,1.6,6.4,0,0x8adfff,0xe3ffff,alpha * (1 - bolt / 10));
            }
        }
        // Long taper, crested neck and swept antlers, kept below the rotating eye.
        double x = 24 * sin(t * .013), y = 88 + 2 * cos(t * .023);
        for (int i = 0; i < 54; i++) {
            double u = i / 53., px = x + 37 - 1.44 * i;
            double py = y - 5 * sin(u * 11) + 3.6 * sin(u * 17 + t * .052);
            double z = 8 + 9 * cos(11 * u + t * .027);
            double w = 5 - 3.8 * u * u;
            block(m,out,px,py,z,w,w,0,0x101634,0x4c68a5,alpha);
            if (i % 3 == 0 && i < 42)
                block(m,out,px - .75,py + w,z,w * .48,w * .42,0,0x26315c,0x73b2ee,alpha);
            if (i == 9 || i == 32) {
                for (int side = -1; side <= 1; side += 2) {
                    block(m,out,px - 1,py - 3,z + side * 2,2.4,4.6,0,0x111b38,0x315580,alpha);
                    block(m,out,px + 1,py - 4,z + side * 2,3.2,1.9,0,0x111b38,0x315580,alpha);
                }
            }
            if (i == 0) {
                block(m,out,px,py - .5,z,6,6,0,0x0e1430,0x597db6,alpha);
                block(m,out,px + 5,py,z,5.5,3.6,0,0x111b38,0x355788,alpha);
                block(m,out,px + 2,py + 3,z + 3,1.3,1,0,0x79ffff,0xffffff,alpha);
                for (int j = 0; j < 9; j++)
                    block(m,out,px + 5 - j,py - 1 - 2 * sin(j * .42),z + 4,1.4,1.2,0,0x1d3356,0x83cbf5,alpha);
                for (int k = 0; k < 6; k++)
                    block(m,out,px - k,py + 5 + k * .68,z,1.5,1.65,0,0x192443,0x628bd1,alpha);
            }
        }
    }

    private static void block(PoseStack.Pose m, VertexConsumer out, double x, double y, double z,
            double w, double h, double a, int side, int cap, double alpha) {
        VoxelDraw.texturedBox(m, out, LIGHT, (float) x, (float) y, (float) z,
                (float) sin(a), (float) cos(a), (float) w, (float) h, 0,
                VoxelDraw.packArgb(side, alpha), VoxelDraw.packArgb(cap, alpha), true);
    }
}
