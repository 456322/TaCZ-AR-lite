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

import static org.lwjgl.opengl.GL40C.*;

/** One render-thread transaction per root in TaCZ's existing model pass. */
public final class GunPipeline {
    static final Logger LOG = LogUtils.getLogger();
    private static final Batch BATCH = new Batch();
    private static boolean meshEnabled = !Boolean.getBoolean("taczarlite.disableMesh");
    private static final boolean CULL = !Boolean.getBoolean("taczarlite.disableCulling");
    private static final boolean STATS = Boolean.getBoolean("taczarlite.cullStats");
    private static boolean meshChecked;
    private static VertexConsumer target;
    private static boolean collecting, poly, pack;

    private GunPipeline() {}

    public static boolean begin(ItemDisplayContext view, RenderType type, VertexConsumer out,
                                MultiBufferSource source, float alpha) {
        if (!available()) return false;
        if (!(view.firstPerson() || view == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || view == ItemDisplayContext.GROUND || view == ItemDisplayContext.FIXED)
                || alpha != 1 || type.mode() != VertexFormat.Mode.QUADS) return false;
        if (CULL && ShaderPacks.pass() == ShaderPacks.Pass.PACK && !Platform.disabled()) {
            // Keep the pack's own buffers, draw order and shader. Only filter collapsed cube faces.
            pack = true;
            return true;
        }
        String name = ((RenderStateName) type).lite$getName();
        return ("entity_cutout".equals(name) || "tacz_gun_entity_cutout".equals(name)
                || "entity_cutout_no_cull".equals(name))
                && start(type, out, source, false);
    }

    public static boolean packFaces() { return pack && RenderSystem.isOnRenderThread(); }

    public static boolean beginPoly(RenderType type, VertexConsumer out, MultiBufferSource source) {
        boolean active = meshEnabled && available() && type.mode() == VertexFormat.Mode.QUADS
                && "entity_cutout_no_cull".equals(((RenderStateName) type).lite$getName())
                && start(type, out, source, true);
        if (STATS) LOG.info("TaCZ-AR-lite mesh capture={} type={} source={} consumer={}", active,
                ((RenderStateName) type).lite$getName(), source.getClass().getName(), out.getClass().getName());
        return active;
    }

    private static boolean available() {
        if (!RenderSystem.isOnRenderThread() || pack) return false;
        if (target == null) return true;
        abandon();
        return false;
    }

    private static boolean start(RenderType type, VertexConsumer out, MultiBufferSource source, boolean mesh) {
        if (!LiteRenderer.ready() || type.format() != DefaultVertexFormat.NEW_ENTITY || source == null
                || source.getClass() != MultiBufferSource.BufferSource.class
                || !Platform.bufferEmpty(out)
                || mesh && (glIsEnabled(GL_STENCIL_TEST) || glIsEnabled(GL_SCISSOR_TEST))) return false;
        target = out;
        poly = mesh;
        collecting = true;
        return true;
    }

    public static boolean capture(BedrockPart part, PoseStack.Pose pose, VertexConsumer out,
                                  int light, int overlay, float r, float g, float b, float a) {
        if (!collecting || part.cubes.isEmpty() || !RenderSystem.isOnRenderThread()) return false;
        VertexConsumer delegate = out instanceof UnshadedVertexConsumer u ? u.getDelegate() : out;
        if (poly || delegate != target || r != 1 || g != 1 || b != 1 || a != 1
                || !BATCH.add(part, pose, out, light, overlay)) {
            abandon();
            return false;
        }
        return true;
    }

    public static boolean capturePoly(PolyGeometry part, PoseStack.Pose pose, VertexConsumer out,
                                      int light, int overlay, float r, float g, float b, float a) {
        if (!collecting || !RenderSystem.isOnRenderThread()) return false;
        // Older loader builds also have compileConsumer but lack the local-space writer.
        if (!meshChecked) {
            meshChecked = true;
            try {
                part.getClass().getDeclaredMethod("compileForAcceleratedMesh", VertexConsumer.class, int.class);
                part.getClass().getDeclaredMethod("getVertexCount");
            } catch (ReflectiveOperationException | LinkageError | SecurityException e) {
                meshEnabled = false;
                LOG.info("Mesh Loader has no compatible local-space geometry API. Using its consumer path");
            }
        }
        if (!meshEnabled || !poly || out != target || r != 1 || g != 1 || b != 1 || a != 1
                || !BATCH.addPoly(part, pose, out, light, overlay)) {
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

    public static void finish(Object root, RenderType type, boolean complete, MultiBufferSource defer) {
        if (pack) {
            pack = false;
            return;
        }
        boolean submit = complete && collecting && BATCH.size() > 0;
        if (STATS && poly) LOG.info("TaCZ-AR-lite mesh end: submit={} parts={} vertices={}",
                submit, BATCH.size(), Mesh.vertexCapacity(BATCH));
        collecting = poly = false;
        VertexConsumer builder = target;
        target = null;
        try {
            if (!submit) return;
            if (!Platform.bufferEmpty(builder) || !LiteRenderer.draw(root, BATCH, type, defer)) {
                LiteRenderer.flushPending();
                BATCH.replay();
            }
        } finally {
            BATCH.reset();
        }
    }
}
