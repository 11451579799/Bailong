package dev.jixue.mixin;

import dev.jixue.config.BossConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Check at extraction time so a live mode change also hides a hint already on screen. */
@Mixin(Hud.class)
public abstract class CombatOverlayMixin {
    @Shadow private Component overlayMessageString;

    @Inject(method = "extractOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void jixue$filterGuidance(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (BossConfig.get().hudHintLevel() != BossConfig.HudHintLevel.FULL && overlayMessageString != null
                && overlayMessageString.getContents() instanceof TranslatableContents text
                && text.getKey().startsWith("combat.jixue."))
            ci.cancel();
    }
}
