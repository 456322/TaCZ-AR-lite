package dev.taczarlite;

import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCubeBox;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import org.junit.Test;

import java.nio.BufferOverflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import static org.junit.Assert.*;

public class SlotLayoutTest {
    private static final Gson FIXTURES = new Gson();
    private static final int LIGHT = 0x00e00030;
    private static final int OVERLAY = 0x000a0003;
    private final VertexConsumer out = new Mesh.VertexWriter(FloatBuffer.allocate(9));
    private final PoseStack.Pose pose = new PoseStack().last();
    private final Batch batch = new Batch();

    @Test
    public void assignsStableSlotsBeforeInitiallyHiddenChildrenRender() {
        var root = cube("body");
        var hidden = new BedrockPart("carrier");
        var magazine = cube("magazine");
        var other = cube("magazine");
        hidden.visible = false;
        hidden.illuminated = true;
        root.addChild(hidden);
        hidden.addChild(magazine);
        root.addChild(other);

        capture(root, 1);
        capture(other, 3);
        var layout = SlotLayout.create(root, batch, null);
        assertNotNull(layout);
        assertEquals(3, layout.size());
        assertEquals(3 * 24, layout.capacity());
        assertEquals(0, layout.slot(root, false));
        assertEquals(1, layout.slot(magazine, true));
        assertEquals(2, layout.slot(other, false));
        assertEquals(-1, layout.slot(magazine, false));
        assertSame(magazine, layout.part(1));
        assertTrue(layout.unshaded(1));

        var plan = plan(layout);
        assertEquals(0b101L, plan.low(0));
        batch.reset();
        hidden.visible = true;
        other.visible = false;
        capture(root, 1);
        pose.pose().m30(2);
        assertTrue(batch.add(magazine, pose, UnshadedVertexConsumer.wrapFixedNormal(out), LIGHT, OVERLAY));
        plan = plan(layout);
        assertEquals(0b011L, plan.low(0));
        assertEquals(3, layout.size());
        assertEquals(2, plan.bases());
    }

    @Test
    public void keepsKnownGeometryWhenAnotherPartFirstAppearsOutsideTheTree() {
        var root = cube("root");
        var original = cube("original");
        var added = cube("added");
        capture(root, 1);
        capture(original, 2);
        var first = SlotLayout.create(root, batch, null);
        assertNotNull(first);
        batch.reset();
        capture(root, 1);
        capture(added, 3);
        var next = SlotLayout.create(root, batch, first);
        assertNotNull(next);
        assertEquals(first.slot(original, false), next.slot(original, false));
        assertEquals(2, next.slot(added, false));
        assertEquals(0b101L, plan(next).low(0));
    }

    @Test
    public void oversizedTreeUsesTheCapturedSubset() {
        var root = new BedrockPart("root");
        BedrockPart visible = null;
        for (int i = 0; i <= Batch.MAX_PARTS; i++) {
            visible = cube("part" + i);
            visible.visible = i == Batch.MAX_PARTS;
            root.addChild(visible);
        }
        capture(visible, 7);
        var layout = SlotLayout.create(root, batch, null);
        assertNotNull(layout);
        assertEquals(1, layout.size());
        assertSame(visible, layout.part(0));
        assertEquals(0, layout.slot(visible, false));
    }

    @Test
    public void preservesRepeatedGeometryPosesAndDrawOrder() {
        var body = cube("body");
        var bolt = cube("bolt");
        var magazine = cube("magazine");
        body.addChild(bolt);
        body.addChild(magazine);
        capture(body, 1);
        capture(magazine, 2);
        capture(bolt, 3);
        capture(magazine, 4);

        var layout = SlotLayout.create(body, batch, null);
        assertNotNull(layout);
        assertEquals(3, layout.size());
        var plan = plan(layout);
        assertEquals(1, plan.repeats());
        assertEquals(2, plan.segments());
        assertEquals(0b101L, plan.low(0));
        assertEquals(0b110L, plan.low(1));
        assertEquals(4, plan.bases());
        assertEquals(33, plan.lanes());

        // Use a nonzero UBO offset, as in a batch with other guns before this one.
        var bytes = block();
        int base = 11;
        plan.write(batch, bytes, base);
        assertTranslation(bytes, 11, 1, 14);
        assertTranslation(bytes, 13, 2, 21);
        assertTranslation(bytes, 28, 3, 30);
        assertTranslation(bytes, 29, 4, 37);

        plan.reset();
        plan.add(0, layout.slot(body, false));
        plan.prepare();
        assertEquals(0, plan.repeats());
        assertEquals(1, plan.segments());
        assertEquals(8, plan.lanes());
    }

