package dev.jixue.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(RenderType.class)
public interface RigTransformAccessor {
    @Invoker("writeDynamicTransforms")
    GpuBufferSlice jixue$writeTransform(Matrix4f matrix);
}
