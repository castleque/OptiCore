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

    /** {@link #restorePointCommand()}: Windows kept the points it has, usually because one was made within a day. */
    public static final int RESTORE_POINT_SKIPPED = 3;

    /**
     * Creates a restore point and checks that there is a new one: exit code 0 = created,
     * {@link #RESTORE_POINT_SKIPPED} = not created but older ones exist, 1 = failed. Windows makes one only when System Protection is on for the system
     * drive, and by default no more than one a day.
     */
    public static String restorePointCommand() {
        String newest = "(Get-ComputerRestorePoint | Measure-Object SequenceNumber -Maximum).Maximum";
        return "powershell -NoProfile -ExecutionPolicy Bypass -Command \"$ErrorActionPreference='Stop'; try { "
                + "$a=[long]" + newest + "; Checkpoint-Computer -Description 'OptiCore' -RestorePointType MODIFY_SETTINGS "
                + "-WarningAction SilentlyContinue; $b=[long]" + newest + "; "
                + "if ($b -gt $a) { exit 0 } elseif ($b -gt 0) { exit " + RESTORE_POINT_SKIPPED + " } else { exit 1 } } catch { exit 1 }\"";
    }

    /**
     * Closes Explorer and brings it back. Windows itself usually starts it again within a second or two;
     * only when it has not after 3 seconds is it started here, so no extra folder window opens.
     */
    public static String restartExplorerCommand() {
        return "%SystemRoot%\\System32\\taskkill.exe /f /im explorer.exe & %SystemRoot%\\System32\\PING.EXE -n 4 127.0.0.1 >nul & "
                + "%SystemRoot%\\System32\\tasklist.exe /fi \"imagename eq explorer.exe\" | %SystemRoot%\\System32\\find.exe /i \"explorer.exe\" >nul || start \"\" explorer.exe";
    }
}
