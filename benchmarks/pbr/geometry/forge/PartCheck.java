package inspect.mix;
import inspect.Probe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="com.tacz.guns.client.model.bedrock.BedrockPart",remap=false,priority=900)
abstract class PartCheck {
    @Inject(method="compile",at=@At("HEAD"))
    private void count(com.mojang.blaze3d.vertex.PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer out,
        int l,int o,float r,float g,float b,float a,CallbackInfo ci){
        Probe.compare((com.tacz.guns.client.model.bedrock.BedrockPart)(Object)this,pose,out,l,o,r,g,b,a);
    }
}
