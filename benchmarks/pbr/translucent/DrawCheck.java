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
        if (Probe.sampling && renderer instanceof com.tacz.guns.client.model.bedrock.BedrockPart) {
            Probe.ar++;
            if(Probe.body)Probe.gunAr++;
        }
    }
}

@Mixin(targets="com.tacz.guns.client.model.bedrock.BedrockModel",remap=false)
abstract class ModelCheck {
    private static final String METHOD="render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V";
    @Inject(method=METHOD,at=@At("HEAD"))
    private void start(com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.world.item.ItemDisplayContext ctx,
      net.minecraft.client.renderer.RenderType type,int l,int o,float r,float g,float b,float a,net.minecraft.client.renderer.MultiBufferSource buffers, CallbackInfo ci){
        Probe.body=Probe.sampling && (Object)this instanceof com.tacz.guns.client.model.BedrockGunModel;
        if(Probe.body){
            Probe.gunModels++;
            if(Probe.gunModels==1)Probe.material=type.toString().split(":")[0]+" inputAlpha="+a;
            Probe.start=System.nanoTime();
        }
    }
    @Inject(method=METHOD,at=@At(value="INVOKE",target="Lcom/tacz/guns/compat/iris/IrisCompat;endBatch(Lnet/minecraft/client/renderer/MultiBufferSource;)Z",ordinal=0))
    private void end(CallbackInfo ci){Probe.body=false;}
    @Inject(method=METHOD,at=@At(value="INVOKE",target="Lcom/tacz/guns/util/RenderHelper;endBatch(Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/renderer/RenderType;)V",shift=At.Shift.AFTER))
    private void submitted(CallbackInfo ci){
        if(Probe.sampling && (Object)this instanceof com.tacz.guns.client.model.BedrockGunModel)
            Probe.ns[Probe.samples++]=System.nanoTime()-Probe.start;
    }
}

@Mixin(targets="com.tacz.guns.client.model.bedrock.BedrockModel",remap=false)
abstract class PreviewCheck {
    private static final String METHOD="render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V";
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method=METHOD,at=@At("HEAD"),argsOnly=true,ordinal=3)
    private float previewAlpha(float alpha) {
        if ((Object)this instanceof com.tacz.guns.client.model.BedrockGunModel && Probe.preview) {
            Probe.previewCalls++;
            return .5f;
        }
        return alpha;
    }
    @org.spongepowered.asm.mixin.injection.ModifyVariable(method=METHOD,at=@At("HEAD"),argsOnly=true,ordinal=0)
    private float unsupportedTint(float red) {
        return (Object)this instanceof com.tacz.guns.client.model.BedrockGunModel && Probe.tint ? .75f : red;
    }
}
