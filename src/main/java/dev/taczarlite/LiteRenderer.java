package dev.taczarlite;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.joml.Matrix3f;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;

import static dev.taczarlite.GunPipeline.LOG;
import static org.lwjgl.opengl.GL40C.*;

public final class LiteRenderer {
    // Bound by allocated geometry, not the number of different guns in the shot.
    static final long MAX_BYTES = 32L << 20;
    private static final boolean BATCHING = !Boolean.getBoolean("taczarlite.disableBatching");
    private static final DrawList<Mesh, RenderType> draws = new DrawList<>();
    private static final Matrix4f projection = new Matrix4f(), view = new Matrix4f();
    private static final Matrix3f inverseView = new Matrix3f(), currentInverse = new Matrix3f();
    private static MultiBufferSource entitySource;
    private static long allocated, drawCalls, polyDraws, instances, uploads, materialBinds;
    private static final PosePlan plan = new PosePlan();
    private static final int[] slots = new int[Batch.MAX_PARTS];
    private static long meshBakes, poseInputs, poseWrites, repeatedParts, slotHits, poseBytes;
    private static int framebuffer;
    private static boolean queued;
    private static long retryAfter;
    // Never churn a full set of live guns and attachments on every frame.
    private static final long KEEP_ALIVE_NS = 250_000_000L;
    private static final LinkedHashMap<Object, Mesh> MESHES = new LinkedHashMap<>(8, 0.75f, true);
    private static final ByteBuffer POSES = BufferUtils.createByteBuffer(Batch.BYTES);
    private static ShaderInstance shader, translucentShader;
    // Rotate storage, not indexed binding points. The shader always reads binding 0.
    private static final int[] ubos = new int[Math.max(1, Math.min(8,
            Integer.getInteger("taczarlite.uboSlots", 4)))];
    private static int nextUbo;
    private static boolean tested;

    private LiteRenderer() {}

    static void register(net.minecraft.server.packs.resources.ResourceProvider resources,
                         java.util.function.BiConsumer<ShaderInstance, java.util.function.Consumer<ShaderInstance>> register) {
        release();
        ShaderPacks.reload();
        if (Platform.disabled()) {
            LOG.info("TaCZ-AR-lite inactive (disabled)");
            return;
        }
        var gl = GL.getCapabilities();
        if (!gl.OpenGL40 || gl.glDrawElementsIndirect == 0 || gl.glBindBufferBase == 0
                || glGetInteger(GL_MAX_UNIFORM_BLOCK_SIZE) < Batch.BYTES) {
            LOG.info("TaCZ-AR-lite requires OpenGL 4.0 indirect drawing and a 16 KiB UBO, using TaCZ");
            return;
        }
        try {
            LensCrop.reload(resources);
            var program = new ShaderInstance(resources, Platform.shaderId("gun"), DefaultVertexFormat.NEW_ENTITY);
            register.accept(program, s -> install(s, false));
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.warn("TaCZ-AR-lite shader unavailable, using TaCZ", failure);
            return;
        }
        try {
            var program = new ShaderInstance(resources, Platform.shaderId("gun_translucent"), DefaultVertexFormat.NEW_ENTITY);
            register.accept(program, s -> install(s, true));
        } catch (IOException | RuntimeException | LinkageError failure) {
            LOG.warn("TaCZ-AR-lite translucent shader unavailable, using TaCZ for transparency", failure);
        }
    }

    private static void install(ShaderInstance program, boolean translucent) {
        int id = program.getId();
        if (glGetProgrami(id, GL_LINK_STATUS) == GL_TRUE) {
            int block = glGetUniformBlockIndex(id, "Poses");
            if (program.getUniform("PartStride") != null && program.getUniform("SlotBase") != null
                    && block != GL_INVALID_INDEX && glGetActiveUniformBlocki(id, block, GL_UNIFORM_BLOCK_DATA_SIZE) == Batch.BYTES
                    && glGetAttribLocation(id, "Position") == 0 && glGetAttribLocation(id, "UV0") == 2
                    && glGetAttribLocation(id, "UV1") == 3 && glGetAttribLocation(id, "Normal") == 5) {
                glUniformBlockBinding(id, block, 0);
                if (translucent) {
                    translucentShader = program;
                    return;
                }
                shader = program;
                if (ShaderPacks.fullAr())
                    LOG.info("TaCZ-AR-lite coexistence: Lite for plain TaCZ models, Accelerated Rendering for shader packs");
                return;
            }
        }
        LOG.warn("TaCZ-AR-lite shader layout unsupported, using TaCZ");
    }

