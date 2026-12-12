package com.winx.tools.tweaks.logic;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.winx.core.AppLog;

import java.util.Map;

import static com.winx.core.L.tr;
import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;

/**
 * The colour of the frame drawn around files and of selected text in classic programs. Written to the
 * registry, which Windows reads at sign-in, and given to the running Windows too, so it shows at once.
 */
public final class SelectionColor {

    private static final String KEY = "Control Panel\\Colors";
    static final String ID = "selection-gray"; // the first version offered grey only: keeps its saved originals
    /** Windows 10/11 blue. */
    public static final int STANDARD = 0x0078D7;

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

    private final Registry reg;
    private final TweakEngine engine;
    private final Live live;

    public SelectionColor(Registry reg, TweakEngine engine) {
        this(reg, engine, Live.WINDOWS);
    }

    SelectionColor(Registry reg, TweakEngine engine, Live live) {
        this.reg = reg;
        this.engine = engine;
        this.live = live;
    }

    /** 0xRRGGBB as stored now. */
    public int current() {
        return read("Hilight", STANDARD);
    }

    public boolean canRevert() {
        return engine.canRevert(tweak(STANDARD));
    }

    /** @return false when Windows did not take it */
    public boolean apply(int rgb) throws InterruptedException {
        return change(rgb, true);
    }

    /** Back to the colours there were before OptiCore. */
    public boolean revert() throws InterruptedException {
        return change(STANDARD, false);
    }

    private boolean change(int rgb, boolean on) throws InterruptedException {
        boolean ok = engine.apply(Map.of(tweak(rgb), on)).failed().isEmpty();
        try {
            live.set(current(), read("HilightText", 0xFFFFFF), read("HotTrackingColor", 0x0066CC));
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Selection colour will show after the next sign-in", e);
        }
        return ok;
    }

    private static Tweak tweak(int rgb) {
        return Tweak.of(ID, Section.CUSTOM, tr("Цвет выделения"), "")
                .string(HKCU, KEY, "Hilight", text(rgb), "0 120 215", "0 120 215")
                .string(HKCU, KEY, "HotTrackingColor", text(rgb), "0 102 204", "0 102 204")
                .string(HKCU, KEY, "HilightText", text(textOn(rgb)), "255 255 255", "255 255 255").build();
    }

    private int read(String name, int missing) {
        return parse(reg.get(HKCU, KEY, name), missing);
    }

    /** Black or white, whichever is readable on the colour. */
    static int textOn(int rgb) {
        double light = 0.299 * (rgb >> 16 & 255) + 0.587 * (rgb >> 8 & 255) + 0.114 * (rgb & 255);
        return light > 150 ? 0x000000 : 0xFFFFFF;
    }

    /** "0 120 215" → 0x0078D7. */
    static int parse(Object stored, int missing) {
        if (!(stored instanceof String s) || !s.trim().matches("\\d{1,3} +\\d{1,3} +\\d{1,3}")) return missing;
        int rgb = 0;
        for (String p : s.trim().split(" +")) rgb = rgb << 8 | Math.min(255, Integer.parseInt(p));
        return rgb;
    }

    static String text(int rgb) {
        return (rgb >> 16 & 255) + " " + (rgb >> 8 & 255) + " " + (rgb & 255);
    }

    /** Windows keeps colours as 0x00BBGGRR. */
    static int bgr(int rgb) {
        return (rgb & 255) << 16 | rgb & 0xFF00 | rgb >> 16 & 255;
    }
}
