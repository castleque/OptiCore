package com.winx.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Loads and saves {@link Settings}. Writes are atomic (temp file + move), and a
 * corrupted file never stops the app: it is renamed to {@code *.broken} and the
 * defaults are used.
 */
public final class SettingsStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;

    public SettingsStore(Path file) {
        this.file = file;
    }

    /** Reads the settings. A broken file is put aside and the program starts with defaults instead of failing. */
    public Settings load() {
        if (!Files.exists(file)) {
            return new Settings();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            Settings s = GSON.fromJson(json, Settings.class);
            return s == null ? new Settings() : s.normalized();
        } catch (IOException | JsonParseException e) {
            AppLog.error("Settings file is unreadable, using defaults", e);
            quarantine();
            return new Settings();
        }
    }

    public synchronized void save(Settings settings) {
        try {
            writeAtomically(file, GSON.toJson(settings));
        } catch (IOException e) {
            AppLog.error("Cannot save settings", e);
        }
    }

    /** Writes {@code content} to a temp file next to {@code target}, then moves it in place. */
    public static void writeAtomically(Path target, String content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void quarantine() {
        try {
            Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            AppLog.error("Cannot rename broken settings file", e);
        }
    }
}
