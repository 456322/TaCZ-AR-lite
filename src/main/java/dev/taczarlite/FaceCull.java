package dev.taczarlite;

import java.nio.FloatBuffer;

/** Operates on the positions actually emitted by TaCZ, after inflation and local rotation. */
final class FaceCull {
    static final int KEEP_FIRST = 1;
    static final int KEEP_SECOND = 2;

    private FaceCull() {}

    static boolean degenerate(FloatBuffer data, int first) {
        int stride = Mesh.FLOATS_PER_VERTEX;
        // Match exactly the triangle split used by VisibleIndices. No UV or area epsilon.
        return flat(data, first, first + stride, first + 2 * stride)
                && flat(data, first + 2 * stride, first + 3 * stride, first);
    }

    /** After the whole-quad test, skip a half only if it has a repeated position. */
    static int paddedTriangle(FloatBuffer data, int a) {
        int stride = Mesh.FLOATS_PER_VERTEX;
        int b = a + stride, c = b + stride, d = c + stride;
        int keep;
        if (samePosition(data, d, a) || samePosition(data, d, c)) keep = KEEP_FIRST;
        else if (samePosition(data, b, a) || samePosition(data, b, c)) keep = KEEP_SECOND;
        else return 0;
        return finite(data, a) && finite(data, b) && finite(data, c) && finite(data, d) ? keep : 0;
    }

    private static boolean samePosition(FloatBuffer data, int a, int b) {
        return sameCoordinate(data.get(a), data.get(b))
                && sameCoordinate(data.get(a + 1), data.get(b + 1))
                && sameCoordinate(data.get(a + 2), data.get(b + 2));
    }

    private static boolean sameCoordinate(float a, float b) {
        return Float.floatToRawIntBits(a) == Float.floatToRawIntBits(b);
    }

    private static boolean finite(FloatBuffer data, int from) {
        return Float.isFinite(data.get(from)) && Float.isFinite(data.get(from + 1))
                && Float.isFinite(data.get(from + 2));
    }

    private static boolean flat(FloatBuffer data, int a, int b, int c) {
        double x = data.get(a), y = data.get(a + 1), z = data.get(a + 2);
        double ux = data.get(b) - x, uy = data.get(b + 1) - y, uz = data.get(b + 2) - z;
        double vx = data.get(c) - x, vy = data.get(c + 1) - y, vz = data.get(c + 2) - z;
        return uy * vz - uz * vy == 0 && uz * vx - ux * vz == 0 && ux * vy - uy * vx == 0;
    }
}
