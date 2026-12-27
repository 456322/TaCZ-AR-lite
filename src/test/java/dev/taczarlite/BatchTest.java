package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static org.junit.Assert.*;

public class BatchTest {
    @Test public void capturesRepeatedBoneAndPacksStd140Columns() {
        Batch batch = new Batch();
        BedrockPart bone = new BedrockPart("mag");
        PoseStack.Pose pose = new PoseStack().last();
        pose.pose().translate(3, 4, 5);
        pose.normal().set(1, 2, 3, 4, 5, 6, 7, 8, 9);
        Mesh.VertexWriter out = new Mesh.VertexWriter(FloatBuffer.allocate(9));
        assertTrue(batch.add(bone, pose, out, 0x00e00010, 0x000a0003));
        pose.pose().translate(9, 0, 0);
        assertTrue(batch.add(bone, pose, out, 0, 0));
        ByteBuffer bytes = ByteBuffer.allocateDirect(Batch.BYTES).order(ByteOrder.nativeOrder());
        PosePlan plan = new PosePlan();
        plan.add(0, 0);
        plan.add(1, 0);
        plan.prepare();
        assertEquals(2, plan.segments());
        plan.write(batch, bytes, 0);
        bytes.limit(plan.lanes() * 16);
        assertEquals(256, bytes.remaining());
        assertEquals(3, bytes.getFloat(0), 0);
        assertEquals(12, bytes.getFloat(128), 0);
        assertEquals(1, bytes.getFloat(64), 0);
        assertEquals(4, bytes.getFloat(80), 0);
        assertEquals(7, bytes.getFloat(96), 0);
        assertEquals(3, (int) bytes.getFloat(112));
        assertEquals(10, (int) bytes.getFloat(116));
        assertEquals(16, (int) bytes.getFloat(120));
        assertEquals(224, (int) bytes.getFloat(124));
        batch.reset();
        assertEquals(0, batch.size());
        assertNull(batch.part(0));
    }

    @Test public void writesAtBoneOffsetWithoutChangingCallerState() {
        Batch batch = new Batch();
        BedrockPart bone = new BedrockPart("mag");
        var pose = new PoseStack().last();
        pose.pose().translate(3, 4, 5);
        pose.normal().set(1, 2, 3, 4, 5, 6, 7, 8, 9);
        var out = new Mesh.VertexWriter(FloatBuffer.allocate(9));
        assertTrue(batch.add(bone, pose, out, 0x00e00010, 0x000a0003));
        pose.pose().translate(9, 0, 0);
        assertTrue(batch.add(bone, pose, out, 0x00f00020, 0x000b0004));

        ByteBuffer bytes = ByteBuffer.allocateDirect(Batch.BYTES).order(ByteOrder.nativeOrder());
        bytes.position(11);
        bytes.limit(Batch.BYTES - 7);
        int oldPosition = bytes.position();
        int oldLimit = bytes.limit();
        PosePlan plan = new PosePlan();
        plan.add(0, 0);
        plan.add(1, 0);
        plan.prepare();
        plan.write(batch, bytes, 3 * 8);

        assertEquals(oldPosition, bytes.position());
        assertEquals(oldLimit, bytes.limit());
        assertEquals(3, bytes.getFloat(3 * Batch.STRIDE), 0);
        assertEquals(12, bytes.getFloat(4 * Batch.STRIDE), 0);
        assertEquals(10, (int) bytes.getFloat(3 * Batch.STRIDE + 116));
        assertEquals(11, (int) bytes.getFloat(4 * Batch.STRIDE + 116));
        assertEquals(0, (int) bytes.getFloat(2 * Batch.STRIDE + 112));
        assertEquals(0, (int) bytes.getFloat(5 * Batch.STRIDE + 112));
    }

    @Test public void writeAtRejectsInsufficientCapacityWithoutChangingCallerState() {
        Batch batch = new Batch();
        assertTrue(batch.add(new BedrockPart("root"), new PoseStack().last(),
                new Mesh.VertexWriter(FloatBuffer.allocate(9)), 0, 0));
        ByteBuffer bytes = ByteBuffer.allocate(Batch.STRIDE);
        bytes.position(3);
        bytes.limit(19);
        try {
            PosePlan plan = new PosePlan();
            plan.add(0, 0);
            plan.prepare();
            plan.write(batch, bytes, 8);
            fail("expected capacity check to fail");
        } catch (java.nio.BufferOverflowException expected) {
            assertEquals(3, bytes.position());
            assertEquals(19, bytes.limit());
        }
    }

    @Test public void overflowPreservesCapturedPrefixForReplay() {
        Batch batch = new Batch();
        BedrockPart part = new BedrockPart("root");
        var pose = new PoseStack().last();
        var out = new Mesh.VertexWriter(FloatBuffer.allocate(9));
        for (int i = 0; i < 128; ++i) assertTrue(batch.add(part, pose, out, 0, 0));
        assertFalse(batch.add(part, pose, out, 0, 0));
        assertEquals(128, batch.size());
        assertSame(part, batch.part(127));
        batch.replay();
        batch.reset();
        assertTrue(batch.add(part, pose, out, 0, 0));
    }

    @Test public void customCubesDoNotEnterStaticGeometry() {
        Batch batch = new Batch();
        var part = new BedrockPart("custom");
        part.cubes.add((pose, out, light, overlay, r, g, b, a) -> fail());
        assertFalse(batch.add(part, new PoseStack().last(), new Mesh.VertexWriter(FloatBuffer.allocate(9)), 0, 0));
        assertEquals(0, batch.size());
    }
}
