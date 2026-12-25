package dev.taczarlite;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4d;
import org.junit.Test;

import java.nio.FloatBuffer;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PartBoundsTest {
    @Test
    public void readsOnlyTheRequestedEmittedVerticesWithoutMovingTheBuffer() {
        FloatBuffer vertices = FloatBuffer.allocate(5 * 9);
        putVertex(vertices, 0, 0, 0); // A previous part.
        putVertex(vertices, 2, -1, -1);
        putVertex(vertices, 3, 1, 1);
        putVertex(vertices, 0, 0, 0); // A later part.
        vertices.flip();
        vertices.position(9);

        PartBounds bounds = PartBounds.from(vertices, 1, 2);
        assertTrue(bounds.outside(new Matrix4f()));
        assertFalse(bounds.outside(new Matrix4f().translation(-2, 0, 0)));
        assertEquals(9, vertices.position());
        assertEquals(4 * 9, vertices.limit());
    }

    @Test
    public void rejectsBeyondEachClipPlaneButKeepsContactAndIntersection() {
        PartBounds bounds = box(-0.25f, -0.25f, -0.25f, 0.25f, 0.25f, 0.25f);
        for (int axis = 0; axis < 3; axis++) {
            for (int sign : new int[]{-1, 1}) {
                Matrix4f clip = new Matrix4f().translation(axis == 0 ? 2 * sign : 0,
                        axis == 1 ? 2 * sign : 0, axis == 2 ? 2 * sign : 0);
                assertTrue(bounds.outside(clip));
                clip.translation(axis == 0 ? 1.25f * sign : 0,
                        axis == 1 ? 1.25f * sign : 0, axis == 2 ? 1.25f * sign : 0);
                assertFalse(bounds.outside(clip));
            }
        }
        // Different corners can be outside different planes while the box covers the frustum.
        assertFalse(box(-2, -2, -2, 2, 2, 2).outside(new Matrix4f()));
    }

    @Test
    public void handlesPerspectiveAndNegativeWWithoutDividingByW() {
        Matrix4f projection = new Matrix4f().perspective((float) (Math.PI / 2), 1, 1, 10);
        assertTrue(box(-0.25f, -0.25f, 1, 0.25f, 0.25f, 2).outside(projection));
        assertTrue(box(-0.25f, -0.25f, -0.75f, 0.25f, 0.25f, 2).outside(projection));
        assertFalse(box(-0.25f, -0.25f, -2, 0.25f, 0.25f, 2).outside(projection));
        assertTrue(box(-0.25f, -0.25f, -12, 0.25f, 0.25f, -11).outside(projection));
    }

    @Test
    public void keepsTinyGeometryAndScalesTheMarginWithTheClipCoordinates() {
        PartBounds tiny = box(-1.0e-30f, -1.0e-30f, -1.0e-30f, 1.0e-30f, 1.0e-30f, 1.0e-30f);
        assertFalse(tiny.outside(new Matrix4f()));
        assertFalse(tiny.outside(new Matrix4f().translation(Math.nextUp(1.0f), 0, 0)));

        PartBounds bounds = box(-0.25f, -0.25f, -0.25f, 0.25f, 0.25f, 0.25f);
        for (float scale : new float[]{1.0e-30f, 1, 1.0e30f}) {
            Matrix4f clip = new Matrix4f().scaling(scale).m33(scale);
            assertFalse(bounds.outside(clip.m30(1.25f * scale)));
            assertTrue(bounds.outside(clip.m30(2 * scale)));
        }

        Matrix4f cancellation = new Matrix4f().m00(1.0e8f).m10(2).m30(-1.0e8f);
        assertFalse(box(1, 1, 0, 1, 1, 0).outside(cancellation));
    }

    @Test
    public void keepsInvalidBoundsOrTransformsButRejectsEmptyParts() {
        PartBounds outside = box(2, 2, 2, 3, 3, 3);
        Matrix4f invalid = new Matrix4f().m22(Float.NaN);
        assertFalse(outside.outside(invalid));
        assertFalse(outside.outside(new Matrix4f().m22(Float.POSITIVE_INFINITY)));
        assertFalse(box(2, 2, 2, 3, 3, Float.NaN).outside(new Matrix4f()));
        assertFalse(box(2, Float.NEGATIVE_INFINITY, 2, 3, 3, 3).outside(new Matrix4f()));
        assertFalse(box(Float.MAX_VALUE, 2, 2, Float.MAX_VALUE, 3, 3).outside(new Matrix4f().scaling(2)));
        assertTrue(PartBounds.from(FloatBuffer.allocate(0), 0, 0).outside(invalid));
    }

    @Test
    public void stagedFloatCancellationDoesNotHideVisibleGeometry() {
        PartBounds part = box(2, -.5f, -.5f, 2, .5f, .5f);
        Matrix4f view = new Matrix4f().translation(1e8f, 0, 0);
        Matrix4f pose = new Matrix4f().translation(-1e8f, 0, 0);
        var position = new org.joml.Vector4f(2, 0, 0, 1);
        view.transform(pose.transform(position));
        assertEquals(0, position.x, 0);
        Matrix4f combined = view.mul(pose, new Matrix4f());
        assertTrue(part.outside(combined));
        assertFalse(part.outside(combined, PartBounds.rowNorm(view) * PartBounds.rowNorm(pose)));
    }

    @Test
    public void agreesWithAnEightCornerOracleForVariedTransforms() {
        Random random = new Random(56823);
        for (int i = 0; i < 512; i++) {
            float minX = between(random, -2, 0), minY = between(random, -2, 0), minZ = between(random, -2, 0);
            float maxX = between(random, 0, 2), maxY = between(random, 0, 2), maxZ = between(random, 0, 2);
            Matrix4f clip = switch (i % 4) {
                case 0 -> new Matrix4f();
                case 1 -> new Matrix4f().ortho(-3, 5, -2, 4, 0.1f, 30);
                case 2 -> new Matrix4f().perspective(1.3f, 1.7f, 0.2f, 10);
                default -> new Matrix4f().frustum(-1, 2, -2, 1, 0.5f, 12);
            };
            clip.translate(between(random, -14, 14), between(random, -12, 12), between(random, -35, 8))
                    .rotateXYZ(between(random, -3, 3), between(random, -3, 3), between(random, -3, 3))
                    .scale((i % 8 < 4 ? 1 : -1) * between(random, 0.1f, 3),
                            between(random, 0.1f, 3), between(random, 0.1f, 3));
            PartBounds bounds = box(minX, minY, minZ, maxX, maxY, maxZ);
            assertEquals("transformed box " + i, cornersOutside(clip, minX, minY, minZ, maxX, maxY, maxZ),
                    bounds.outside(clip));
        }
    }

    private static boolean cornersOutside(Matrix4fc clip, float minX, float minY, float minZ,
                                          float maxX, float maxY, float maxZ) {
        Matrix4d transform = new Matrix4d(clip);
        Vector4d p = new Vector4d();
        int rejectedByAll = 0b111111;
        for (int i = 0; i < 8; i++) {
            transform.transform((i & 1) == 0 ? minX : maxX, (i & 2) == 0 ? minY : maxY,
                    (i & 4) == 0 ? minZ : maxZ, 1, p);
            int rejectedBy = 0;
            if (p.x < -p.w) rejectedBy |= 1;
            if (p.x > p.w) rejectedBy |= 2;
            if (p.y < -p.w) rejectedBy |= 4;
            if (p.y > p.w) rejectedBy |= 8;
            if (p.z < -p.w) rejectedBy |= 16;
            if (p.z > p.w) rejectedBy |= 32;
            rejectedByAll &= rejectedBy;
        }
        return rejectedByAll != 0;
    }

    private static float between(Random random, float min, float max) {
        return min + (max - min) * random.nextFloat();
    }

    private static PartBounds box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        FloatBuffer vertices = FloatBuffer.allocate(18);
        putVertex(vertices, minX, minY, minZ);
        putVertex(vertices, maxX, maxY, maxZ);
        return PartBounds.from(vertices.flip(), 0, 2);
    }

    private static void putVertex(FloatBuffer vertices, float x, float y, float z) {
        vertices.put(x).put(y).put(z);
        // Non-position data must not affect the bounds.
        for (int i = 0; i < 6; i++) vertices.put(Float.NaN);
    }
}
