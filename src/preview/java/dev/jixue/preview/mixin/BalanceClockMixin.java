package dev.jixue.preview.mixin;

import dev.jixue.preview.Studio;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fabric's client game test synchronizes one client tick, one server tick and one test step.
 * During a sprint supply one normal tick of game time without waiting for the wall clock. */
@Mixin(DeltaTracker.Timer.class)
public abstract class BalanceClockMixin {
    @Shadow private long lastMs;

    @Inject(method = "advanceGameTime", at = @At("HEAD"))
    private void jixue$step(long now, CallbackInfoReturnable<Integer> result) {
        if (Studio.balanceSprint)
            lastMs = now - 50;
    }
}
