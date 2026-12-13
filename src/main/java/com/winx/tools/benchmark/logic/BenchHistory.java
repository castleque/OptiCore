package com.winx.tools.benchmark.logic;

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
import java.util.Collections;
import java.util.List;

/** Benchmark runs ("benchmark") and stress tests ("stress") in {@code history.json}, newest last. */
public final class BenchHistory {

    public static final int MAX = 100;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().serializeNulls().create();

    private final Path file;

    public BenchHistory(Path file) {
        this.file = file;
    }

    public synchronized List<BenchResult> runs() {
        return read("benchmark", BenchResult[].class);
    }

    public synchronized List<StressTest.Result> stress() {
        return read("stress", StressTest.Result[].class);
    }

    /** Newest first. */
    public List<BenchResult> latestRuns(int n) {
        List<BenchResult> l = new ArrayList<>(runs());
        Collections.reverse(l);
        return l.subList(0, Math.min(n, l.size()));
    }

    public synchronized void add(BenchResult r) {
        List<BenchResult> l = new ArrayList<>(runs());
        l.add(r);
        write("benchmark", l);
    }

    public synchronized void add(StressTest.Result r) {
        List<StressTest.Result> l = new ArrayList<>(stress());
        l.add(r);
        write("stress", l);
    }

    public synchronized List<GpuRamp.Result> gpu() {
        return read("gpu", GpuRamp.Result[].class);
    }

    public synchronized void add(GpuRamp.Result r) {
        List<GpuRamp.Result> l = new ArrayList<>(gpu());
        l.add(r);
        write("gpu", l);
    }

    public synchronized List<ScalingTest.Result> scaling() {
        return read("cpu-scaling", ScalingTest.Result[].class);
    }

    public synchronized void add(ScalingTest.Result r) {
        List<ScalingTest.Result> l = new ArrayList<>(scaling());
        l.add(r);
        write("cpu-scaling", l);
    }

    /** Reads one list of the shared history file. A damaged list counts as empty. */
    private <T> List<T> read(String key, Class<T[]> type) {
        JsonObject root = root();
        if (!root.has(key)) return List.of();
        try {
            return List.copyOf(Arrays.asList(GSON.fromJson(root.get(key), type)));
        } catch (RuntimeException e) {
            AppLog.warn("Benchmark history unreadable: " + e.getMessage());
            return List.of();
        }
    }

    /**
     * Replaces one list and keeps the others: all tools share this file. A temporary file protects it from
     * a power cut.
     */
    private <T> void write(String key, List<T> list) {
        while (list.size() > MAX) list.remove(0);
        JsonObject root = root();
        root.add(key, GSON.toJsonTree(list));
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            AppLog.error("Cannot save benchmark history", e);
        }
    }

    /** The whole history file as JSON, empty when there is none or it cannot be read. */
    private JsonObject root() {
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
