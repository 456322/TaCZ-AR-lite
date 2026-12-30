package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.taczarlite.mixin.RenderStateName;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** A single isolated first-person gun. Never queue across an Iris flush or an attachment. */
public final class PackFeedback {
    private static final int LIMIT = Batch.MAX_PARTS;
    static final int POSE_BYTES = 80;
    static final int MAX_FACES = 16384;
    private static final int MIN_FACES = 256;
    private static final String FULL = "net.irisshaders.batchedentityrendering.impl.FullyBufferedMultiBufferSource";
    private static final PackGeometry[] parts = new PackGeometry[LIMIT];
    private static final Matrix4f[] matrices = new Matrix4f[LIMIT];
    private static final int[] lights = new int[LIMIT], overlays = new int[LIMIT];
    private static final long[] ids = new long[LIMIT];
    private static final PackGeometry[] layout = new PackGeometry[LIMIT];
    private static int size, faces, layoutSize;
    private static boolean uploaded, disabled;
    private static MethodHandle used;
    private static Field wrapper;
    private static VertexConsumer target;
    private static MultiBufferSource source;
    private static FeedbackBuffer gpu;
    private static ByteBuffer poses;
    private static long draws, uploads, replays;

    private PackFeedback() {}

    static void begin(RenderType type, MultiBufferSource buffers, VertexConsumer out) {
        if (disabled || !LiteRenderer.installed() || !Platform.bufferEmpty(out)
                || !PackWriter.aligned(out)) return;
        String name = ((RenderStateName) type).lite$getName();
        if (!("entity_cutout".equals(name) || "entity_cutout_no_cull".equals(name)
                || "tacz_gun_entity_cutout".equals(name))) return;
        MultiBufferSource hand;
        try {
            hand = Platform.handSource(buffers);
        } catch (LinkageError incompatible) {
            disabled = true;
            return;
        }
        if (hand == null || !FULL.equals(hand.getClass().getName()) || !isolated(hand)) return;
        source = hand;
        target = out;
    }

    // The render type seen by TaCZ is usable directly only if Iris has no wrapping
    // function and no previously queued geometry in any of its hand buffers.
    private static boolean isolated(MultiBufferSource hand) {
        try {
            if (used == null) {
                Class<?> type = hand.getClass();
                wrapper = type.getDeclaredField("wrappingFunction");
                if (!wrapper.trySetAccessible()) {
                    disabled = true;
                    return false;
                }
                used = MethodHandles.publicLookup().unreflect(type.getMethod("getUsedSize"))
                        .asType(MethodType.methodType(long.class, MultiBufferSource.class));
            }
            return wrapper.get(hand) == null && (long) used.invokeExact(hand) == 0;
        } catch (Throwable failure) {
            if (failure instanceof Error e && !(e instanceof LinkageError)) throw e;
            disabled = true;
            return false;
        }
    }

    public static boolean capture(PackGeometry part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        if (target == null) return false;
        if (out != target || part == null || size == LIMIT || faces + part.faces() > MAX_FACES) {
            abandon();
            return false;
        }
        if (part.faces() == 0) return true;
        if (matrices[size] == null) matrices[size] = new Matrix4f();
        matrices[size].set(pose.pose());
        parts[size] = part;
        lights[size] = light;
        overlays[size] = overlay;
        ids[size] = PackWriter.ids();
        faces += part.faces();
        size++;
        return true;
    }

    public static void abandon() {
        if (target == null) return;
        try {
            for (int i = 0; i < size; i++) {
                if (!parts[i].submit(matrices[i], target, lights[i], overlays[i], ids[i]))
                    throw new IllegalStateException("Hand buffer closed during TaCZ gun traversal");
            }
            replays++;
        } finally {
            clear();
        }
    }

    static void finish(RenderType type, boolean complete) {
        if (target == null) return;
        if (!complete || size == 0) {
            clear();
            return;
        }
        if (gpu != null) gpu.submitted = false;
        try {
            if (faces >= MIN_FACES && stableLayout() && Platform.bufferEmpty(target) && isolated(source)
                    && PackWriter.aligned(target) && FeedbackBuffer.available()) {
                if (gpu == null) {
                    poses = BufferUtils.createByteBuffer(LIMIT * POSE_BYTES);
                    gpu = FeedbackBuffer.create();
                }
                poses.clear();
                for (int i = 0; i < size; i++) {
                    writePose(poses, i, matrices[i], overlays[i], lights[i], ids[i]);
                }
                poses.limit(size * POSE_BYTES);
                gpu.transform(parts, size, faces, poses, !uploaded);
                if (!uploaded) uploads++;
                uploaded = true;
                if (gpu.render(type)) {
                    if (++draws == 1) GunPipeline.LOG.info("TaCZ-AR-lite PBR: GL 4.0 feedback, {} faces, {} poses", faces, size);
                    clear();
                    return;
                }
                // Avoid retrying a custom or unsupported hand shader each frame.
                disabled = true;
            }
        } catch (RuntimeException | LinkageError failure) {
            disabled = true;
            GunPipeline.LOG.warn("Disabling gun transform feedback until resource reload", failure);
            if (gpu != null && gpu.submitted) {
                clear();
                return;
            }
        }
        abandon();
    }

    static void writePose(ByteBuffer dst, int slot, Matrix4f matrix, int overlay, int light, long ids) {
        int base = slot * POSE_BYTES;
        matrix.get(base, dst);
        dst.putInt(base + 64, overlay).putInt(base + 68, light).putLong(base + 72, ids);
    }

    // Use a single mesh. A change in the visible parts or their order must persist for
    // two submissions before rebuilding. Short-lived animation changes use the CPU writer.
    private static boolean stableLayout() {
        if (size == layoutSize && Arrays.equals(parts, 0, size, layout, 0, size)) return true;
        if (layoutSize > size) Arrays.fill(layout, size, layoutSize, null);
        System.arraycopy(parts, 0, layout, 0, size);
        layoutSize = size;
        uploaded = false;
        return false;
    }

    private static void clear() {
        Arrays.fill(parts, 0, size, null);
        size = faces = 0;
        target = null;
        source = null;
    }

    static void release() {
        clear();
        Arrays.fill(layout, null);
        uploaded = disabled = false;
        layoutSize = 0;
        if (gpu != null) gpu.close();
        gpu = null;
        poses = null;
    }
}
