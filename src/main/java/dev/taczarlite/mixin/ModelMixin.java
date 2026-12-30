package dev.taczarlite.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.BedrockAttachmentModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import dev.taczarlite.GunPipeline;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.api.item.attachment.AttachmentType;
import org.spongepowered.asm.mixin.Shadow;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = BedrockModel.class, remap = false)
abstract class ModelMixin {
    @Shadow protected List<IFunctionalRenderer> delegateRenderers;
    @Shadow protected IFunctionalRenderer particleWindowRenderer;

    // A translucent draw spans the whole root loop. TaCZ still owns the stencil window, flushes,
    // particle callbacks, hand rendering and all visibility/animation decisions.
    @Redirect(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V",
            at = @At(value = "INVOKE", target = "Lcom/tacz/guns/client/model/bedrock/BedrockPart;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFFLnet/minecraft/client/renderer/MultiBufferSource;)V"),
            require = 0)
    private void lite$root(BedrockPart root, PoseStack poses, ItemDisplayContext context, VertexConsumer out,
                           int light, int overlay, float r, float g, float b, float a, MultiBufferSource source,
                           PoseStack parent, ItemDisplayContext view, RenderType type, int l, int ov,
                           float red, float green, float blue, float alpha, MultiBufferSource buffers) {
        if (((Object) this instanceof BedrockGunModel || (Object) this instanceof BedrockAttachmentModel)
                && GunPipeline.begin((BedrockModel) (Object) this, root, context, type, out, source, a,
                        context.firstPerson() && (Object) this instanceof BedrockGunModel)) {
            boolean complete = false;
            try {
                root.render(poses, context, out, light, overlay, r, g, b, a, source);
                complete = true;
            } finally {
                boolean defer = !context.firstPerson() && (Object)this instanceof BedrockGunModel gun
                        && particleWindowRenderer == null && delegateRenderers.isEmpty()
                        && gun.getCurrentAttachmentItem().getOrDefault(AttachmentType.SCOPE,
                                net.minecraft.world.item.ItemStack.EMPTY).isEmpty();
                GunPipeline.finish(root, type, complete, defer ? source : null);
            }
        } else {
            root.render(poses, context, out, light, overlay, r, g, b, a, source);
        }
    }
}
