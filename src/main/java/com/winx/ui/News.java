package com.winx.ui;

import com.winx.core.AppLog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Changelog shown in the «Новости» block of the Overview. Read from {@code news.txt}
 * in the resources: "## version | date | title" starts an entry, "- " adds a line. Newest
 * first. The version of the newest entry is the version of the whole program.
 */
public final class News {

    /** @param version e.g. "3.3"; empty if the entry has none */
    public record Entry(String version, String date, String title, List<String> items) {
        /** Identifies the entry, to tell whether the user has seen it. */
        public String key() {
            return date + " | " + title;
        }
    }

    /** Version of the program: the newest entry's, e.g. "3.3". */
    public static String version() {
        return all().stream().map(Entry::version).filter(v -> !v.isEmpty()).findFirst().orElse("1.0");
    }

    /** "v3.3", as shown in the window. */
    public static String versionLabel() {
        return "v" + version();
    }

    private static final String RESOURCE = "/com/winx/news.txt";
    private static List<Entry> cache;

    private News() {}

    /** The list of changes in the current language, read once. */
    public static synchronized List<Entry> all() {
        if (cache == null) {
            try (InputStream in = News.class.getResourceAsStream(RESOURCE)) {
                cache = in == null ? List.of() : translate(read(in), com.winx.core.L.language());
            } catch (IOException e) {
                AppLog.warn("News unreadable: " + e.getMessage());
                cache = List.of();
            }
        }
        return cache;
    }

    private static List<Entry> read(InputStream in) {
        return parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
    }

    /** Entries of news-en.txt / news-ky.txt replace the Russian ones; versions before 7.6 exist only in Russian. */
    static List<Entry> translate(List<Entry> russian, String language) throws IOException {
        try (InputStream in = News.class.getResourceAsStream("/com/winx/lang/news-" + language + ".txt")) {
            if (in == null) return russian;
            java.util.Map<String, Entry> own = new java.util.HashMap<>();
            read(in).forEach(e -> own.put(e.version(), e));
            return russian.stream().map(e -> own.getOrDefault(e.version(), e)).toList();
        }
    }

    /** Only what concerns the system OptiCore runs on now. */
    public static List<Entry> here(List<Entry> entries) {
        return of(entries, com.winx.core.Os.LINUX);
    }

    /** Lines that begin with "Linux: " or "Windows: " are for that system alone; entries left without lines are dropped. */
    static List<Entry> of(List<Entry> entries, boolean linux) {
        String own = linux ? "Linux: " : "Windows: ";
        String other = linux ? "Windows: " : "Linux: ";
        return entries.stream().map(e -> new Entry(e.version(), e.date(), e.title(), e.items().stream().filter(i -> !i.startsWith(other)).map(i -> {
            if (!i.startsWith(own)) return i;
            String text = i.substring(own.length());
            return text.substring(0, 1).toUpperCase() + text.substring(1);
        }).toList())).filter(e -> !e.items().isEmpty()).toList();
    }

    public static List<Entry> parse(List<String> lines) {
        List<Entry> out = new ArrayList<>();
        String version = null;
        String date = null;
        String title = null;
        List<String> items = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.startsWith("## ")) {
                if (title != null) out.add(new Entry(version, date, title, List.copyOf(items)));
                String[] parts = line.substring(3).split("\\|", 3);
                for (int i = 0; i < parts.length; i++) parts[i] = parts[i].strip();
                // "version | date | title", or the older "date | title"
                version = parts.length == 3 ? parts[0] : "";
                date = parts.length == 3 ? parts[1] : parts.length == 2 ? parts[0] : "";
                title = parts[parts.length - 1];
                items = new ArrayList<>();
            } else if (line.startsWith("- ") && title != null) {
                items.add(line.substring(2).strip());
            }
        }
        if (title != null) out.add(new Entry(version, date, title, List.copyOf(items)));
        return List.copyOf(out);
    }
}
