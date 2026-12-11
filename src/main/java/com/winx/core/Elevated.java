package com.winx.core;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.ShellAPI;
import com.sun.jna.platform.win32.Shell32;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;

import java.util.concurrent.TimeUnit;

/**
 * Runs one {@code cmd /c} line with administrator rights: directly when the program already has
 * them, otherwise through the Windows UAC prompt (the user confirms it there).
 */
public final class Elevated {

    /** Returned when the user said "No" in the UAC prompt or it could not be shown. */
    public static final int DECLINED = Integer.MIN_VALUE;
    private static final int SEE_MASK_NOCLOSEPROCESS = 0x00000040;
    private static final int SEE_MASK_NOASYNC = 0x00000100;

    private Elevated() {}

    /** @return the exit code, or {@link #DECLINED} */
    public static int run(String commandLine, long timeoutMs) throws InterruptedException {
        if (Privileges.isAdmin()) {
            try {
                Process p = new ProcessBuilder("cmd.exe", "/c", commandLine).redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly();
                    return -1;
                }
                return p.exitValue();
            } catch (java.io.IOException e) {
                AppLog.error("Command failed: " + commandLine, e);
                return -1;
            }
        }
        ShellAPI.SHELLEXECUTEINFO info = new ShellAPI.SHELLEXECUTEINFO();
        info.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_NOASYNC;
        info.lpVerb = "runas";
        info.lpFile = "cmd.exe";
        info.lpParameters = "/c " + commandLine;
        info.nShow = WinUser.SW_HIDE;
        if (!Shell32.INSTANCE.ShellExecuteEx(info) || info.hProcess == null) {
            AppLog.warn("Elevated command not started (declined?): " + commandLine);
            return DECLINED;
        }
        try {
            long until = System.nanoTime() + timeoutMs * 1_000_000L;
            while (Kernel32.INSTANCE.WaitForSingleObject(info.hProcess, 200) == 0x00000102 /* WAIT_TIMEOUT */) {
                if (Thread.interrupted()) throw new InterruptedException();
                if (System.nanoTime() > until) return -1;
            }
            IntByReference code = new IntByReference();
            Kernel32.INSTANCE.GetExitCodeProcess(info.hProcess, code);
            return code.getValue();
        } finally {
            Kernel32.INSTANCE.CloseHandle(info.hProcess);
        }
    }
}
