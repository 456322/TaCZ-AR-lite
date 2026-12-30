package dev.taczarlite;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.tacz.guns.compat.iris.IrisCompat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import dev.taczarlite.mixin.BufferBuilderAccessor;

import java.util.function.Consumer;

final class Platform {
    private Platform() {}

    static boolean disabled() {
        return Boolean.getBoolean("taczarlite.disabled");
    }

    static boolean arPresent() {
        return ModList.get().isLoaded("acceleratedrendering");
    }

    static boolean shaderLoaderPresent() {
        return ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
    }

    static MultiBufferSource handSource(MultiBufferSource source) {
        return source instanceof com.tacz.guns.compat.iris.IUnflushableWrapper wrapper
                ? wrapper.tacz$getWrapped() : null;
    }

    static boolean packActive() {
        return IrisCompat.isUsingRenderPack();
    }

    static boolean shadowPass() {
        return IrisCompat.isRenderShadow();
    }

    static BufferBuilder packBuffer(VertexConsumer consumer) {
        return consumer.getClass() == BufferBuilder.class ? (BufferBuilder) consumer : null;
    }

    static final int PACK_STRIDE = 54;

    static boolean entityLayout(VertexFormat format) {
        if (!format.getElementAttributeNames().equals(java.util.List.of("Position", "Color", "UV0", "UV1", "UV2",
                "Normal", "iris_Entity", "mc_midTexCoord", "at_tangent"))) return false;
        int[] offsets = {0,12,16,24,28,32,36,42,50};
        for (int i = 0; i < offsets.length; ++i)
            if (format.getOffset(format.getElements().get(i)) != offsets[i]) return false;
        var elements = format.getElements();
        return format.getVertexSize() == PACK_STRIDE
                && elements.get(6).type() == VertexFormatElement.Type.USHORT
                && elements.get(7).type() == VertexFormatElement.Type.FLOAT
                && elements.get(8).type() == VertexFormatElement.Type.BYTE;
    }

    static void normalizeFace(Vector3f n) {
        n.normalize();
    }

    static boolean packAligned(BufferBuilderAccessor accessor) {
        // beginVertex already counted the fourth vertex. Only finish Iris's own deferred
        // mid-UV and tangent fields, never a partially written vertex from another mod.
        int pending = accessor.taczArLite$pending();
        if (pending == 0) return true;
        var elements = accessor.taczArLite$format().getElements();
        if (pending != (elements.get(7).mask() | elements.get(8).mask())) return false;
        accessor.taczArLite$finishVertex();
        return accessor.taczArLite$pending() == 0 && (accessor.taczArLite$getVertices() & 3) == 0;
    }

    static boolean bufferEmpty(VertexConsumer consumer) {
        if (consumer.getClass() != BufferBuilder.class) return false;
        BufferBuilderAccessor accessor = (BufferBuilderAccessor) consumer;
        return accessor.taczArLite$isBuilding() && accessor.taczArLite$getVertices() == 0;
    }

    static ResourceLocation lensResource(String suffix) {
        return ResourceLocation.fromNamespaceAndPath("tacz", "shaders/core/scope_lens" + suffix);
    }

    static ResourceLocation shaderId(String name) {
        return ResourceLocation.fromNamespaceAndPath(NeoForgeClient.ID, name);
    }

    static void inverseView(Matrix3f dest) {
        dest.identity();
    }

    static void setInverseView(ShaderInstance shader, Matrix3f value) {
        // Minecraft 1.21.1's ShaderInstance has no inverse-view uniform.
    }

    static void replay(Consumer<MultiBufferSource.BufferSource> action) {
        try (ByteBufferBuilder builder = new ByteBufferBuilder(256)) {
            action.accept(MultiBufferSource.immediate(builder));
        }
    }
}
