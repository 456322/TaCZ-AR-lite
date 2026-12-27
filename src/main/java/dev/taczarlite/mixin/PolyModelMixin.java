package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.taczarlite.GunPipeline;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Pseudo
@Mixin(targets = "com.example.taczmeshloader.core.PolyMeshModel", remap = false)
abstract class PolyModelMixin {
    // Only wrap the outer cutout traversal. Loader owns bone visibility, illumination and recursion.
    @WrapOperation(method = "renderCutoutOnly", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/example/taczmeshloader/core/PolyMeshModel;renderBonesConsumer(Lcom/example/taczmeshloader/api/IPolyMeshBone;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFFZ)V"))
    private void lite$cutout(@Coerce Object model, @Coerce Object bone, PoseStack stack, VertexConsumer out,
                              int light, int overlay, float r, float g, float b, float a, boolean translucent,
                              Operation<Void> original, PoseStack parent, MultiBufferSource source, ResourceLocation texture) {
        RenderType type = RenderType.entityCutoutNoCull(texture);
        boolean capture = !translucent && GunPipeline.beginPoly(type, out, source);
        boolean complete = false;
        try {
            original.call(model, bone, stack, out, light, overlay, r, g, b, a, translucent);
            complete = true;
        } finally {
            if (capture) GunPipeline.finish(model, type, complete, null);
        }
    }
}
