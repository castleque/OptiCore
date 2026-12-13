package com.winx.tools.sorter.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static com.winx.core.L.folder;

/**
 * Which folder each file goes to (SRS 4.2): first the rules by name ("Счёт*" → Документы\\Счета),
 * then by extension, then «Другое» if enabled.
 */
public final class SorterRules {

    /** Folder for files that match no rule. */
    public static final String OTHER = folder("Другое");

    private List<String> categories;
    private final Map<String, String> extensionToCategory = new HashMap<>();
    private final boolean includeOther;
    private final List<CompiledNameRule> nameRules = new ArrayList<>();

    /**
     * A rule by file name.
     *
     * @param pattern name with wildcards: {@code *} any text, {@code ?} one character; case is ignored
     * @param folder  target folder, may contain one or more sub-folders: {@code Документы\\Счета}
     */
    public record NameRule(String pattern, String folder) {}

    private record CompiledNameRule(java.util.regex.Pattern regex, String folder) {}

    /** Adds the rules by name, such as "Invoice*". They are stronger than the rules by extension. */
    public SorterRules(Map<String, List<String>> rules, List<NameRule> byName, boolean includeOther) {
        this(rules, includeOther);
        if (byName == null) return;
        List<String> cats = new ArrayList<>(categories);
        for (NameRule r : byName) {
            String folder = cleanFolder(r.folder());
            if (folder == null || r.pattern() == null || r.pattern().isBlank()) continue;
            nameRules.add(new CompiledNameRule(glob(r.pattern().trim()), folder));
            if (!cats.contains(folder)) cats.add(cats.contains(OTHER) ? cats.size() - 1 : cats.size(), folder);
        }
        this.categories = Collections.unmodifiableList(cats);
    }

    /**
     * @param rules        category → extensions, in display order. Extensions are matched
     *                     case-insensitively; if one appears twice, the first category wins.
     * @param includeOther true: unknown files go to {@link #OTHER}; false: they are left alone
     */
    public SorterRules(Map<String, List<String>> rules, boolean includeOther) {
        this.includeOther = includeOther;
        List<String> cats = new ArrayList<>();
        rules.forEach((category, extensions) -> {
            cats.add(category);
            for (String ext : extensions) {
                extensionToCategory.putIfAbsent(normalize(ext), category);
            }
        });
        if (includeOther && !cats.contains(OTHER)) {
            cats.add(OTHER);
        }
        this.categories = Collections.unmodifiableList(cats);
    }

    /** The default rule set from the SRS. */
    public static LinkedHashMap<String, List<String>> defaults() {
        LinkedHashMap<String, List<String>> m = new LinkedHashMap<>();
        m.put(folder("Изображения"), List.of("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "ico", "heic", "tiff", "raw"));
        m.put(folder("Видео"), List.of("mp4", "mkv", "avi", "mov", "wmv", "webm", "flv", "m4v"));
        m.put(folder("Музыка"), List.of("mp3", "wav", "flac", "ogg", "m4a", "aac", "wma", "opus"));
        m.put(folder("Документы"), List.of("pdf", "doc", "docx", "txt", "rtf", "odt", "xls", "xlsx", "csv", "ppt", "pptx", "md", "epub"));
        m.put(folder("Архивы"), List.of("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso"));
        m.put(folder("Программы"), com.winx.core.Os.pick(List.of("exe", "msi", "msix", "appx", "bat", "cmd"),
                List.of("deb", "rpm", "appimage", "flatpakref", "flatpak", "snap", "run", "sh", "exe", "msi")));
        m.put(folder("Код"), List.of("java", "py", "js", "ts", "html", "css", "json", "xml", "c", "cpp", "cs", "sql", "jar"));
        m.put(folder("Торренты"), List.of("torrent"));
        return m;
    }

    /** Category for a file name, or empty if it should stay where it is. */
    public Optional<String> categoryFor(String fileName) {
        for (CompiledNameRule r : nameRules) {
            if (r.regex().matcher(fileName).matches()) return Optional.of(r.folder());
        }
        String category = extensionToCategory.get(extension(fileName));
        if (category != null) {
            return Optional.of(category);
        }
        return includeOther ? Optional.of(OTHER) : Optional.empty();
    }

    /** All category folder names in display order ({@link #OTHER} last when enabled). */
    public List<String> categories() {
        return categories;
    }

    /** Lower-case extension without the dot; {@code ""} for none. {@code ".gitignore"} has none. */
    public static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 && dot < fileName.length() - 1 ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    /** {@code "Счёт*.pdf"} → case-insensitive regex for the whole name. */
    static java.util.regex.Pattern glob(String pattern) {
        StringBuilder re = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            if (c == '*') re.append(".*");
            else if (c == '?') re.append('.');
            else re.append(java.util.regex.Pattern.quote(String.valueOf(c)));
        }
        return java.util.regex.Pattern.compile(re.toString(),
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
    }

    /**
     * {@code " Документы / Счета "} → {@code "Документы\\Счета"}; null if it is empty, absolute,
     * goes up ("..") or has characters Windows does not allow in names.
     */
    public static String cleanFolder(String folder) {
        if (folder == null) return null;
        List<String> parts = new ArrayList<>();
        for (String part : folder.trim().split("[\\\\/]+")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            if (p.equals(".") || p.equals("..") || p.matches(".*[<>:\"|?*\\x00-\\x1F].*") || p.endsWith(".")) return null;
            parts.add(p);
        }
        return parts.isEmpty() ? null : String.join("\\", parts);
    }

    /** {@code ".JPG " → "jpg"}. */
    public static String normalize(String ext) {
        String e = ext.trim().toLowerCase(Locale.ROOT);
        while (e.startsWith(".")) e = e.substring(1);
        return e;
    }
}
