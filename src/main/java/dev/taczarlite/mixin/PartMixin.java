package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import dev.taczarlite.GunPipeline;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import dev.taczarlite.PackGeometry;
import dev.taczarlite.PackFeedback;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BedrockPart.class, remap = false)
abstract class PartMixin {
    @Unique private PackGeometry lite$geometry;

    @Inject(method = "compile", at = @At("HEAD"), cancellable = true, require = 0)
    private void lite$compile(PoseStack.Pose pose, VertexConsumer out, int light, int overlay,
                              float r, float g, float b, float a, CallbackInfo ci) {
        BedrockPart part = (BedrockPart) (Object) this;
        if (GunPipeline.bulk(out) && r == 1 && g == 1 && b == 1 && a == 1 && !part.cubes.isEmpty()) {
            if (lite$geometry == null || !lite$geometry.matches(part)) lite$geometry = PackGeometry.bake(part);
            // World quads have geometric normals; the original packed light already includes emissive overrides.
            VertexConsumer writer = out instanceof UnshadedVertexConsumer u ? u.getDelegate() : out;
            if (PackFeedback.capture(lite$geometry, pose, writer, light, overlay)
                    || lite$geometry != null && lite$geometry.submit(pose, writer, light, overlay)) ci.cancel();
        } else if (!part.cubes.isEmpty()) {
            if (GunPipeline.packFaces()) PackFeedback.abandon();
            if (GunPipeline.capture(part, pose, out, light, overlay, r, g, b, a)) ci.cancel();
        }
    }
}
