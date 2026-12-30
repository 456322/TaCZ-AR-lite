package bcnprobe.mix;
import bcnprobe.Probe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="com.github.argon4w.acceleratedrendering.core.buffers.accelerated.builders.AcceleratedBufferBuilder",remap=false)
abstract class ArCheck {
    @Inject(method="doRender",at=@At("HEAD"))
    private void count(@Coerce Object renderer, Object lighting, org.joml.Matrix4f pose,
            org.joml.Matrix3f normal, int light,int overlay,int color,CallbackInfo ci) {
        if (renderer instanceof com.tacz.guns.client.model.bedrock.BedrockPart) Probe.ar++;
    }
}
