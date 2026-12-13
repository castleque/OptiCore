package com.winx.tools.tweaks.logic;

import com.winx.tools.tweaks.logic.Registry.Hive;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * Programs that start with Windows, switched on and off exactly like the Task Manager «Автозагрузка»
 * tab does: the entry stays where it is, a flag in StartupApproved says whether it runs.
 */
public final class Startup {

    static final String RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    static final String RUN32 = "SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Run";
    static final String APPROVED = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\";

    /**
     * @param approvedHive  where its on/off flag lives (HKLM needs administrator rights)
     * @param approvedKey   StartupApproved\Run, Run32 or StartupFolder
     * @param approvedName  the value name there: the Run value name, or the shortcut's file name
     */
    public record Entry(String name, String command, String where, boolean enabled,
                        Hive approvedHive, String approvedKey, String approvedName) {

        /** Key in {@link UndoStore}. */
        public String undoKey() {
            return "startup:" + approvedHive + "|" + approvedKey + "|" + approvedName;
        }

        public boolean admin() {
            return approvedHive == Hive.HKLM;
        }
    }

    private Startup() {}

    /** Everything that starts together with Windows: from the registry and from the two startup folders. */
    public static List<Entry> list(Registry reg) {
        List<Entry> out = new ArrayList<>();
        fromRun(reg, out, Hive.HKCU, RUN, "Run", tr("реестр, этот пользователь"));
        fromRun(reg, out, Hive.HKLM, RUN, "Run", tr("реестр, все пользователи"));
        fromRun(reg, out, Hive.HKLM, RUN32, "Run32", tr("реестр, все пользователи (32-бит)"));
        fromFolder(reg, out, Hive.HKCU, System.getenv().getOrDefault("APPDATA", "")
                + "\\Microsoft\\Windows\\Start Menu\\Programs\\Startup", tr("папка «Автозагрузка»"));
        fromFolder(reg, out, Hive.HKLM, System.getenv().getOrDefault("ProgramData", "C:\\ProgramData")
                + "\\Microsoft\\Windows\\Start Menu\\Programs\\StartUp", tr("папка «Автозагрузка» всех пользователей"));
        return out;
    }

    private static void fromRun(Registry reg, List<Entry> out, Hive hive, String key, String approved, String where) {
        Map<String, Object> approvedValues = reg.values(hive, APPROVED + approved);
        for (Map.Entry<String, Object> e : reg.values(hive, key).entrySet()) {
            if (e.getKey().isEmpty() || !(e.getValue() instanceof String cmd)) continue;
            out.add(new Entry(e.getKey(), cmd, where, enabled(approvedValues.get(e.getKey())), hive, APPROVED + approved, e.getKey()));
        }
    }

    /** Shortcuts of a startup folder. Whether they are on is written in the registry, as in the Task Manager. */
    private static void fromFolder(Registry reg, List<Entry> out, Hive hive, String dir, String where) {
        File[] files = new File(dir).listFiles();
        if (files == null) return;
        Map<String, Object> approvedValues = reg.values(hive, APPROVED + "StartupFolder");
        for (File f : files) {
            if (!f.isFile() || f.getName().equalsIgnoreCase("desktop.ini")) continue;
            String name = f.getName().replaceFirst("\\.lnk$", "");
            out.add(new Entry(name, f.getPath(), where, enabled(approvedValues.get(f.getName())), hive,
                    APPROVED + "StartupFolder", f.getName()));
        }
    }

    /** No flag = on; the first byte is even (02, 06) when on and odd (03, 07) when off. */
    static boolean enabled(Object flag) {
        if (!(flag instanceof byte[] b) || b.length == 0) return true;
        return (b[0] & 1) == 0;
    }

    /** The 12 bytes Task Manager writes: 02 = on; 03 + the time it was switched off. */
    static byte[] flag(boolean on, Instant now) {
        ByteBuffer b = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(on ? 2 : 3);
        if (!on) b.putLong((now.toEpochMilli() + 11_644_473_600_000L) * 10_000L); // FILETIME
        return b.array();
    }

    /** Switches entries on or off; HKLM ones go to the admin script. Returns the ones that did not change. */
    public static List<Entry> set(Registry reg, UndoStore undo, TweakEngine.AdminRunner runner, boolean admin, Map<Entry, Boolean> wanted)
            throws InterruptedException {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<Entry, Boolean> e : wanted.entrySet()) {
            Entry x = e.getKey();
            undo.before(x.undoKey(), String.valueOf(enabled(reg.get(x.approvedHive(), x.approvedKey(), x.approvedName()))));
            byte[] value = flag(e.getValue(), Instant.now());
            if (x.admin() && !admin) {
                lines.add(TweakEngine.regLine(TweakEngine.Op.set(x.approvedHive(), x.approvedKey(), x.approvedName(), value)));
            } else {
                try {
                    reg.set(x.approvedHive(), x.approvedKey(), x.approvedName(), value);
                } catch (RuntimeException ex) {
                    com.winx.core.AppLog.warn("Startup flag not written: " + x.name() + ": " + ex.getMessage());
                }
            }
        }
        if (!lines.isEmpty()) runner.run(lines);
        List<Entry> failed = new ArrayList<>();
        for (Map.Entry<Entry, Boolean> e : wanted.entrySet()) {
            Entry x = e.getKey();
            boolean now = enabled(reg.get(x.approvedHive(), x.approvedKey(), x.approvedName()));
            undo.after(x.undoKey(), String.valueOf(now));
            if (now != e.getValue()) failed.add(x);
        }
        return failed;
    }
}
