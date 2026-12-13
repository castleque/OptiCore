package com.winx.tools.network.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.winx.core.AppLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Past internet tests in {@code history.json} under the "network" key (SRS FR-N07), newest last. */
public final class NetHistory {

    public static final int MAX = 100;
    private static final String KEY = "network";
    private static final String MONITOR_KEY = "network-monitor";
    public static final int MAX_MONITOR = 30;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private final Path file;

    public NetHistory(Path file) {
        this.file = file;
    }

    /** All tests, oldest first. A damaged history counts as empty. */
    public synchronized List<NetResult> all() {
        JsonObject root = read();
        if (!root.has(KEY)) return List.of();
        try {
            return List.copyOf(Arrays.asList(GSON.fromJson(root.get(KEY), NetResult[].class)));
        } catch (RuntimeException e) {
            AppLog.warn("Network history unreadable: " + e.getMessage());
            return List.of();
        }
    }

    /** Newest first, at most {@code n}. */
    public List<NetResult> latest(int n) {
        List<NetResult> all = new ArrayList<>(all());
        java.util.Collections.reverse(all);
        return all.subList(0, Math.min(n, all.size()));
    }

    public Optional<NetResult> latest() {
        List<NetResult> l = latest(1);
        return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
    }

    public synchronized void add(NetResult r) {
        List<NetResult> list = new ArrayList<>(all());
        list.add(r);
        while (list.size() > MAX) list.remove(0);
        write(KEY, list);
    }

    /** Connection monitor runs, newest first. */
    public synchronized List<ConnectionMonitor.Result> monitors() {
        JsonObject root = read();
        if (!root.has(MONITOR_KEY)) return List.of();
        try {
            List<ConnectionMonitor.Result> l = new ArrayList<>(Arrays.asList(GSON.fromJson(root.get(MONITOR_KEY),
                    ConnectionMonitor.Result[].class)));
            java.util.Collections.reverse(l);
            return l;
        } catch (RuntimeException e) {
            AppLog.warn("Monitor history unreadable: " + e.getMessage());
            return List.of();
        }
    }

    public synchronized void addMonitor(ConnectionMonitor.Result r) {
        List<ConnectionMonitor.Result> list = new ArrayList<>(monitors());
        java.util.Collections.reverse(list);
        list.add(r);
        while (list.size() > MAX_MONITOR) list.remove(0);
        write(MONITOR_KEY, list);
    }

    /**
     * Replaces one list and keeps the others: all tools share this file. A temporary file protects it from
     * a power cut.
     */
    private void write(String key, Object list) {
        JsonObject root = read();
        root.add(key, GSON.toJsonTree(list));
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            AppLog.error("Cannot save network history", ex);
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
