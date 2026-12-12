package com.winx.tools.clipboard.logic;

import java.util.List;

/**
 * One thing that was copied.
 *
 * @param text   for texts, links and code; null otherwise
 * @param files  paths of copied files; null otherwise
 * @param hash   tells the same content copied again
 * @param width  of a picture
 */
public record Clip(long id, long time, ClipKind kind, String text, List<String> files, String hash, int width, int height, boolean pinned) {

    Clip at(long newTime) {
        return new Clip(id, newTime, kind, text, files, hash, width, height, pinned);
    }

    Clip pinned(boolean on) {
        return new Clip(id, time, kind, text, files, hash, width, height, on);
    }

    public boolean matches(String lowerCaseQuery) {
        if (lowerCaseQuery.isEmpty()) return true;
        if (text != null) return text.toLowerCase(java.util.Locale.ROOT).contains(lowerCaseQuery);
        return files != null && files.stream().anyMatch(f -> f.toLowerCase(java.util.Locale.ROOT).contains(lowerCaseQuery));
    }
}
