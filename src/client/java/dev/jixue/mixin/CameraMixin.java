package dev.jixue.mixin;

import dev.jixue.client.CameraImpulse;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    @Final
    private static Vector3fc FORWARDS;
    @Shadow
    @Final
    private static Vector3fc UP;
    @Shadow
    @Final
    private static Vector3fc LEFT;
    @Shadow
    private float xRot;
    @Shadow
    private float yRot;
    @Shadow
    @Final
    private Quaternionf rotation;
    @Shadow
    @Final
    private Vector3f forwards;
    @Shadow
    @Final
    private Vector3f up;
    @Shadow
    @Final
    private Vector3f left;
    @Shadow
    private int matrixPropertiesDirty;

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void jixue$fovKick(float partialTicks, CallbackInfoReturnable<Float> cir) {
        CameraImpulse.advanceFrame();
        float delta = CameraImpulse.fovDelta();
        if (Math.abs(delta) > 1e-4f)
            cir.setReturnValue(Math.clamp(cir.getReturnValue() + delta, 30f, 120f));
    }

    @Inject(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;prepareCullFrustum()V"))
    private void jixue$applyShake(DeltaTracker deltaTracker, CallbackInfo ci) {
        float yaw = CameraImpulse.yawDeg();
        float pitch = CameraImpulse.pitchDeg();
        float roll = CameraImpulse.rollDeg();
        if (Math.abs(yaw) <= 1e-4f && Math.abs(pitch) <= 1e-4f && Math.abs(roll) <= 1e-4f)
            return;
        setRotation(this.yRot + yaw, Math.clamp(this.xRot + pitch, -89.5f, 89.5f));
        if (Math.abs(roll) > 1e-4f) {
            this.rotation.rotateZ((float) Math.toRadians(roll));
            FORWARDS.rotate(this.rotation, this.forwards);
            UP.rotate(this.rotation, this.up);
            LEFT.rotate(this.rotation, this.left);
            this.matrixPropertiesDirty |= 3;
        }
    }
}
