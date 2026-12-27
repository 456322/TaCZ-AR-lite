package dev.taczarlite;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.compat.iris.IrisCompat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import org.joml.Matrix3f;
import dev.taczarlite.mixin.BufferBuilderAccessor;

import java.util.function.Consumer;

final class Platform {
    private Platform() {}

    static boolean disabled() {
        return Boolean.getBoolean("taczarlite.disabled") || ModList.get().isLoaded("acceleratedrendering");
    }

    static boolean shaderLoaderPresent() {
        return ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
    }

    static boolean packActive() {
        return IrisCompat.isUsingRenderPack();
    }

    static boolean shadowPass() {
        return IrisCompat.isRenderShadow();
    }

    static boolean bufferEmpty(VertexConsumer consumer) {
        if (consumer.getClass() != BufferBuilder.class) return false;
        BufferBuilderAccessor accessor = (BufferBuilderAccessor) consumer;
        return accessor.taczArLite$isBuilding() && accessor.taczArLite$getVertices() == 0;
    }

    static ResourceLocation lensResource(String extension) {
        return ResourceLocation.fromNamespaceAndPath("tacz", "shaders/core/scope_lens." + extension);
    }

    static ResourceLocation shaderId() {
        return ResourceLocation.fromNamespaceAndPath(NeoForgeClient.ID, "gun");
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
