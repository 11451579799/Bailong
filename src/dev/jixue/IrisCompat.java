package dev.jixue;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Zero-hard-dependency reflection/MethodHandle bridge to Iris Shaders' public {@code IrisApi}.
 * Safely degrades to {@code false} when Iris is not installed or its API signature differs.
 */
final class IrisCompat {
    private static final Object API;
    private static final MethodHandle IS_SHADER_IN_USE;
    private static final MethodHandle IS_SHADOW_PASS;

    static {
        Object api = null;
        MethodHandle shaderInUse = null;
        MethodHandle shadowPass = null;
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodHandle getInstance = lookup.findStatic(apiClass, "getInstance", MethodType.methodType(apiClass));
            api = getInstance.invoke();
            if (api != null) {
                MethodHandle rawInUse = lookup.findVirtual(apiClass, "isShaderPackInUse",
                        MethodType.methodType(boolean.class));
                MethodHandle rawShadow = lookup.findVirtual(apiClass, "isRenderingShadowPass",
                        MethodType.methodType(boolean.class));
                shaderInUse = rawInUse.bindTo(api);
                shadowPass = rawShadow.bindTo(api);
            }
        } catch (Throwable ignored) {
            api = null;
            shaderInUse = null;
            shadowPass = null;
        }
        API = api;
        IS_SHADER_IN_USE = shaderInUse;
        IS_SHADOW_PASS = shadowPass;
    }

    private IrisCompat() {
    }

    static boolean isShaderPackInUse() {
        if (API == null || IS_SHADER_IN_USE == null)
            return false;
        try {
            return (boolean) IS_SHADER_IN_USE.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isRenderingShadowPass() {
        if (API == null || IS_SHADOW_PASS == null)
            return false;
        try {
            return (boolean) IS_SHADOW_PASS.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Shadow-pass dragon body LOD: keeps the skull, limb cores, even spine rings, central tail shaft,
     * and tail tip while skipping fine head accessories, pearl, odd spine rings, and side ribbons.
     * Under soft PCF shader shadows the silhouette is indistinguishable at ~50% fewer shadow vertices.
     */
    static boolean shouldDrawPartInShadow(int partIndex) {
        if (partIndex == Flight.HEAD || partIndex == Flight.TRAIN || partIndex == Flight.TIP)
            return true;
        if (partIndex == Flight.PEARL || partIndex <= 6)
            return false;
        if (partIndex == Flight.TRAIN + 1 || partIndex == Flight.TRAIN + 2)
            return false;
        return partIndex < 23 || (partIndex & 1) == 0;
    }
}
