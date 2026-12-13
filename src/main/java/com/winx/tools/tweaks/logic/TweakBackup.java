package com.winx.tools.tweaks.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.winx.core.AppLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * What each tweak found before OptiCore changed it, so «Вернуть как было» puts back exactly that —
 * not some default. Kept in tweaks-backup.json in the data folder; one entry per tweak, written once,
 * when the tweak is first turned on, and removed when it is put back.
 */
public final class TweakBackup {

    /** @param type "dword", "sz", "bin" or "none" (the value was not there); @param keyExisted for ownKey */
    public record Saved(String hive, String key, String name, String type, String value, boolean keyExisted) {

        Object decoded() {
            return switch (type) {
                case "dword" -> Integer.parseInt(value);
                case "sz" -> value;
                case "bin" -> Base64.getDecoder().decode(value);
                default -> null;
            };
        }

        static Saved of(RegValue v, Object stored, boolean keyExisted) {
            String type = stored instanceof Integer ? "dword" : stored instanceof String ? "sz" : stored instanceof byte[] ? "bin" : "none";
            String text = stored instanceof byte[] b ? Base64.getEncoder().encodeToString(b) : stored == null ? null : stored.toString();
            return new Saved(v.hive().name(), v.key(), v.name(), type, text, keyExisted);
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final Map<String, List<Saved>> saved = new LinkedHashMap<>();

    /** Reads the saved old values. An unreadable file is reported in the log and counts as empty. */
    public TweakBackup(Path file) {
        this.file = file;
        if (file != null && Files.exists(file)) {
            try {
                Map<String, List<Saved>> m = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, List<Saved>>>() {}.getType());
                if (m != null) saved.putAll(m);
            } catch (IOException | RuntimeException e) {
                AppLog.warn("tweaks-backup.json unreadable: " + e.getMessage());
            }
        }
    }

    public synchronized boolean has(String tweakId) {
        return saved.containsKey(tweakId);
    }

    public synchronized List<Saved> get(String tweakId) {
        return saved.getOrDefault(tweakId, List.of());
    }

    /**
     * Remembers the original state; a second call for the same tweak keeps the first and only adds values
     * that the tweak did not touch in an earlier version of OptiCore.
     */
    public synchronized void remember(String tweakId, List<Saved> values) {
        List<Saved> before = saved.get(tweakId);
        List<Saved> all = new ArrayList<>(before == null ? List.of() : before);
        for (Saved v : values) {
            if (all.stream().noneMatch(s -> s.hive().equals(v.hive()) && s.key().equals(v.key()) && s.name().equals(v.name()))) all.add(v);
        }
        if (before != null && all.size() == before.size()) return;
        saved.put(tweakId, all);
        if (!save()) { // without the originals there would be no way back: do not change anything
            if (before == null) saved.remove(tweakId);
            else saved.put(tweakId, before);
            throw new IllegalStateException(tr("Не удалось сохранить прежние значения, поэтому ничего не изменено"));
        }
    }

    public synchronized void forget(String tweakId) {
        if (saved.remove(tweakId) != null) save();
    }

    /** Saves the old values. Returns false when it failed: then nothing may be changed. */
    private boolean save() {
        if (file == null) return true;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(saved), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            AppLog.error("Cannot save tweaks-backup.json", e);
            return false;
        }
    }
}
