package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;
import com.winx.core.Elevated;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs command lines as one .cmd script with administrator rights: one UAC prompt for all of them. */
public final class AdminScript implements TweakEngine.AdminRunner {

    private final long timeoutMs;

    public AdminScript(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    @Override
    public int run(List<String> commandLines) throws InterruptedException {
        Path script = null;
        try {
            script = Files.createTempFile("opticore-tweaks-", ".cmd");
            List<String> lines = new ArrayList<>();
            lines.add("@echo off");
            lines.add("chcp 65001 >nul");
            for (String l : commandLines) lines.add(l + " >nul 2>&1");
            lines.add("exit /b 0");
            Files.write(script, lines, StandardCharsets.UTF_8);
            AppLog.info("Admin script: " + String.join(" | ", commandLines));
            int code = Elevated.run("\"" + script + "\"", timeoutMs);
            return code == Elevated.DECLINED ? TweakEngine.DECLINED : code;
        } catch (IOException e) {
            AppLog.error("Cannot write admin script", e);
            return -1;
        } finally {
            if (script != null) {
                try {
                    Files.deleteIfExists(script);
                } catch (IOException ignored) {
                    // temp folder, cleaned anyway
                }
            }
        }
    }
}
