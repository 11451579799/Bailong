package dev.jixue.preview.mixin;

import dev.jixue.preview.Studio;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Preserve vanilla picking between frames. Input, network and game ticks still run every time. */
@Mixin(Minecraft.class)
public abstract class BalanceFramesMixin {
    @Unique private int jixue$frames;
    @Unique private long jixue$presentStart;
    @Unique private static final String JIXUE_PRESENT = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V";

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = JIXUE_PRESENT))
    private void jixue$beginPresent(boolean tick, CallbackInfo ci) {
        if (Studio.TIMING)
            jixue$presentStart = System.nanoTime();
    }

    @Inject(method = "renderFrame", at = @At(value = "INVOKE", target = JIXUE_PRESENT, shift = At.Shift.AFTER))
    private void jixue$endPresent(boolean tick, CallbackInfo ci) {
        if (Studio.TIMING)
            Studio.presentNanos += System.nanoTime() - jixue$presentStart;
    }

    @Shadow private void pick(float partialTick) { throw new AssertionError(); }

    @Inject(method = "renderFrame", at = @At("HEAD"), cancellable = true)
    private void jixue$limitFrames(boolean tick, CallbackInfo ci) {
        if (Studio.balanceSprint && tick && ++jixue$frames % 8 != 0) {
            pick(((Minecraft) (Object) this).getDeltaTracker().getGameTimeDeltaPartialTick(false));
            ci.cancel();
        }
    }
}
