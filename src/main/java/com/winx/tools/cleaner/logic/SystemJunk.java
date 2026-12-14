package com.winx.tools.cleaner.logic;

import com.winx.core.AppLog;
import com.winx.core.CancellationToken;
import com.winx.core.Os;
import com.winx.tools.cleaner.logic.CleanCategory.Kind;
import com.winx.tools.cleaner.logic.Cleaner.FileEntry;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Junk of Linux that must not be deleted as plain files: packages and parts of Flatpak that nothing needs, earlier
 * versions of Snap programs and the old part of the system log. Here it is only listed; the system's own commands remove it.
 */
class SystemJunk {

    /** This much of the newest log stays. */
    static final int KEEP_LOG_MB = 200;

    /** "firefox 128.0 4650 latest/stable mozilla** disabled": the last word tells that a newer version is in use. */
    private static final Pattern OLD_SNAP = Pattern.compile("([a-z0-9][a-z0-9-]*(?:_[a-z0-9]+)?)\\s+\\S+\\s+(x?\\d+)\\s.*\\s(?:\\S+,)?disabled(?:,\\S+)?\\s*");

    /** " 1.     org.gnome.Platform.Locale   45   r": a line of the table flatpak shows before it asks. */
    private static final Pattern FLATPAK = Pattern.compile("\\s*\\d+\\.\\s+(?:\\[.]\\s+)?([A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+)\\s+(\\S+)\\s+r\\b.*");
    /**
     * When one of these counts as unneeded, something is wrong with the marks of the packages (it happens after a package
     * of the whole desktop was removed), and the list is not to be trusted at all.
     */
    private static final Pattern NEEDED = Pattern.compile("(.*-desktop(-minimal|-environment|-core)?|gnome-shell|gnome-session|plasma-workspace|cinnamon|xfce4-(session|panel)|mate-panel"
            + "|gdm3|sddm|lightdm|network-manager|xserver-xorg|sudo|systemd|apt|bash|opticore|grub-.*|linux-(image-)?(generic|amd64|lowlatency).*)");

    private record Snap(String name, String revision) {}

    private final Path snaps;
    private final Path log;
    private final Function<String[], String> run;
    /** Changes may take long, and stopping a package manager halfway would break the system. */
    private final Function<String[], String> change;

    SystemJunk() {
        this(Path.of("/var/lib/snapd/snaps"), Path.of("/var/log/journal"), cmd -> Os.output(120, cmd), cmd -> Os.output(7200, cmd));
    }

    /** For tests: other folders and commands. */
    SystemJunk(Path snaps, Path log, Function<String[], String> run, Function<String[], String> change) {
        this.snaps = snaps;
        this.log = log;
        this.run = run;
        this.change = change;
    }

    /** What would be removed. */
    List<FileEntry> find(Kind kind) {
        return switch (kind) {
            case OLD_SNAPS -> oldSnaps().stream().map(this::file).toList();
            case SYSTEM_LOG -> oldLog();
            case UNUSED_PACKAGES -> packages();
            case UNUSED_FLATPAK -> flatpak();
            default -> List.of();
        };
    }

    void remove(Kind kind, CancellationToken t) {
        switch (kind) {
            case OLD_SNAPS -> {
                for (Snap s : oldSnaps()) {
                    t.throwIfCancelled();
                    change.apply(new String[]{"snap", "remove", s.name(), "--revision=" + s.revision()});
                }
            }
            case SYSTEM_LOG -> change.apply(new String[]{"journalctl", "--vacuum-size=" + KEEP_LOG_MB + "M"});
            case UNUSED_PACKAGES -> {
                if (packages().isEmpty()) return; // also when the list is not to be trusted
                change.apply(new String[]{"env", "DEBIAN_FRONTEND=noninteractive", "NEEDRESTART_SUSPEND=1",
                        "apt-get", "-y", "-o", "DPkg::Lock::Timeout=60", "autoremove"});
            }
            case UNUSED_FLATPAK -> change.apply(new String[]{"flatpak", "uninstall", "--unused", "-y", "--noninteractive"});
            default -> { }
        }
    }

