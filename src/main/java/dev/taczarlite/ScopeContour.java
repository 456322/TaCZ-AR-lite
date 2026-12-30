package dev.taczarlite;

/** Bounds for the stock TaCZ lens shader, in distance-map texels. */
final class ScopeContour {
    private ScopeContour() {}

    static boolean narrow(float edge, float vignette) {
        return edge >= 0 && edge <= .35f && vignette >= 0 && vignette <= .35f;
    }

    static int firstJump(int original, int width, int height, float u0, float v0, float u1, float v1) {
        // A clipped rect no longer bounds the optical radius used in distanceToEdge().
        if (!(0 <= u0 && u0 < u1 && u1 <= 1 && 0 <= v0 && v0 < v1 && v1 <= 1)
                || width <= 0 || height <= 0 || original < 64 || original > 256
                || Integer.bitCount(original) != 1) return original;

        // With N in (original, 2*original], a first step of original/8 reaches
        // original/4 >= N/8 after JFA+1. The stock ramp ends by 0.081375*N.
        // Keep the original steps on tiny maps where rounding dominates.
        return original / 8;
    }
}
