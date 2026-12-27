package dev.taczarlite;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class MeshTest {
    @Test
    public void writesTwoTrianglesPerEmittedQuad() {
        VisibleIndices plan = new VisibleIndices(new int[]{8});
        plan.set(0, true);
        ByteBuffer indices = ByteBuffer.allocate(plan.capacityBytes());
        int[] actual = new int[plan.write(indices)];
        for (int i = 0; i < actual.length; i++) actual[i] = Short.toUnsignedInt(indices.getShort());
        assertArrayEquals(new int[]{0, 1, 2, 2, 3, 0, 4, 5, 6, 6, 7, 4}, actual);
    }

    @Test
    public void uploadedIndicesSupportEmptyBonesAndSliceReuse() {
        var triangles = new java.util.BitSet();
        triangles.set(4);
        var plan = new VisibleIndices(new int[]{4, 4, 7, 11}, triangles);
        var data = ByteBuffer.allocate(plan.capacityBytes()).order(ByteOrder.nativeOrder());
        plan.restoreVisible(13, 0);
        plan.write(data);
        plan.markUploaded();
        assertEquals(15 * Short.BYTES, data.remaining());
        assertEquals(15, plan.indexCount());
        org.junit.Assert.assertFalse(plan.changed());
        plan.restoreVisible(4, 0);
        assertEquals(6, plan.uploadedSlice());
        assertEquals(3, plan.indexCount());
        assertEquals(4, data.getShort(6 * Short.BYTES));
        plan.restoreVisible(9, 0);
        assertEquals(-1, plan.uploadedSlice());
        plan.restoreVisible(13, 0);
        org.junit.Assert.assertFalse(plan.changed());
    }

    @Test
    public void uploadedLargeIndicesKeepHighSlotsAndUnsignedIntWidth() {
        int[] ends = new int[65];
        java.util.Arrays.fill(ends, 65536);
        ends[64] = 65540;
        var plan = new VisibleIndices(ends);
        var data = ByteBuffer.allocate(plan.capacityBytes()).order(ByteOrder.nativeOrder());
        plan.restoreVisible(1, 1);
        plan.write(data);
        plan.markUploaded();
        assertEquals(data.capacity(), data.remaining());
        assertEquals(4, plan.bytesPerIndex());
        plan.restoreVisible(0, 1);
        assertEquals(6, plan.indexCount());
        assertEquals(65536, data.getInt(plan.uploadedSlice() * 4));
        plan.restoreVisible(0, 1, 0, 1);
        assertEquals(-1, plan.uploadedSlice());
    }

    @Test
    public void writesOneGl40IndirectCommand() {
        ByteBuffer bytes = ByteBuffer.allocate(20).order(ByteOrder.nativeOrder());
        IntBuffer command = bytes.asIntBuffer();
        Mesh.writeIndirectCommand(command, 36);

        assertEquals(5, command.remaining());
        assertEquals(36, bytes.getInt(0));
        assertEquals(1, bytes.getInt(4));
        assertEquals(0, bytes.getInt(8));
        assertEquals(0, bytes.getInt(12));
        assertEquals(0, bytes.getInt(16));
    }

    @Test
    public void writesGl40InstancedIndirectCommandWithZeroReservedField() {
        ByteBuffer bytes = ByteBuffer.allocate(20).order(ByteOrder.nativeOrder());
        Mesh.writeIndirectCommand(bytes.asIntBuffer(), 120, 7);

        assertEquals(120, bytes.getInt(0));
        assertEquals(7, bytes.getInt(4));
        assertEquals(0, bytes.getInt(8));
        assertEquals(0, bytes.getInt(12));
        assertEquals(0, bytes.getInt(16));
    }

    @Test
    public void packsVerticesAndUsesCanonicalUnshadedNormal() {
        FloatBuffer vertices = FloatBuffer.allocate(18);
        Mesh.VertexWriter writer = new Mesh.VertexWriter(vertices);
        writer.setBone(7, false);
        writer.vertex(1, 2, 3, 1, 1, 1, 1, 0.25F, 0.5F, 0, 0, -1, 0, 0);
        writer.setBone(127, true);
        writer.vertex(-1, -2, -3, 1, 1, 1, 1, 0.75F, 0.125F, 0, 0, 0, 0, 1);

        vertices.flip();
        float[] actual = new float[vertices.remaining()];
        vertices.get(actual);
        assertArrayEquals(new float[]{
            1, 2, 3, 0.25F, 0.5F, -1, 0, 0, 7,
            -1, -2, -3, 0.75F, 0.125F, 0, 1, 0, 127
        }, actual, 0.0F);
    }
}
