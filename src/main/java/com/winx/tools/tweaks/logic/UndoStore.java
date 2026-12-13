package com.winx.tools.tweaks.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.winx.core.AppLog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * What was there before OptiCore changed something that is not a registry switch: the power plan,
 * startup, scheduled tasks, Windows components. Key → original value, kept in changes-backup.json.
 * The first original stays until things are back the way they were.
 */
public final class UndoStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Path file;
    private final Map<String, String> saved = new LinkedHashMap<>();

    /** Reads the saved old values. An unreadable file is reported in the log and counts as empty. */
    public UndoStore(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            try {
                Map<String, String> m = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, String>>() {}.getType());
                if (m != null) saved.putAll(m);
            } catch (IOException | RuntimeException e) {
                AppLog.warn("changes-backup.json unreadable: " + e.getMessage());
            }
        }
    }

    /** Call before a change. Throws when it cannot be saved: then the change must not happen. */
    public synchronized void before(String key, String original) {
        if (saved.putIfAbsent(key, original) != null) return;
        try {
            save();
        } catch (UncheckedIOException e) {
            saved.remove(key);
            throw e;
        }
    }

    /** Call after a change with how things really are now: forgets the original when it is back. */
    public synchronized void after(String key, String current) {
        if (saved.containsKey(key) && saved.get(key).equals(current)) forget(key);
    }

    public synchronized void forget(String key) {
        if (saved.remove(key) == null) return;
        try {
            save();
        } catch (UncheckedIOException e) {
            AppLog.error("Cannot save changes-backup.json", e);
        }
    }

    /** The original value, or null when OptiCore did not change it. */
    public synchronized String original(String key) {
        return saved.get(key);
    }

    /** Everything whose key starts with the prefix; the key without the prefix → original. */
    public synchronized Map<String, String> all(String prefix) {
        Map<String, String> out = new LinkedHashMap<>();
        saved.forEach((k, v) -> {
            if (k.startsWith(prefix)) out.put(k.substring(prefix.length()), v);
        });
        return out;
    }

    /** Saves the old values or fails loudly: a change without a way back is not allowed. */
    private void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(saved), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(tr("Не удалось сохранить прежние значения"), e);
        }
    }
}
