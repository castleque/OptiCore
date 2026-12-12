package com.winx.tools.tweaks.logic;

/** Windows build and the restore point. */
public final class Windows {

    private Windows() {}

    /** 19045 = Windows 10 22H2, 22000+ = Windows 11; 0 when unknown. */
    public static int build(Registry reg) {
        Object b = reg.get(Registry.Hive.HKLM, "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion", "CurrentBuildNumber");
        try {
            return b instanceof String s ? Integer.parseInt(s.trim()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Creates a restore point. Windows makes one only when System Protection is on for the system
     * drive, and by default no more than one a day.
     */
    public static String restorePointCommand() {
        return "powershell -NoProfile -ExecutionPolicy Bypass -Command \"Checkpoint-Computer -Description 'OptiCore: перед оптимизацией' "
                + "-RestorePointType MODIFY_SETTINGS\"";
    }

    public static String restartExplorerCommand() {
        return "taskkill /f /im explorer.exe & start explorer.exe";
    }
}
