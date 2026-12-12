package com.winx.tools.clipboard.logic;

import java.util.regex.Pattern;

/** Tabs of the history: what was copied. */
public enum ClipKind {
    TEXT, LINK, CODE, IMAGE, FILES;

    private static final Pattern LINK_LINE = Pattern.compile("(?i)(https?://|www\\.|mailto:|tg://)\\S+|[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern CODE_LINE = Pattern.compile(
            "(?m)^\\s*(import |package |#include|using |from \\w+ import|def \\w+\\(|class \\w+|public |private |function\\b|const |let |var |return\\b|if ?\\(|for ?\\(|while ?\\(|"
                    + "SELECT\\b|INSERT INTO|UPDATE \\w+ SET|CREATE TABLE|<\\?xml|<!DOCTYPE|</?[a-z][\\w-]*( [^<>]*)?>|#!/|@\\w+|\\$\\w+ ?=|(git|npm|npx|pip|mvn|docker|sudo|cd|adb) \\S+)"
                    + "|[;{}]\\s*$|=>|\\w+\\([^()]*\\);|^\\s*\"[\\w-]+\"\\s*:");

    /** Link, code or ordinary text. Code has to look like it in a good part of its lines. */
    public static ClipKind of(String text) {
        String t = text.strip();
        if (LINK_LINE.matcher(t).matches()) return LINK;
        String[] lines = t.split("\n");
        int full = 0;
        int code = 0;
        for (int i = 0; i < Math.min(lines.length, 200); i++) {
            if (lines[i].isBlank()) continue;
            full++;
            if (CODE_LINE.matcher(lines[i]).find()) code++;
        }
        return code > 0 && code * 5 >= full * 2 ? CODE : TEXT;
    }
}
