package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.logging.LogUtils;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import dev.taczarlite.mixin.RenderStateName;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import org.slf4j.Logger;

import static org.lwjgl.opengl.GL40C.*;

/** Capture one cutout root or one complete translucent model at a time. */
public final class GunPipeline {
    static final Logger LOG = LogUtils.getLogger();
    private static final Batch BATCH = new Batch();
    private static boolean meshEnabled = !Boolean.getBoolean("taczarlite.disableMesh");
    private static final boolean CULL = !Boolean.getBoolean("taczarlite.disableCulling");
    private static final boolean STATS = Boolean.getBoolean("taczarlite.cullStats");
    private static boolean meshChecked;
    private static VertexConsumer target;
    private static boolean collecting, poly, pack;
    private static BedrockModel transparentModel;
    private static int remainingRoots;
    private static boolean betweenRoots;
    private static VertexConsumer packTarget;
    private static long packParts;

    private GunPipeline() {}

    // TaCZ checks its bridge before picking the gun/optic path and again in every part.
    // Never change AR's global item, text or entity switches.
    public static boolean allowTaCZAr() {
        if (!ShaderPacks.fullAr() || !RenderSystem.isOnRenderThread()) return true;
        if (collecting) return false;
        return ShaderPacks.allowAr(LiteRenderer.installed(), ShaderPacks.pass());
    }

    public static boolean begin(BedrockModel model, BedrockPart root, ItemDisplayContext view, RenderType type,
                                VertexConsumer out,
                                MultiBufferSource source, float alpha, boolean handGun) {
        if (betweenRoots && RenderSystem.isOnRenderThread()) {
            betweenRoots = false;
            collecting = true;
            if (transparentModel == model && target == out) return true;
            // Unexpected interruption of TaCZ's loop. Return the prefix before a new capture.
            abandon();
            transparentModel = null;
            target = null;
            return false;
        }
        if (!available()) return false;
        if (!(view.firstPerson() || view == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || view == ItemDisplayContext.GROUND || view == ItemDisplayContext.FIXED)
                || type.mode() != VertexFormat.Mode.QUADS) return false;
        ShaderPacks.Pass pass = ShaderPacks.pass();
        if (pass != ShaderPacks.Pass.PLAIN) {
            if (alpha != 1 || !CULL || Platform.disabled() || !ShaderPacks.allowLitePack(pass, ShaderPacks.fullAr())) return false;
            // Standalone Lite only. Never filter or capture an AR-owned shader pass.
            packTarget = PackWriter.accepts(out) ? out : null;
            if (handGun && packTarget != null) PackFeedback.begin(type, source, out);
            pack = true;
            return true;
        }
        String name = ((RenderStateName) type).lite$getName();
        if ("entity_translucent".equals(name) || "tacz_gun_entity_translucent".equals(name)) {
            var roots = model.getShouldRender();
            if (!LiteRenderer.translucentReady() || !canStartRoots(roots, root)
                    || !start(type, out, source, false)) return false;
            transparentModel = model;
            remainingRoots = roots.size();
            return true;
        }
        return alpha == 1 && ("entity_cutout".equals(name) || "tacz_gun_entity_cutout".equals(name)
                || "entity_cutout_no_cull".equals(name))
                && LiteRenderer.installed() && start(type, out, source, false);
    }

    // Both TaCZ versions call endBatch once after looping over getShouldRender().
    // Even a zero-vertex fallback must not start another capture midway through the list.
    static boolean canStartRoots(java.util.List<BedrockPart> roots, BedrockPart root) {
        return !roots.isEmpty() && roots.get(0) == root && roots.lastIndexOf(root) == 0;
    }

    public static boolean packFaces() { return pack && RenderSystem.isOnRenderThread(); }

    public static boolean bulk(VertexConsumer out) {
        return pack && packTarget != null && (out == packTarget
                || out instanceof UnshadedVertexConsumer u && u.getDelegate() == packTarget)
                && RenderSystem.isOnRenderThread();
    }

    static void submitted() { packParts++; }

    public static boolean beginPoly(RenderType type, VertexConsumer out, MultiBufferSource source) {
        boolean active = meshEnabled && available() && type.mode() == VertexFormat.Mode.QUADS
                && "entity_cutout_no_cull".equals(((RenderStateName) type).lite$getName())
                && LiteRenderer.ready() && start(type, out, source, true);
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
        if (type.format() != DefaultVertexFormat.NEW_ENTITY || source == null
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
        if (poly || delegate != target || r != 1 || g != 1 || b != 1 || !(a >= 0 && a <= 1)
                || a != 1 && transparentModel == null
                || !BATCH.add(part, pose, out, light, overlay, a)) {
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
            try {
                PackFeedback.finish(type, complete);
            } finally {
                packTarget = null;
                pack = false;
            }
            return;
        }
        boolean translucent = transparentModel != null;
        if (translucent) {
            if (complete && collecting && --remainingRoots > 0) {
                betweenRoots = true;
                collecting = false;
                return;
            }
            root = transparentModel;
            transparentModel = null;
        }
        boolean submit = complete && collecting && BATCH.size() > 0;
        if (STATS && poly) LOG.info("TaCZ-AR-lite mesh end: submit={} parts={} vertices={}",
                submit, BATCH.size(), Mesh.vertexCapacity(BATCH));
        collecting = poly = false;
        VertexConsumer builder = target;
        target = null;
        try {
            if (!submit) return;
            if (!Platform.bufferEmpty(builder) || !(translucent
                    ? LiteRenderer.drawTranslucent(root, BATCH, type)
                    : LiteRenderer.draw(root, BATCH, type, defer))) {
                LiteRenderer.flushPending();
                BATCH.replay();
            }
        } finally {
            BATCH.reset();
        }
    }
}
