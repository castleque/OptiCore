package com.winx.tools.tweaks.logic;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Guid;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.winx.core.L.tr;

/** Power plans, the Windows 11 power mode, hibernation and USB sleep — through powercfg and powrprof. */
public final class Power {

    public record Scheme(String guid, String name, boolean active) {}

    public enum Mode {
        EFFICIENCY("961cc777-2547-4f9d-8174-7d86181b8a7a", tr("Экономия энергии")),
        BALANCED("00000000-0000-0000-0000-000000000000", tr("Сбалансированный")),
        PERFORMANCE("ded574b5-45a0-4f42-8737-46345c09c238", tr("Макс. производительность"));

        public final String guid;
        public final String label;

        Mode(String guid, String label) {
            this.guid = guid;
            this.label = label;
        }
    }

    public static final String ULTIMATE = "e9a42b02-d5df-448d-aa00-03f14749eb61";
    static final String USB_SUB = "2a737441-1930-4402-8d77-b2bebba308a3";
    static final String USB_SUSPEND = "48e6b7a6-50f5-4782-a5d4-53bb8f07e226";
    private static final Pattern GUID = Pattern.compile("([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})");

    private Power() {}

    // ------------------------------------------------------------ plans

    public static List<Scheme> schemes() {
        Shell.Result r = Shell.run(List.of("powercfg", "/list"), 10);
        return r == null ? List.of() : parseList(r.out());
    }

