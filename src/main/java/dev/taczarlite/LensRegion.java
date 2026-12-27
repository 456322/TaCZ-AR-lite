package dev.taczarlite;

/** Pixel coordinates in both the scene framebuffer and the full-size snapshot. */
public record LensRegion(int x, int y, int width, int height) {
    static LensRegion compute(int width, int height, float centerU, float centerV, float radiusU, float radiusV) {
        if (width <= 0 || height <= 0 || !valid(centerU, radiusU) || !valid(centerV, radiusV)) return null;

        // Stock distortion pulls samples inwards. RGB split can move them out by 3%.
        // Expand before clipping, including when the optical centre is outside the viewport.
        // Two extra pixels cover linear filtering and rasterization/rounding at the edge.
        int x = (int) Math.max(0, Math.floor((centerU - 1.03 * radiusU) * width) - 2);
        int y = (int) Math.max(0, Math.floor((centerV - 1.03 * radiusV) * height) - 2);
        int right = (int) Math.min(width, Math.ceil((centerU + 1.03 * radiusU) * width) + 2);
        int top = (int) Math.min(height, Math.ceil((centerV + 1.03 * radiusV) * height) + 2);
        if (right - x == width && top - y == height) return null;
        return new LensRegion(x, y, right - x, top - y);
    }

    private static boolean valid(float center, float radius) {
        // Treat extreme near-plane projections (over 16 screens across) as unreliable.
        return radius > 0 && radius <= 8 && center > -radius && center < 1.0 + radius;
    }
}
