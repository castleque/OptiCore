package com.winx.ui;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.ptr.IntByReference;
import com.winx.core.AppLog;
import com.winx.core.Win32;
import javafx.stage.Stage;

/**
 * Makes the standard Windows title bar match the theme (SRS UI-03 fallback): dark mode,
 * graphite caption, light text. Windows 10 ignores the colour attributes and only
 * gets dark mode; that is fine.
 */
public final class WindowChrome {

    private static final int CAPTION = 0x141414;
    private static final int CAPTION_TEXT = 0xE8E8E8;
    private static final int BORDER = 0x2A2A2A;

    private WindowChrome() {}

    /** Call after {@code stage.show()}. The stage title must be unique at that moment. */
    public static void darken(Stage stage) {
        try {
            WinDef.HWND hwnd = User32.INSTANCE.FindWindow(null, stage.getTitle());
            if (hwnd == null) {
                return;
            }
            set(hwnd, Win32.Dwmapi.DWMWA_USE_IMMERSIVE_DARK_MODE, 1);
            set(hwnd, Win32.Dwmapi.DWMWA_CAPTION_COLOR, Win32.colorRef(CAPTION));
            set(hwnd, Win32.Dwmapi.DWMWA_TEXT_COLOR, Win32.colorRef(CAPTION_TEXT));
            set(hwnd, Win32.Dwmapi.DWMWA_BORDER_COLOR, Win32.colorRef(BORDER));
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.warn("Dark title bar not applied: " + e.getMessage());
        }
    }

    private static void set(WinDef.HWND hwnd, int attribute, int value) {
        Win32.Dwmapi.INSTANCE.DwmSetWindowAttribute(hwnd, attribute, new IntByReference(value), Integer.BYTES);
    }
}
