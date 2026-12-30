package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.taczarlite.mixin.BufferBuilderAccessor;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.tacz.guns.compat.oculus.OculusCompat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Vector3f;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Consumer;

@Mod.EventBusSubscriber(modid = TaczArLite.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Platform {
    private Platform() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) {
        LiteRenderer.register(event.getResourceProvider(), event::registerShader);
    }

    static boolean disabled() {
        return Boolean.getBoolean("taczarlite.disabled");
    }

    static boolean arPresent() {
        return ModList.get().isLoaded("acceleratedrendering");
    }

    static boolean shaderLoaderPresent() {
        return ModList.get().isLoaded("oculus");
    }

    static MultiBufferSource handSource(MultiBufferSource source) {
        return source instanceof com.tacz.guns.compat.oculus.IUnflushableWrapper wrapper
                ? wrapper.tacz$getWrapped() : null;
    }

    static boolean packActive() { return OculusCompat.isUsingRenderPack(); }
    static boolean shadowPass() { return OculusCompat.isRenderShadow(); }
    // Embeddium replaces the returned consumer even with shaders disabled. Only use its
    // original builder for the emptiness check. Replay through the original consumer.
    private static final String EMBEDDIUM = "me.jellysquid.mods.sodium.client.render.vertex.buffer.SodiumBufferBuilder";
    private static MethodHandle original;
    private static boolean unsupported;

    static BufferBuilder packBuffer(VertexConsumer consumer) {
        BufferBuilder builder;
        if (consumer.getClass() == BufferBuilder.class) {
            builder = (BufferBuilder) consumer;
        } else if (!unsupported && EMBEDDIUM.equals(consumer.getClass().getName())) {
            try {
                if (original == null) {
                    original = MethodHandles.publicLookup().findVirtual(consumer.getClass(),
                            "getOriginalBufferBuilder", MethodType.methodType(BufferBuilder.class))
                            .asType(MethodType.methodType(BufferBuilder.class, VertexConsumer.class));
                }
                builder = (BufferBuilder) original.invokeExact(consumer);
            } catch (Throwable failure) {
                if (failure instanceof VirtualMachineError fatal) throw fatal;
                if (failure instanceof ThreadDeath death) throw death;
                unsupported = true;
                GunPipeline.LOG.warn("Embeddium buffer unavailable, keeping the original renderer", failure);
                return null;
            }
        } else {
            return null;
        }
        return builder;
    }

    static final int PACK_STRIDE = 56;

    static boolean entityLayout(VertexFormat format) {
        if (!format.getElementAttributeNames().equals(java.util.List.of("Position", "Color", "UV0", "UV1", "UV2",
                "Normal", "Padding", "iris_Entity", "mc_midTexCoord", "at_tangent", "Padding2"))) return false;
        int[] offsets = {0,12,16,24,28,32,35,36,42,50,54};
        for (int i = 0; i < offsets.length; ++i)
            if (format.getOffset(i) != offsets[i]) return false;
        var elements = format.getElements();
        return format.getVertexSize() == PACK_STRIDE
                && elements.get(7).getType() == VertexFormatElement.Type.USHORT
                && elements.get(8).getType() == VertexFormatElement.Type.FLOAT
                && elements.get(9).getType() == VertexFormatElement.Type.BYTE;
    }

    static void normalizeFace(Vector3f n) {
        // Oculus divides each component by the float length. Multiplying by its reciprocal
        // can move axis-aligned normals across the signed-byte quantization threshold.
        float length = (float) Math.sqrt(n.x * n.x + n.y * n.y + n.z * n.z);
        if (length != 0) n.set(n.x / length, n.y / length, n.z / length);
    }

    static boolean packAligned(BufferBuilderAccessor accessor) {
        return true; // Forge finishes each vertex at endVertex().
    }

    static boolean bufferEmpty(VertexConsumer consumer) {
        BufferBuilder builder = packBuffer(consumer);
        return builder != null && builder.getClass() == BufferBuilder.class
                && builder.building() && builder.isCurrentBatchEmpty();
    }

    static ResourceLocation lensResource(String suffix) {
        return new ResourceLocation("tacz", "shaders/core/scope_lens" + suffix);
    }

    static ResourceLocation shaderId(String name) { return new ResourceLocation(TaczArLite.ID, name); }
    static void inverseView(Matrix3f dest) { dest.set(RenderSystem.getInverseViewRotationMatrix()); }
    static void setInverseView(ShaderInstance program, Matrix3f value) {
        program.INVERSE_VIEW_ROTATION_MATRIX.set(value);
    }

    static void replay(Consumer<MultiBufferSource.BufferSource> action) {
        action.accept(MultiBufferSource.immediate(new BufferBuilder(256)));
    }

    @Mod.EventBusSubscriber(modid = TaczArLite.ID, value = Dist.CLIENT)
    public static final class Cleanup {
        @SubscribeEvent public static void stage(RenderLevelStageEvent event) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) LiteRenderer.endEntities();
        }

        @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) {
            if (RenderSystem.isOnRenderThread()) {
                ScopeCostProfiler.close();
                LiteRenderer.release();
            }
        }
    }
}
