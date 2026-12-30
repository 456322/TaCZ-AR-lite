package bcnprobe.mix;
import bcnprobe.Probe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;

@Mixin(value=IrisRenderingPipeline.class,remap=false)
abstract class DrawCheck {
    @Unique private long probe$start;
    @Inject(method="onSetShaderTexture", at=@At("HEAD"))
    private void before(int id,CallbackInfo ci){probe$start=System.nanoTime();}
    @Inject(method="onSetShaderTexture", at=@At("RETURN"))
    private void after(int id,CallbackInfo ci){
        Probe.calls++;
        if(id==Probe.gun || id==Probe.scope){
            var pipeline=(IrisRenderingPipeline)(Object)this;
            int n=pipeline.getCurrentNormalTexture(),s=pipeline.getCurrentSpecularTexture();
            if(id==Probe.gun){Probe.normal=n;Probe.spec=s;Probe.hand++;}
            else {Probe.scopeN=n;Probe.scopeS=s;Probe.other++;}
        }
        Probe.pbrNanos+=System.nanoTime()-probe$start;
    }
}
@Mixin(targets="com.tacz.guns.compat.iris.IrisCompat",remap=false)
abstract class BatchCheck {
    @Unique private static long probe$start;
    @Inject(method="endBatch",at=@At("HEAD"))
    private static void before(CallbackInfoReturnable<Boolean> ci){Probe.inside=true;probe$start=System.nanoTime();}
    @Inject(method="endBatch",at=@At("RETURN"))
    private static void after(CallbackInfoReturnable<Boolean> ci){
        Probe.inside=false;Probe.flushes++;
        Probe.batchNanos+=System.nanoTime()-probe$start;
    }
}
@Mixin(targets="net.irisshaders.iris.pbr.texture.PBRTextureManager",remap=false)
abstract class PbrCheck {
    @Unique private long probe$start;
    @Inject(method="loadHolder",at=@At("HEAD"))
    private void before(int id,CallbackInfoReturnable<?> ci){probe$start=System.nanoTime();}
    @Inject(method="loadHolder",at=@At("RETURN"))
    private void after(int id,CallbackInfoReturnable<?> ci){
        long elapsed=System.nanoTime()-probe$start; Probe.loads++;Probe.loadNanos+=elapsed;
        System.out.println("COLD "+id+" "+elapsed);
    }
    @Inject(method="getOrLoadHolder",at=@At("HEAD"))
    private void lookup(int id,CallbackInfoReturnable<?> ci){Probe.binds++;}
}
@Mixin(targets="com.tacz.guns.client.model.bedrock.BedrockModel",remap=false)
abstract class ModelCheck {
    @Unique private long probe$start;
    @Unique private static final String METHOD="render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V";
    @Inject(method=METHOD,at=@At("HEAD"))
    private void before(CallbackInfo ci){probe$start=System.nanoTime();}
    @Inject(method=METHOD,at=@At(value="INVOKE",target="Lcom/tacz/guns/compat/iris/IrisCompat;endBatch(Lnet/minecraft/client/renderer/MultiBufferSource;)Z",ordinal=0))
    private void after(CallbackInfo ci){Probe.roots++;Probe.nanos+=System.nanoTime()-probe$start;}
}

@Mixin(value=net.irisshaders.batchedentityrendering.impl.FullyBufferedMultiBufferSource.class,remap=false)
abstract class SegmentCheck {
    @Unique private int probe$draws;
    @Unique private long probe$start;
    @Inject(method="endBatch()V",at=@At("HEAD"))
    private void before(CallbackInfo ci){
        if(!Probe.inside)return;
        probe$draws=((net.irisshaders.batchedentityrendering.impl.FullyBufferedMultiBufferSource)(Object)this).getDrawCalls();
        probe$start=System.nanoTime();
    }
    @Inject(method="endBatch()V",at=@At("RETURN"))
    private void after(CallbackInfo ci){
        if(!Probe.inside)return;
        int drawn=((net.irisshaders.batchedentityrendering.impl.FullyBufferedMultiBufferSource)(Object)this).getDrawCalls()-probe$draws;
        Probe.ends++; Probe.draws+=drawn;
        if(drawn==0){Probe.empty++;Probe.emptyNs+=System.nanoTime()-probe$start;}
    }
}
