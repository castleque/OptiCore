package com.winx.tools.tweaks.logic;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import com.winx.core.AppLog;

import java.util.List;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;

/**
 * How long a classic menu waits before it opens a submenu («Создать», «Отправить»). Windows reads the
 * registry value only at sign-in, so the running Windows is told too and the new delay works at once.
 */
public final class MenuDelay {

    /** What Windows has out of the box. */
    public static final int WINDOWS = 400;
    public static final List<Integer> CHOICES = List.of(0, 20, 50, 100, 200, WINDOWS);
    static final String KEY = "Control Panel\\Desktop";
    static final String NAME = "MenuShowDelay";
    private static final int SPI_SETMENUSHOWDELAY = 0x006B;
    private static final int SPIF_UPDATEINIFILE_SENDCHANGE = 0x03;

    /** Gives the delay to the running Windows; replaced in tests. */
    interface Live {
        boolean set(int ms);

        Live WINDOWS_NOW = ms -> User32Menu.INSTANCE.SystemParametersInfoW(SPI_SETMENUSHOWDELAY, ms, null, SPIF_UPDATEINIFILE_SENDCHANGE);
    }

    private interface User32Menu extends StdCallLibrary {
        User32Menu INSTANCE = Native.load("user32", User32Menu.class);

        boolean SystemParametersInfoW(int action, int param, Pointer value, int flags);
    }

    private MenuDelay() {}

    /** The delay set now, in milliseconds. */
    public static int read(Registry reg) {
        Object v = reg.get(HKCU, KEY, NAME);
        try {
            int ms = Integer.parseInt(String.valueOf(v).strip());
            return ms < 0 ? WINDOWS : ms;
        } catch (NumberFormatException e) {
            return WINDOWS;
        }
    }

    public static void set(Registry reg, int ms) {
        set(reg, ms, Live.WINDOWS_NOW);
    }

    static void set(Registry reg, int ms, Live live) {
        if (ms < 0 || ms > 4000) throw new IllegalArgumentException("delay " + ms);
        reg.set(HKCU, KEY, NAME, String.valueOf(ms));
        try {
            if (!live.set(ms)) AppLog.warn("Menu delay will show after the next sign-in");
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Menu delay will show after the next sign-in", e);
        }
    }
}
