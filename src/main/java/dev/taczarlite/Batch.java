package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import java.nio.ByteBuffer;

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
    private final float[] alphas = new float[MAX_PARTS];
    private int size;

    int size() { return size; }
    org.joml.Matrix4fc pose(int i) { return poses[i].pose(); }
    Object part(int i) { return parts[i]; }
    boolean unshaded(int i) { return outputs[i] instanceof UnshadedVertexConsumer; }

    boolean add(BedrockPart part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        return add(part, pose, out, light, overlay, 1);
    }

    boolean add(BedrockPart part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay, float alpha) {
        if (size == MAX_PARTS || !supported(part)) return false;
        alphas[size] = alpha;
        return append(part, pose, out, light, overlay);
    }

    static boolean supported(BedrockPart part) {
        for (int i = 0; i < part.cubes.size(); ++i) {
            Class<?> type = part.cubes.get(i).getClass();
            if (type != BedrockCubeBox.class && type != BedrockCubePerFace.class) return false;
        }
        return true;
    }

    boolean addPoly(PolyGeometry part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay) {
        if (size == MAX_PARTS) return false;
        alphas[size] = 1;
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

    // Only compare duplicate references that would otherwise need a second draw.
    boolean samePose(int i, int j) {
        if (alphas[i] != alphas[j] || lights[i] != lights[j] || overlays[i] != overlays[j]
                || !poses[i].pose().equals(poses[j].pose())) return false;
        if (unshaded(i) || unshaded(j)) return outputs[i] == outputs[j];
        return poses[i].normal().equals(poses[j].normal());
    }

    // Seven std140 vec4s. The 16-bit light and overlay halves are exactly representable as floats.
    void writeBasis(ByteBuffer dst, int offset, int i) {
        var m = poses[i].pose();
        m.get(offset, dst); // Fourth column is replaced by the normal data below.
        var n = outputs[i] instanceof UnshadedVertexConsumer u ? u.createNormalMatrix() : poses[i].normal();
        dst.putFloat(offset + 48, n.m00()).putFloat(offset + 52, n.m01()).putFloat(offset + 56, n.m02());
        dst.putFloat(offset + 60, m.m33());
        dst.putFloat(offset + 64, n.m10()).putFloat(offset + 68, n.m11()).putFloat(offset + 72, n.m12());
        // NEW_ENTITY stores color channels as normalized unsigned bytes.
        dst.putFloat(offset + 76, (int) (alphas[i] * 255) / 255f);
        dst.putFloat(offset + 80, n.m20()).putFloat(offset + 84, n.m21()).putFloat(offset + 88, n.m22());
        dst.putFloat(offset + 96, overlays[i] & 65535).putFloat(offset + 100, overlays[i] >>> 16);
        dst.putFloat(offset + 104, lights[i] & 65535).putFloat(offset + 108, lights[i] >>> 16);
    }

    // Capture must be off. Replay only the deferred geometry, never functional callbacks.
    void replay() {
        for (int i = 0; i < size; ++i) {
            replayPart(parts[i], poses[i], outputs[i], lights[i], overlays[i], alphas[i]);
        }
    }

    static void replayPart(Object part, PoseStack.Pose pose, VertexConsumer out, int light, int overlay, float alpha) {
        if (part instanceof PolyGeometry poly) {
            poly.compileConsumer(pose, out, light, overlay, 1, 1, 1, alpha);
        } else {
            ((BedrockPart) part).compile(pose, out, light, overlay, 1, 1, 1, alpha);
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
