package dev.taczarlite;

import java.nio.FloatBuffer;

/** Operates on the positions actually emitted by TaCZ, after inflation and local rotation. */
final class FaceCull {
    private FaceCull() {}

    static boolean degenerate(FloatBuffer data, int first) {
        int stride = Mesh.FLOATS_PER_VERTEX;
        // Match exactly the triangle split used by VisibleIndices. No UV or area epsilon.
        return flat(data, first, first + stride, first + 2 * stride)
                && flat(data, first + 2 * stride, first + 3 * stride, first);
    }

    private static boolean flat(FloatBuffer data, int a, int b, int c) {
        double x = data.get(a), y = data.get(a + 1), z = data.get(a + 2);
        double ux = data.get(b) - x, uy = data.get(b + 1) - y, uz = data.get(b + 2) - z;
        double vx = data.get(c) - x, vy = data.get(c + 1) - y, vz = data.get(c + 2) - z;
        return uy * vz - uz * vy == 0 && uz * vx - ux * vz == 0 && ux * vy - uy * vx == 0;
    }
}
