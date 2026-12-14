package com.winx.core;

import com.sun.jna.platform.win32.Shell32;
import com.sun.jna.platform.win32.WinUser;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Administrator rights: check and relaunch through UAC. */
public final class Privileges {

    /** Passed to the elevated instance so it waits for this one to release the single-instance lock. */
    public static final String RELAUNCH_FLAG = "--winx-relaunched";

    private static final int SHELL_EXECUTE_OK = 32;

    private Privileges() {}

    public static boolean isAdmin() {
        if (Os.LINUX) return "root".equals(System.getProperty("user.name"));
        try {
            return Win32.Shell32Ext.INSTANCE.IsUserAnAdmin() != 0;
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Cannot determine admin rights", e);
            return false;
        }
    }

    /**
     * Starts the same program again with "Run as administrator".
     *
     * @return true if the elevated process was started (the caller should then exit);
     *         false if the user declined the UAC prompt or it failed
     */
    public static boolean relaunchAsAdmin() {
        if (Os.LINUX) return false; // a window with root rights is not opened there
        String exe = ProcessHandle.current().info().command().orElse(null);
        if (exe == null) {
            return false;
        }
        List<String> args = relaunchArguments();

        String params = String.join(" ", args.stream().map(Privileges::quote).toList());
        String workDir = Path.of("").toAbsolutePath().toString();
        int code = Shell32.INSTANCE.ShellExecute(null, "runas", exe, params, workDir, WinUser.SW_SHOWNORMAL)
                .intValue();
        if (code <= SHELL_EXECUTE_OK) {
            AppLog.warn("Elevation was not started, ShellExecute code " + code);
            return false;
        }
        return true;
    }

    /** Starts the same program again with the same rights; the caller then exits. */
    public static boolean relaunch() {
        String exe = ProcessHandle.current().info().command().orElse(null);
        if (exe == null) return false;
        List<String> command = relaunchArguments();
        command.add(0, exe);
        try {
            new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (java.io.IOException e) {
            AppLog.error("Cannot restart", e);
            return false;
        }
    }

    private static List<String> relaunchArguments() {
        List<String> args = new ArrayList<>(List.of(ProcessHandle.current().info().arguments().orElse(new String[0])));
        args.removeIf(a -> a.equals(RELAUNCH_FLAG) || a.equals(Autostart.FLAG)
                || a.equals(com.winx.update.Installer.DONE_FLAG) || a.equals(com.winx.update.Installer.FAILED_FLAG));
        args.add(RELAUNCH_FLAG);
        return args;
    }

    /** Quotes one argument for the Windows command line (CommandLineToArgvW rules). */
    static String quote(String arg) {
        if (!arg.isEmpty() && arg.chars().noneMatch(c -> c == ' ' || c == '\t' || c == '"')) {
            return arg;
        }
        StringBuilder sb = new StringBuilder("\"");
        int backslashes = 0;
        for (char c : arg.toCharArray()) {
            if (c == '\\') {
                backslashes++;
            } else if (c == '"') {
                sb.append("\\".repeat(backslashes * 2 + 1)).append('"');
                backslashes = 0;
            } else {
                sb.append("\\".repeat(backslashes)).append(c);
                backslashes = 0;
            }
        }
        sb.append("\\".repeat(backslashes * 2)).append('"');
        return sb.toString();
    }
}
