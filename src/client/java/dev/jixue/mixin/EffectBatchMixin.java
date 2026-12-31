package dev.jixue.mixin;

import dev.jixue.client.EffectBatch;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class EffectBatchMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Z)V",
            shift = At.Shift.AFTER))
    private void jixue$glow(CallbackInfo ci) {
        EffectBatch.flush(((GameRenderer)(Object)this).mainRenderTarget());
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void jixue$close(CallbackInfo ci) {
        EffectBatch.close();
    }
}
