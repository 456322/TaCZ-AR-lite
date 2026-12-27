package dev.taczarlite;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;
import org.junit.Test;

import java.nio.FloatBuffer;
import static org.junit.Assert.*;

public class CompatTest {
    private static final class Geometry implements PolyGeometry {
        int count, replays;
        Geometry(int count) { this.count = count; }
        public int getVertexCount() { return count; }
        public void compileForAcceleratedMesh(VertexConsumer out, int overlay) {
            fail("Invalid geometry must be rejected before baking");
        }
        public void compileConsumer(PoseStack.Pose pose, VertexConsumer out, int light, int overlay,
                                    float r, float g, float b, float a) {
            assertEquals(5, pose.pose().m30(), 0);
            assertEquals(15728880, light);
            assertEquals(655360, overlay);
            assertEquals(1, r * g * b * a, 0);
            replays++;
        }
    }

    private final Mesh.VertexWriter out = new Mesh.VertexWriter(FloatBuffer.allocate(36));
    private final PoseStack.Pose pose = new PoseStack().last();

    @Test public void invalidVertexCountsNeverReachUpload() {
        var batch = new Batch();
        for (int n : new int[]{-4, 0, 3, 7, Integer.MAX_VALUE}) {
            assertFalse(batch.addPoly(new Geometry(n), pose, out, 0, 0));
        }
        assertEquals(0, batch.size());
        assertTrue(batch.addPoly(new Geometry(491184), pose, out, 0, 0));
        assertEquals(491184, Mesh.vertexCapacity(batch));
        assertTrue(batch.addPoly(new Geometry(Mesh.MAX_POLY_VERTICES - 491184), pose, out, 0, 0));
        assertEquals(Mesh.MAX_POLY_VERTICES, Mesh.vertexCapacity(batch));
        assertTrue(batch.addPoly(new Geometry(4), pose, out, 0, 0));
        assertNull(Mesh.bake(batch));
        batch.reset();
        assertTrue(batch.addPoly(new Geometry(Integer.MAX_VALUE - 3), pose, out, 0, 0));
        assertNull(Mesh.bake(batch));
    }

    @Test public void overflowReplaysOnlyCapturedMeshWithOriginalPoseAndLighting() {
        var batch = new Batch();
        var mesh = new Geometry(4);
        pose.pose().translate(5, 0, 0);
        for (int i = 0; i < Batch.MAX_PARTS; i++) {
            assertTrue(batch.addPoly(mesh, pose, out, 15728880, 655360));
        }
        pose.pose().identity();
        assertFalse(batch.addPoly(mesh, pose, out, 0, 0));
        batch.replay();
        assertEquals(Batch.MAX_PARTS, mesh.replays);
        batch.reset();
        batch.replay();
        assertEquals(Batch.MAX_PARTS, mesh.replays);
        assertNull(batch.part(0));
    }

    @Test public void packPathKeepsThinAndTriangularFaces() {
        var a = new Vector3f();
        var b = new Vector3f(1e-7f, 0, 0);
        var c = new Vector3f(1e-7f, 1, 0);
        var d = new Vector3f(0, 1, 0);
        assertTrue(PackFaces.collapsed(a, new Vector3f(a), d, new Vector3f(d)));
        assertTrue(PackFaces.collapsed(a, a, a, a));
        assertFalse(PackFaces.collapsed(a, b, c, d));
        assertFalse(PackFaces.collapsed(a, b, c, c));
        assertFalse(PackFaces.collapsed(a, a, c, d));
    }
}
