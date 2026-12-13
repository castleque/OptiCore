package com.winx.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The language of the program. Texts are written in Russian in the code, and the Russian text is the key
 * of the dictionaries {@code lang/en.txt} and {@code lang/ky.txt}; what is missing there stays Russian.
 * Many texts are kept in constants, so the language is set once, before anything else is loaded.
 */
public final class L {

    public static final String RU = "ru";
    public static final String EN = "en";
    public static final String KY = "ky";
    /** In the order they are offered. */
    public static final List<String> ALL = List.of(KY, RU, EN);

    private static volatile String language = RU;
    private static volatile Map<String, String> dictionary = Map.of();
    private static volatile Map<String, String> folders = Map.of();

    private L() {}

    /** Own name of a language. */
    public static String name(String language) {
        return switch (language) {
            case KY -> "Кыргызча";
            case EN -> "English";
            default -> "Русский";
        };
    }

    public static String language() {
        return language;
    }

    /** The languages saved in the settings. Call before any class with texts is loaded. */
    public static void use(Settings s) {
        use(s.ui.language);
        folders = s.sorter.folderLanguage == null || RU.equals(s.sorter.folderLanguage) ? Map.of() : load(s.sorter.folderLanguage);
    }

    /**
     * Name of a folder OptiCore creates. It stays in the language of the first start: otherwise
     * changing the language would put a second set of folders next to the first.
     */
    public static String folder(String russian) {
        return folders.getOrDefault(russian, russian);
    }

    /** null or an unknown code means Russian. */
    public static void use(String code) {
        String lang = code != null && ALL.contains(code) ? code : RU;
        dictionary = RU.equals(lang) ? Map.of() : load(lang);
        language = lang;
    }

    /** The text in the chosen language, with {0}, {1}… replaced by the arguments. */
    public static String tr(String russian, Object... args) {
        return fill(forSystem(dictionary.getOrDefault(russian, russian)), args);
    }

    /** Texts are written for Windows; where nothing else differs, Linux only needs its own name in them. */
    private static String forSystem(String text) {
        if (!Os.LINUX) return text;
        return text.replace("Windows", "Linux").replace("WINDOWS", "LINUX").replace("Recycle Bin", "Trash").replace("recycle bin", "trash");
    }

    /** The form that goes with a number: 1 файл, 2 файла, 5 файлов; 1 file, 2 files. The forms are already translated. */
    public static String plural(long n, String one, String few, String many) {
        if (KY.equals(language)) return one; // no plural after a number
        if (EN.equals(language)) return n == 1 ? one : many;
        long m100 = n % 100;
        long m10 = n % 10;
        if (m100 >= 11 && m100 <= 14) return many;
        return m10 == 1 ? one : m10 >= 2 && m10 <= 4 ? few : many;
    }

    /** 1,5 in Russian and Kyrgyz, 1.5 in English. */
    public static char decimalPoint() {
        return EN.equals(language) ? '.' : ',';
    }

    /**
     * Puts the arguments in place of {0}, {1}… A missing argument becomes empty text; other braces stay as
     * they are.
     */
    static String fill(String template, Object... args) {
        if (args.length == 0) return template;
        StringBuilder sb = new StringBuilder(template.length() + 16 * args.length);
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            int end = c == '{' ? template.indexOf('}', i) : -1;
            if (end > i + 1 && end - i <= 3 && template.substring(i + 1, end).chars().allMatch(Character::isDigit)) {
                int n = Integer.parseInt(template.substring(i + 1, end));
                sb.append(n < args.length ? String.valueOf(args[n]) : "");
                i = end + 1;
            } else {
                sb.append(c);
                i++;
            }
        }
        return sb.toString();
    }

    static Map<String, String> load(String language) {
        try (InputStream in = L.class.getResourceAsStream("/com/winx/lang/" + language + ".txt")) {
            return in == null ? Map.of() : parse(new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList());
        } catch (IOException e) {
            AppLog.error("Dictionary " + language + " unreadable", e);
            return Map.of();
        }
    }

    /** Pairs of lines: "= Russian" and the translation under it; "\n" is a line break. */
    static Map<String, String> parse(List<String> lines) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (lines.get(i).startsWith("= ")) {
                m.put(unescape(lines.get(i).substring(2)), unescape(lines.get(i + 1).startsWith("  ") ? lines.get(i + 1).substring(2) : ""));
                i++;
            }
        }
        m.values().removeIf(String::isEmpty);
        return m;
    }

    private static String unescape(String s) {
        return s.replace("\\n", "\n");
    }
}
