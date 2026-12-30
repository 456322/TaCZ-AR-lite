package dev.taczarlite;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PackFeedbackTest {
    @Test public void poseSlotsMatchStd140AndKeepUnsignedMetadata() {
        ByteBuffer poses = ByteBuffer.allocateDirect(PackFeedback.POSE_BYTES * 128).order(ByteOrder.nativeOrder());
        Matrix4f first = new Matrix4f().translation(3, -4, 5).rotateXYZ(0.7f, 1.2f, 2.5f).scale(-2, 1, 3);
        PackFeedback.writePose(poses, 0, first, 0x1234fedc, 0x56789999, 0x89ab7654ffffL);
        PackFeedback.writePose(poses, 127, new Matrix4f(), 123, 456, 0x000100020003L);
        assertEquals(0, poses.position());
        assertEquals(first, new Matrix4f(poses.asFloatBuffer()));
        assertEquals(0x1234fedc, poses.getInt(64));
        assertEquals(0x56789999, poses.getInt(68));
        assertEquals(0x7654ffff, poses.getInt(72));
        assertEquals(0x89ab, poses.getInt(76));
        assertEquals(0, poses.getInt(80));
        assertEquals(123, poses.getInt(127 * 80 + 64));
        assertEquals(456, poses.getInt(127 * 80 + 68));
        assertEquals(0x000100020003L, poses.getLong(128 * 80 - 8));
    }
}
