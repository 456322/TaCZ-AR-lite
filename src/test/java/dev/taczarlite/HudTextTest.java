package dev.taczarlite;

import static org.junit.Assert.*;

import java.text.DecimalFormat;
import org.junit.Test;

public class HudTextTest {
    @Test public void keepsCurrentAndReserveFormatterEntries() {
        HudText cache = new HudText();
        DecimalFormat current = new DecimalFormat("000");
        DecimalFormat reserve = new DecimalFormat("0000");
        assertNull(cache.integer(current, 7));
        cache.rememberInteger(current, 7, current.format(7));
        assertNull(cache.integer(reserve, 42));
        cache.rememberInteger(reserve, 42, reserve.format(42));

        assertEquals("007", cache.integer(current, 7));
        assertEquals("0042", cache.integer(reserve, 42));
        assertNull(cache.integer(current, 8));
    }

    @Test public void updatesIntegerValueWithoutReplacingFormatSnapshot() {
        HudText cache = new HudText();
        DecimalFormat format = new DecimalFormat("000");
        cache.rememberInteger(format, 7, "007");
        assertNull(cache.integer(format, 8));
        cache.rememberInteger(format, 8, "008");
        assertEquals("008", cache.integer(format, 8));
        assertNull(cache.integer(format, 7));
    }

    @Test public void formatterMutationInvalidatesIntegerAndPercentEntries() {
        HudText cache = new HudText();
        DecimalFormat integer = new DecimalFormat("000");
        cache.rememberInteger(integer, 7, "007");
        integer.setGroupingUsed(true);
        assertNull(cache.integer(integer, 7));
        cache.rememberInteger(integer, 7, "007");
        assertEquals("007", cache.integer(integer, 7));

        DecimalFormat percent = new DecimalFormat("0%");
        cache.rememberPercent(percent, .25, "25%");
        percent.setMaximumFractionDigits(1);
        assertNull(cache.percent(percent, .25));
        cache.rememberPercent(percent, .25, "25.0%");
        assertEquals("25.0%", cache.percent(percent, .25));
    }

    @Test public void percentCacheDistinguishesSignedZero() {
        HudText cache = new HudText();
        DecimalFormat format = new DecimalFormat("0%");
        cache.rememberPercent(format, +0.0, "0%");
        assertEquals("0%", cache.percent(format, +0.0));
        assertNull(cache.percent(format, -0.0));
    }

    @Test public void bypassesDecimalFormatSubclasses() {
        HudText cache = new HudText();
        DecimalFormat custom = new DecimalFormat("000") {
            private static final long serialVersionUID = 1L;
        };
        assertNull(cache.integer(custom, 7));
        cache.rememberInteger(custom, 7, "custom");
        assertNull(cache.integer(custom, 7));
        assertNull(cache.percent(custom, .25));
        cache.rememberPercent(custom, .25, "custom");
        assertNull(cache.percent(custom, .25));
    }

    @Test public void cachesOnlyTheExactTwoStringVersionPair() {
        HudText cache = new HudText();
        Object[] args = {"1.21.1", "1.2.0"};
        assertNull(cache.version("%s-%s", args));
        cache.rememberVersion("%s-%s", args, "1.21.1-1.2.0");
        assertEquals("1.21.1-1.2.0", cache.version(new String("%s-%s"),
                new Object[]{"1.21.1", "1.2.0"}));
        assertNull(cache.version("%s-%s", new Object[]{"1.21.2", "1.2.0"}));
        assertNull(cache.version("%s/%s", args));
        assertNull(cache.version("%s-%s", new Object[]{1, "1.2.0"}));
        assertNull(cache.version("%s-%s", new Object[]{"1.21.1"}));
        assertNull(cache.version("%s-%s", null));
    }
}
