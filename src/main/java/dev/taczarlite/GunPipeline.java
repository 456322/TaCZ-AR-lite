package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.logging.LogUtils;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import dev.taczarlite.mixin.RenderStateName;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import org.slf4j.Logger;

/** One render-thread transaction per root in TaCZ's existing model pass. */
public final class GunPipeline {
    static final Logger LOG = LogUtils.getLogger();
    private static final Batch BATCH = new Batch();
    private static BufferBuilder target;
    private static boolean collecting;

    private GunPipeline() {}

    public static boolean begin(ItemDisplayContext view, RenderType type, VertexConsumer out,
                                MultiBufferSource source, float alpha) {
        if (!RenderSystem.isOnRenderThread() || !LiteRenderer.ready()) return false;
        if (target != null) {
            abandon();
            return false;
        }
        if (!(view.firstPerson() || view == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || view == ItemDisplayContext.GROUND || view == ItemDisplayContext.FIXED)
                || alpha != 1 || type.format() != DefaultVertexFormat.NEW_ENTITY
                || type.mode() != VertexFormat.Mode.QUADS || source == null
                || source.getClass() != MultiBufferSource.BufferSource.class
                || out.getClass() != BufferBuilder.class) return false;
        String name = ((RenderStateName) type).lite$getName();
        if (!"entity_cutout".equals(name) && !"tacz_gun_entity_cutout".equals(name)) return false;
        BufferBuilder builder = (BufferBuilder) out;
        if (!builder.building() || !builder.isCurrentBatchEmpty()) return false;
        target = builder;
        collecting = true;
        return true;
    }

    public static boolean capture(BedrockPart part, PoseStack.Pose pose, VertexConsumer out,
                                  int light, int overlay, float r, float g, float b, float a) {
        if (!collecting || part.cubes.isEmpty() || !RenderSystem.isOnRenderThread()) return false;
        VertexConsumer delegate = out instanceof UnshadedVertexConsumer u ? u.getDelegate() : out;
        if (delegate != target || r != 1 || g != 1 || b != 1 || a != 1
                || !BATCH.add(part, pose, out, light, overlay)) {
            abandon();
            return false;
        }
        return true;
    }

    private static void abandon() {
        if (!collecting) return;
        collecting = false;
        LiteRenderer.flushPending();
        BATCH.replay();
        BATCH.reset();
    }

    public static void finish(BedrockPart root, RenderType type, boolean complete, MultiBufferSource defer) {
        boolean submit = complete && collecting && BATCH.size() > 0;
        collecting = false;
        BufferBuilder builder = target;
        target = null;
        try {
            if (!submit) return;
            if (!builder.isCurrentBatchEmpty() || !LiteRenderer.draw(root, BATCH, type, defer)) {
                LiteRenderer.flushPending();
                BATCH.replay();
            }
        } finally {
            BATCH.reset();
        }
    }
}