    /** "GUID схемы питания: 381b…  (Сбалансированная) *" lines; * marks the active one. */
    static List<Scheme> parseList(String text) {
        List<Scheme> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            Matcher g = GUID.matcher(line);
            if (!g.find()) continue;
            int open = line.indexOf('(', g.end());
            int close = line.lastIndexOf(')');
            String name = open >= 0 && close > open ? line.substring(open + 1, close).strip() : g.group(1);
            out.add(new Scheme(g.group(1).toLowerCase(Locale.ROOT), name, line.strip().endsWith("*")));
        }
        return out;
    }

    public static boolean activate(String guid) {
        Shell.Result r = Shell.run(List.of("powercfg", "/setactive", guid), 10);
        return r != null && r.code() == 0;
    }

    /** Adds the hidden «Максимальная производительность» plan; its new GUID, or null. */
    public static String addUltimate() {
        Shell.Result r = Shell.run(List.of("powercfg", "-duplicatescheme", ULTIMATE), 15);
        if (r == null || r.code() != 0) return null;
        Matcher g = GUID.matcher(r.out());
        return g.find() ? g.group(1).toLowerCase(Locale.ROOT) : null;
    }

    public static boolean hasUltimate(List<Scheme> schemes) {
        return schemes.stream().anyMatch(s -> s.guid().equals(ULTIMATE)
                || s.name().toLowerCase(Locale.ROOT).contains("максимальная производительность")
                || s.name().toLowerCase(Locale.ROOT).contains("ultimate performance"));
    }

    // ------------------------------------------------------------ Windows 11 power mode

    private interface PowrProf extends Library {
        int PowerGetEffectiveOverlayScheme(Guid.GUID.ByReference scheme);

        int PowerSetActiveOverlayScheme(Guid.GUID.ByValue scheme);
    }

    /** The slider in Параметры → Питание; null when this Windows has none. */
    public static Mode mode() {
        try {
            Guid.GUID.ByReference g = new Guid.GUID.ByReference();
            if (Native.load("powrprof", PowrProf.class).PowerGetEffectiveOverlayScheme(g) != 0) return null;
            String s = g.toGuidString().replaceAll("[{}]", "").toLowerCase(Locale.ROOT);
            for (Mode m : Mode.values()) if (m.guid.equals(s)) return m;
            return null;
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            return null;
        }
    }

    public static boolean setMode(Mode m) {
        try {
            Guid.GUID.ByValue g = new Guid.GUID.ByValue(Guid.GUID.fromString("{" + m.guid + "}"));
            return Native.load("powrprof", PowrProf.class).PowerSetActiveOverlayScheme(g) == 0;
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------ hibernation

    public static boolean hibernation(Registry reg) {
        Object v = reg.get(Registry.Hive.HKLM, "SYSTEM\\CurrentControlSet\\Control\\Power", "HibernateEnabled");
        return v instanceof Integer i ? i != 0 : hiberfileBytes() >= 0;
    }

    /** Size of hiberfil.sys, or -1 when there is none. */
    public static long hiberfileBytes() {
        File f = new File(System.getenv().getOrDefault("SystemDrive", "C:") + "\\hiberfil.sys");
        return f.exists() ? f.length() : -1;
    }

    public static String hibernateCommand(boolean on) {
        return "powercfg /hibernate " + (on ? "on" : "off");
    }

    // ------------------------------------------------------------ USB selective suspend

    /** {plugged in, on battery} of a plan: true = USB devices may sleep; null when unknown. */
    public static boolean[] usbSuspend(String scheme) {
        Shell.Result r = Shell.run(List.of("powercfg", "/q", scheme, USB_SUB, USB_SUSPEND), 10);
        return r == null ? null : parseIndexes(r.out());
    }

    static boolean[] parseIndexes(String text) {
        long[] v = parseValues(text);
        return v == null ? null : new boolean[]{v[0] != 0, v[1] != 0};
    }

    /** The last two "0x00000001" values of powercfg /q: the AC and DC settings. */
    static long[] parseValues(String text) {
        Matcher m = Pattern.compile("0x([0-9a-fA-F]{8})\\s*$", Pattern.MULTILINE).matcher(text);
        List<Long> v = new ArrayList<>();
        while (m.find()) v.add(Long.parseLong(m.group(1), 16));
        if (v.size() < 2) return null;
        return new long[]{v.get(v.size() - 2), v.get(v.size() - 1)};
    }

    /** Script lines that set it for one plan; powercfg runs them without administrator rights on most computers. */
    public static List<String> usbSuspendCommands(String scheme, boolean pluggedIn, boolean battery) {
        return List.of("powercfg /setacvalueindex " + scheme + " " + USB_SUB + " " + USB_SUSPEND + " " + (pluggedIn ? "1" : "0"),
                "powercfg /setdcvalueindex " + scheme + " " + USB_SUB + " " + USB_SUSPEND + " " + (battery ? "1" : "0"),
                "powercfg /setactive SCHEME_CURRENT");
    }

    public static boolean setUsbSuspend(String scheme, boolean pluggedIn, boolean battery) {
        return runAll(usbSuspendCommands(scheme, pluggedIn, battery));
    }

    // ------------------------------------------------------------ screen and sleep timeouts

    /** When Windows turns the screen off or goes to sleep. */
    public enum Timeout {
        SCREEN(tr("Выключать экран"), "7516b95f-f776-4464-8c53-06167f40cc99", "3c0bc021-c8a8-4e07-a973-6b14cbcb2b7e"),
        SLEEP(tr("Переходить в сон"), "238c9fa8-0aad-41ed-83f4-97be242c8f20", "29f6c1db-86da-48c5-9fdb-f2b67b1f44da");

        public final String label;
        final String sub;
        final String setting;

        Timeout(String label, String sub, String setting) {
            this.label = label;
            this.sub = sub;
            this.setting = setting;
        }
    }

    /** Seconds without the user, {plugged in, on battery}; 0 = never; null when unknown. */
    public static long[] timeout(String scheme, Timeout t) {
        Shell.Result r = Shell.run(List.of("powercfg", "/q", scheme, t.sub, t.setting), 10);
        return r == null ? null : parseValues(r.out());
    }

    static List<String> timeoutCommands(String scheme, Timeout t, long pluggedIn, long battery) {
        return List.of("powercfg /setacvalueindex " + scheme + " " + t.sub + " " + t.setting + " " + pluggedIn,
                "powercfg /setdcvalueindex " + scheme + " " + t.sub + " " + t.setting + " " + battery,
                "powercfg /setactive SCHEME_CURRENT");
    }

    static boolean setTimeout(String scheme, Timeout t, long pluggedIn, long battery) {
        return runAll(timeoutCommands(scheme, t, pluggedIn, battery));
    }

    private static boolean runAll(List<String> lines) {
        for (String line : lines) {
            Shell.Result r = Shell.run(List.of(line.split(" ")), 10);
            if (r == null || r.code() != 0) return false;
        }
        return true;
    }

    /** Removes a plan; Windows refuses for the active one. */
    public static boolean delete(String guid) {
        Shell.Result r = Shell.run(List.of("powercfg", "/delete", guid), 10);
        return r != null && r.code() == 0;
    }
}
