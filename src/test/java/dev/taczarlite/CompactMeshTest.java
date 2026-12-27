package dev.taczarlite;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.BitSet;

import static org.junit.Assert.*;

public class CompactMeshTest {
    private static final int STRIDE = Mesh.FLOATS_PER_VERTEX;

    private static void emit(Mesh.VertexWriter writer, int corner, float x, float y) {
        writer.vertex(x, y, 0, 1, 1, 1, 1, corner / 4f, 0.5f,
                0, 0, corner / 8f, 0, 1);
    }

    private static void assertVertex(FloatBuffer vertices, int vertex, int corner, int bone, float x, float y) {
        float[] got = new float[STRIDE];
        vertices.get(vertex * STRIDE, got);
        assertArrayEquals(new float[]{x, y, 0, corner / 4f, 0.5f, corner / 8f, 0, 1, bone}, got, 0);
    }

    @Test
    public void retainsAttributesAndOrderForEitherTriangle() {
        FloatBuffer vertices = FloatBuffer.allocate(8 * STRIDE);
        Mesh.VertexWriter writer = new Mesh.VertexWriter(vertices);
        writer.setBone(0, false, true);
        // Second triangle C, D, A degenerates. Its D has a different UV and normal.
        emit(writer, 0, 0, 0);
        emit(writer, 1, 1, 0);
        emit(writer, 2, 0, 1);
        emit(writer, 3, 0, 0);
        assertEquals(3 * STRIDE, vertices.position());
        assertVertex(vertices, 0, 0, 0, 0, 0);
        assertVertex(vertices, 1, 1, 0, 1, 0);
        assertVertex(vertices, 2, 2, 0, 0, 1);

        writer.setBone(1, false, true);
        // First triangle A, B, C degenerates. Retain C, D, A.
        emit(writer, 0, 0, 0);
        emit(writer, 1, 0, 0);
        emit(writer, 2, 1, 0);
        emit(writer, 3, 0, -1);
        assertEquals(6 * STRIDE, vertices.position());
        assertVertex(vertices, 3, 2, 1, 1, 0);
        assertVertex(vertices, 4, 3, 1, 0, -1);
        assertVertex(vertices, 5, 0, 1, 0, 0);
        VisibleIndices indices = writer.indices(new int[]{3, 6});
        indices.set(0, true);
        indices.set(1, true);
        assertEquals(12, indices.capacityBytes());
        assertArrayEquals(new int[]{0, 1, 2, 3, 4, 5}, readIndices(indices));
    }

    @Test
    public void keepsCubeQuadsAndDoesNotCompactDistinctCollinearOrNonFinitePositions() {
        FloatBuffer vertices = FloatBuffer.allocate(16 * STRIDE);
        Mesh.VertexWriter writer = new Mesh.VertexWriter(vertices);
        writer.setBone(0, false);
        emit(writer, 0, 0, 0);
        emit(writer, 1, 1, 0);
        emit(writer, 2, 0, 1);
        emit(writer, 3, 0, 0);
        assertEquals(4 * STRIDE, vertices.position());

        writer.setBone(1, false, true);
        emit(writer, 0, 0, 0);
        emit(writer, 1, 1, 0);
        emit(writer, 2, 2, 0);
        emit(writer, 3, 0, 1);
        assertEquals(8 * STRIDE, vertices.position());

        writer.setBone(2, false, true);
        emit(writer, 0, 0, 0);
        emit(writer, 1, Float.NaN, 0);
        emit(writer, 2, 0, 1);
        emit(writer, 3, 0, 0);
        assertEquals(12 * STRIDE, vertices.position());

        writer.setBone(3, false, true);
        for (int i = 0; i < 4; ++i) emit(writer, i, 0, 0);
        assertEquals(12 * STRIDE, vertices.position());
    }

    @Test
    public void mixesQuadsWithTrianglesAcrossHiddenAndEmptyBones() {
        BitSet starts = new BitSet();
        starts.set(0);
        starts.set(11);
        VisibleIndices indices = new VisibleIndices(new int[]{3, 7, 7, 14}, starts);
        indices.set(2, true);
        assertTrue(indices.empty());
        indices.set(0, true);
        indices.set(3, true);
        assertEquals(36, indices.capacityBytes());
        assertEquals(12, indices.indexCount());
        assertArrayEquals(new int[]{0, 1, 2, 7, 8, 9, 9, 10, 7, 11, 12, 13}, readIndices(indices));
        indices.markUploaded();
        long low = indices.visibleLow();
        indices.set(0, false);
        indices.set(1, true);
        assertTrue(indices.changed());
        assertArrayEquals(new int[]{3, 4, 5, 5, 6, 3, 7, 8, 9, 9, 10, 7, 11, 12, 13}, readIndices(indices));
        indices.restoreVisible(low, 0);
        assertFalse(indices.changed());
    }

    @Test
    public void selectsSixteenOrThirtyTwoBitIndicesFromThePackedVertexCount() {
        for (int end : new int[]{65536, 65537}) {
            int firstTriangle = end == 65536 ? 65524 : 65528;
            BitSet starts = new BitSet();
            for (int i = firstTriangle; i < end; i += 3) starts.set(i);
            VisibleIndices indices = new VisibleIndices(new int[]{firstTriangle, end - 3, end}, starts);
            indices.set(2, true);
            assertEquals(end == 65536 ? 2 : 4, indices.bytesPerIndex());
            assertArrayEquals(new int[]{end - 3, end - 2, end - 1}, readIndices(indices));
        }
    }

    private static int[] readIndices(VisibleIndices plan) {
        ByteBuffer bytes = ByteBuffer.allocate(plan.capacityBytes());
        int[] out = new int[plan.write(bytes)];
        assertEquals(plan.indexCount(), out.length);
        for (int i = 0; i < out.length; ++i) {
            out[i] = plan.bytesPerIndex() == 2 ? Short.toUnsignedInt(bytes.getShort()) : bytes.getInt();
        }
        return out;
    }
}
