package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import dev.taczarlite.GunPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = BedrockPart.class, remap = false)
abstract class PartMixin {
    @Inject(method = "compile", at = @At("HEAD"), cancellable = true, require = 0)
    private void lite$compile(PoseStack.Pose pose, VertexConsumer out, int light, int overlay,
                              float r, float g, float b, float a, CallbackInfo ci) {
        if (GunPipeline.capture((BedrockPart) (Object) this, pose, out, light, overlay, r, g, b, a)) {
            ci.cancel();
        }
    }
}
