package com.winx.tools.cleaner.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.winx.core.AppLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Past cleanups in {@code history.json} (SRS FR-C10), newest last. Other tools may add
 * their own keys to the same file later, so only the "cleaner" key is touched.
 */
public final class CleanHistory {

    public static final int MAX = 100;
    private static final String KEY = "cleaner";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** @param time ISO instant */
    public record Entry(String time, long freedBytes, long deletedFiles, long skippedFiles, boolean auto,
                        long freeBefore, long freeAfter) {}

    private final Path file;

    public CleanHistory(Path file) {
        this.file = file;
    }

    /** All cleanings, oldest first. A damaged history counts as empty. */
    public synchronized List<Entry> all() {
        JsonObject root = read();
        if (!root.has(KEY)) return List.of();
        try {
            return List.copyOf(Arrays.asList(GSON.fromJson(root.get(KEY), Entry[].class)));
        } catch (RuntimeException e) {
            AppLog.warn("Cleaner history unreadable: " + e.getMessage());
            return List.of();
        }
    }

    public Optional<Entry> latest() {
        List<Entry> all = all();
        return all.isEmpty() ? Optional.empty() : Optional.of(all.get(all.size() - 1));
    }

    /** Adds a cleaning and keeps only the latest ones. The other tools' records in the file stay as they are. */
    public synchronized void add(Entry e) {
        List<Entry> list = new ArrayList<>(all());
        list.add(e);
        while (list.size() > MAX) list.remove(0);
        JsonObject root = read();
        root.add(KEY, GSON.toJsonTree(list));
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            AppLog.error("Cannot save cleaner history", ex);
        }
    }

    /** The shared history file as JSON, empty when it cannot be read. */
    private JsonObject read() {
        try {
            if (Files.exists(file)) {
                var el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                if (el.isJsonObject()) return el.getAsJsonObject();
            }
        } catch (IOException | RuntimeException e) {
            AppLog.warn("history.json unreadable: " + e.getMessage());
        }
        return new JsonObject();
    }
}
