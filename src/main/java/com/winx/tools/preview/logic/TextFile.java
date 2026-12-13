package com.winx.tools.preview.logic;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The beginning of a text file, in whatever encoding it is.
 *
 * @param cut the file is longer than what was read
 */
public record TextFile(List<String> lines, String charset, boolean cut) {

    static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_LINE = 4000;

    /** Reads the beginning of a file, guesses its encoding and cuts lines that are too long to draw. */
    public static TextFile read(Path p) throws IOException {
        byte[] b;
        try (InputStream in = Files.newInputStream(p)) {
            b = in.readNBytes(MAX_BYTES);
        }
        boolean cut = Files.size(p) > b.length;
        Charset c = charset(b, cut);
        String s = new String(b, c);
        if (s.startsWith("﻿")) s = s.substring(1);
        List<String> lines = new ArrayList<>();
        for (String l : s.split("\r\n|\r|\n", -1)) {
            lines.add((l.length() > MAX_LINE ? l.substring(0, MAX_LINE) + " …" : l).replace("\t", "    "));
        }
        return new TextFile(lines, c.displayName(), cut);
    }

    static Charset charset(byte[] b, boolean cut) {
        if (utf16(b)) return (b[0] & 255) == 0xFF ? StandardCharsets.UTF_16LE : StandardCharsets.UTF_16BE;
        int end = b.length;
        if (cut) while (end > 0 && b.length - end < 4 && (b[end - 1] & 0x80) != 0) end--; // a letter cut in half
        try {
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b, 0, end));
            return StandardCharsets.UTF_8;
        } catch (CharacterCodingException e) {
            return Charset.forName("windows-1251");
        }
    }

    private static boolean utf16(byte[] b) {
        return b.length >= 2 && ((b[0] & 255) == 0xFF && (b[1] & 255) == 0xFE || (b[0] & 255) == 0xFE && (b[1] & 255) == 0xFF);
    }

    /** Zero bytes: not a text, whatever it is called. */
    public static boolean looksBinary(Path p) throws IOException {
        byte[] b;
        try (InputStream in = Files.newInputStream(p)) {
            b = in.readNBytes(4096);
        }
        if (utf16(b)) return false;
        for (byte x : b) if (x == 0) return true;
        return false;
    }
}
