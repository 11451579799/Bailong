package dev.jixue.client;

import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.SubmitNodeCollector;

public final class EffectTrial {
    public static volatile boolean enabled;
    public static volatile boolean backdrop;

    public static void init() {
        NeoForge.EVENT_BUS.addListener((SubmitCustomGeometryEvent ctx) -> {
            if (IrisCompat.isRenderingShadowPass()) return;
            if (backdrop) {
                var stack = ctx.getPoseStack();
                stack.pushPose();
                stack.rotate(ctx.getLevelRenderState().cameraRenderState.orientation);
                // Put the same two materials behind the dragon, inside the arena.
                EffectBatch.FROST.submit(ctx.getSubmitNodeCollector(), stack, (m, out) -> {
                    if (IrisCompat.isShaderPackInUse())
                        VoxelDraw.solidQuad(m, out, -22,-12,-32, 22,-12,-32, 22,12,-32, -22,12,-32, 0xd0fa0080);
                    else
                        VoxelDraw.texFace(m, out, net.minecraft.util.LightCoordsUtil.FULL_BRIGHT,
                                -22,-12,-32, 22,-12,-32, 22,12,-32, -22,12,-32, 0xd0fa0080, 0xd0fa0080, 0,0,1);
                });
                EffectBatch.GLOW.submit(ctx.getSubmitNodeCollector(), stack, (m, out) -> {
                    for (int x = -20; x <= 20; x += 2)
                        VoxelDraw.solidQuad(m, out, x,-12,-31, x+.3f,-12,-31, x+.3f,12,-31, x,12,-31, 0xff00ffff);
                });
                stack.popPose();
                return;
            }
            if (!enabled) return;
            for (int row = 0; row < 2; row++) {
                float y = 1 - 2 * row;
                SubmitNodeCollector.CustomGeometryRenderer ramp = (pose, out) -> {
                    for (int i = 0; i < 6; i++) {
                        float x = 2.5f - i;
                        int color = ((8 << i) - 1) << 24 | 0x36eaff;
                        VoxelDraw.solidQuad(pose, out, x-.4f,y-.4f,5, x-.4f,y+.4f,5,
                                x+.4f,y+.4f,5, x+.4f,y-.4f,5, color);
                    }
                };
                if (row == 0) ctx.getSubmitNodeCollector().submitCustomGeometry(ctx.getPoseStack(), RenderTypes.lightning(), ramp);
                else EffectBatch.GLOW.submit(ctx.getSubmitNodeCollector(), ctx.getPoseStack(), ramp);
            }
        });
    }
}
