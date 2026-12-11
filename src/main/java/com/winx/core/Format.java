package com.winx.core;

import java.time.Duration;
import java.util.Locale;

/** Human-friendly formatting of sizes, durations and percentages. */
public final class Format {

    private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};
    private static final double STEP = 1024.0;

    private Format() {}

    /** {@code 1536 → "1.5 KB"}, {@code 0 → "0 B"}. One decimal for KB and above. */
    public static String bytes(long bytes) {
        if (bytes < 0) {
            return "—";
        }
        if (bytes < STEP) {
            return bytes + " B";
        }
        double value = bytes;
        int unit = 0;
        while (value >= STEP && unit < UNITS.length - 1) {
            value /= STEP;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, UNITS[unit]);
    }

    /** {@code 75 s → "01:15"}, {@code 3725 s → "1:02:05"}. */
    public static String duration(Duration d) {
        long total = Math.max(0, d.toSeconds());
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        return h > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.ROOT, "%02d:%02d", m, s);
    }

    /** {@code 0.523 → "52%"}. */
    public static String percent(double fraction) {
        return Math.round(Math.max(0, Math.min(1, fraction)) * 100) + "%";
    }

    /** Text progress bar, e.g. {@code [██████░░░░]}. */
    public static String blockBar(double fraction, int width) {
        double f = Double.isNaN(fraction) ? 0 : Math.max(0, Math.min(1, fraction));
        int filled = (int) Math.round(f * width);
        return "[" + "█".repeat(filled) + "░".repeat(width - filled) + "]";
    }
}
