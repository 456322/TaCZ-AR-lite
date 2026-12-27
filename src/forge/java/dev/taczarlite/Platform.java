package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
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

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Consumer;

@Mod.EventBusSubscriber(modid = TaczArLite.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class Platform {
    private Platform() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) {
        LiteRenderer.register(event.getResourceProvider(), program -> event.registerShader(program, LiteRenderer::install));
    }

    static boolean disabled() {
        return Boolean.getBoolean("taczarlite.disabled") || ModList.get().isLoaded("acceleratedrendering");
    }

    static boolean shaderLoaderPresent() {
        return ModList.get().isLoaded("oculus");
    }

    static boolean packActive() { return OculusCompat.isUsingRenderPack(); }
    static boolean shadowPass() { return OculusCompat.isRenderShadow(); }
    // Embeddium replaces the returned consumer even with shaders disabled. Only use its
    // original builder for the emptiness check. Replay through the original consumer.
    private static final String EMBEDDIUM = "me.jellysquid.mods.sodium.client.render.vertex.buffer.SodiumBufferBuilder";
    private static MethodHandle original;
    private static boolean unsupported;

    static boolean bufferEmpty(VertexConsumer consumer) {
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
                return false;
            }
        } else {
            return false;
        }
        return builder != null && builder.getClass() == BufferBuilder.class
                && builder.building() && builder.isCurrentBatchEmpty();
    }

    static ResourceLocation lensResource(String extension) {
        return new ResourceLocation("tacz", "shaders/core/scope_lens." + extension);
    }

    static ResourceLocation shaderId() { return new ResourceLocation(TaczArLite.ID, "gun"); }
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
            if (RenderSystem.isOnRenderThread()) LiteRenderer.release();
        }
    }
}
