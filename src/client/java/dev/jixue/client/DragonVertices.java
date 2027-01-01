package dev.jixue.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.ARGB;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** One render-thread scratch stream. Iris supplies the entity serializer to Sodium. */
final class DragonVertices {
    private static final int CAPACITY = 256; // Always flush whole quads.
    private static final int STRIDE = DefaultVertexFormat.ENTITY.getVertexSize();
    private static final Sodium API = Sodium.load();
    private ByteBuffer buffer;
    private VertexConsumer consumer;
    private Object writer;
    private int count;

    // Keep Sodium optional, just like IrisCompat. Resolve its public API once.
    private record Sodium(MethodHandle find, MethodHandle write, MethodHandle pack, MethodHandle push) {
        static Sodium load() {
            try {
                var lookup = MethodHandles.publicLookup();
                var writer = Class.forName("net.caffeinemc.mods.sodium.api.vertex.buffer.VertexBufferWriter");
                var entity = Class.forName("net.caffeinemc.mods.sodium.api.vertex.format.common.EntityVertex");
                var normal = Class.forName("net.caffeinemc.mods.sodium.api.util.NormI8");
                if (entity.getField("STRIDE").getInt(null) != STRIDE || entity.getField("FORMAT").get(null) != DefaultVertexFormat.ENTITY)
                    return null;
                return new Sodium(
                        lookup.findStatic(writer, "sodium$tryOf", MethodType.methodType(writer, VertexConsumer.class))
                                .asType(MethodType.methodType(Object.class, VertexConsumer.class)),
                        lookup.findStatic(entity, "write", MethodType.methodType(void.class, long.class,
                                float.class, float.class, float.class, int.class, float.class, float.class,
                                int.class, int.class, int.class)),
                        lookup.findStatic(normal, "pack", MethodType.methodType(int.class, float.class, float.class, float.class)),
                        lookup.findVirtual(writer, "sodium$push", MethodType.methodType(void.class,
                                MemoryStack.class, long.class, int.class, VertexFormat.class))
                                .asType(MethodType.methodType(void.class, Object.class, MemoryStack.class,
                                        long.class, int.class, VertexFormat.class)));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }

    static boolean enabled() {
        return API != null && IrisCompat.isShaderPackInUse()
                && "Vulkan".equalsIgnoreCase(RenderSystem.getDevice().getDeviceInfo().backendName());
    }

    void begin(VertexConsumer consumer, boolean bulk) {
        this.consumer = consumer;
        count = 0;
        try {
            writer = bulk ? (Object) API.find.invokeExact(consumer) : null;
        } catch (Throwable unsupported) {
            writer = null;
        }
        if (writer != null && buffer == null) {
            buffer = ByteBuffer.allocateDirect(CAPACITY * STRIDE);
            System.getLogger("jixue").log(System.Logger.Level.DEBUG, "Using Sodium entity batches on Vulkan");
        }
    }

    boolean batching() {
        return writer != null;
    }

    // All four corners share one face normal, even for the curved silk and shadow strips.
    void quad(BakedQuad q, Vector3f a, Vector3f b, Vector3f c, Vector3f d,
            int color, int overlay, int light, Vector3f normal) {
        if (writer == null) {
            vertex(a, q.packedUV0(), color, overlay, light, normal);
            vertex(b, q.packedUV1(), color, overlay, light, normal);
            vertex(c, q.packedUV2(), color, overlay, light, normal);
            vertex(d, q.packedUV3(), color, overlay, light, normal);
            return;
        }
        try {
            int packed = (int) API.pack.invokeExact(normal.x, normal.y, normal.z);
            int abgr = ARGB.toABGR(color);
            long ptr = MemoryUtil.memAddress(buffer) + (long) count * STRIDE;
            write(ptr, a, q.packedUV0(), abgr, overlay, light, packed);
            write(ptr + STRIDE, b, q.packedUV1(), abgr, overlay, light, packed);
            write(ptr + 2L * STRIDE, c, q.packedUV2(), abgr, overlay, light, packed);
            write(ptr + 3L * STRIDE, d, q.packedUV3(), abgr, overlay, light, packed);
        } catch (Throwable ex) {
            throw new IllegalStateException("Writing dragon quad", ex);
        }
        count += 4;
        if (count == CAPACITY)
            flush();
    }

    private void vertex(Vector3f v, long uv, int color, int overlay, int light, Vector3f n) {
        consumer.addVertex(v.x, v.y, v.z, color, UVPair.unpackU(uv), UVPair.unpackV(uv), overlay, light, n.x, n.y, n.z);
    }

    private static void write(long ptr, Vector3f v, long uv, int color, int overlay, int light, int normal)
            throws Throwable {
        API.write.invokeExact(ptr, v.x, v.y, v.z, color, UVPair.unpackU(uv), UVPair.unpackV(uv), overlay, light, normal);
    }

    void flush() {
        if (count == 0)
            return;
        try (var stack = MemoryStack.stackPush()) {
            API.push.invokeExact(writer, stack, MemoryUtil.memAddress(buffer), count, DefaultVertexFormat.ENTITY);
            count = 0;
        } catch (Throwable ex) {
            throw new IllegalStateException("Submitting dragon vertices", ex);
        }
    }

    void end() {
        flush();
        consumer = null;
        writer = null;
    }
}
