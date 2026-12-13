package com.winx.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Windows or Linux. Everything that differs between them asks here. */
public final class Os {

    /** {@code -Dopticore.os=linux} shows the Linux screens on another system (for checks). */
    public static final boolean LINUX = System.getProperty("opticore.os", System.getProperty("os.name", ""))
            .toLowerCase(Locale.ROOT).contains("linux");

    private Os() {}

    /** The value for the system the program runs on. */
    public static <T> T pick(T windows, T linux) {
        return LINUX ? linux : windows;
    }

    /** Root of the disk with the system: {@code C:\} or {@code /}. */
    public static String systemRoot() {
        return LINUX ? "/" : System.getenv().getOrDefault("SystemDrive", "C:") + "\\";
    }

    /** A command whose output does not depend on the language and does not see the libraries of our own runtime. */
    public static ProcessBuilder command(String... cmd) {
        ProcessBuilder b = new ProcessBuilder(cmd);
        b.environment().put("LC_ALL", "C");
        b.environment().remove("LD_LIBRARY_PATH");
        return b;
    }

    /** What the command printed; null when there is no such command or it did not finish in time. */
    public static String output(int seconds, String... cmd) {
        try {
            Process p = command(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            p.getOutputStream().close();
            java.util.concurrent.CompletableFuture<byte[]> out = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return p.getInputStream().readAllBytes();
                } catch (IOException e) {
                    return new byte[0];
                }
            }, Thread::startVirtualThread);
            if (!p.waitFor(seconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return new String(out.join(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** Starts a program and does not wait for it. False when it is not installed. */
    public static boolean start(String... cmd) {
        try {
            ProcessBuilder b = new ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
            b.environment().remove("LD_LIBRARY_PATH");
            b.start();
            return true;
        } catch (IOException e) {
            AppLog.warn("Not started: " + cmd[0] + ": " + e.getMessage());
            return false;
        }
    }
}