    static boolean translucentReady() { return shader != null && translucentShader != null; }

    static boolean installed() { return shader != null; }

    static boolean ready() {
        return shader != null && ShaderPacks.pass() == ShaderPacks.Pass.PLAIN;
    }


    /** Only world-entity cutouts are collected. Hands, scopes and callbacks stay immediate. */
    public static void beginEntities(MultiBufferSource source) {
        if (!RenderSystem.isOnRenderThread()) return;
        endEntities();
        if (!BATCHING || !ready() || source == null) return;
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

    private static Mesh mesh(Object root, Batch batch, boolean translucent) {
        long now = System.nanoTime();
        Mesh cached = MESHES.get(root);
        if (cached != null && cached.match(batch, slots)) {
            cached.lastUse = now;
            slotHits++;
            return cached;
        }
        if (now < retryAfter) return null;
        SlotLayout previous = cached == null ? null : cached.layout();
        // A layout change can dispose the VAO still referenced by pending instances.
        if (cached != null) {
            flushPending();
            allocated -= cached.storageBytes();
            MESHES.remove(root).close();
        }
        SlotLayout layout = translucent ? SlotLayout.translucent(batch, previous) : SlotLayout.create(root, batch, previous);
        if (layout == null || layout.capacity() <= 0) return null;
        Mesh baked;
        try (Mesh.Prepared ready = Mesh.prepare(layout, translucent)) {
            if (ready == null || !ready.mesh.match(batch, slots)) return null;
            baked = ready.mesh;
            // Check capacity before creating any driver objects. Keep recently used meshes.
            long bytes = baked.storageBytes();
            if (MESHES.size() >= 256 || allocated + bytes > MAX_BYTES) {
                flushPending();
                var it = MESHES.values().iterator();
                while (it.hasNext() && (MESHES.size() >= 256 || allocated + bytes > MAX_BYTES)) {
                    Mesh old = it.next();
                    if (now - old.lastUse < KEEP_ALIVE_NS) break;
                    allocated -= old.storageBytes();
                    it.remove();
                    old.close();
                }
                if (MESHES.size() >= 256 || allocated + bytes > MAX_BYTES) {
                    retryAfter = System.nanoTime() + KEEP_ALIVE_NS;
                    return null;
                }
            }
            if (ready.vertices.hasRemaining()) {
                try (UploadBindings ignored = new UploadBindings()) {
                    if (!ready.upload()) return null;
                }
            }
        }
        meshBakes++;
        baked.lastUse = System.nanoTime();
        MESHES.put(root, baked);
        allocated += baked.storageBytes();
        return baked;
    }

    static boolean draw(Object root, Batch batch, RenderType type, MultiBufferSource source) {
        try {
            boolean defer = tested && source != null && source == entitySource
                    && !glIsEnabled(GL_STENCIL_TEST) && !glIsEnabled(GL_SCISSOR_TEST)
                    && glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING) == framebuffer;
            if (!defer) flushPending();
            if (shader == null) return false;
            Mesh geometry = mesh(root, batch, false);
            if (geometry == null || shader == null) {
                flushPending();
                return false;
            }
            geometry.collect(batch, slots, plan, RenderSystem.getProjectionMatrix(), RenderSystem.getModelViewMatrix());
            if (plan.size() == 0) return true;
            plan.prepare();
            geometry.foldRepeat(batch, plan);
            Platform.inverseView(currentInverse);
            if (draws.size() != 0 && (!draws.fits(plan.lanes())
                    || !projection.equals(RenderSystem.getProjectionMatrix())
                    || !view.equals(RenderSystem.getModelViewMatrix())
                    || !inverseView.equals(currentInverse))) {
                flushPending();
                if (shader == null) return false;
            }
            if (draws.size() == 0) {
                projection.set(RenderSystem.getProjectionMatrix());
                view.set(RenderSystem.getModelViewMatrix());
                inverseView.set(currentInverse);
                POSES.clear();
            }
            plan.write(batch, POSES, draws.lanes());
            for (int s = 0; s < plan.segments(); s++) {
                draws.append(geometry, type, plan.stride(s), plan.low(s), plan.high(s),
                        plan.tailLow(), plan.tailHigh());
            }
            poseInputs += plan.size();
            poseWrites += plan.bases();
            repeatedParts += plan.repeats();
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

    // Never defer alpha blending across a material, lens mask, attachment or another gun.
    static boolean drawTranslucent(Object model, Batch batch, RenderType type) {
        flushPending();
        ShaderInstance program = translucentShader;
        if (program == null || !ready()) return false;
        boolean submitted = false;
        try {
            Mesh geometry = mesh(model, batch, true);
            if (geometry == null) return false;
            projection.set(RenderSystem.getProjectionMatrix());
            view.set(RenderSystem.getModelViewMatrix());
            geometry.collect(batch, slots, plan, projection, view);
            if (plan.size() == 0) return true;
            int count = geometry.sort(batch, plan, RenderSystem.getVertexSorting());
            if (count <= 0) return false;

            Platform.inverseView(inverseView);
            POSES.clear();
            int lanes = plan.writeTranslucent(batch, POSES, geometry.layout().size());
            POSES.limit(lanes * PosePlan.LANE);
            try (DrawBindings saved = new DrawBindings()) {
                type.setupRenderState();
                try {
                    ShaderInstance expected = GameRenderer.getRendertypeEntityTranslucentShader();
                    if (expected == null || RenderSystem.getShader() != expected) return false;
                    bindNextPoseBuffer();
                    glBufferSubData(GL_UNIFORM_BUFFER, 0, POSES);
                    uploads++;
                    poseBytes += POSES.limit();
                    setUniforms(program);
                    program.getUniform("SlotBase").set(0);
                    program.getUniform("PartStride").set(lanes);
                    try {
                        program.apply();
                        materialBinds++;
                        geometry.drawSorted(count);
                        submitted = true;
                        drawCalls++;
                        instances++;
                    } finally {
                        program.clear();
                    }
                } finally {
                    type.clearRenderState();
                }
            }
            return true;
        } catch (RuntimeException | LinkageError failure) {
            translucentShader = null;
            LOG.warn("TaCZ-AR-lite transparency disabled until resource reload", failure);
            return submitted;
        }
    }

    static boolean flushPending() {
        if (draws.size() == 0) return true;
        ShaderInstance program = shader;
        int submitted = 0;
        try {
            if (program == null || !ready()) return false;
            try (DrawBindings saved = new DrawBindings()) {
                POSES.position(0).limit(draws.lanes() * PosePlan.LANE);
                bindNextPoseBuffer();
                glBufferSubData(GL_UNIFORM_BUFFER, 0, POSES);
                uploads++;
                poseBytes += POSES.limit();
                var base = program.getUniform("SlotBase");
                var stride = program.getUniform("PartStride");
                while (submitted < draws.size()) {
                    var first = draws.get(submitted);
                    RenderType type = first.type;
                    type.setupRenderState();
                    try {
                        String name = ((dev.taczarlite.mixin.RenderStateName) type).lite$getName();
                        boolean noCull = "entity_cutout_no_cull".equals(name);
                        ShaderInstance expected = noCull ? GameRenderer.getRendertypeEntityCutoutNoCullShader()
                                : GameRenderer.getRendertypeEntityCutoutShader();
                        if (expected == null || RenderSystem.getShader() != expected) {
                            if (draws.size() == 1 && first.instances == 1) return false;
                            throw new IllegalStateException("Entity shader changed during a queued pass");
                        }
                        // Custom TaCZ state may have per-draw hooks. Never cross a material or UBO boundary.
                        int end = noCull || "entity_cutout".equals(name)
                                ? draws.materialEnd(submitted) : submitted + 1;
                        setUniforms(program);
                        base.set(first.base - first.firstSlot());
                        stride.set(first.stride);
                        try {
                            program.apply();
                            materialBinds++;
                            if (!tested && glGetError() != GL_NO_ERROR)
                                throw new IllegalStateException("GL error before first indirect draw");
                            int previousStride = first.stride;
                            Mesh bound = null;
                            while (submitted < end) {
                                var run = draws.get(submitted);
                                if (run != first) {
                                    base.set(run.base - run.firstSlot());
                                    base.upload();
                                    if (previousStride != run.stride) {
                                        stride.set(run.stride);
                                        stride.upload();
                                        previousStride = run.stride;
                                    }
                                }
                                run.mesh.restoreVisible(run.low, run.high, run.tailLow, run.tailHigh);
                                run.mesh.draw(run.instances, run.mesh != bound);
                                bound = run.mesh;
                                ++submitted;
                                drawCalls++;
                                if (run.mesh.poly()) polyDraws++;
                                instances += run.instances;
                            }
                            if (!tested) {
                                int error = glGetError();
                                if (error != GL_NO_ERROR) {
                                    submitted = 0;
                                    shader = null;
                                    LOG.warn("TaCZ-AR-lite first indirect submission reported GL error {}, disabling", error);
                                    return false;
                                }
                                tested = true;
                                LOG.info("TaCZ-AR-lite active: GL 4.0 indexed indirect, {} pose bytes in first draw", first.stride * PosePlan.LANE);
                            }
                        } finally {
                            program.clear();
                        }
                    } finally {
                        type.clearRenderState();
                    }
                }
            }
        } catch (RuntimeException | LinkageError failure) {
            shader = null;
            LOG.warn("TaCZ-AR-lite disabled until resource reload", failure);
        } finally {
            try {
                if ((queued || submitted > 0) && submitted < draws.size()) {
                    int start = submitted;
                    Platform.replay(vanilla -> {
                        for (int k = start; k < draws.size(); k++) {
                            var r = draws.get(k);
                            r.mesh.replay(POSES, r, vanilla.getBuffer(r.type));
                            vanilla.endBatch(r.type);
                        }
                    });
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
        Platform.setInverseView(s, inverseView);
        s.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        s.FOG_START.set(RenderSystem.getShaderFogStart());
        s.FOG_END.set(RenderSystem.getShaderFogEnd());
        s.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        s.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        RenderSystem.setupShaderLights(s);
    }

    static void bindNextPoseBuffer() {
        int slot = nextUbo;
        int id = ubos[slot];
        if (id == 0) {
            id = glGenBuffers();
            if (id == 0) throw new IllegalStateException("Could not create pose buffer");
            ubos[slot] = id;
            glBindBuffer(GL_UNIFORM_BUFFER, id);
            glBufferData(GL_UNIFORM_BUFFER, Batch.BYTES, GL_STREAM_DRAW);
            if (glGetBufferParameteri(GL_UNIFORM_BUFFER, GL_BUFFER_SIZE) != Batch.BYTES)
                throw new IllegalStateException("Could not allocate pose buffer");
        }
        // glBindBufferBase also selects the generic target for glBufferSubData.
        glBindBufferBase(GL_UNIFORM_BUFFER, 0, id);
        nextUbo = slot + 1 == ubos.length ? 0 : slot + 1;
    }

    // Upload changes ARRAY_BUFFER but never touches UBOs. The EBO belongs to the private VAO.
    private static final class UploadBindings implements AutoCloseable {
        final int vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        final int array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        final int indirect = glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);

        @Override public void close() {
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, array);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER, indirect);
        }
    }

    /** Existing VAOs need no ARRAY_BUFFER bind. Slot 0 may be a range owned by another mod. */
    private static final class DrawBindings implements AutoCloseable {
        final int vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        final int indirect = glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);
        final int uniform = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        final int slot = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, 0);
        final long start = slot == 0 ? 0 : glGetInteger64i(GL_UNIFORM_BUFFER_START, 0);
        final long length = slot == 0 ? 0 : glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, 0);

        @Override public void close() {
            glBindVertexArray(vao);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER, indirect);
            if (length > 0) glBindBufferRange(GL_UNIFORM_BUFFER, 0, slot, start, length);
            else glBindBufferBase(GL_UNIFORM_BUFFER, 0, slot);
            if (uniform != slot) glBindBuffer(GL_UNIFORM_BUFFER, uniform);
        }
    }

    static void release() {
        PackFeedback.release();
        shader = translucentShader = null; // GameRenderer owns the registered shaders.
        tested = false;
        draws.clear();
        entitySource = null;
        allocated = retryAfter = 0;
        queued = false;
        MESHES.values().forEach(Mesh::close);
        MESHES.clear();
        nextUbo = 0;
        for (int i = 0; i < ubos.length; i++) {
            if (ubos[i] != 0) glDeleteBuffers(ubos[i]);
            ubos[i] = 0;
        }
    }

}
