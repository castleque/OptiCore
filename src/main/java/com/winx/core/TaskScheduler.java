package com.winx.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static com.winx.core.L.tr;

/**
 * Registers and removes Windows scheduled tasks (automatic sorting, automatic cleaning)
 * through {@code schtasks.exe}. Tasks belong to the current user and need no admin rights.
 * Every method starts a short process: call them off the UI thread.
 */
public final class TaskScheduler {

    private static final long TIMEOUT_SEC = 20;

    private TaskScheduler() {}

    /** Path of OptiCore.exe, or empty when running from an IDE/Maven (no exe to schedule). */
    public static Optional<String> exePath() {
        String p = System.getProperty("jpackage.app-path");
        return p == null || p.isBlank() ? Optional.empty() : Optional.of(p);
    }

    /** Creates or replaces the task from Task Scheduler XML. Returns an error message, or null on success. */
    public static String register(String taskName, String taskXml) {
        Path xml = null;
        try {
            xml = Files.createTempFile("opticore-task", ".xml");
            // schtasks reads task XML as UTF-16 with a byte order mark
            Files.write(xml, ("\uFEFF" + taskXml).getBytes(StandardCharsets.UTF_16LE));
            return run("schtasks.exe", "/Create", "/TN", taskName, "/XML", xml.toString(), "/F");
        } catch (IOException e) {
            return e.getMessage();
        } finally {
            if (xml != null) {
                try {
                    Files.deleteIfExists(xml);
                } catch (IOException ignored) {
                    // a leftover temp file is harmless
                }
            }
        }
    }

    /**
     * Linux: a systemd timer of this user, no root rights needed. A run missed while the computer was off
     * happens after the next sign-in. Returns an error message, or null.
     */
    public static String registerTimer(String taskName, String calendar, String exe, String flag) {
        Path dir = units();
        String unit = unit(taskName);
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(unit + ".service"), serviceText(taskName, exe, flag));
            Files.writeString(dir.resolve(unit + ".timer"), "[Unit]\nDescription=" + taskName + "\n\n[Timer]\nOnCalendar=" + calendar
                    + "\nPersistent=true\n\n[Install]\nWantedBy=timers.target\n");
        } catch (IOException e) {
            return e.getMessage();
        }
        String error = run("systemctl", "--user", "daemon-reload");
        if (error == null) error = run("systemctl", "--user", "enable", unit + ".timer");
        return error != null ? error : run("systemctl", "--user", "restart", unit + ".timer");
    }

    static String serviceText(String taskName, String exe, String flag) {
        String path = exe.replace("\\", "\\\\").replace("\"", "\\\"").replace("%", "%%").replace("$", "$$");
        return "[Unit]\nDescription=" + taskName + "\n\n[Service]\nType=oneshot\nNice=10\nExecStart=\"" + path + "\" " + flag + "\n";
    }

    private static String removeTimer(String taskName) {
        String unit = unit(taskName);
        if (!Files.exists(units().resolve(unit + ".timer"))) return null;
        String error = run("systemctl", "--user", "disable", "--now", unit + ".timer");
        try {
            Files.deleteIfExists(units().resolve(unit + ".timer"));
            Files.deleteIfExists(units().resolve(unit + ".service"));
        } catch (IOException e) {
            return e.getMessage();
        }
        run("systemctl", "--user", "daemon-reload");
        return error;
    }

    private static Path units() {
        String dir = System.getenv("XDG_CONFIG_HOME");
        return (dir != null && dir.startsWith("/") ? Path.of(dir) : Path.of(System.getProperty("user.home"), ".config")).resolve("systemd").resolve("user");
    }

    /** "OptiCore AutoSort" → "opticore-autosort". */
    static String unit(String taskName) {
        return taskName.toLowerCase(java.util.Locale.ROOT).replace(' ', '-');
    }

    /** Deletes the task if it exists. Returns an error message, or null. */
    public static String remove(String taskName) {
        if (Os.LINUX) return removeTimer(taskName);
        if (!exists(taskName)) return null;
        return run("schtasks.exe", "/Delete", "/TN", taskName, "/F");
    }

    public static boolean exists(String taskName) {
        return run("schtasks.exe", "/Query", "/TN", taskName) == null;
    }

    /** Runs the command and waits for it. Returns null on success, otherwise the text it gave. */
    private static String run(String... args) {
        try {
            Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return tr("Планировщик Windows не ответил.");
            }
            if (p.exitValue() == 0) return null;
            String text = new String(out, Os.LINUX ? StandardCharsets.UTF_8 : Win32.consoleCharset()).trim();
            if (!"/Query".equals(args[1])) AppLog.warn(String.join(" ", args) + ": " + text);
            return text.isEmpty() ? tr("{0}: код {1}", args[0], p.exitValue()) : text;
        } catch (IOException e) {
            return e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return tr("Прервано.");
        }
    }
}
