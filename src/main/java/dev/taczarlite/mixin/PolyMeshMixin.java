package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.taczarlite.GunPipeline;
import dev.taczarlite.PolyGeometry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.example.taczmeshloader.core.PolyMesh", remap = false)
abstract class PolyMeshMixin implements PolyGeometry {
    @Inject(method = "compileConsumer", at = @At("HEAD"), cancellable = true, require = 0)
    private void lite$compile(PoseStack.Pose pose, VertexConsumer out, int light, int overlay,
                              float r, float g, float b, float a, CallbackInfo ci) {
        if (GunPipeline.capturePoly(this, pose, out, light, overlay, r, g, b, a)) ci.cancel();
    }
}
