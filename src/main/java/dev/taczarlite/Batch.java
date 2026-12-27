package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import java.nio.ByteBuffer;
import java.nio.BufferOverflowException;

/** Render-thread scratch space. Capture the actual compile calls, including repeated bones. */
final class Batch {
    static final int MAX_PARTS = 128;
    static final int STRIDE = 128;
    static final int BYTES = MAX_PARTS * STRIDE;

    private final PoseStack.Pose[] poses = new PoseStack.Pose[MAX_PARTS];
    private final Object[] parts = new Object[MAX_PARTS];
    private final VertexConsumer[] outputs = new VertexConsumer[MAX_PARTS];
    private final int[] lights = new int[MAX_PARTS];
    private final int[] overlays = new int[MAX_PARTS];
    private int size;

    int size() { return size; }
    org.joml.Matrix4fc pose(int i) { return poses[i].pose(); }
    Object part(int i) { return parts[i]; }
    boolean unshaded(int i) { return outputs[i] instanceof UnshadedVertexConsumer; }

    boolean add(BedrockPart part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        if (size == MAX_PARTS) return false;
        for (int i = 0; i < part.cubes.size(); ++i) {
            Class<?> type = part.cubes.get(i).getClass();
            if (type != BedrockCubeBox.class && type != BedrockCubePerFace.class) return false;
        }
        return append(part, pose, out, light, overlay);
    }

    boolean addPoly(PolyGeometry part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        if (size == MAX_PARTS) return false;
        int count = part.getVertexCount();
        return count > 0 && (count & 3) == 0 && append(part, pose, out, light, overlay);
    }

    private boolean append(Object part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        if (poses[size] == null) poses[size] = new PoseStack().last();
        poses[size].pose().set(pose.pose());
        poses[size].normal().set(pose.normal());
        parts[size] = part;
        outputs[size] = out;
        lights[size] = light;
        overlays[size] = overlay;
        ++size;
        return true;
    }

    // std140: mat4, three padded mat3 columns and ivec4. No per-frame vertex uploads.
    void write(ByteBuffer dst) {
        dst.clear();
        writeAt(dst, 0);
        dst.limit(size * STRIDE);
    }

    /**
     * Writes this batch into a larger pose block without changing the caller's
     * position or limit. Mesh bone indices remain relative to this batch.
     */
    void writeAt(ByteBuffer dst, int firstBone) {
        if (firstBone < 0) throw new IllegalArgumentException("firstBone must be non-negative");
        long firstByte = (long) firstBone * STRIDE;
        long endByte = firstByte + (long) size * STRIDE;
        if (endByte > dst.capacity()) throw new BufferOverflowException();

        ByteBuffer target = dst;
        if (endByte > dst.limit() || dst.position() != 0) {
            target = dst.duplicate().order(dst.order());
            target.clear();
        }
        for (int i = 0; i < size; ++i) {
            int base = (int) (firstByte + (long) i * STRIDE);
            poses[i].pose().get(base, target);
            var normal = outputs[i] instanceof UnshadedVertexConsumer u
                    ? u.createNormalMatrix() : poses[i].normal();
            // Use explicit byte offsets for the padded columns across JOML releases.
            target.putFloat(base + 64, normal.m00()).putFloat(base + 68, normal.m01()).putFloat(base + 72, normal.m02());
            target.putFloat(base + 80, normal.m10()).putFloat(base + 84, normal.m11()).putFloat(base + 88, normal.m12());
            target.putFloat(base + 96, normal.m20()).putFloat(base + 100, normal.m21()).putFloat(base + 104, normal.m22());
            target.putInt(base + 112, overlays[i] & 65535).putInt(base + 116, overlays[i] >>> 16);
            target.putInt(base + 120, lights[i] & 65535).putInt(base + 124, lights[i] >>> 16);
        }
    }

    // Capture must be off. Replay only the deferred geometry, never functional callbacks.
    void replay() {
        for (int i = 0; i < size; ++i) {
            replayPart(parts[i], poses[i], outputs[i], lights[i], overlays[i]);
        }
    }

    static void replayPart(Object part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        if (part instanceof PolyGeometry poly) {
            poly.compileConsumer(pose, out, light, overlay, 1, 1, 1, 1);
        } else {
            ((BedrockPart) part).compile(pose, out, light, overlay, 1, 1, 1, 1);
        }
    }

    void reset() {
        while (size > 0) {
            --size;
            parts[size] = null;
            outputs[size] = null;
        }
    }
}
