package com.winx.ui;

import com.winx.core.AppLog;
import com.winx.core.Os;

import java.io.IOException;
import java.nio.file.Path;

/** Opens folders in Explorer without loading AWT. */
public final class Desktop {

    private Desktop() {}

    public static void openFolder(Path folder) {
        if (Os.LINUX) {
            Os.start("xdg-open", folder.toAbsolutePath().toString());
            return;
        }
        try {
            new ProcessBuilder("explorer.exe", folder.toAbsolutePath().toString()).start();
        } catch (IOException e) {
            AppLog.error("Cannot open folder " + folder, e);
        }
    }

    /**
     * Opens Windows "System Protection" (System Properties → Защита системы), where a restore
     * point is created. Started through the shell, so Windows asks for administrator rights itself.
     *
     * @return false if it could not be opened (or the user declined the UAC prompt)
     */
    public static boolean openSystemProtection() {
        try {
            int code = com.sun.jna.platform.win32.Shell32.INSTANCE.ShellExecute(null, "open",
                    "SystemPropertiesProtection.exe", null, null, com.sun.jna.platform.win32.WinUser.SW_SHOWNORMAL).intValue();
            return code > 32;
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Cannot open System Protection", e);
            return false;
        }
    }

    /** Opens a web page in the user's browser. */
    public static void openLink(String url) {
        if (Os.LINUX) {
            Os.start("xdg-open", url);
            return;
        }
        try {
            com.sun.jna.platform.win32.Shell32.INSTANCE.ShellExecute(null, "open", url, null, null, com.sun.jna.platform.win32.WinUser.SW_SHOWNORMAL);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Cannot open " + url, e);
        }
    }

    /** Asks the file manager of the desktop to select the file; one that cannot only opens the folder. */
    private static void showInFiles(Path file) {
        // an array of addresses: a comma would end one
        String uri = file.toUri().toASCIIString().replace(",", "%2C");
        String answer = Os.output(5, "dbus-send", "--session", "--print-reply", "--dest=org.freedesktop.FileManager1", "--type=method_call",
                "/org/freedesktop/FileManager1", "org.freedesktop.FileManager1.ShowItems", "array:string:" + uri, "string:");
        if (answer == null || !answer.contains("method return")) openFolder(file.getParent());
    }

    /** Opens the file's folder in Explorer with the file selected. */
    public static void showFile(Path file) {
        if (Os.LINUX) {
            Thread.startVirtualThread(() -> showInFiles(file.toAbsolutePath()));
            return;
        }
        try {
            new ProcessBuilder("explorer.exe", "/select,", file.toAbsolutePath().toString()).start();
        } catch (IOException e) {
            AppLog.error("Cannot show file " + file, e);
        }
    }
}
