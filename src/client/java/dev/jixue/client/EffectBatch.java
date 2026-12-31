package dev.jixue.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.jixue.Jixue;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import org.joml.Matrix4f;

/**
 * Composite ground paint and additive strokes after deferred shading, before the hand.
 * Each material streams into one unsorted draw, sharing the world's depth attachment.
 */
public final class EffectBatch {
    static final EffectBatch GLOW = new EffectBatch(RenderTypes.lightning(), RenderTypes.lightning());
    // Iris expands entity vertices for its material pass. Only POSITION_COLOR is
    // shared by the world builder and the post-composite vanilla pipeline.
    static final EffectBatch FROST = new EffectBatch(RenderTypes.entityTranslucent(StormClouds.SNOW), RenderTypes.debugQuads());

    private final RenderType vanilla, type;
    private StagedVertexBuffer buffer;
    private StagedVertexBuffer.Draw draw;
    private VertexConsumer vertices;
    private PreparedRenderType state;
    private RenderPipeline scaled;
    private static final Matrix4f VIEW = new Matrix4f(), UV = new Matrix4f();
    private static final GpuTextureView[] NO_DEPTH = {};
    private static float scale;

    private EffectBatch(RenderType vanilla, RenderType type) {
        this.vanilla = vanilla;
        this.type = type;
    }

    void submit(SubmitNodeCollector collector, PoseStack stack, SubmitNodeCollector.CustomGeometryRenderer geometry) {
        if (!IrisCompat.isShaderPackInUse()) {
            collector.submitCustomGeometry(stack, vanilla, geometry);
            return;
        }
        if (IrisCompat.isRenderingShadowPass()) return;
        collector.submitCustomGeometry(stack, type, (pose, ignored) -> {
            if (vertices == null) {
                if (FROST.vertices == null && GLOW.vertices == null) {
                    scale = SceneDepth.scale();
                    if (scale < 1) VIEW.set(RenderSystem.getModelViewStack());
                }
                if (buffer == null) buffer = new StagedVertexBuffer(() -> "Jixue effects", 262144);
                draw = buffer.appendDraw(type.format(), type.primitiveTopology());
                vertices = buffer.getVertexBuilder(draw);
                // Capture camera rotation before LevelRenderer restores the model-view stack.
                if (scale == 1) state = type.prepare();
            }
            geometry.render(pose, vertices);
        });
    }

    public static void flush(RenderTarget target) {
        if (GLOW.vertices == null && FROST.vertices == null) return;
        try {
            if (FROST.vertices != null) FROST.buffer.upload();
            if (GLOW.vertices != null) GLOW.buffer.upload();
            if (FROST.empty() && GLOW.empty()) return;
            if (scale < 1) {
                var textures = List.of(new PreparedRenderType.Texture("SceneDepth", target.getDepthTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST)));
                float sx = (int) (target.width * scale) / (float) target.width;
                float sy = (int) (target.height * scale) / (float) target.height;
                var transform = RenderSystem.getDynamicUniforms().writeTransform(VIEW, UV.scaling(sx, sy, 1));
                FROST.bindDepth(transform, textures);
                GLOW.bindDepth(transform, textures);
            }
            try (var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Jixue effects", scale < 1 ? RenderPassLayouts.COLOR_ONLY : RenderPassLayouts.COLOR_DEPTH,
                    target.getColorTextureView(), scale < 1 ? NO_DEPTH
                            : new GpuTextureView[]{target.getDepthTextureView()})) {
                FROST.draw(pass);
                GLOW.draw(pass);
            }
        } finally {
            FROST.end();
            GLOW.end();
        }
    }

    private void bindDepth(GpuBufferSlice transform, List<PreparedRenderType.Texture> textures) {
        if (empty()) return;
        if (scaled == null) {
            var base = type.prepare().pipelineProvider().apply(null);
            var builder = RenderPipeline.builder()
                    .withLocation(Jixue.id(this == FROST ? "pipeline/frost" : "pipeline/glow"))
                    .withVertexShader("core/rendertype_lightning")
                    .withFragmentShader(Jixue.id("core/scene_depth"))
                    .withVertexBinding(0, type.format()).withPrimitiveTopology(type.primitiveTopology())
                    .withColorTargetState(base.getColorTargetStates().getFirst())
                    .withCull(false).withDepthStencilState(Optional.empty());
            RenderTypes.lightning().prepare().pipelineProvider().apply(null).getBindGroupLayouts()
                    .forEach(builder::withBindGroupLayout);
            scaled = builder.withBindGroupLayout(BindGroupLayout.builder()
                    .withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER).build()).build();
        }
        state = new PreparedRenderType("Jixue scaled effects", ignored -> scaled, transform, textures);
    }

    // Upload closes the builder before the vertex count is available.
    private boolean empty() {
        return draw == null || draw.isEmpty();
    }

    private void draw(RenderPass pass) {
        if (!empty()) state.drawFromBuffer(buffer.getExecuteInfo(draw), pass);
    }

    private void end() {
        if (vertices == null) return;
        state = null;
        vertices = null;
        draw = null;
        buffer.endFrame();
    }

    public static void close() {
        FROST.release();
        GLOW.release();
    }

    private void release() {
        end();
        if (buffer != null) buffer.close();
        buffer = null;
    }
}