    @Test
    public void packsSparseSlotsAcrossBothVisibilityMasks() {
        var part = new BedrockPart("part");
        capture(part, 62);
        capture(part, 64);
        capture(part, 127);
        var plan = new PosePlan();
        plan.add(0, 62);
        plan.add(1, 64);
        plan.add(2, 127);
        plan.prepare();
        assertEquals(1, plan.segments());
        assertEquals(1L << 62, plan.low(0));
        assertEquals(Long.MIN_VALUE | 1L, plan.high(0));
        assertEquals(62, PosePlan.firstSlot(plan.low(0), plan.high(0)));
        assertEquals(127, PosePlan.firstSlot(0, Long.MIN_VALUE));
        assertEquals(87, plan.lanes());

        var bytes = block();
        plan.write(batch, bytes, 0);
        assertTranslation(bytes, 0, 62, 66);
        assertTranslation(bytes, 2, 64, 73);
        assertTranslation(bytes, 65, 127, 80);
    }

    @Test
    public void keepsTheInterleavedSlotOrderWhenSparsePackingWouldOverflow() {
        var plan = new PosePlan();
        var part = new BedrockPart("part");
        for (int i = 0; i < Batch.MAX_PARTS; i++) {
            capture(part, i + 0.5f);
            plan.add(i, i % 2 == 0 ? 0 : 127);
        }
        plan.prepare();
        assertEquals(Batch.MAX_PARTS - 2, plan.repeats());
        assertEquals(Batch.MAX_PARTS, plan.segments());
        assertEquals(PosePlan.LANES, plan.lanes());

        var bytes = block();
        plan.write(batch, bytes, 0);
        for (int i = 0; i < Batch.MAX_PARTS; i++) {
            assertEquals(i % 2 == 0 ? 0 : 127, PosePlan.firstSlot(plan.low(i), plan.high(i)));
            assertEquals(8, plan.stride(i));
            assertTranslation(bytes, i * 8, i + 0.5f, i * 8 + 1);
        }
        assertThrows(BufferOverflowException.class, () -> plan.write(batch, bytes, 1));
    }

    @Test
    public void writesIndependentPosesEvenWhenOnlyTranslationsDiffer() {
        var part = new BedrockPart("part");
        pose.pose().set(2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 0, 0, 0, 14);
        pose.normal().set(15, 16, 17, 18, 19, 20, 21, 22, 23);
        var plan = new PosePlan();
        for (int i = 0; i < 8; i++) {
            pose.pose().m30(i + 1).m31(i + 21).m32(i + 41);
            assertTrue(batch.add(part, pose, out, 0xfedcba98, 0x812380ff));
            plan.add(i, i);
        }
        assertFalse(batch.samePose(0, 7));
        plan.prepare();
        assertEquals(8, plan.bases());
        assertEquals(64, plan.lanes());

        var bytes = block();
        plan.write(batch, bytes, 0);
        for (int i = 0; i < 8; i++) {
            int offset = i * PosePlan.LANE;
            assertEquals(i + 1, bytes.getFloat(offset), 0);
            assertEquals(i + 21, bytes.getFloat(offset + 4), 0);
            assertEquals(i + 41, bytes.getFloat(offset + 8), 0);
            assertEquals(8 + 7 * i, bytes.getFloat(offset + 12), 0);
        }
        float[] basis = new float[28];
        for (int i = 0; i < basis.length; i++) {
            basis[i] = bytes.getFloat(8 * PosePlan.LANE + i * Float.BYTES);
        }
        assertArrayEquals(new float[]{
                2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                15, 16, 17, 14, 18, 19, 20, 0, 21, 22, 23, 0,
                0x80ff, 0x8123, 0xba98, 0xfedc
        }, basis, 0);
    }

    @Test
    public void separatesRotationScaleNormalsLightAndUnshadedState() {
        var part = new BedrockPart("part");
        capture(part, 1);
        pose.pose().rotationZ(0.125f);
        assertTrue(batch.add(part, pose, out, LIGHT, OVERLAY));
        pose.pose().scaling(2, 3, 4);
        assertTrue(batch.add(part, pose, out, LIGHT, OVERLAY));
        pose.pose().identity();
        pose.normal().m10(0.25f);
        assertTrue(batch.add(part, pose, out, LIGHT, OVERLAY));
        pose.normal().identity();
        assertTrue(batch.add(part, pose, out, LIGHT + 16, OVERLAY));
        assertTrue(batch.add(part, pose, out, LIGHT, OVERLAY + 1));
        var unshaded = UnshadedVertexConsumer.wrapFixedNormal(out);
        assertTrue(batch.add(part, pose, unshaded, LIGHT, OVERLAY));
        pose.pose().m30(2);
        assertTrue(batch.add(part, pose, unshaded, LIGHT, OVERLAY));

        var plan = new PosePlan();
        for (int i = 0; i < batch.size(); i++) {
            plan.add(i, i);
            if (i > 0) assertFalse("capture " + i, batch.samePose(0, i));
        }
        assertFalse(batch.samePose(6, 7));
        plan.prepare();
        assertEquals(8, plan.bases());
        assertEquals(64, plan.lanes());
    }

