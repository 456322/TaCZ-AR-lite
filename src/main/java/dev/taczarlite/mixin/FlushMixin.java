package dev.taczarlite.mixin;

import dev.taczarlite.LiteRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiBufferSource.BufferSource.class)
abstract class FlushMixin {
    @Inject(method = "endBatch()V", at = @At("HEAD"), require = 0)
    private void lite$flush(CallbackInfo ci) {
        LiteRenderer.flushSource((MultiBufferSource.BufferSource)(Object)this);
    }
}

