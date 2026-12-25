package dev.taczarlite;

import org.joml.Matrix4fc;

import java.nio.FloatBuffer;
import java.util.Objects;

/** Bounds of the positions actually emitted for one part, in that part's local space. */
final class PartBounds {
    private static final int FLOATS_PER_VERTEX = Mesh.FLOATS_PER_VERTEX;
    private static final double RELATIVE_MARGIN = 32.0 * Math.ulp(1.0f);
    // Clip coordinates are floats in the shader, where subnormals may be flushed to zero.
    private static final double UNDERFLOW_MARGIN = 16.0 * Float.MIN_NORMAL;
    private static final double ROW_LIMIT = Float.MAX_VALUE * (1.0 - RELATIVE_MARGIN);
    private static final PartBounds EMPTY = new PartBounds(0, 0, 0, 0, 0, 0);
    private static final PartBounds INVALID = new PartBounds(0, 0, 0, 0, 0, 0);

    private final float minX, minY, minZ;
    private final float maxX, maxY, maxZ;
    private final float absX, absY, absZ;

    private PartBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
        absX = Math.max(Math.abs(minX), Math.abs(maxX));
        absY = Math.max(Math.abs(minY), Math.abs(maxY));
        absZ = Math.max(Math.abs(minZ), Math.abs(maxZ));
    }

    /** Reads whole vertices by absolute index within the buffer's limit. */
    static PartBounds from(FloatBuffer vertices, int firstVertex, int vertexCount) {
        Objects.checkFromIndexSize(firstVertex, vertexCount, vertices.limit() / FLOATS_PER_VERTEX);
        if (vertexCount == 0) return EMPTY;

        float minX = Float.POSITIVE_INFINITY, minY = minX, minZ = minX;
        float maxX = Float.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
        int end = (firstVertex + vertexCount) * FLOATS_PER_VERTEX;
        for (int i = firstVertex * FLOATS_PER_VERTEX; i < end; i += FLOATS_PER_VERTEX) {
            float x = vertices.get(i), y = vertices.get(i + 1), z = vertices.get(i + 2);
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) return INVALID;
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }
        return new PartBounds(minX, minY, minZ, maxX, maxY, maxZ);
    }

    // Multiplying matrices on the CPU and applying them in stages in GLSL can
    // round differently. Keep a bound from the original factors before cancellation.
    static double rowNorm(Matrix4fc m) {
        double x = sum(m.m00(), m.m10(), m.m20(), m.m30());
        double y = sum(m.m01(), m.m11(), m.m21(), m.m31());
        double z = sum(m.m02(), m.m12(), m.m22(), m.m32());
        double w = sum(m.m03(), m.m13(), m.m23(), m.m33());
        return Math.max(1, Math.max(Math.max(x, y), Math.max(z, w)));
    }

    private static double sum(double x, double y, double z, double w) {
        return Math.abs(x) + Math.abs(y) + Math.abs(z) + Math.abs(w);
    }

    boolean outside(Matrix4fc clipFromLocal) {
        return outside(clipFromLocal, 0);
    }

    boolean outside(Matrix4fc clipFromLocal, double transformBound) {
        if (this == EMPTY) return true;
        if (this == INVALID || !clipFromLocal.isFinite()) return false;

        double scale = 2 * transformBound * Math.max(1, Math.max(absX, Math.max(absY, absZ)));
        if (!(scale <= ROW_LIMIT)) return false;
        double wx = clipFromLocal.m03(), wy = clipFromLocal.m13();
        double wz = clipFromLocal.m23(), ww = clipFromLocal.m33();
        double xx = clipFromLocal.m00(), xy = clipFromLocal.m10();
        double xz = clipFromLocal.m20(), xw = clipFromLocal.m30();
        double yx = clipFromLocal.m01(), yy = clipFromLocal.m11();
        double yz = clipFromLocal.m21(), yw = clipFromLocal.m31();
        double zx = clipFromLocal.m02(), zy = clipFromLocal.m12();
        double zz = clipFromLocal.m22(), zw = clipFromLocal.m32();
        double w = magnitude(wx, wy, wz, ww);
        double x = magnitude(xx, xy, xz, xw);
        double y = magnitude(yx, yy, yz, yw);
        double z = magnitude(zx, zy, zz, zw);
        // Keep the part if evaluating any clip row in floats could overflow.
        if (w > ROW_LIMIT || x > ROW_LIMIT || y > ROW_LIMIT || z > ROW_LIMIT) return false;

        // In OpenGL clip space, a point must satisfy w +/- x, y, z >= 0. Each plane's
        // maximum over the box comes from picking an extreme along each local axis.
        return outsidePair(wx, wy, wz, ww, xx, xy, xz, xw, Math.max(scale, w + x))
                || outsidePair(wx, wy, wz, ww, yx, yy, yz, yw, Math.max(scale, w + y))
                || outsidePair(wx, wy, wz, ww, zx, zy, zz, zw, Math.max(scale, w + z));
    }

    private double magnitude(double x, double y, double z, double w) {
        return Math.abs(x) * absX + Math.abs(y) * absY + Math.abs(z) * absZ + Math.abs(w);
    }

    private boolean outsidePair(double wx, double wy, double wz, double ww,
                                double x, double y, double z, double w, double magnitude) {
        // Scale the slack by both original rows, including terms that cancel in the plane.
        double negativeMargin = -(RELATIVE_MARGIN * magnitude + UNDERFLOW_MARGIN);
        return support(wx + x, wy + y, wz + z, ww + w) < negativeMargin
                || support(wx - x, wy - y, wz - z, ww - w) < negativeMargin;
    }

    private double support(double x, double y, double z, double w) {
        return x * (x >= 0 ? maxX : minX) + y * (y >= 0 ? maxY : minY) + z * (z >= 0 ? maxZ : minZ) + w;
    }
}
