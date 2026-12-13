package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;
import com.winx.core.Elevated;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs command lines as one .cmd script with administrator rights: one UAC prompt for all of them.
 * The script writes the exit code of every line next to itself, so a failure is never shown as success.
 */
public final class AdminScript implements TweakEngine.AdminRunner {

    /** Starts a command line with administrator rights; returns its exit code or {@link Elevated#DECLINED}. */
    interface Launcher {
        int run(String commandLine, long timeoutMs) throws InterruptedException;
    }

    /** dism: done, the computer has to be restarted. */
    public static final int REBOOT_REQUIRED = 3010;

    /** @param codes exit code of every line, in order; -1 for a line that did not finish; empty when declined */
    public record Result(boolean declined, List<Integer> codes) {

        public boolean ok(int line) {
            return line < codes.size() && (codes.get(line) == 0 || codes.get(line) == REBOOT_REQUIRED);
        }

        /** 0 when every line worked, {@link TweakEngine#DECLINED}, or the first error code. */
        public int code() {
            if (declined) return TweakEngine.DECLINED;
            for (int i = 0; i < codes.size(); i++) if (!ok(i)) return codes.get(i);
            return codes.isEmpty() ? -1 : 0;
        }
    }

    private final long timeoutMs;
    private final Launcher launcher;

    public AdminScript(long timeoutMs) {
        this(timeoutMs, Elevated::run);
    }

    AdminScript(long timeoutMs, Launcher launcher) {
        this.timeoutMs = timeoutMs;
        this.launcher = launcher;
    }

    @Override
    public int run(List<String> commandLines) throws InterruptedException {
        return runEach(commandLines).code();
    }

    /** Runs all the commands in one script, so that Windows asks for rights once. Returns the code of each command. */
    public Result runEach(List<String> commandLines) throws InterruptedException {
        Path script = null;
        Path out = null;
        try {
            script = Files.createTempFile("opticore-tweaks-", ".cmd");
            out = script.resolveSibling(script.getFileName().toString().replaceFirst("\\.cmd$", ".out"));
            Files.write(script, lines(commandLines), StandardCharsets.UTF_8);
            AppLog.info("Admin script: " + String.join(" | ", commandLines));
            int code = launcher.run("\"" + script + "\"", timeoutMs);
            if (code == Elevated.DECLINED) return new Result(true, List.of());
            List<Integer> codes = new ArrayList<>();
            if (Files.exists(out)) {
                for (String l : Files.readAllLines(out, StandardCharsets.UTF_8)) {
                    if (codes.size() < commandLines.size() && l.strip().matches("-?\\d{1,10}")) codes.add((int) Long.parseLong(l.strip()));
                }
            }
            while (codes.size() < commandLines.size()) codes.add(-1);
            AppLog.info("Admin script codes: " + codes);
            return new Result(false, List.copyOf(codes));
        } catch (IOException e) {
            AppLog.error("Admin script failed", e);
            return new Result(false, List.of(-1));
        } finally {
            delete(script);
            delete(out);
        }
    }

    private static final String TO_FILE_END = "\" 2>&1";

    /** A command line whose output goes to a file instead of nowhere. */
    public static String toFile(String command, Path file) {
        return command + " >\"" + file + TO_FILE_END;
    }

    static List<String> lines(List<String> commandLines) {
        List<String> lines = new ArrayList<>(List.of("@echo off", "chcp 65001 >nul"));
        for (String l : commandLines) {
            // a name with % must not turn into a variable
            lines.add(l.replace("%", "%%") + (l.endsWith(TO_FILE_END) ? "" : " >nul 2>&1"));
            lines.add(">>\"%~dpn0.out\" echo %errorlevel%");
        }
        lines.add("exit /b 0");
        return lines;
    }

    private static void delete(Path p) {
        if (p == null) return;
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // temp folder, cleaned anyway
        }
    }
}
