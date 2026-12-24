package dev.jixue.mixin;

import dev.jixue.BossAtmosphere;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
    @Inject(method = "setupFog", at = @At("RETURN"))
    private void jixue$applyArenaFog(Camera camera, int renderDistance, DeltaTracker deltaTracker, float darkenWorld,
            ClientLevel level, boolean bossFog, CallbackInfoReturnable<FogData> cir) {
        BossAtmosphere.applyFog(cir.getReturnValue());
    }
}
