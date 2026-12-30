package dev.taczarlite.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import dev.taczarlite.ScopeCostProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.tacz.guns.client.renderer.scope.ScopeLensRenderer", remap = false)
abstract class ScopeCostMixin {
    @org.spongepowered.asm.mixin.Unique private static int lite$sequence;

    @Inject(method = "beginFrame()V", at = @At("HEAD"), require = 0)
    private static void lite$scopeFrame(CallbackInfo ci) {
        ScopeCostProfiler.frameStart();
    }

    @WrapOperation(method = "capture(FFFILcom/tacz/guns/client/resource/pojo/display/attachment/ScopeLensConfig;Ljava/util/function/Consumer;Ljava/util/function/Consumer;)Z",
            require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glBlitFrameBuffer(IIIIIIIIII)V"))
    private static void lite$scopeBlit(int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1,
                                       int mask, int filter, Operation<Void> original) {
        int phase = (lite$sequence++) % 4;
        int repeats = switch (phase) { case 0 -> 0; case 1, 3 -> 1; default -> 8; };
        int timer = ScopeCostProfiler.begin(ScopeCostProfiler.Kind.BLIT, (long) (sx1-sx0)*(sy1-sy0)*repeats);
        try {
            for (int i=0; i<repeats; ++i) original.call(sx0,sy0,sx1,sy1,dx0,dy0,dx1,dy1,mask,filter);
        } finally {
            ScopeCostProfiler.end(timer);
        }
        if (repeats == 0) original.call(sx0,sy0,sx1,sy1,dx0,dy0,dx1,dy1,mask,filter);
    }

    private static final String PREPARE = "Lcom/tacz/guns/client/renderer/scope/ScopeLensContour;prepare("
            + "Lcom/mojang/blaze3d/pipeline/TextureTarget;IIIFFFF)Lcom/tacz/guns/client/renderer/scope/ScopeLensContour$Lookup;";

    // Keep TaCZ's package-private Lookup on the operand stack with its original type.
    @Inject(method = "render()V", require = 0, at = @At(value = "INVOKE", target = PREPARE))
    private static void lite$beforeContour(CallbackInfo ci, @Share("timer") LocalIntRef timer) {
        timer.set(ScopeCostProfiler.begin(ScopeCostProfiler.Kind.CONTOUR));
    }

    @Inject(method = "render()V", require = 0, at = @At(value = "INVOKE", target = PREPARE, shift = At.Shift.AFTER))
    private static void lite$afterContour(CallbackInfo ci, @Share("timer") LocalIntRef timer) {
        ScopeCostProfiler.end(timer.get());
    }
}
