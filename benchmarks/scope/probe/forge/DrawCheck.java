package inspect.mix;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import inspect.Probe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=GlStateManager.class,remap=false)
abstract class DrawCheck {
    @Inject(method="_drawElements(IIIJ)V", at=@At("HEAD"))
    private static void before(int mode,int count,int type,long ptr, CallbackInfo ci) {
        var s=RenderSystem.getShader();
        if (Probe.check && s!=null && s.getUniform("JumpStep")!=null) {
            int program = org.lwjgl.opengl.GL33C.glGetInteger(org.lwjgl.opengl.GL33C.GL_CURRENT_PROGRAM);
            int loc = org.lwjgl.opengl.GL33C.glGetUniformLocation(program,"JumpStep");
            System.out.println("VS JUMP " + org.lwjgl.opengl.GL33C.glGetUniformi(program,loc));
        }
        if(Probe.check && s!=null && s.getUniform("LensCenter")!=null && s.getUniform("Aberration")!=null)
            Probe.compareDraw(mode,count,type,ptr);
    }
    @Inject(method="_drawElements(IIIJ)V", at=@At("RETURN"))
    private static void after(int mode,int count,int type,long ptr,CallbackInfo ci){
        if(Probe.pending) Probe.compareResult();
    }
}
