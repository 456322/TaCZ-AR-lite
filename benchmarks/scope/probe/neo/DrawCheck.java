package bcnprobe.mix;

import bcnprobe.Probe;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL33C.*;

/** Test only: compare full-copy and cropped texture inputs to the very same lens draw. */
@Mixin(value=GlStateManager.class, remap=false)
abstract class DrawCheck {
    private static ByteBuffer neoAim$before, neoAim$local, neoAim$full;
    private static int neoAim$w, neoAim$h;
    private static boolean neoAim$pending;

    @Inject(method="_drawElements(IIIJ)V",at=@At("HEAD"))
    private static void neoAim$before(int mode,int count,int type,long ptr,CallbackInfo ci) {
        if (!Probe.replay) return;
        var shader=RenderSystem.getShader();
        if (Probe.replay && shader!=null && shader.getUniform("JumpStep")!=null) {
            int program = org.lwjgl.opengl.GL33C.glGetInteger(org.lwjgl.opengl.GL33C.GL_CURRENT_PROGRAM);
            int loc = org.lwjgl.opengl.GL33C.glGetUniformLocation(program,"JumpStep");
            System.out.println("NEO_AIM JUMP " + org.lwjgl.opengl.GL33C.glGetUniformi(program,loc));
        }
        if (shader==null || shader.getUniform("LensCenter")==null || shader.getUniform("Aberration")==null) return;
        var rt=Minecraft.getInstance().getMainRenderTarget();
        neoAim$w=rt.width;
        neoAim$h=rt.height;
        int bytes=neoAim$w*neoAim$h*4;
        if (neoAim$before==null || neoAim$before.capacity()!=bytes) {
            neoAim$before=BufferUtils.createByteBuffer(bytes);
            neoAim$local=BufferUtils.createByteBuffer(bytes);
            neoAim$full=BufferUtils.createByteBuffer(bytes);
        }
        boolean blend=glIsEnabled(GL_BLEND), depth=glIsEnabled(GL_DEPTH_TEST), stencil=glIsEnabled(GL_STENCIL_TEST);
        int draw=glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING), read=glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int texture=glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
        // TaCZ attaches the main color texture to the capture FBO to reuse its private stencil.
        if (blend || depth || !stencil
                || (glGetInteger(GL_STENCIL_WRITEMASK)!=0 && (glGetInteger(GL_STENCIL_PASS_DEPTH_PASS)!=GL_KEEP
                    || glGetInteger(GL_STENCIL_FAIL)!=GL_KEEP || glGetInteger(GL_STENCIL_PASS_DEPTH_FAIL)!=GL_KEEP))
                || draw==0 || read!=draw || texture!=rt.getColorTextureId()
                || glGetInteger(GL_DRAW_BUFFER)!=GL_COLOR_ATTACHMENT0 || glGetInteger(GL_READ_BUFFER)!=GL_COLOR_ATTACHMENT0
                || glGetInteger(GL_PACK_ROW_LENGTH)!=0 || glGetInteger(GL_PACK_SKIP_ROWS)!=0 || glGetInteger(GL_PACK_SKIP_PIXELS)!=0
                || glGetInteger(GL_UNPACK_ROW_LENGTH)!=0 || glGetInteger(GL_UNPACK_SKIP_ROWS)!=0 || glGetInteger(GL_UNPACK_SKIP_PIXELS)!=0)
            throw new IllegalStateException("unexpected state for repeated scope draw: blend=" + blend + " depth=" + depth + " stencil=" + stencil +
                    " draw=" + draw + " read=" + read + " texture=" + texture + " main=" + rt.getColorTextureId());

        glReadPixels(0,0,neoAim$w,neoAim$h,GL_RGBA,GL_UNSIGNED_BYTE,neoAim$before);
        glDrawElements(mode,count,type,ptr);
        glReadPixels(0,0,neoAim$w,neoAim$h,GL_RGBA,GL_UNSIGNED_BYTE,neoAim$local);
        if (neoAim$before.equals(neoAim$local)) throw new IllegalStateException("lens drew no pixels");

        int unit=glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int source=glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            if (source!=RenderSystem.getShaderTexture(0) || source==rt.getColorTextureId())
                throw new IllegalStateException("unexpected scene sampler");
            // Undo the first draw, then perform the original full color copy into Sampler0.
            glBindTexture(GL_TEXTURE_2D,rt.getColorTextureId());
            glTexSubImage2D(GL_TEXTURE_2D,0,0,0,neoAim$w,neoAim$h,GL_RGBA,GL_UNSIGNED_BYTE,neoAim$before);
            glBindTexture(GL_TEXTURE_2D,source);
            glCopyTexSubImage2D(GL_TEXTURE_2D,0,0,0,0,0,neoAim$w,neoAim$h);
        } finally {
            glBindTexture(GL_TEXTURE_2D,source);
            glActiveTexture(unit);
        }
        neoAim$pending=true;
    }

    @Inject(method="_drawElements(IIIJ)V",at=@At("RETURN"))
    private static void neoAim$after(int mode,int count,int type,long ptr,CallbackInfo ci) {
        if (!neoAim$pending) return;
        neoAim$pending=false;
        glReadPixels(0,0,neoAim$w,neoAim$h,GL_RGBA,GL_UNSIGNED_BYTE,neoAim$full);
        if (!neoAim$local.equals(neoAim$full)) throw new IllegalStateException("cropped and full color copy render different RGBA pixels");
        if (glGetError()!=0) throw new IllegalStateException("GL replay error");
        Probe.replays++;
    }
}
