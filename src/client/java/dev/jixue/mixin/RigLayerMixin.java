package dev.jixue.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.jixue.client.DragonRig;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PreparedRenderType.class)
abstract class RigLayerMixin {
    @Inject(method = "draw", at = @At("TAIL"))
    private void jixue$finishLayer(StagedVertexBuffer.ExecuteInfo info, RenderPass pass,
            RenderPipeline pipeline, CallbackInfo ci) {
        DragonRig.finishLayer((PreparedRenderType) (Object) this, pass);
    }
}
