package bcnprobe.mix;
import bcnprobe.Probe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="com.tacz.guns.client.model.bedrock.BedrockModel",remap=false)
abstract class ModelCheck {
    @Unique private long probe$start;
    @Unique private static final String METHOD="render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V";
    @Inject(method=METHOD,at=@At("HEAD"))
    private void before(CallbackInfo ci){
        if ((Object)this instanceof com.tacz.guns.client.model.BedrockGunModel) Probe.timerStart();
        probe$start=System.nanoTime();
    }
    @Inject(method=METHOD,at=@At(value="INVOKE",target="Lcom/tacz/guns/compat/iris/IrisCompat;endBatch(Lnet/minecraft/client/renderer/MultiBufferSource;)Z",ordinal=0))
    private void after(CallbackInfo ci){Probe.roots++;Probe.nanos+=System.nanoTime()-probe$start;}
    @Inject(method=METHOD,at=@At(value="INVOKE",target="Lcom/tacz/guns/compat/iris/IrisCompat;endBatch(Lnet/minecraft/client/renderer/MultiBufferSource;)Z",ordinal=0,shift=At.Shift.AFTER))
    private void flushed(CallbackInfo ci){
        Probe.inclusive+=System.nanoTime()-probe$start;
        if ((Object)this instanceof com.tacz.guns.client.model.BedrockGunModel) Probe.timerEnd();
    }
}

@Mixin(targets="dev.taczarlite.PackFeedback",remap=false)
abstract class FeedbackCheck {
    @Inject(method="finish",at=@At(value="INVOKE",target="Ldev/taczarlite/FeedbackBuffer;render(Lnet/minecraft/client/renderer/RenderType;)Z"))
    private static void check(CallbackInfo ci) { Probe.verifyFeedback(); }
}
