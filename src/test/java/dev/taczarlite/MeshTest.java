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
