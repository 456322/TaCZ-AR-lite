package dev.taczarlite;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

import static org.junit.Assert.assertEquals;

public class PackGeometryTest {
    @Test public void transformsSharedCornersWithMirroredScale() {
        Random random = new Random(776);
        Vector3f[] corners = new Vector3f[16];
        Vector4f[] result = new Vector4f[8];
        for (int k = 0; k < 8; ++k) {
            corners[8+k] = new Vector3f(k & 1, k & 2, k & 4);
            result[k] = new Vector4f();
        }
        for (int i = 0; i < 100; ++i) {
            Matrix4f m = new Matrix4f().translation(random.nextFloat(), -1, 2)
                    .rotateXYZ(random.nextFloat(), random.nextFloat(), random.nextFloat()).scale(-1, 2, 3);
            PackGeometry.transform(m, corners, 8, result);
            for (int k = 0; k < 8; ++k) {
                Vector3f v = corners[8+k];
                assertEquals(new Vector4f(v.x/16f, v.y/16f, v.z/16f, 1).mul(m), result[k]);
            }
        }
    }

    @Test public void extendedVertexKeepsMaterialIdsLightAndUvInBounds() {
        int p = 3;
        ByteBuffer dst = ByteBuffer.allocate(p + PackGeometry.STRIDE + 1).order(ByteOrder.LITTLE_ENDIAN);
        java.util.Arrays.fill(dst.array(), (byte) 0x55);
        float[] uv = {9,9, 0,0, 1,0, 1,.5f, 0,.5f};
        PackGeometry.vertex(dst, p, new Vector4f(1, -2, 3, 1), uv, 6, 0xabcd, 0x1234,
                0x7f8040, 0x9876abcdffffL, PackGeometry.center(uv, 2), 0x81234567);
        assertEquals(0x55, dst.get(p-1));
        assertEquals(1, dst.getFloat(p), 0);
        assertEquals(-2, dst.getFloat(p+4), 0);
        assertEquals(3, dst.getFloat(p+8), 0);
        assertEquals(-1, dst.getInt(p+12));
        assertEquals(1, dst.getFloat(p+16), 0);
        assertEquals(.5f, dst.getFloat(p+20), 0);
        assertEquals(0x1234, dst.getInt(p+24));
        assertEquals(0xabcd, dst.getInt(p+28));
        assertEquals(0x7f8040, dst.getInt(p+32));
        assertEquals(-1, dst.getShort(p+36));
        assertEquals((short) 0xabcd, dst.getShort(p+38));
        assertEquals((short) 0x9876, dst.getShort(p+40));
        assertEquals(.5f, dst.getFloat(p+42), 0);
        assertEquals(.25f, dst.getFloat(p+46), 0);
        assertEquals(0x81234567, dst.getInt(p+50));
        assertEquals(0x55, dst.get(p+PackGeometry.STRIDE));
    }

    @Test public void preserveSignedTangentAndTranslateZeroSentinel() {
        assertEquals(0x7f000000, PackGeometry.quadTangent(-1));
        assertEquals(0x8100007f, PackGeometry.quadTangent(0x8100007f));
        assertEquals(0x7f7f0000, PackGeometry.quadTangent(0x7f7f0000));
    }
}
