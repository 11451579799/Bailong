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
    @Shadow private void pick(float partialTick) { throw new AssertionError(); }

    @Inject(method = "renderFrame", at = @At("HEAD"), cancellable = true)
    private void jixue$limitFrames(boolean tick, CallbackInfo ci) {
        if (Studio.balanceSprint && tick && ++jixue$frames % 8 != 0) {
            pick(((Minecraft) (Object) this).getDeltaTracker().getGameTimeDeltaPartialTick(false));
            ci.cancel();
        }
    }
}
