package com.winx.core;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

/** Starts OptiCore without a window when the user signs in. The same switch is visible in Task Manager. */
public final class Autostart {

    public static final String FLAG = "--background";
    private static final String KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String NAME = "OptiCore";

    private Autostart() {}

    public static boolean possible() {
        return TaskScheduler.exePath().isPresent();
    }

    /** Also corrects the path after the folder of OptiCore was moved. */
    public static void set(boolean on) {
        if (Os.LINUX || !possible()) return;
        try {
            boolean there = Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, KEY, NAME);
            String line = "\"" + TaskScheduler.exePath().orElseThrow() + "\" " + FLAG;
            if (on && !(there && line.equals(Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, KEY, NAME)))) {
                Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, KEY, NAME, line);
            } else if (!on && there) {
                Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, KEY, NAME);
            }
        } catch (RuntimeException e) {
            AppLog.error("Cannot change autostart", e);
        }
    }
}
