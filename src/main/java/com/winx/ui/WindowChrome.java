package com.winx.ui;

import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.ptr.IntByReference;
import com.winx.core.AppLog;
import com.winx.core.Win32;
import javafx.stage.Stage;

/**
 * Makes the standard Windows title bar match the theme (SRS UI-03 fallback): graphite with light text,
 * or white with black text. Windows 10 ignores the colour attributes and only
 * gets dark mode; that is fine.
 */
public final class WindowChrome {

    private WindowChrome() {}

    /** Call after {@code stage.show()}. The stage title must be unique at that moment. */
    public static void match(Stage stage) {
        if (com.winx.core.Os.LINUX) return; // the desktop draws the title bar
        boolean light = Theme.isLight();
        try {
            WinDef.HWND hwnd = User32.INSTANCE.FindWindow(null, stage.getTitle());
            if (hwnd == null) {
                return;
            }
            set(hwnd, Win32.Dwmapi.DWMWA_USE_IMMERSIVE_DARK_MODE, light ? 0 : 1);
            set(hwnd, Win32.Dwmapi.DWMWA_CAPTION_COLOR, Win32.colorRef(light ? 0xF6F6F6 : 0x141414));
            set(hwnd, Win32.Dwmapi.DWMWA_TEXT_COLOR, Win32.colorRef(light ? 0x000000 : 0xE8E8E8));
            set(hwnd, Win32.Dwmapi.DWMWA_BORDER_COLOR, Win32.colorRef(light ? 0xD6D6D6 : 0x2A2A2A));
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.warn("Title bar colours not applied: " + e.getMessage());
        }
    }

    private static void set(WinDef.HWND hwnd, int attribute, int value) {
        Win32.Dwmapi.INSTANCE.DwmSetWindowAttribute(hwnd, attribute, new IntByReference(value), Integer.BYTES);
    }
}
