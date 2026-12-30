package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.TextureTarget;
import dev.taczarlite.LensCrop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.scope.ScopeLensContour", remap = false)
abstract class ScopeContourMixin {
    @ModifyExpressionValue(method = "prepare(Lcom/mojang/blaze3d/pipeline/TextureTarget;IIIFFFF)Lcom/tacz/guns/client/renderer/scope/ScopeLensContour$Lookup;",
            require = 0, at = @At(value = "INVOKE", target = "Ljava/lang/Integer;highestOneBit(I)I"))
    private static int lite$firstJump(int original, TextureTarget ocular, int stencil, int width, int height,
                                     float minU, float minV, float maxU, float maxV) {
        return LensCrop.firstJump(original, width, height, minU, minV, maxU, maxV);
    }
}
