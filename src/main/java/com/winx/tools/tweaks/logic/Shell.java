package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;

import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs a program and returns what it printed; null when it failed or took too long. */
public final class Shell {

    public record Result(int code, String out) {}

    private Shell() {}

    /** Runs a program and returns its code and text, or null when it did not finish in time. */
    public static Result run(List<String> command, int timeoutSec) {
        try {
            Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
            byte[] out;
            try (InputStream in = p.getInputStream()) {
                out = in.readAllBytes();
            }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return new Result(p.exitValue(), decode(out));
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            AppLog.warn("Command failed: " + command + ": " + e.getMessage());
            return null;
        }
    }

    /** PowerShell with UTF-8 output; the JSON (or text) it printed, or null. */
    public static String powershell(String script, int timeoutSec) {
        List<String> cmd = new ArrayList<>(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                "-Command", "[Console]::OutputEncoding=[Text.Encoding]::UTF8; $ProgressPreference='SilentlyContinue'; " + script));
        Result r = run(cmd, timeoutSec);
        if (r == null) return null;
        String s = r.out().strip();
        if (s.startsWith("﻿")) s = s.substring(1);
        return s;
    }

    /** Like {@link #powershell}, for a script with double quotes: it goes as Base64, so no quote is lost on the way. */
    public static String powershellEncoded(String script, int timeoutSec) {
        String full = "[Console]::OutputEncoding=[Text.Encoding]::UTF8; $ProgressPreference='SilentlyContinue'; " + script;
        String b64 = java.util.Base64.getEncoder().encodeToString(full.getBytes(StandardCharsets.UTF_16LE));
        Result r = run(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-EncodedCommand", b64), timeoutSec);
        if (r == null) return null;
        String s = r.out().strip();
        if (s.startsWith("\uFEFF")) s = s.substring(1);
        return s;
    }

    /** Console programs (powercfg, schtasks) print in the OEM code page; PowerShell above in UTF-8. */
    static String decode(byte[] b) {
        String utf = new String(b, StandardCharsets.UTF_8);
        if (!utf.contains("�")) return utf;
        return new String(b, Charset.forName("IBM866"));
    }
}
