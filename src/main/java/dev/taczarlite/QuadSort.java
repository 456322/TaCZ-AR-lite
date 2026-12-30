package dev.taczarlite;

import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Vector3f;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Arrays;

/** Render-thread scratch shared across translucent models. No per-face objects or frame allocations. */
final class QuadSort {
    private final Vector3f point = new Vector3f();
    private final int[] bins = new int[256];
    private int[] keys = new int[0], order = new int[0], temp = new int[0];

    static float[] centers(FloatBuffer vertices) {
        int stride = Mesh.FLOATS_PER_VERTEX;
        float[] result = new float[vertices.limit() / (stride * 4) * 3];
        for (int q = 0, v = 0; q < result.length; q += 3, v += stride * 4) {
            for (int axis = 0; axis < 3; axis++)
                result[q + axis] = (vertices.get(v + axis) + vertices.get(v + 2 * stride + axis)) * .5f;
        }
        return result;
    }

    int write(float[] centers, VisibleIndices indices, PosePlan plan, Batch batch,
              VertexSorting sorting, ByteBuffer dst) {
        boolean ortho = sorting == VertexSorting.ORTHOGRAPHIC_Z;
        if (!ortho && sorting != VertexSorting.DISTANCE_TO_ORIGIN) return -1;
        int capacity = centers.length / 3;
        if (capacity > keys.length) {
            int n = Integer.highestOneBit(capacity - 1) << 1;
            keys = new int[Math.max(16, n)];
            order = new int[keys.length];
            temp = new int[keys.length];
        }
        // Match the coordinates sent to BufferBuilder, before ModelViewMat or projection.
        int count = 0;
        for (int i = 0; i < plan.size(); i++) {
            int slot = plan.slot(i);
            var pose = batch.pose(plan.input(i));
            int end = indices.end(slot) / 4;
            for (int q = indices.start(slot) / 4; q < end; q++) {
                int k = q * 3;
                pose.transformPosition(centers[k], centers[k + 1], centers[k + 2], point);
                float distance = ortho ? -point.z : point.lengthSquared();
                // Unsigned key in descending Float.compare order, including signed zero.
                int bits = Float.floatToIntBits(distance);
                keys[q] = bits ^ ((bits >> 31) | Integer.MIN_VALUE) ^ -1;
                order[count++] = q;
            }
        }
        sort(count);
        dst.clear();
        boolean compact = indices.bytesPerIndex() == 2;
        for (int i = 0; i < count; i++) {
            int v = order[i] * 4;
            if (compact) {
                dst.putShort((short) v).putShort((short) (v+1)).putShort((short) (v+2));
                dst.putShort((short) (v+2)).putShort((short) (v+3)).putShort((short) v);
            } else {
                dst.putInt(v).putInt(v+1).putInt(v+2).putInt(v+2).putInt(v+3).putInt(v);
            }
        }
        dst.flip();
        return count * 6;
    }

    // Stable radix passes preserve TaCZ compile order on coincident faces, including across roots.
    private void sort(int count) {
        for (int shift = 0; shift < 32; shift += 8) {
            Arrays.fill(bins, 0);
            for (int i = 0; i < count; i++) bins[(keys[order[i]] >>> shift) & 255]++;
            int sum = 0;
            for (int i = 0; i < bins.length; i++) {
                int length = bins[i];
                bins[i] = sum;
                sum += length;
            }
            for (int i = 0; i < count; i++) {
                int q = order[i];
                temp[bins[(keys[q] >>> shift) & 255]++] = q;
            }
            int[] swap = order;
            order = temp;
            temp = swap;
        }
    }
}
