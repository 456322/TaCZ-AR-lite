package dev.taczarlite;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.joml.Vector4f;
import org.joml.Vector3f;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.taczarlite.mixin.BufferBuilderAccessor;
import org.lwjgl.system.MemoryStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.nio.ByteOrder;

import static java.lang.invoke.MethodType.methodType;

/** Optional Sodium/Embeddium bulk API. Use the active Iris format and its own tangent calculation. */
final class PackWriter {
    private static final String API = "net.caffeinemc.mods.sodium.api.vertex.";
    private static final String IRIS = "net.irisshaders.iris.vertices.";
    private static final Bridge BRIDGE = resolve();

    private PackWriter() {}

    private record Bridge(VertexFormat entity, MethodHandle level, MethodHandle tryOf, MethodHandle push,
                          MethodHandle tangent, MethodHandle entityId, MethodHandle blockId, MethodHandle itemId) {}

    private static Bridge resolve() {
        if (ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) return null;
        try {
            var lookup = MethodHandles.publicLookup();
            var writer = Class.forName(API + "buffer.VertexBufferWriter");
            var entity = (VertexFormat) Class.forName(IRIS + "IrisVertexFormats").getField("ENTITY").get(null);
            if (entity == null || !Platform.entityLayout(entity)) return null;
            var level = lookup.findStaticGetter(Class.forName(IRIS + "ImmediateState"), "isRenderingLevel", boolean.class);
            var tryOf = lookup.findStatic(writer, "tryOf", methodType(writer, VertexConsumer.class))
                    .asType(methodType(Object.class, VertexConsumer.class));
            Class<?> format = VertexFormat.class;
            Object source = entity;
            try {
                writer.getMethod("push", MemoryStack.class, long.class, int.class, format);
            } catch (NoSuchMethodException legacy) {
                format = Class.forName(API + "format.VertexFormatDescription");
                var registry = Class.forName(API + "format.VertexFormatRegistry");
                var instance = registry.getMethod("instance").invoke(null);
                var get = registry.getMethod("get", VertexFormat.class);
                source = get.invoke(instance, source);
            }
            var stateType = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState");
            Object state = stateType.getField("INSTANCE").get(null);
            Class<?>[] args = new Class<?>[18];
            java.util.Arrays.fill(args, float.class);
            var tangent = lookup.findStatic(Class.forName(IRIS + "NormalHelper"), "computeTangent", methodType(int.class, args));
            var push = lookup.findVirtual(writer, "push", methodType(void.class, MemoryStack.class, long.class, int.class, format));
            push = MethodHandles.insertArguments(push, 4, source)
                    .asType(methodType(void.class, VertexConsumer.class, MemoryStack.class, long.class, int.class));
            return new Bridge(entity, level, tryOf, push, tangent,
                    lookup.findVirtual(stateType, "getCurrentRenderedEntity", methodType(int.class)).bindTo(state),
                    lookup.findVirtual(stateType, "getCurrentRenderedBlockEntity", methodType(int.class)).bindTo(state),
                    lookup.findVirtual(stateType, "getCurrentRenderedItem", methodType(int.class)).bindTo(state));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unsupported) {
            return null;
        }
    }

    static VertexFormat entityFormat() { return BRIDGE.entity; }

    static boolean accepts(VertexConsumer out) {
        if (BRIDGE == null || Platform.packBuffer(out) == null) return false;
        try {
            return (boolean) BRIDGE.level.invokeExact() && (Object) BRIDGE.tryOf.invokeExact(out) == out;
        } catch (Throwable failure) {
            if (failure instanceof Error error && !(error instanceof LinkageError)) throw error;
            return false;
        }
    }

    static long ids() {
        try {
            return ((int) BRIDGE.entityId.invokeExact() & 65535L)
                    | (((int) BRIDGE.blockId.invokeExact() & 65535L) << 16)
                    | (((int) BRIDGE.itemId.invokeExact() & 65535L) << 32);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    static int tangent(Vector3f n, Vector4f a, Vector4f b, Vector4f c, float[] uv, int i) {
        try {
            return (int) BRIDGE.tangent.invokeExact(n.x, n.y, n.z,
                    a.x, a.y, a.z, uv[i], uv[i+1], b.x, b.y, b.z, uv[i+2], uv[i+3],
                    c.x, c.y, c.z, uv[i+4], uv[i+5]);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean aligned(VertexConsumer out) {
        BufferBuilder builder = Platform.packBuffer(out);
        if (builder == null || builder.getClass() != BufferBuilder.class) return false;
        BufferBuilderAccessor a = (BufferBuilderAccessor) builder;
        return a.taczArLite$isBuilding() && a.taczArLite$mode() == VertexFormat.Mode.QUADS
                && a.taczArLite$format() == BRIDGE.entity && (a.taczArLite$getVertices() & 3) == 0
                && Platform.packAligned(a);
    }

    // A failed push can already have reserved output. Never replay partially written geometry.
    static void push(VertexConsumer out, long address, int count) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            BRIDGE.push.invokeExact(out, stack, address, count);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new IllegalStateException("Cannot submit TaCZ entity vertices", ex);
        }
    }
}
