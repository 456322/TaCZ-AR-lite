package dev.taczarlite;

import org.junit.Test;

import static org.junit.Assert.*;

public class ScopeContourTest {
    @Test public void keepsLastRefinementAndCoversTheStockRamp() {
        for (int n = 1; n <= 512; n++) {
            int first = Integer.highestOneBit(n - 1);
            int step = ScopeContour.firstJump(first, 1920, 1080, 0, 0, 1, 1);
            assertEquals(n <= 64 ? first : first / 8, step);
            if (n <= 64) continue;
            int reach = 1; // JFA+1
            for (int s = step; s > 0; s >>= 1) reach += s;
            assertTrue(reach >= n * .5 * .155 * .35 * 3 + 2);
        }
    }

    @Test public void leavesClippedAndInvalidBoundsAlone() {
        for (float bad : new float[]{-.01f, 1.01f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertEquals(128, ScopeContour.firstJump(128, 800, 600, bad, 0, 1, 1));
            assertEquals(128, ScopeContour.firstJump(128, 800, 600, 0, bad, 1, 1));
            assertEquals(128, ScopeContour.firstJump(128, 800, 600, 0, 0, bad, 1));
            assertEquals(128, ScopeContour.firstJump(128, 800, 600, 0, 0, 1, bad));
        }
        for (int first : new int[]{0, 16, 32, 127, 512})
            assertEquals(first, ScopeContour.firstJump(first, 1280, 720, .3f, .45f, .7f, .55f));
        assertEquals(32, ScopeContour.firstJump(256, 1280, 720, .3f, .45f, .7f, .55f));
        assertEquals(128, ScopeContour.firstJump(128, 0, 720, .3f, .45f, .7f, .55f));
    }

    @Test public void widerOrUnknownEffectsUseTheFullField() {
        assertTrue(ScopeContour.narrow(.35f, .35f));
        assertTrue(ScopeContour.narrow(0, .1f));
        for (float bad : new float[]{-.1f, Math.nextUp(.35f), 2, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertFalse(ScopeContour.narrow(bad, 0));
            assertFalse(ScopeContour.narrow(0, bad));
        }
    }
}
