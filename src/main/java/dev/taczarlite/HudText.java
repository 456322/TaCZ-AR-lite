package dev.taczarlite;

import java.text.DecimalFormat;

/** One instance per gun overlay. Only pure formatting results are reused. */
public final class HudText {
    private final Entry current = new Entry(), reserve = new Entry(), percent = new Entry();
    private String gameVersion, modVersion, label;

    public static HudText create() {
        return Platform.disabled() ? null : new HudText();
    }

    public String integer(DecimalFormat format, long value) {
        return (current.source == format ? current : reserve).lookup(format, value);
    }

    public void rememberInteger(DecimalFormat format, long value, String text) {
        if (current.source == null || current.source == format) current.store(format, value, text);
        else if (reserve.source == null || reserve.source == format) reserve.store(format, value, text);
    }

    public String percent(DecimalFormat format, double value) {
        return percent.lookup(format, Double.doubleToRawLongBits(value));
    }

    public void rememberPercent(DecimalFormat format, double value, String text) {
        percent.store(format, Double.doubleToRawLongBits(value), text);
    }

    public String version(String pattern, Object[] args) {
        return label != null && isVersion(pattern, args)
                && gameVersion.equals(args[0]) && modVersion.equals(args[1]) ? label : null;
    }

    public void rememberVersion(String pattern, Object[] args, String text) {
        if (!isVersion(pattern, args)) return;
        gameVersion = (String) args[0];
        modVersion = (String) args[1];
        label = text;
    }

    private static boolean isVersion(String pattern, Object[] args) {
        return "%s-%s".equals(pattern) && args != null && args.length == 2
                && args[0] instanceof String && args[1] instanceof String;
    }

    private static final class Entry {
        DecimalFormat source, snapshot;
        long value;
        String text;

        String lookup(DecimalFormat format, long key) {
            return text != null && source == format && value == key && snapshot.equals(format) ? text : null;
        }

        void store(DecimalFormat format, long key, String result) {
            if (format == null || format.getClass() != DecimalFormat.class || result == null) return;
            if (source != format || !snapshot.equals(format)) {
                snapshot = (DecimalFormat) format.clone();
                source = format;
            }
            value = key;
            text = result;
        }
    }
}
