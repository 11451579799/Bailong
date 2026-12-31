package dev.jixue.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;

/** Only integrated SR profiles leave a reduced world viewport inside a full-size depth texture. */
final class SceneDepth {
    private static final MethodHandle SCALE, PROFILE;
    private static boolean disabled;
    static {
        MethodHandle scale = null, profile = null;
        if (FabricLoader.getInstance().isModLoaded("super_resolution")) {
            try {
                var lookup = MethodHandles.publicLookup();
                scale = lookup.findStatic(Class.forName("io.homo.superresolution.common.minecraft.handler.RenderHandlerManager"),
                        "getScaleFactor", MethodType.methodType(float.class));
                profile = lookup.findStatic(Class.forName("io.homo.superresolution.common.minecraft.handler.shadercompat.ShaderCompatHandler"),
                        "getCurrentLevelCompatConfig", MethodType.methodType(Optional.class));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                System.getLogger(SceneDepth.class.getName()).log(System.Logger.Level.WARNING,
                        "Cannot access Super Resolution viewport", error);
            }
        }
        SCALE = scale;
        PROFILE = profile;
    }

    private SceneDepth() {}

    static float scale() {
        if (disabled || PROFILE == null || SCALE == null) return 1;
        try {
            if (((Optional<?>) PROFILE.invokeExact()).isEmpty()) return 1;
            float scale = (float) SCALE.invokeExact();
            return scale > 0 && scale < 1 ? scale : 1;
        } catch (Throwable error) {
            if (error instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            disabled = true;
            System.getLogger(SceneDepth.class.getName()).log(System.Logger.Level.WARNING,
                    "Super Resolution viewport query failed, using full resolution", error);
            return 1;
        }
    }
}
