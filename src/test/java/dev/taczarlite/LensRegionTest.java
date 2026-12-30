package dev.taczarlite;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

public class LensRegionTest {
    @Test
    public void fallsBackForAmbiguousMasksAndUnboundedOffsets() {
        for (int mask : new int[]{0, 1, 127, 128, 255}) {
            assertFalse(LensCrop.safeSampling(mask, .05f, .007f));
        }
        assertTrue(LensCrop.safeSampling(254, .2f, .03f));
        assertTrue(LensCrop.safeSampling(129, 0, 0));
        for (float v : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -.01f, .21f}) {
            assertFalse(LensCrop.safeSampling(254, v, 0));
            assertFalse(LensCrop.safeSampling(254, 0, v));
        }
        assertFalse(LensCrop.safeSampling(254, 0, .031f));
        assertNull(LensRegion.compute(1024, 640, .5f, .5f, 9f, .1f));
    }

    @Test
    public void roundsOutwardAndLeavesPixelsForFiltering() {
        assertEquals(new LensRegion(369, 143, 262, 314),
                LensRegion.compute(1000, 600, .5f, .5f, .125f, .25f));
    }

    @Test
    public void expandsTheOriginalProjectionBeforeClippingToTheFramebuffer() {
        assertEquals(new LensRegion(0, 580, 87, 140),
                LensRegion.compute(1280, 720, -.0625f, .9375f, .125f, .125f));
        assertEquals(new LensRegion(1193, 0, 87, 140),
                LensRegion.compute(1280, 720, 1.0625f, .0625f, .125f, .125f));
        assertEquals(new LensRegion(0, 265, 1024, 190),
                LensRegion.compute(1024, 720, .5f, .5f, .5f, .125f));
    }

    @Test
    public void keepsTheOriginalCopyWhenNoUsableSubregionExists() {
        assertNull(LensRegion.compute(0, 720, .5f, .5f, .125f, .125f));
        assertNull(LensRegion.compute(1280, -1, .5f, .5f, .125f, .125f));
        assertNull(LensRegion.compute(1280, 720, .5f, .5f, .125f, 0));
        assertNull(LensRegion.compute(1280, 720, .5f, .5f, -.125f, .125f));
        assertNull(LensRegion.compute(1280, 720, .5f, .5f, .5f, .5f));
        assertNull(LensRegion.compute(1280, 720, .5f, 1.5f, .125f, .125f));
        assertNull(LensRegion.compute(1280, 720, -.5f, .5f, .125f, .125f));
        for (float invalid : new float[]{Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY}) {
            assertNull(LensRegion.compute(1280, 720, invalid, .5f, .125f, .125f));
            assertNull(LensRegion.compute(1280, 720, .5f, invalid, .125f, .125f));
            assertNull(LensRegion.compute(1280, 720, .5f, .5f, invalid, .125f));
            assertNull(LensRegion.compute(1280, 720, .5f, .5f, .125f, invalid));
        }
    }

    @Test
    public void coversBilinearTapsForTheStockShader() {
        checkSamplerCoverage(3840, 2160, .5f, .5f, .18f, .31f);
        checkSamplerCoverage(1601, 1001, .3125f, .6875f, .13f, .27f);
        checkSamplerCoverage(1280, 720, -.0625f, .9375f, .125f, .125f);
        checkSamplerCoverage(1280, 720, 1.0625f, .0625f, .125f, .125f);
        checkSamplerCoverage(1279, 719, .23f, .80f, .002f, .007f);
    }

    @Test
    public void fuzzesStockSamplingBoundsAtExtremeViewportSizes() {
        java.util.Random random = new java.util.Random(0x5A17C0DE);
        int[] widths = {127, 128, 319, 1000, 1024, 1601, 1920};
        int[] heights = {71, 600, 720, 1001, 1080};
        for (int n = 0; n < 250; n++) {
            int width = widths[random.nextInt(widths.length)];
            int height = heights[random.nextInt(heights.length)];
            float centerU = -.25f + random.nextFloat() * 1.5f;
            float centerV = -.25f + random.nextFloat() * 1.5f;
            float radiusU = .001f + random.nextFloat() * 1.19f;
            float radiusV = .001f + random.nextFloat() * 1.19f;
            LensRegion region = LensRegion.compute(width, height, centerU, centerV, radiusU, radiusV);
            if (region == null) continue;
            checkAxis(width, centerU, radiusU, region.x(), region.width());
            checkAxis(height, centerV, radiusV, region.y(), region.height());
        }
    }

    private static void checkSamplerCoverage(int width, int height, float centerU, float centerV,
                                             float radiusU, float radiusV) {
        LensRegion region = LensRegion.compute(width, height, centerU, centerV, radiusU, radiusV);
        assertNotNull(region);
        checkAxis(width, centerU, radiusU, region.x(), region.width());
        checkAxis(height, centerV, radiusV, region.y(), region.height());
    }

    private static void checkAxis(int size, float center, float radius, int start, int count) {
        float[] distortions = {0, .05f, .2f};
        float[] aberrations = {0, .007f, .03f};
        float[] ramps = {0, .3f, 1};
        float halfTexel = .5f / size;
        for (int frag = 0; frag < size; frag++) {
            float uv = (frag + .5f) / size;
            float relative = uv - center;
            if (Math.abs(relative) > radius) continue;
            // The color samples in scope_lens.fsh apply independently on each axis.
            for (float ramp : ramps) {
                for (float distortion : distortions) {
                    float base = uv - relative * distortion * ramp;
                    for (float aberration : aberrations) {
                        float split = relative * aberration * ramp;
                        checkTaps(size, start, count, base - split, halfTexel);
                        checkTaps(size, start, count, base, halfTexel);
                        checkTaps(size, start, count, base + split, halfTexel);
                    }
                }
            }
        }
    }

    private static void checkTaps(int size, int start, int count, float uv, float halfTexel) {
        float clamped = Math.max(halfTexel, Math.min(1 - halfTexel, uv));
        int lower = (int) Math.floor((double) clamped * size - .5);
        if (Math.max(0, lower) < start || Math.min(size - 1, lower + 1) >= start + count) {
            fail("Sample " + uv + " can read outside [" + start + ", " + (start + count)
                    + ") on a " + size + " pixel axis");
        }
    }
}
