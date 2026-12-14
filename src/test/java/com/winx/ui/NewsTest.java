package com.winx.ui;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** The list of changes: it can be read, is translated, and its version matches the build. */
class NewsTest {

    @Test
    void parsesEntriesAndSkipsComments() {
        List<News.Entry> e = News.parse(List.of("# comment", "", "## 3.4 | 11.12.2026 | Новое", "- первое", "  - второе",
                "## 10.12.2026 | Старое без версии", "- третье"));
        assertEquals(2, e.size());
        assertEquals("3.4", e.get(0).version());
        assertEquals("11.12.2026", e.get(0).date());
        assertEquals("Новое", e.get(0).title());
        assertEquals(List.of("первое", "второе"), e.get(0).items());
        assertEquals("", e.get(1).version());
        assertEquals("10.12.2026 | Старое без версии", e.get(1).key());
    }

    @Test
    void bundledChangelogIsReadable() {
        List<News.Entry> all = News.all();
        assertTrue(all.size() >= 6);
        all.forEach(e -> {
            assertTrue(e.version().matches("\\d+\\.\\d+"), "every entry has a version: " + e.key());
            assertTrue(e.date().matches("\\d\\d\\.\\d\\d\\.\\d{4}"), e.key());
            assertFalse(e.items().isEmpty(), e.key());
        });
    }

    @Test
    void everySystemSeesItsOwnNews() {
        List<News.Entry> e = News.parse(List.of("## 2.2 | 1.1.2027 | Две", "- Linux: новое", "- для всех", "- Windows: другое", "## 2.1 | 1.1.2027 | Одна", "- Linux: старое"));
        assertEquals(List.of("для всех", "Другое"), News.of(e, false).get(0).items());
        assertEquals(1, News.of(e, false).size());
        assertEquals(List.of("Новое", "для всех"), News.of(e, true).get(0).items());
        assertEquals(2, News.of(e, true).size());
    }

    /** Whether an update is offered depends on these marks, so it must not depend on the language. */
    @Test
    void theMarksOfSystemsAreTheSameInEveryLanguage() throws Exception {
        List<News.Entry> russian = News.parse(Files.readAllLines(Path.of("src/main/resources/com/winx/news.txt"))).stream()
                .takeWhile(e -> !e.version().equals("11.9")).toList();
        for (String lang : List.of("en", "ky")) {
            for (boolean linux : new boolean[]{true, false}) {
                assertEquals(counts(News.of(russian, linux)), counts(News.of(News.translate(russian, lang), linux)), lang);
            }
        }
    }

    private static List<String> counts(List<News.Entry> entries) {
        return entries.stream().map(e -> e.version() + ":" + e.items().size()).toList();
    }

    /** +0.1 for fixes and features, +1 (x.0) for a new tool: each newer entry is strictly higher. */
    @Test
    void versionsGoUpFromBottomToTop() {
        List<News.Entry> all = News.all();
        for (int i = 0; i + 1 < all.size(); i++) {
            int[] newer = parse(all.get(i).version());
            int[] older = parse(all.get(i + 1).version());
            boolean minorStep = newer[0] == older[0] && newer[1] == older[1] + 1;
            boolean majorStep = newer[0] == older[0] + 1 && newer[1] == 0;
            assertTrue(minorStep || majorStep, older[0] + "." + older[1] + " → " + newer[0] + "." + newer[1]
                    + ": expected +0.1 or the next whole number");
        }
        assertEquals("1.0", all.get(all.size() - 1).version());
    }

    /** The release notes are taken from news-en.txt, so the newest entry has to be there too. */
    @Test
    void newestEntryIsTranslated() throws Exception {
        List<News.Entry> russian = News.parse(Files.readAllLines(Path.of("src/main/resources/com/winx/news.txt")));
        for (String lang : List.of("en", "ky")) {
            List<News.Entry> own = News.translate(russian, lang);
            assertEquals(russian.size(), own.size());
            assertEquals(russian.get(0).version(), own.get(0).version());
            assertNotEquals(russian.get(0), own.get(0), lang + ": add the new version to news-" + lang + ".txt");
        }
        assertEquals(russian, News.translate(russian, "ru"));
    }

    @Test
    void pomVersionMatchesNewestEntry() throws Exception {
        String pom = Files.readString(Path.of("pom.xml"));
        Matcher m = Pattern.compile("<artifactId>winx</artifactId>\\s*<version>([^<]+)</version>").matcher(pom);
        assertTrue(m.find(), "project version in pom.xml");
        assertEquals(News.version(), m.group(1), "bump pom.xml together with news.txt");
        assertEquals("v" + News.version(), News.versionLabel());
    }

    private static int[] parse(String v) {
        String[] p = v.split("\\.");
        return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])};
    }
}
