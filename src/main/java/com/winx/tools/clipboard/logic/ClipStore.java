package com.winx.tools.clipboard.logic;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.sun.jna.platform.win32.Crypt32Util;
import com.winx.core.AppLog;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The history of copied things. On the disk everything is encrypted with a key that only this Windows
 * account can read. Every change is one line added to the file, so a long history costs nothing.
 */
public final class ClipStore {

    public static final int MAX_CLIPS = 5000;
    public static final int MAX_IMAGES = 300;
    /** Longer texts are not kept. */
    public static final int MAX_TEXT = 2_000_000;

    /** Locks the key of the history; replaced in tests. */
    interface Guard {
        byte[] lock(byte[] key);

        byte[] unlock(byte[] locked);

        Guard WINDOWS = new Guard() {
            /** DPAPI of Windows: only the same user on the same computer can open the key again. */
            @Override
            public byte[] lock(byte[] key) {
                return Crypt32Util.cryptProtectData(key);
            }

            @Override
            public byte[] unlock(byte[] locked) {
                return Crypt32Util.cryptUnprotectData(locked);
            }
        };
    }

    /** A line of the file: one of the two is set. */
    private static final class Line {
        Clip put;
        Long remove;
    }

    private static final Gson GSON = new Gson();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path dir;
    private final Path file;
    private final SecretKeySpec key;
    private final Map<Long, Clip> clips = new LinkedHashMap<>(); // the newest is the last
    private long lastId;

    public ClipStore(Path dir) throws IOException {
        this(dir, Guard.WINDOWS);
    }

    ClipStore(Path dir, Guard guard) throws IOException {
        this.dir = dir;
        this.file = dir.resolve("history.dat");
        Files.createDirectories(dir.resolve("images"));
        this.key = key(guard);
        load();
    }

    /** The key of the history, made at the first start. If it belongs to another user, the old history is wiped. */
    private SecretKeySpec key(Guard guard) throws IOException {
        Path f = dir.resolve("key.dat");
        if (Files.exists(f)) {
            try {
                return new SecretKeySpec(guard.unlock(Files.readAllBytes(f)), "AES");
            } catch (RuntimeException e) {
                AppLog.warn("The clipboard history belongs to another Windows account, starting a new one");
                wipe();
            }
        }
        byte[] k = new byte[32];
        RANDOM.nextBytes(k);
        Files.write(f, guard.lock(k));
        return new SecretKeySpec(k, "AES");
    }

    private void wipe() throws IOException {
        Files.deleteIfExists(file);
        try (var images = Files.list(dir.resolve("images"))) {
            for (Path p : images.toList()) Files.deleteIfExists(p);
        }
    }

    private void load() throws IOException {
        if (!Files.exists(file)) return;
        int lines = 0;
        int bad = 0;
        for (String l : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
            lines++;
            try {
                Line x = GSON.fromJson(new String(decrypt(Base64.getDecoder().decode(l)), StandardCharsets.UTF_8), Line.class);
                if (x.remove != null) {
                    clips.remove(x.remove);
                } else if (x.put != null && x.put.kind() != null) {
                    clips.remove(x.put.id());
                    clips.put(x.put.id(), x.put);
                    lastId = Math.max(lastId, x.put.id());
                }
            } catch (GeneralSecurityException | IllegalArgumentException | JsonParseException e) {
                bad++; // the computer was switched off while the line was written
            }
        }
        if (bad > 0) AppLog.warn("Clipboard history: " + bad + " lines unreadable");
        if (lines > clips.size() * 2 + 200 || bad > 0) rewrite();
    }

    /** Newest first. */
    public synchronized List<Clip> all() {
        List<Clip> out = new ArrayList<>(clips.values());
        java.util.Collections.reverse(out);
        return out;
    }

    public synchronized Clip addText(String text) {
        if (text.isBlank() || text.length() > MAX_TEXT) return null;
        return add(ClipKind.of(text), text, null, hash(text.getBytes(StandardCharsets.UTF_8)), null, 0, 0);
    }

    public synchronized Clip addFiles(List<String> files) {
        if (files.isEmpty()) return null;
        return add(ClipKind.FILES, null, List.copyOf(files), hash(String.join("\n", files).getBytes(StandardCharsets.UTF_8)), null, 0, 0);
    }

    public synchronized Clip addImage(byte[] png, int width, int height) {
        return add(ClipKind.IMAGE, null, null, hash(png), png, width, height);
    }

