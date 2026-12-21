package com.winx.tools.cleaner.logic;

import com.winx.core.Os;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a root pattern such as {@code %LOCALAPPDATA%\Google\Chrome\User Data\*\Cache} into
 * the folders that really exist. Links and junctions are never followed, so a pattern
 * cannot lead outside the place it names.
 */
public final class Roots {

    private static final Pattern VAR = Pattern.compile("%([^%\\\\]+)%");

    private Roots() {}

    /** Environment variables with case-insensitive names, as Windows has them. */
    public static Map<String, String> environment(Map<String, String> env) {
        Map<String, String> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        m.putAll(env);
        return m;
    }

    /** The variables of this computer. On Linux: HOME, CACHE (~/.cache), CONFIG (~/.config) and DATA (~/.local/share). */
    public static Map<String, String> current() {
        Map<String, String> m = environment(System.getenv());
        ownFolders(m);
        if (!Os.LINUX) return m;
        String home = System.getProperty("user.home");
        try {
            home = Path.of(home).toRealPath().toString(); // /home is a link on some systems, and links are not followed
        } catch (IOException e) {
            // keep it as it is
        }
        m.put("HOME", home);
        m.put("CACHE", folder(m.get("XDG_CACHE_HOME"), home + "/.cache"));
        m.put("CONFIG", folder(m.get("XDG_CONFIG_HOME"), home + "/.config"));
        m.put("DATA", folder(m.get("XDG_DATA_HOME"), home + "/.local/share"));
        return m;
    }

    /**
     * {@value #PROGRAM}: the folder of OptiCore, {@value #DATA}: its data folder. Left out while an update
     * is under way, so that its files are not taken for leftovers.
     */
    static void ownFolders(Map<String, String> m) {
        ownFolders(m, com.winx.update.Installer.working(), com.winx.update.Installer.programFolder(),
                com.winx.core.AppPaths.fromEnvironment().dataDir());
    }

    static void ownFolders(Map<String, String> m, boolean updating, Path program, Path data) {
        if (updating) return;
        if (program != null) m.put(PROGRAM, program.toString());
        m.put(DATA, data.toString());
    }

    public static final String PROGRAM = "OPTICORE_PROGRAM";
    public static final String DATA = "OPTICORE_DATA";

    private static String folder(String set, String usual) {
        return set != null && set.startsWith("/") ? set : usual;
    }

    /** Existing, real (non-link) folders for the pattern; empty if a variable is unknown. */
    public static List<Path> expand(String pattern, Map<String, String> env) {
        String text = substitute(pattern, env);
        if (text == null) return List.of();
        String[] parts = text.split("\\\\+");
        if (parts.length == 0 || parts[0].isEmpty() != text.startsWith("\\")) return List.of();

        List<Path> current = new ArrayList<>();
        if (parts[0].isEmpty() && !Os.LINUX) return List.of();
        Path start = Path.of(parts[0].isEmpty() ? "/" : parts[0] + "\\");
        if (!isRealDir(start)) return List.of();
        current.add(start);
        for (int i = 1; i < parts.length; i++) {
            String seg = parts[i];
            if (seg.isEmpty()) continue;
            List<Path> next = new ArrayList<>();
            for (Path dir : current) {
                if (seg.contains("*") || seg.contains("?")) {
                    try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, seg)) {
                        for (Path p : ds) if (isRealDir(p)) next.add(p);
                    } catch (IOException | RuntimeException ignored) {
                        // no access to list it: nothing there for us
                    }
                } else {
                    Path p = dir.resolve(seg);
                    if (isRealDir(p)) next.add(p);
                }
            }
            current = next;
            if (current.isEmpty()) break;
        }
        return current;
    }

    /** Replaces %VAR%; null if one of them is not set. */
    static String substitute(String pattern, Map<String, String> env) {
        Matcher m = VAR.matcher(pattern);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value = env.get(m.group(1));
            if (value == null || value.isBlank()) return null;
            m.appendReplacement(sb, Matcher.quoteReplacement(value.replaceAll("[\\\\/]+$", "")));
        }
        m.appendTail(sb);
        return sb.toString().replace('/', '\\');
    }

    /** A directory that is not a symbolic link and not a junction (Java reports junctions as "other"). */
    static boolean isRealDir(Path p) {
        try {
            BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return a.isDirectory() && !a.isSymbolicLink() && !a.isOther();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Lower-case names of running executables, e.g. "chrome.exe". */
    public static java.util.Set<String> runningPrograms() {
        java.util.Set<String> names = new java.util.HashSet<>();
        ProcessHandle.allProcesses().forEach(ph -> ph.info().command().ifPresent(cmd -> {
            int slash = Math.max(cmd.lastIndexOf('\\'), cmd.lastIndexOf('/'));
            names.add(cmd.substring(slash + 1).toLowerCase(Locale.ROOT));
        }));
        return names;
    }
}