    @Test
    public void identicalRepeatedTailKeepsOrderAndFitsAnExistingIndexBuffer() {
        var part = cube("mag");
        var layout = new VisibleIndices(new int[]{4, 8, 12, 16});
        var plan = new PosePlan();
        for (int i : new int[]{0, 1, 3, 1}) {
            plan.add(batch.size(), i);
            capture(part, i);
        }
        plan.prepare();
        plan.foldRepeat(batch, layout);
        assertEquals(1, plan.segments());
        assertEquals(2L, plan.tailLow());
        assertEquals(3, plan.bases());
        assertEquals(25, plan.lanes());
        layout.restoreVisible(plan.low(0), 0, plan.tailLow(), 0);
        var indices = ByteBuffer.allocate(layout.capacityBytes());
        assertEquals(24, layout.write(indices));
        assertEquals(4, indices.getShort(36));
        layout.markUploaded();
        assertFalse(layout.changed());
        layout.restoreVisible(2L, 0);
        assertEquals(6, layout.uploadedSlice());
        layout.restoreVisible(9L, 0);
        assertEquals(-1, layout.uploadedSlice());
        layout.restoreVisible(11L, 0);
        assertEquals(0, layout.uploadedSlice());
        assertFalse(layout.fits(15, 0, 2, 0));
        plan.prepare();
        plan.foldRepeat(batch, new VisibleIndices(new int[]{4, 8, 8, 12}));
        assertEquals(2, plan.segments());
        batch.reset();
        for (int i : new int[]{0, 1, 3, 9}) capture(part, i);
        plan.prepare();
        plan.foldRepeat(batch, layout);
        assertEquals(2, plan.segments());
        assertEquals(0L, plan.tailLow());
    }

    @Test
    public void instancingDistinguishesDifferentRepeatedTails() {
        var queue = new DrawList<Object, Object>();
        var mesh = new Object();
        queue.append(mesh, out, 12, 7, 0, 1, 0);
        queue.append(mesh, out, 12, 7, 0, 1, 0);
        queue.append(mesh, out, 12, 7, 0, 2, 0);
        queue.append(mesh, out, 12, 7, 0, 0, 0);
        assertEquals(3, queue.size());
        assertEquals(2, queue.get(0).instances);
        assertEquals(24, queue.get(1).base);
    }

    @Test
    public void repeatedPrefixUsesTheLowerSlotOfTheSecondSegmentAsItsBase() {
        var part = cube("mag");
        var layout = new VisibleIndices(new int[]{4, 8, 12, 16, 20});
        var plan = new PosePlan();
        for (int i : new int[]{2, 3, 0, 2, 3}) {
            plan.add(batch.size(), i);
            capture(part, i);
        }
        plan.prepare();
        plan.foldRepeat(batch, layout);
        assertEquals(1, plan.segments());
        assertEquals(12, plan.low(0));
        assertEquals(13, plan.tailLow());
        var queue = new DrawList<Object, Object>();
        queue.append(part, out, plan.stride(0), plan.low(0), 0, plan.tailLow(), 0);
        assertEquals(0, queue.get(0).firstSlot());
        var bytes = block();
        plan.write(batch, bytes, 1);
        assertTranslation(bytes, 1, 0, 5);
        assertTranslation(bytes, 3, 2, 12);
        assertTranslation(bytes, 4, 3, 19);
        layout.restoreVisible(12, 0, 13, 0);
        var indices = ByteBuffer.allocate(layout.capacityBytes());
        assertEquals(30, layout.write(indices));
        assertEquals(8, indices.getShort(0));
        assertEquals(0, indices.getShort(24));
    }

    private static BedrockPart cube(String name) {
        var part = new BedrockPart(name);
        // Slot assignment only checks cube identity and count. Forge's release constructor
        // calls an obfuscated Direction method that does not exist in the unit test JVM.
        part.cubes.add(FIXTURES.fromJson("{}", BedrockCubeBox.class));
        return part;
    }

    private void capture(BedrockPart part, float x) {
        pose.pose().m30(x);
        assertTrue(batch.add(part, pose, out, LIGHT, OVERLAY));
    }

    private PosePlan plan(SlotLayout layout) {
        var plan = new PosePlan();
        for (int i = 0; i < batch.size(); i++) {
            int slot = layout.slot(batch.part(i), batch.unshaded(i));
            assertTrue("no slot for capture " + i, slot >= 0);
            plan.add(i, slot);
        }
        plan.prepare();
        return plan;
    }

    private static ByteBuffer block() {
        return ByteBuffer.allocateDirect(Batch.BYTES).order(ByteOrder.nativeOrder());
    }

    private static void assertTranslation(ByteBuffer bytes, int lane, float x, int basisLane) {
        int offset = lane * PosePlan.LANE;
        assertEquals(x, bytes.getFloat(offset), 0);
        assertEquals(basisLane, bytes.getFloat(offset + 12), 0);
    }
}
