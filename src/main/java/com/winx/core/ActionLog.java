package com.winx.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Human-readable, append-only journal of everything WINX changed on the computer
 * ({@code actions.log}). One line per action.
 */
public final class ActionLog {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Path file;
    private final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    public ActionLog(Path file) {
        this.file = file;
    }

    /**
     * Appends one entry, e.g. {@code append("sorter", "Перемещено 37 файлов (1.8 GB)")}.
     * Never throws: a failed write is reported to the technical log.
     */
    public synchronized void append(String toolId, String message) {
        String line = LocalDateTime.now().format(TIME) + "  " + String.format("%-10s", toolId.toUpperCase()) + "  " + message;
        try {
            Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            AppLog.error("Cannot write action log", e);
        }
        listeners.forEach(l -> l.accept(line));
    }

    /** The last {@code max} lines, oldest first. Empty if the journal does not exist yet. */
    public synchronized List<String> readLast(int max) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            List<String> all = Files.readAllLines(file, StandardCharsets.UTF_8);
            return new ArrayList<>(all.subList(Math.max(0, all.size() - max), all.size()));
        } catch (IOException e) {
            AppLog.error("Cannot read action log", e);
            return List.of();
        }
    }

    public void addListener(Consumer<String> listener) {
        listeners.add(listener);
    }

    public Path file() {
        return file;
    }
}
