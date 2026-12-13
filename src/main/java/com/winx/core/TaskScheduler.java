package com.winx.core;


import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
            return run("/Create", "/TN", taskName, "/XML", xml.toString(), "/F");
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

    /** Deletes the task if it exists. Returns an error message, or null. */
    public static String remove(String taskName) {
        if (!exists(taskName)) return null;
        return run("/Delete", "/TN", taskName, "/F");
    }

    public static boolean exists(String taskName) {
        return run("/Query", "/TN", taskName) == null;
    }

    /** Runs schtasks and waits for it. Returns null on success, otherwise the text Windows gave. */
    private static String run(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add("schtasks.exe");
        cmd.addAll(List.of(args));
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(TIMEOUT_SEC, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return tr("Планировщик Windows не ответил.");
            }
            if (p.exitValue() == 0) return null;
            String text = new String(out, Win32.consoleCharset()).trim();
            if (!"/Query".equals(args[0])) AppLog.warn("schtasks " + String.join(" ", args) + ": " + text);
            return text.isEmpty() ? tr("schtasks: код {0}", p.exitValue()) : text;
        } catch (IOException e) {
            return e.getMessage();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return tr("Прервано.");
        }
    }
}
