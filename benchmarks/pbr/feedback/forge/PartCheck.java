package inspect.mix;
import inspect.Probe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


@Mixin(targets="dev.taczarlite.PackFeedback",remap=false)
abstract class FeedbackCheck {
    @Inject(method="finish",at=@At(value="INVOKE",target="Ldev/taczarlite/FeedbackBuffer;render(Lnet/minecraft/client/renderer/RenderType;)Z"))
    private static void check(CallbackInfo ci) { Probe.verifyFeedback(); }
}
