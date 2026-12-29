package dev.jixue.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import dev.jixue.client.DragonRig;
import java.util.List;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderTypeFeatureRenderer.class)
abstract class DragonRigMixin {
    @Inject(method = "executeGroup", at = @At("RETURN"))
    private void jixue$drawRings(FeatureFrameContext context, OitStage stage, RenderPass pass, int group,
            List<?> submits, boolean flag, CallbackInfo ci) {
        if ((Object) this instanceof CustomFeatureRenderer)
            DragonRig.executeRig(submits, stage, pass);
    }
}
