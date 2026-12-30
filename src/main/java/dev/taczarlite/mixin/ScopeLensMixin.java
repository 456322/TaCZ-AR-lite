package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.tacz.guns.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.taczarlite.LensCrop;
import dev.taczarlite.LensRegion;
import dev.taczarlite.ScopeCostProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import static org.lwjgl.opengl.GL11C.GL_TEXTURE_2D;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.scope.ScopeLensRenderer", remap = false)
abstract class ScopeLensMixin {
    @ModifyExpressionValue(method = "render()V", require = 0, at = @At(value = "FIELD",
            target = "Lcom/tacz/guns/client/renderer/scope/ScopeLensRenderer$Lens;config:Lcom/tacz/guns/client/resource/pojo/display/attachment/ScopeLensConfig;"))
    private static ScopeLensConfig lite$edges(ScopeLensConfig config) {
        LensCrop.nextContour(config);
        return config;
    }

    @WrapOperation(method = "drawLens(Lcom/tacz/guns/client/renderer/scope/ScopeLensRenderer$Lens;IILcom/tacz/guns/client/renderer/scope/ScopeLensContour$Lookup;)V",
            require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glCopyTexSubImage2D(IIIIIIII)V"))
    private static void lite$snapshot(int target, int level, int dx, int dy, int x, int y, int w, int h,
                                      Operation<Void> original, @Coerce Object lens, int width, int height) {
        if (target == GL_TEXTURE_2D && level == 0 && dx == 0 && dy == 0 && x == 0 && y == 0
                && w == width && h == height) {
            LensRegion region = LensCrop.region(lens, width, height);
            if (region != null) {
                dx = x = region.x();
                dy = y = region.y();
                w = region.width();
                h = region.height();
            }
        }
        if (!ScopeCostProfiler.ENABLED) {
            original.call(target, level, dx, dy, x, y, w, h);
            return;
        }
        int timer = ScopeCostProfiler.begin(ScopeCostProfiler.Kind.COPY, (long) w * h);
        try {
            original.call(target, level, dx, dy, x, y, w, h);
        } finally {
            ScopeCostProfiler.end(timer);
        }
    }
}
