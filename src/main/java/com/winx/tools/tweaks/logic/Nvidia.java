package com.winx.tools.tweaks.logic;

import com.google.gson.JsonObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** NVIDIA driver facts and the Windows per-program graphics card choice. */
public final class Nvidia {

    public record Card(String name, String driver) {}

    /** Windows «Настройки графики»: which card a program runs on. */
    public enum Pref {
        AUTO(0, "Пусть решает Windows"), SAVING(1, "Энергосбережение (встроенная)"), HIGH(2, "Высокая производительность (NVIDIA)");

        public final int code;
        public final String label;

        Pref(int code, String label) {
            this.code = code;
            this.label = label;
        }
    }

    public record AppPref(String exe, Pref pref) {}

    static final String GPU_PREFS = "Software\\Microsoft\\DirectX\\UserGpuPreferences";

    private Nvidia() {}

    public static List<Card> cards() {
        String json = Shell.powershell("Get-CimInstance Win32_VideoController | Where-Object { $_.Name -match 'NVIDIA' } | "
                + "Select-Object Name,DriverVersion | ConvertTo-Json -Compress", 30);
        List<Card> out = new ArrayList<>();
        for (JsonObject o : Json.objects(json)) out.add(new Card(Json.str(o, "Name"), driverVersion(Json.str(o, "DriverVersion"))));
        return out;
    }

    /** Windows "32.0.15.6247" → NVIDIA "562.47": the last five digits of the last two parts. */
    static String driverVersion(String windows) {
        String[] p = windows.split("\\.");
        if (p.length < 4) return windows;
        String d = p[2] + p[3];
        if (d.length() < 5) return windows;
        d = d.substring(d.length() - 5);
        return Integer.parseInt(d.substring(0, 3)) + "." + d.substring(3);
    }

    public static List<AppPref> prefs(Registry reg) {
        List<AppPref> out = new ArrayList<>();
        for (Map.Entry<String, Object> e : reg.values(Registry.Hive.HKCU, GPU_PREFS).entrySet()) {
            if (e.getKey().equalsIgnoreCase("DirectXUserGlobalSettings") || !(e.getValue() instanceof String s)) continue;
            out.add(new AppPref(e.getKey(), parsePref(s)));
        }
        return out;
    }

    /** "GpuPreference=2;" → HIGH. */
    static Pref parsePref(String s) {
        for (String part : s.split(";")) {
            String[] kv = part.split("=");
            if (kv.length == 2 && kv[0].trim().equalsIgnoreCase("GpuPreference")) {
                for (Pref p : Pref.values()) if (String.valueOf(p.code).equals(kv[1].trim())) return p;
            }
        }
        return Pref.AUTO;
    }

    public static void setPref(Registry reg, String exe, Pref p) {
        reg.set(Registry.Hive.HKCU, GPU_PREFS, exe, "GpuPreference=" + p.code + ";");
    }

    public static void removePref(Registry reg, String exe) {
        reg.delete(Registry.Hive.HKCU, GPU_PREFS, exe);
    }

    /** NVIDIA Control Panel: the classic program, else null (then the Store app is opened by its id). */
    public static File controlPanel() {
        File f = new File(System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files")
                + "\\NVIDIA Corporation\\Control Panel Client\\nvcplui.exe");
        return f.isFile() ? f : null;
    }

    public static final String CONTROL_PANEL_APP = "shell:AppsFolder\\NVIDIACorp.NVIDIAControlPanel_56jnhv6tjf6aa!NVIDIACorp.NVIDIAControlPanel";

    public static File nvidiaApp() {
        File f = new File(System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files")
                + "\\NVIDIA Corporation\\NVIDIA App\\CEF\\NVIDIA App.exe");
        return f.isFile() ? f : null;
    }
}
