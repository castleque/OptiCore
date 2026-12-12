package com.winx.tools.tweaks.logic;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.winx.core.AppLog;

import static com.winx.core.L.tr;
import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;

/**
 * The light grey frame drawn around files and selected text in classic programs. The registry value is
 * read by Windows only at sign-in, so the running Windows is given the colour too and it shows at once.
 */
public final class SelectionColor {

    /** The same id since 7.6, so the originals saved by earlier versions are put back. */
    public static final String ID = "selection-gray";
    private static final String KEY = "Control Panel\\Colors";

    /** Gives the colours to the running Windows; replaced in tests. */
    interface Live {
        void set(int highlight, int highlightText, int hot);

        Live WINDOWS = (a, b, c) -> {
            // COLOR_HIGHLIGHT, COLOR_HIGHLIGHTTEXT, COLOR_HOTLIGHT
            if (!User32Colors.INSTANCE.SetSysColors(3, new int[]{13, 14, 26}, new int[]{bgr(a), bgr(b), bgr(c)})) {
                AppLog.warn("SetSysColors refused");
            }
        };
    }

    private interface User32Colors extends Library {
        User32Colors INSTANCE = Native.load("user32", User32Colors.class);

        boolean SetSysColors(int count, int[] elements, int[] colors);
    }

    private SelectionColor() {}

    static Tweak tweak() {
        return Tweak.of(ID, Section.CUSTOM, tr("Светло-серый цвет выделения"),
                        tr("Рамка, которой вы обводите файлы на рабочем столе и в Проводнике, и выделенный текст в старых программах. Меняется сразу."))
                .string(HKCU, KEY, "Hilight", "171 171 171", "0 120 215", "0 120 215")
                .string(HKCU, KEY, "HotTrackingColor", "171 171 171", "0 102 204", "0 102 204")
                .string(HKCU, KEY, "HilightText", "0 0 0", "255 255 255", "255 255 255") // white on light grey cannot be read
                .group(tr("Оформление")).build();
    }

    /** Makes the running Windows use what the registry says now. */
    public static void show(Registry reg) {
        show(reg, Live.WINDOWS);
    }

    static void show(Registry reg, Live live) {
        try {
            live.set(read(reg, "Hilight", 0x0078D7), read(reg, "HilightText", 0xFFFFFF), read(reg, "HotTrackingColor", 0x0066CC));
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Selection colour will show after the next sign-in", e);
        }
    }

    private static int read(Registry reg, String name, int missing) {
        return parse(reg.get(HKCU, KEY, name), missing);
    }

    /** "0 120 215" → 0x0078D7. */
    static int parse(Object stored, int missing) {
        if (!(stored instanceof String s) || !s.trim().matches("\\d{1,3} +\\d{1,3} +\\d{1,3}")) return missing;
        int rgb = 0;
        for (String p : s.trim().split(" +")) rgb = rgb << 8 | Math.min(255, Integer.parseInt(p));
        return rgb;
    }

    /** Windows keeps colours as 0x00BBGGRR. */
    static int bgr(int rgb) {
        return (rgb & 255) << 16 | rgb & 0xFF00 | rgb >> 16 & 255;
    }
}
