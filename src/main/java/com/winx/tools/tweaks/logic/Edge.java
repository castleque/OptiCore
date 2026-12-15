package com.winx.tools.tweaks.logic;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKLM;

/**
 * Microsoft Edge, removed by its own setup.exe. WebView2, which many programs draw their windows with,
 * is a separate program and stays.
 */
public final class Edge {

    /** A free browser to put in its place; OptiCore only opens its site. */
    public static final String HELIUM = "https://helium.computer";
    static final String UNINSTALL = "SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Microsoft Edge";
    private static final Pattern SETUP = Pattern.compile(
            "^\"([A-Za-z]:\\\\[^\"%&|<>^]*\\\\Microsoft\\\\Edge\\\\Application\\\\[\\d.]+\\\\Installer\\\\setup\\.exe)\"");

    private Edge() {}

    /** msedge.exe is on the disk. The entry in «Приложения» may outlive it, so the file decides. */
    public static boolean installed(Registry reg) {
        Object loc = reg.get(HKLM, UNINSTALL, "InstallLocation");
        String dir = loc instanceof String s && !s.isBlank() ? s
                : System.getenv().getOrDefault("ProgramFiles(x86)", "C:\\Program Files (x86)") + "\\Microsoft\\Edge\\Application";
        return new File(dir, "msedge.exe").isFile();
    }

    /** The setup.exe of the installed version, from its own uninstall entry; null when there is none. */
    static String setup(Registry reg) {
        Object v = reg.get(HKLM, UNINSTALL, "UninstallString");
        if (!(v instanceof String s)) return null;
        Matcher m = SETUP.matcher(s.strip());
        return m.find() ? m.group(1) : null;
    }

    /**
     * What removes it: its setup.exe with the switch that works outside the EU too, then the policy that keeps
     * Windows Update from putting it back. Null when its setup.exe was not found.
     */
    public static List<String> removeCommands(Registry reg) {
        String setup = setup(reg);
        if (setup == null) return null;
        return List.of("\"" + setup + "\" --uninstall --msedge --channel=stable --system-level --verbose-logging --force-uninstall",
                "reg add \"HKLM\\SOFTWARE\\Microsoft\\EdgeUpdate\" /v DoNotUpdateToEdgeWithChromium /t REG_DWORD /d 1 /f");
    }

    /** The names of the other browsers Windows knows about (they can open links instead of Edge). */
    public static List<String> otherBrowsers() {
        List<String> out = new ArrayList<>();
        for (WinReg.HKEY root : List.of(WinReg.HKEY_LOCAL_MACHINE, WinReg.HKEY_CURRENT_USER)) {
            String key = "SOFTWARE\\Clients\\StartMenuInternet";
            try {
                if (!Advapi32Util.registryKeyExists(root, key)) continue;
                for (String k : Advapi32Util.registryGetKeys(root, key)) {
                    String name = k;
                    try {
                        if (Advapi32Util.registryValueExists(root, key + "\\" + k, "")) name = Advapi32Util.registryGetStringValue(root, key + "\\" + k, "");
                    } catch (RuntimeException ignored) {
                        // the key name will do
                    }
                    if (browser(k, name) && !out.contains(name)) out.add(name);
                }
            } catch (RuntimeException ignored) {
                // nothing readable there
            }
        }
        return out;
    }

    static boolean browser(String key, String name) {
        String k = key.toLowerCase();
        return !k.equals("iexplore.exe") && !k.startsWith("microsoft edge") && !name.toLowerCase().contains("microsoft edge");
    }
}
