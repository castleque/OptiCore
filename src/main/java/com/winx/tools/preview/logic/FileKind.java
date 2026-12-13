package com.winx.tools.preview.logic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/** What a file is, by its extension: decides how it is shown. */
public enum FileKind {
    FOLDER, IMAGE, PDF, DOCX, XLSX, PPTX, MEDIA, ARCHIVE, HTML, TEXT, OTHER;

    private static final Set<String> IMAGES = Set.of("png", "jpg", "jpeg", "jpe", "jfif", "gif", "bmp", "ico", "webp", "heic", "heif", "avif",
            "tif", "tiff", "dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "jxr");
    private static final Set<String> MEDIA_FILES = Set.of("mp3", "wav", "flac", "m4a", "aac", "ogg", "oga", "opus", "wma", "aif", "aiff", "ac3",
            "mp4", "m4v", "mov", "mkv", "avi", "webm", "wmv", "3gp", "mpg", "mpeg", "m2ts", "flv");
    private static final Set<String> ARCHIVES = Set.of("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "cab", "iso", "jar", "apk", "cbz", "cbr");
    private static final Set<String> HTMLS = Set.of("html", "htm", "xhtml");
    private static final Set<String> TEXTS = Set.of("txt", "md", "log", "csv", "tsv", "ini", "cfg", "conf", "srt", "vtt", "reg", "properties",
            "gitignore", "env", "lrc", "nfo", "inf", "editorconfig", "lock", "m3u", "m3u8", "diff", "patch", "tex", "rst", "svg");

    /** The kind is decided by the extension. Archives and code are checked before the rare types. */
    public static FileKind of(Path p) {
        if (Files.isDirectory(p)) return FOLDER;
        String e = extension(p);
        if (IMAGES.contains(e)) return IMAGE;
        if (MEDIA_FILES.contains(e)) return MEDIA;
        if (ARCHIVES.contains(e)) return ARCHIVE;
        if (HTMLS.contains(e)) return HTML;
        if (TEXTS.contains(e) || Highlighter.language(e) != null) return TEXT;
        return switch (e) {
            case "pdf" -> PDF;
            case "docx", "docm", "dotx" -> DOCX;
            case "xlsx", "xlsm", "xltx" -> XLSX;
            case "pptx", "pptm", "ppsx" -> PPTX;
            default -> OTHER;
        };
    }

    /** "Dockerfile" → "dockerfile". */
    public static String extension(Path p) {
        String n = p.getFileName() == null ? "" : p.getFileName().toString();
        return n.substring(n.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }
}