    /** What apt itself would remove with "autoremove"; the kernel in use and the newest one are never among it. */
    private List<FileEntry> packages() {
        String plan = run.apply(new String[]{"apt-get", "-s", "autoremove"});
        if (plan == null) return List.of();
        List<String> names = new ArrayList<>();
        for (String line : plan.lines().toList()) {
            String[] w = line.split(" ");
            if (w[0].equals("Inst")) return List.of(); // the system has to be repaired first
            if (w.length > 1 && (w[0].equals("Remv") || w[0].equals("Purg"))) names.add(w[1].replaceFirst(":.*", ""));
        }
        String kernel = System.getProperty("os.version", "");
        for (String n : names) {
            if (!NEEDED.matcher(n).matches() && !(n.startsWith("linux-") && !kernel.isEmpty() && n.endsWith(kernel))) continue;
            AppLog.warn("Unneeded packages are left alone, the list has " + n);
            return List.of();
        }
        if (names.isEmpty()) return List.of();
        List<String> ask = new ArrayList<>(List.of("dpkg-query", "-W", "-f=${Package} ${Installed-Size}\\n"));
        ask.addAll(names);
        Map<String, Long> sizes = new HashMap<>();
        String text = run.apply(ask.toArray(String[]::new));
        for (String line : text == null ? List.<String>of() : text.lines().toList()) {
            String[] w = line.split(" ");
            if (w.length == 2 && w[1].matches("\\d{1,12}")) sizes.merge(w[0], Long.parseLong(w[1]) * 1024, Math::max);
        }
        return names.stream().distinct().map(n -> new FileEntry(Path.of(n), sizes.getOrDefault(n, 0L))).toList();
    }

    /** flatpak has no list of unused parts, but it shows one before its question; without an answer nothing is removed. */
    private List<FileEntry> flatpak() {
        String table = run.apply(new String[]{"flatpak", "uninstall", "--unused"});
        if (table == null) return List.of();
        List<String> unused = table.lines().map(FLATPAK::matcher).filter(Matcher::matches).map(m -> m.group(1) + " " + m.group(2)).distinct().toList();
        if (unused.isEmpty()) return List.of();
        Map<String, Long> sizes = new HashMap<>();
        String all = run.apply(new String[]{"flatpak", "list", "--all", "--columns=application,branch,size"});
        for (String line : all == null ? List.<String>of() : all.lines().toList()) {
            String[] w = line.split("\t");
            if (w.length == 3) sizes.merge(w[0].strip() + " " + w[1].strip(), bytes(w[2]), Math::max);
        }
        return unused.stream().map(u -> new FileEntry(Path.of(u), sizes.getOrDefault(u, 0L))).toList();
    }

    /** "1.2 GB" → 1200000000; 0 when it is written in another way. The space is a special one, and LC_ALL=C turns it into "?". */
    static long bytes(String size) {
        Matcher m = Pattern.compile("([\\d.]+)[^\\dA-Za-z]*(bytes?|[kMG]B)").matcher(size.strip().replace(',', '.'));
        if (!m.matches()) return 0;
        long unit = switch (m.group(2)) {
            case "kB" -> 1000;
            case "MB" -> 1_000_000;
            case "GB" -> 1_000_000_000;
            default -> 1;
        };
        try {
            return Math.round(Double.parseDouble(m.group(1)) * unit);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private List<Snap> oldSnaps() {
        String text = run.apply(new String[]{"snap", "list", "--all"});
        if (text == null) return List.of();
        return text.lines().map(OLD_SNAP::matcher).filter(Matcher::matches).map(m -> new Snap(m.group(1), m.group(2))).toList();
    }

    private FileEntry file(Snap s) {
        Path p = snaps.resolve(s.name() + "_" + s.revision() + ".snap");
        return new FileEntry(p, size(p));
    }

    /** Closed files of the log, oldest first, until the rest fits. The files being written ("system.journal") stay and do not count, as in journalctl. */
    private List<FileEntry> oldLog() {
        List<FileEntry> all = new ArrayList<>();
        try (Stream<Path> files = Files.walk(log, 2)) {
            files.filter(p -> p.getFileName().toString().matches(".+@.*\\.journal~?")).forEach(p -> all.add(new FileEntry(p, size(p))));
        } catch (IOException | UncheckedIOException e) {
            return List.of();
        }
        all.sort(Comparator.comparingLong(f -> f.path().toFile().lastModified()));
        long left = all.stream().mapToLong(FileEntry::size).sum();
        List<FileEntry> old = new ArrayList<>();
        for (FileEntry f : all) {
            if (left <= KEEP_LOG_MB * 1024L * 1024) break;
            old.add(f);
            left -= f.size();
        }
        return old;
    }

    private static long size(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }
}
