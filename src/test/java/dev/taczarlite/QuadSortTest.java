package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import org.joml.Vector3f;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;

import static org.junit.Assert.*;

public class QuadSortTest {
    private final Batch batch = new Batch();
    private final PosePlan plan = new PosePlan();
    private final PoseStack.Pose pose = new PoseStack().last();
    private final BedrockPart bone = new BedrockPart("magazine");
    private final Mesh.VertexWriter out = new Mesh.VertexWriter(FloatBuffer.allocate(9));
    private final QuadSort sort = new QuadSort();

    @Test public void bakeUsesDiagonalAfterFaceCompaction() {
        var v = FloatBuffer.allocate(Mesh.FLOATS_PER_VERTEX * 8);
        for (int i = 0; i < 8; i++) {
            int k = i * Mesh.FLOATS_PER_VERTEX;
            v.put(k, i).put(k+1, 2*i).put(k+2, 3*i);
        }
        v.put(Mesh.FLOATS_PER_VERTEX, 99);
        assertArrayEquals(new float[]{1,2,3,5,10,15}, QuadSort.centers(v), 0);
    }

    @Test public void animatedRootsUseCurrentPosesAndStableCaptureOrder() {
        var indices = new VisibleIndices(new int[]{4,8,12,16});
        var dst = ByteBuffer.allocate(indices.capacityBytes());
        float[] centers = new float[12];
        for (int z : new int[]{-8,-3,-1}) {
            batch.reset();
            plan.reset();
            pose.pose().translation(0,0,z);
            assertTrue(batch.add(bone,pose,out,0,0));
            plan.add(0,3);
            pose.pose().translation(0,0,-3);
            assertTrue(batch.add(bone,pose,out,0,0));
            plan.add(1,1);
            assertEquals(12,sort.write(centers, indices, plan, batch, VertexSorting.DISTANCE_TO_ORIGIN,dst));
            int first = z == -1 ? 4 : 12;
            for (int start : new int[]{first,16-first})
                for (int delta : new int[]{0,1,2,2,3,0}) assertEquals(start+delta, dst.getShort());
            assertFalse(dst.hasRemaining());
        }
    }

    @Test public void matchesVanillaSortForBothModesAndIndexWidths() {
        Random random = new Random(445);
        for (int size : new int[]{1,4096,16384,16385}) {
            batch.reset();
            plan.reset();
            pose.pose().translation(-2,4,11).rotateY(.7f).scale(1,3,2);
            assertTrue(batch.add(bone,pose,out,0,0));
            plan.add(0,0);
            var indices = new VisibleIndices(new int[]{size * 4});
            var dst = ByteBuffer.allocate(indices.capacityBytes());
            var points = new Vector3f[size];
            float[] centers = new float[size*3];
            for (int i=0; i<size; i++) {
                points[i] = new Vector3f(random.nextInt(60)-30,random.nextInt(24),random.nextInt(20)-10);
                centers[3*i]=points[i].x; centers[3*i+1]=points[i].y; centers[3*i+2]=points[i].z;
                pose.pose().transformPosition(points[i]);
            }
            for (var mode : new VertexSorting[]{VertexSorting.ORTHOGRAPHIC_Z,VertexSorting.DISTANCE_TO_ORIGIN}) {
                assertEquals(6*size, sort.write(centers,indices,plan,batch,mode,dst));
                int[] expected = mode.sort(points);
                for (int i=0; i<size; i++) {
                    int offset = i*6*indices.bytesPerIndex();
                    int vertex = size<=16384 ? Short.toUnsignedInt(dst.getShort(offset)) : dst.getInt(offset);
                    assertEquals(expected[i]*4, vertex);
                }
            }
        }
    }

    @Test public void abandonedEmptyRootCannotRestartMidModel() {
        var first = new BedrockPart("unsupported");
        var last = new BedrockPart("last");
        var roots = java.util.List.of(first,bone,last);
        assertTrue(GunPipeline.canStartRoots(roots,first));
        assertFalse(GunPipeline.canStartRoots(roots,bone));
        assertFalse(GunPipeline.canStartRoots(roots,last));
        assertFalse(GunPipeline.canStartRoots(java.util.List.of(first,bone,first),first));
    }

    @Test public void customSortFallsBackBeforeWriting() {
        var dst = ByteBuffer.allocate(12);
        assertEquals(-1, sort.write(new float[3], new VisibleIndices(new int[]{4}),plan,batch,
                VertexSorting.byDistance(1,2,3),dst));
        assertEquals(0,dst.position());
    }

    @Test public void repeatedBonesKeepSeparateAlphaAndPoseSlots() {
        assertTrue(batch.add(bone,pose,out,0,0,.5f));
        pose.pose().translation(1,0,0);
        assertTrue(batch.add(bone,pose,out,0,0,1));
        var layout = SlotLayout.translucent(batch,null);
        assertEquals(2,layout.size());
        assertEquals(1,layout.nextSlot(0));
        assertEquals(0,layout.nextSlot(1));
        plan.add(0,0);
        plan.add(1,1);
        var bytes = ByteBuffer.allocateDirect(Batch.BYTES).order(ByteOrder.nativeOrder());
        assertEquals(16,plan.writeTranslucent(batch,bytes,2));
        assertEquals(127f/255,bytes.getFloat(2*16+76),0);
        assertEquals(1,bytes.getFloat(9*16+76),0);
        assertEquals(1,bytes.getFloat(16),0);
    }
}
