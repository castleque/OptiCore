package com.winx.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Three languages: plurals, arguments, and no text of the code left without a translation. */
class LTest {

    @AfterEach
    void backToRussian() {
        L.use(new Settings());
    }

    @Test
    void argumentsAndMissingTexts() {
        assertEquals("a 5 b x", L.fill("a {0} b {1}", 5, "x"));
        assertEquals("{} {GUID} {0}", L.fill("{} {GUID} {0}"), "no arguments: nothing is touched");
        assertEquals("{GUID} 1", L.fill("{GUID} {0}", 1));
        L.use(L.EN);
        assertEquals("нет в словаре 1", L.tr("нет в словаре {0}", 1));
        assertEquals("Cleanup", L.tr("Очистка"));
        L.use("xx");
        assertEquals("Очистка", L.tr("Очистка"));
    }

    @Test
    void pluralsInThreeLanguages() {
        assertEquals("файла", L.plural(22, "файл", "файла", "файлов"));
        assertEquals("файлов", L.plural(12, "файл", "файла", "файлов"));
        L.use(L.EN);
        assertEquals("file", L.plural(1, "file", "files", "files"));
        assertEquals("files", L.plural(21, "file", "files", "files"));
        L.use(L.KY);
        assertEquals("файл", L.plural(21, "файл", "?", "?"));
    }

    @Test
    void foldersKeepTheLanguageOfTheFirstStart() {
        Settings s = new Settings();
        s.ui.language = L.EN;
        s.sorter.folderLanguage = L.RU;
        L.use(s);
        assertEquals("Archives", L.tr("Архивы"));
        assertEquals("Архивы", L.folder("Архивы"));
        s.sorter.folderLanguage = L.KY;
        L.use(s);
        assertEquals("Архивдер", L.folder("Архивы"));
    }

    /** Every text in the code has a translation, and the translation has the same {0} and %d. */
    @Test
    void dictionariesAreComplete() throws IOException {
        TreeSet<String> keys = new TreeSet<>();
        Pattern call = Pattern.compile("\\b(?:tr|folder)\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = call.matcher(Files.readString(p));
                while (m.find()) keys.add(m.group(1).translateEscapes());
            }
        }
        assertTrue(keys.size() > 1500);
        Map<String, String> en = L.load(L.EN);
        Map<String, String> ky = L.load(L.KY);
        List<String> wrong = new ArrayList<>();
        Pattern city = Pattern.compile(".+\\|[A-Z]{2}");
        for (String k : keys) {
            if (!en.containsKey(k)) wrong.add("en: " + k);
            else if (!marks(k).equals(marks(en.get(k)))) wrong.add("en marks: " + k);
            else if (en.get(k).matches("(?s).*[а-яА-ЯёЁ].*")) wrong.add("en still Russian: " + k);
            if (!ky.containsKey(k)) {
                if (!city.matcher(k).matches()) wrong.add("ky: " + k); // cities are called the same
            } else if (!marks(k).equals(marks(ky.get(k)))) wrong.add("ky marks: " + k);
        }
        assertEquals(List.of(), wrong);
    }

    private static List<String> marks(String s) {
        return Pattern.compile("\\{\\d+}|%\\d*[sd]|%\\.\\df|%%").matcher(s).results().map(r -> r.group()).sorted().toList();
    }
}