    private Clip add(ClipKind kind, String text, List<String> files, String hash, byte[] png, int w, int h) {
        long now = System.currentTimeMillis();
        for (Clip c : clips.values()) {
            if (c.kind() == kind && c.hash().equals(hash)) return put(c.at(now)); // copied again: to the top
        }
        long id = lastId = Math.max(lastId + 1, now);
        if (png != null) {
            try {
                Files.write(image(id), encrypt(png));
            } catch (IOException e) {
                AppLog.error("Picture from the clipboard is not saved", e);
                return null;
            }
        }
        Clip c = put(new Clip(id, now, kind, text, files, hash, w, h, false));
        trim(kind == ClipKind.IMAGE);
        return c;
    }

    private Clip put(Clip c) {
        clips.remove(c.id());
        clips.put(c.id(), c);
        Line l = new Line();
        l.put = c;
        append(l);
        return c;
    }

    private void trim(boolean images) {
        List<Clip> free = clips.values().stream().filter(c -> !c.pinned() && (!images || c.kind() == ClipKind.IMAGE)).toList(); // oldest first
        int extra = images ? free.size() - MAX_IMAGES : free.size() - MAX_CLIPS;
        for (int i = 0; i < extra; i++) remove(free.get(i).id());
    }

    /** Copied from the history again: goes to the top. */
    public synchronized void touch(long id) {
        if (clips.containsKey(id)) put(clips.get(id).at(System.currentTimeMillis()));
    }

    /** Pinned things are never deleted by themselves. */
    public synchronized void pin(long id, boolean on) {
        Clip c = clips.get(id);
        if (c == null) return;
        clips.put(id, c.pinned(on)); // keeps its place
        rewrite();
    }

    /** A removal is written as a new line at the end: the file is only rewritten when it has grown. */
    public synchronized void remove(long id) {
        if (clips.remove(id) == null) return;
        Line l = new Line();
        l.remove = id;
        append(l);
        try {
            Files.deleteIfExists(image(id));
        } catch (IOException e) {
            AppLog.warn("Picture of the history is not deleted: " + e.getMessage());
        }
    }

    /** Forgets everything that is not pinned and older than {@code days}; 0 days = everything not pinned. */
    public synchronized int forget(int days) {
        long before = days == 0 ? Long.MAX_VALUE : System.currentTimeMillis() - days * 86_400_000L;
        List<Clip> old = clips.values().stream().filter(c -> !c.pinned() && c.time() < before).toList();
        old.forEach(c -> remove(c.id()));
        if (!old.isEmpty()) rewrite(); // deleted texts do not stay in the file
        return old.size();
    }

    /** PNG of a picture; null when it is gone. */
    public byte[] picture(long id) {
        try {
            return decrypt(Files.readAllBytes(image(id)));
        } catch (IOException | GeneralSecurityException e) {
            AppLog.warn("Picture of the history is not readable: " + e.getMessage());
            return null;
        }
    }

    private Path image(long id) {
        return dir.resolve("images").resolve(id + ".dat");
    }

    private void append(Line l) {
        try {
            Files.writeString(file, line(l), StandardCharsets.US_ASCII, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            AppLog.error("Clipboard history is not saved", e);
        }
    }

    private String line(Line l) {
        return Base64.getEncoder().encodeToString(encrypt(GSON.toJson(l).getBytes(StandardCharsets.UTF_8))) + "\n";
    }

    /** Writes the history again without removed records. A temporary file keeps the old one safe until the end. */
    private void rewrite() {
        StringBuilder b = new StringBuilder();
        for (Clip c : clips.values()) {
            Line l = new Line();
            l.put = c;
            b.append(line(l));
        }
        try {
            Path tmp = dir.resolve("history.tmp");
            Files.writeString(tmp, b, StandardCharsets.US_ASCII);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            AppLog.error("Clipboard history is not saved", e);
        }
    }

    private static String hash(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** AES-GCM with a new random number for each record, which is stored in its first 12 bytes. */
    private byte[] encrypt(byte[] plain) {
        try {
            byte[] nonce = new byte[12];
            RANDOM.nextBytes(nonce);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            byte[] out = java.util.Arrays.copyOf(nonce, 12 + c.getOutputSize(plain.length));
            c.doFinal(plain, 0, plain.length, out, 12);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] decrypt(byte[] b) throws GeneralSecurityException {
        if (b.length < 28) throw new GeneralSecurityException("too short");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, b, 0, 12));
        return c.doFinal(b, 12, b.length - 12);
    }
}
