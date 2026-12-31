package dev.jixue.client;

import dev.jixue.flight.Flight;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Zero-hard-dependency reflection/MethodHandle bridge to Iris Shaders' public {@code IrisApi}.
 * Safely degrades to {@code false} when Iris is not installed or its API signature differs.
 */
final class IrisCompat {
    private static final MethodHandle SHADERS, SHADOW;

    static {
        MethodHandle shaders = null, shadow = null;
        try {
            var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            var lookup = MethodHandles.publicLookup();
            var instance = lookup.findStatic(api, "getInstance", MethodType.methodType(api)).invoke();
            var flag = MethodType.methodType(boolean.class);
            shaders = lookup.findVirtual(api, "isShaderPackInUse", flag).bindTo(instance);
            shadow = lookup.findVirtual(api, "isRenderingShadowPass", flag).bindTo(instance);
        } catch (Throwable ignored) {
            shaders = shadow = null;
        }
        SHADERS = shaders;
        SHADOW = shadow;
    }

    private IrisCompat() {}

    static boolean isShaderPackInUse() {
        return query(SHADERS);
    }

    static boolean isRenderingShadowPass() {
        return query(SHADOW);
    }

    private static boolean query(MethodHandle flag) {
        try {
            return flag != null && (boolean) flag.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    // The first ring submits a continuous silhouette for the whole spine.
    static boolean shouldDrawPartInShadow(int partIndex) {
        return partIndex == Flight.HEAD || partIndex == Flight.TRAIN || partIndex == Flight.TIP
                || partIndex == Flight.segment[0] || partIndex >= 7 && partIndex < 23;
    }
}
