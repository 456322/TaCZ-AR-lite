package dev.taczarlite;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import org.junit.Test;

import static org.junit.Assert.*;

public class CullingTest {
    private static void emit(Mesh.VertexWriter writer, float x, float y, float z) {
        writer.vertex(x, y, z, 1, 1, 1, 1, .5f, .5f, 0, 0, 0, 0, 1);
    }

    @Test public void removesOnlyCollapsedFacesAndKeepsPointUvsAndBothWindings() {
        FloatBuffer v = FloatBuffer.allocate(4 * 4 * 9);
        Mesh.VertexWriter writer = new Mesh.VertexWriter(v);
        for (int i = 0; i < 4; ++i) emit(writer, 12, 1, 5);
        for (int i = 0; i < 4; ++i) emit(writer, i, i * 2, i * -3);
        assertEquals(0, v.position());
        writer.setBone(4, false);
        for (float h : new float[]{1e-18f, -1e-18f}) {
            emit(writer, 0, 0, 0);
            emit(writer, 1, 0, 0);
            emit(writer, 1, h, 0);
            emit(writer, 0, h, 0);
        }
        assertEquals(8 * 9, v.position());
        assertEquals(4f, v.get(8), 0);
    }

    @Test public void retainsHalfDegenerateAndNonFiniteGeometry() {
        FloatBuffer v = FloatBuffer.allocate(8 * 9);
        Mesh.VertexWriter writer = new Mesh.VertexWriter(v);
        emit(writer, 0, 0, 0);
        emit(writer, 0, 0, 0);
        emit(writer, 1, 0, 0);
        emit(writer, 1, 1, 0);
        for (int i = 0; i < 4; i++) emit(writer, 0, Float.NaN, 0);
        assertEquals(8 * 9, v.position());
    }

    @Test public void sparseVisibilityPreservesBoneOffsetsAndReentry() {
        var plan = new VisibleIndices(new int[]{4, 8, 8, 12});
        ByteBuffer out = ByteBuffer.allocate(plan.capacityBytes()).order(ByteOrder.nativeOrder());
        plan.set(2, true);
        assertTrue(plan.empty());
        plan.set(0, true);
        plan.set(3, true);
        assertTrue(plan.changed());
        assertEquals(12, plan.write(out));
        for (int n : new int[]{0, 1, 2, 2, 3, 0, 8, 9, 10, 10, 11, 8}) assertEquals(n, out.getShort());
        plan.markUploaded();
        assertFalse(plan.changed());
        plan.set(0, false);
        plan.set(3, false);
        assertTrue(plan.empty());
        // Fully invisible draws never mutate the GPU-side index state.
        plan.set(0, true);
        plan.set(3, true);
        assertFalse(plan.changed());
        plan.set(1, true);
        assertTrue(plan.changed());
        assertEquals(18, plan.write(out));
        assertEquals(4, out.getShort(12));
    }

    @Test public void choosesWidthFromHighestVboIndexEvenForSparseDraws() {
        for (int end : new int[]{65536, 65540}) {
            VisibleIndices plan = new VisibleIndices(new int[]{end - 4, end});
            plan.set(1, true);
            int width = end == 65536 ? 2 : 4;
            assertEquals(width, plan.bytesPerIndex());
            ByteBuffer out = ByteBuffer.allocate(width * 6).order(ByteOrder.nativeOrder());
            assertEquals(6, plan.write(out));
            assertEquals(end - 1, width == 2 ? Short.toUnsignedInt(out.getShort(8)) : out.getInt(16));
        }
    }

    @Test public void savesAndRestoresVisibilityAcrossBothMaskWords() {
        int[] ends = new int[70];
        for (int i = 0; i < ends.length; ++i) ends[i] = (i + 1) * 4;
        VisibleIndices plan = new VisibleIndices(ends);
        plan.set(1, true);
        plan.set(63, true);
        plan.set(64, true);
        plan.set(69, true);
        long low = (1L << 1) | (1L << 63);
        long high = (1L << 0) | (1L << 5);
        assertEquals(low, plan.visibleLow());
        assertEquals(high, plan.visibleHigh());
        assertEquals(24, plan.indexCount());

        plan.set(1, false);
        plan.set(63, false);
        plan.set(64, false);
        plan.set(69, false);
        plan.restoreVisible(low, high);
        assertEquals(low, plan.visibleLow());
        assertEquals(high, plan.visibleHigh());
        assertEquals(24, plan.indexCount());
    }

    @Test public void visibilityMaskRejectsMoreThan128Parts() {
        try {
            new VisibleIndices(new int[129]);
            fail("expected a two-word visibility mask");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("128"));
        }
    }
}
