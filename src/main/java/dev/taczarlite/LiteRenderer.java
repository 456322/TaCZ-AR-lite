package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.compat.oculus.OculusCompat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;

import static dev.taczarlite.GunPipeline.LOG;
import static org.lwjgl.opengl.GL40C.*;

@Mod.EventBusSubscriber(modid = TaczArLite.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class LiteRenderer {
    // Bound by allocated geometry, not the number of different guns in the shot.
    private static final long MAX_BYTES = 32L << 20;
    private static final boolean BATCHING = !Boolean.getBoolean("taczarlite.disableBatching");
    private static final DrawList<Mesh, RenderType> draws = new DrawList<>();
    private static final Matrix4f projection = new Matrix4f(), view = new Matrix4f();
    private static final Matrix3f inverseView = new Matrix3f();
    private static MultiBufferSource entitySource;
    private static long allocated, drawCalls, instances, uploads;
    private static int framebuffer;
    private static boolean queued;
    private static long retryAfter;
    // Never churn a full set of live guns and attachments on every frame.
    private static final long KEEP_ALIVE_NS = 250_000_000L;
    private static final LinkedHashMap<BedrockPart, Mesh> MESHES = new LinkedHashMap<>(8, 0.75f, true);
    private static final ByteBuffer POSES = BufferUtils.createByteBuffer(Batch.BYTES);
    private static ShaderInstance shader;
    private static int ubo;
    private static boolean tested;

    private LiteRenderer() {}

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) {
        release();
        if (Boolean.getBoolean("taczarlite.disabled") || ModList.get().isLoaded("acceleratedrendering")) {
            LOG.info("TaCZ-AR-lite inactive (disabled or Accelerated Rendering installed)");
            return;
        }
        var gl = GL.getCapabilities();
        if (!gl.OpenGL40 || gl.glDrawElementsIndirect == 0 || gl.glBindBufferBase == 0
                || glGetInteger(GL_MAX_UNIFORM_BLOCK_SIZE) < Batch.BYTES) {
            LOG.info("TaCZ-AR-lite requires OpenGL 4.0 indirect drawing and a 16 KiB UBO, using TaCZ");
            return;
        }
        try {
            var program = new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation(TaczArLite.ID, "gun"), DefaultVertexFormat.NEW_ENTITY);
            event.registerShader(program, LiteRenderer::install);
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.warn("TaCZ-AR-lite shader unavailable, using TaCZ", failure);
        }
    }

    private static void install(ShaderInstance program) {
        int id = program.getId();
        if (glGetProgrami(id, GL_LINK_STATUS) == GL_TRUE) {
            int block = glGetUniformBlockIndex(id, "Poses");
            if (program.getUniform("PartStride") != null && program.getUniform("PartBase") != null
                    && block != GL_INVALID_INDEX && glGetActiveUniformBlocki(id, block, GL_UNIFORM_BLOCK_DATA_SIZE) == Batch.BYTES
                    && glGetAttribLocation(id, "Position") == 0 && glGetAttribLocation(id, "UV0") == 2
                    && glGetAttribLocation(id, "UV1") == 3 && glGetAttribLocation(id, "Normal") == 5) {
                glUniformBlockBinding(id, block, 0);
                shader = program;
                return;
            }
        }
        LOG.warn("TaCZ-AR-lite shader layout unsupported, using TaCZ");
    }

    static boolean ready() {
        return shader != null && !OculusCompat.isUsingRenderPack();
    }


    /** Only world-entity cutouts are collected. Hands, scopes and callbacks stay immediate. */
    public static void beginEntities(MultiBufferSource source) {
        if (!BATCHING || !ready() || source == null || !RenderSystem.isOnRenderThread()) return;
        endEntities();
        framebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        entitySource = source;
    }

    public static void endEntities() {
        if (entitySource == null) return;
        entitySource = null;
        flushPending();
    }

    public static void flushSource(MultiBufferSource source) {
        if (source == entitySource && RenderSystem.isOnRenderThread()) flushPending();
    }

    private static Mesh mesh(BedrockPart root, Batch batch) {
        long now = System.nanoTime();
        Mesh cached = MESHES.get(root);
        if (cached != null && cached.matches(batch)) {
            cached.lastUse = now;
            return cached;
        }
        // A layout change can dispose the VAO still referenced by pending instances.
        if (cached != null) {
            flushPending();
            allocated -= cached.storageBytes();
            MESHES.remove(root).close();
        }
        if (now < retryAfter) return null;
        Mesh baked;
        try (Bindings ignored = new Bindings()) {
            baked = Mesh.bake(batch);
        }
        if (baked == null) return null;
        if ((MESHES.size() >= 256 || allocated + baked.storageBytes() > MAX_BYTES)) {
            flushPending();
            var it = MESHES.values().iterator();
            while (it.hasNext() && (MESHES.size() >= 256 || allocated + baked.storageBytes() > MAX_BYTES)) {
                Mesh old = it.next();
                if (now - old.lastUse < KEEP_ALIVE_NS) break;
                allocated -= old.storageBytes();
                it.remove();
                old.close();
            }
            if ((MESHES.size() >= 256 || allocated + baked.storageBytes() > MAX_BYTES)) {
                retryAfter = now + KEEP_ALIVE_NS;
                baked.close();
                return null;
            }
        }
        baked.lastUse = now;
        MESHES.put(root, baked);
        allocated += baked.storageBytes();
        return baked;
    }

    static boolean draw(BedrockPart root, Batch batch, RenderType type, MultiBufferSource source) {
        try {
            boolean defer = tested && source != null && source == entitySource
                    && !glIsEnabled(GL_STENCIL_TEST) && !glIsEnabled(GL_SCISSOR_TEST)
                    && glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == framebuffer;
            if (!defer || !draws.fits(batch.size())) flushPending();
            if (shader == null) return false;
            Mesh geometry = mesh(root, batch);
            if (geometry == null || shader == null) {
                flushPending();
                return false;
            }
            if (!geometry.visible(batch, RenderSystem.getProjectionMatrix(), RenderSystem.getModelViewMatrix())) return true;
            if (draws.size() != 0 && (!projection.equals(RenderSystem.getProjectionMatrix())
                    || !view.equals(RenderSystem.getModelViewMatrix())
                    || !inverseView.equals(RenderSystem.getInverseViewRotationMatrix()))) {
                long low = geometry.visibleLow(), high = geometry.visibleHigh();
                flushPending();
                if (shader == null) return false;
                geometry.restoreVisible(low, high);
            }
            if (draws.size() == 0) {
                projection.set(RenderSystem.getProjectionMatrix());
                view.set(RenderSystem.getModelViewMatrix());
                inverseView.set(RenderSystem.getInverseViewRotationMatrix());
                POSES.clear();
            }
            batch.writeAt(POSES, draws.bones());
            draws.append(geometry, type, batch.size(), geometry.visibleLow(), geometry.visibleHigh());
            queued = defer;
            return defer || flushPending();
        } catch (RuntimeException | LinkageError ex) {
            if (queued) flushPending();
            else draws.clear();
            shader = null;
            LOG.warn("TaCZ-AR-lite disabled until resource reload", ex);
            return false;
        }
    }

    static boolean flushPending() {
        if (draws.size() == 0) return true;
        ShaderInstance program = shader;
        int submitted = 0;
        try (Bindings saved = new Bindings()) {
            if (program == null) return false;
            if (ubo == 0) {
                ubo = glGenBuffers();
                glBindBuffer(GL_UNIFORM_BUFFER, ubo);
                glBufferData(GL_UNIFORM_BUFFER, Batch.BYTES, GL_STREAM_DRAW);
                if (ubo == 0 || glGetBufferParameteri(GL_UNIFORM_BUFFER, GL_BUFFER_SIZE) != Batch.BYTES)
                    throw new IllegalStateException("Could not allocate pose buffer");
            }
            POSES.position(0).limit(draws.bones() * Batch.STRIDE);
            glBindBufferBase(GL_UNIFORM_BUFFER, 0, ubo);
            glBufferSubData(GL_UNIFORM_BUFFER, 0, POSES);
            uploads++;
            for (int k = 0; k < draws.size(); k++) {
                var run = draws.get(k);
                run.mesh.restoreVisible(run.low, run.high);
                run.type.setupRenderState();
                try {
                    if (RenderSystem.getShader() != GameRenderer.getRendertypeEntityCutoutShader()) {
                        if (draws.size() == 1 && run.instances == 1) return false;
                        throw new IllegalStateException("Entity shader changed during a queued pass");
                    }
                    setUniforms(program);
                    program.getUniform("PartBase").set(run.base);
                    program.getUniform("PartStride").set(run.stride);
                    try {
                        program.apply();
                        if (!tested && glGetError() != GL_NO_ERROR)
                            throw new IllegalStateException("GL error before first indirect draw");
                        run.mesh.draw(run.instances);
                        submitted = k + 1;
                        drawCalls++;
                        instances += run.instances;
                        if (!tested) {
                            int error = glGetError();
                            if (error != GL_NO_ERROR) {
                                submitted = 0;
                                shader = null;
                                LOG.warn("TaCZ-AR-lite first indirect submission reported GL error {}, disabling", error);
                                return false;
                            }
                            tested = true;
                            LOG.info("TaCZ-AR-lite active: GL 4.0 indexed indirect, {} parts in first draw", run.stride);
                        }
                    } finally {
                        program.clear();
                    }
                } finally {
                    run.type.clearRenderState();
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            shader = null;
            LOG.warn("TaCZ-AR-lite disabled until resource reload", failure);
        } finally {
            try {
                if (queued && submitted < draws.size()) {
                    shader = null;
                    LOG.warn("TaCZ-AR-lite replaying pending entity draws through TaCZ");
                    var vanilla = MultiBufferSource.immediate(new com.mojang.blaze3d.vertex.BufferBuilder(256));
                    for (int k = submitted; k < draws.size(); k++) {
                        var r = draws.get(k);
                        r.mesh.replay(POSES, r.base, r.instances, vanilla.getBuffer(r.type));
                        vanilla.endBatch(r.type);
                    }
                }
            } finally {
                queued = false;
                draws.clear();
            }
        }
        return submitted != 0;
    }

    private static void setUniforms(ShaderInstance s) {
        s.setSampler("Sampler0", RenderSystem.getShaderTexture(0));
        s.setSampler("Sampler1", RenderSystem.getShaderTexture(1));
        s.setSampler("Sampler2", RenderSystem.getShaderTexture(2));
        s.MODEL_VIEW_MATRIX.set(view);
        s.PROJECTION_MATRIX.set(projection);
        s.INVERSE_VIEW_ROTATION_MATRIX.set(inverseView);
        s.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        s.FOG_START.set(RenderSystem.getShaderFogStart());
        s.FOG_END.set(RenderSystem.getShaderFogEnd());
        s.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        s.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        RenderSystem.setupShaderLights(s);
    }

    /** Slot 0 can be a range owned by another mod. Restore both indexed and generic bindings. */
    private static final class Bindings implements AutoCloseable {
        final int vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        final int array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        final int indirect = glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);
        final int uniform = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        final int slot = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0);
        final long start = slot == 0 ? 0 : glGetInteger64i(GL_UNIFORM_BUFFER_START, 0);
        final long length = slot == 0 ? 0 : glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, 0);

        @Override public void close() {
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, array);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER, indirect);
            if (length > 0) glBindBufferRange(GL_UNIFORM_BUFFER, 0, slot, start, length);
            else glBindBufferBase(GL_UNIFORM_BUFFER, 0, slot);
            glBindBuffer(GL_UNIFORM_BUFFER, uniform);
        }
    }

    private static void release() {
        shader = null; // GameRenderer owns the registered ShaderInstance.
        tested = false;
        draws.clear();
        entitySource = null;
        allocated = retryAfter = 0;
        queued = false;
        MESHES.values().forEach(Mesh::close);
        MESHES.clear();
        if (ubo != 0) glDeleteBuffers(ubo);
        ubo = 0;
    }

    @Mod.EventBusSubscriber(modid = TaczArLite.ID, value = Dist.CLIENT)
    public static final class Cleanup {
        @SubscribeEvent public static void stage(RenderLevelStageEvent event) {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) endEntities();
        }

        @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) {
            if (RenderSystem.isOnRenderThread()) release();
        }
    }
}
