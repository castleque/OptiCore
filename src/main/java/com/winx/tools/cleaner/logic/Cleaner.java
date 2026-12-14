package com.winx.tools.cleaner.logic;

import com.winx.core.AppLog;
import com.winx.core.CancellationToken;
import com.winx.core.Format;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;
import com.winx.core.RecycleBinApi;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CancellationException;

import static com.winx.core.L.tr;

/**
 * Scans junk categories (counting only, nothing is deleted: SRS FR-C02) and cleans the
 * chosen ones. Walks folders without following links or junctions, keeps fresh files
 * where that matters, skips files in use, and asks {@link PathGuard} before every delete.
 */
public final class Cleaner {

    /** How many of the biggest files each category remembers for the "show files" list. */
    public static final int BIGGEST = 100;

    /** The Recycle Bin, replaceable in tests. */
    public interface RecycleBin {
        RecycleBinApi.Info query();

        boolean empty();

        RecycleBin WINDOWS = new RecycleBin() {
            @Override public RecycleBinApi.Info query() { return RecycleBinApi.query(); }
            @Override public boolean empty() { return RecycleBinApi.empty(); }
        };
    }

    /** Windows services, replaceable in tests. */
    public interface Services {
        boolean isRunning(String name);

        boolean stop(String name);

        boolean start(String name);

        Services WINDOWS = new Services() {
            @Override public boolean isRunning(String name) { return com.winx.core.WindowsServices.isRunning(name); }
            @Override public boolean stop(String name) { return com.winx.core.WindowsServices.stop(name); }
            @Override public boolean start(String name) { return com.winx.core.WindowsServices.start(name); }
        };
    }

    /** Readable names for the log. */
    private static final Map<String, String> SERVICE_NAMES = Map.of(
            "wuauserv", tr("Центр обновления Windows"),
            "bits", tr("Фоновая передача (BITS)"),
            "dosvc", tr("Оптимизация доставки"));

    public record FileEntry(Path path, long size) {}

    /**
     * What a scan found in one category.
     *
     * @param blocked    needs administrator rights that this run does not have
     * @param keptRecent files left alone because they are younger than the minimum age
     * @param appRunning the program it belongs to is open right now
     */
    public record CategoryScan(CleanCategory category, List<Path> roots, boolean blocked, long files, long bytes,
                               long keptRecent, List<FileEntry> biggest, boolean appRunning, CleanCategory.Install install) {

        public CategoryScan(CleanCategory category, List<Path> roots, boolean blocked, long files, long bytes,
                            long keptRecent, List<FileEntry> biggest, boolean appRunning) {
            this(category, roots, blocked, files, bytes, keptRecent, biggest, appRunning, CleanCategory.Install.UNKNOWN);
        }

        /**
         * Worth showing: its folders exist, or it is the Recycle Bin, or it is a system
         * category that cannot even be looked at without administrator rights.
         */
        public boolean present() {
            return !roots.isEmpty() || category.kind() == CleanCategory.Kind.RECYCLE_BIN
                    || blocked && !com.winx.core.Os.LINUX && category.group() == CleanCategory.Group.SYSTEM;
        }
    }

    /** @param cancelled stopped by the user: the numbers are what was deleted before that */
    public record CleanResult(long freedBytes, long deletedFiles, long skippedFiles, long refused,
                              Map<String, Long> freedByCategory, Duration took, boolean cancelled) {}

    private final Map<String, String> env;
    private final boolean admin;
    private final Set<String> running;
    private final Duration minAge;
    private final Clock clock;
    private final RecycleBin bin;
    private final Services services;
    /** Replaceable in tests. */
    SystemJunk systemJunk = new SystemJunk();

    /**
     * @param env     environment variables (case-insensitive, see {@link Roots#environment})
     * @param running lower-case names of running programs
     * @param minAge  "fresh" files younger than this are kept in aged categories and for running apps
     */
    public Cleaner(Map<String, String> env, boolean admin, Set<String> running, Duration minAge, Clock clock, RecycleBin bin) {
        this(env, admin, running, minAge, clock, bin, Services.WINDOWS);
    }

    public Cleaner(Map<String, String> env, boolean admin, Set<String> running, Duration minAge, Clock clock,
                   RecycleBin bin, Services services) {
        this.services = services;
        this.env = env;
        this.admin = admin;
        this.running = running;
        this.minAge = minAge;
        this.clock = clock;
        this.bin = bin;
    }

    // ================================================================== scan

    public List<CategoryScan> scan(List<CleanCategory> categories, ProgressListener l, CancellationToken t) {
        List<CategoryScan> out = new ArrayList<>();
        for (int i = 0; i < categories.size(); i++) {
            t.throwIfCancelled();
            CleanCategory c = categories.get(i);
            l.progress((double) i / categories.size(), c.title());
            out.add(scanOne(c, t));
        }
        l.progress(1, "");
        return out;
    }

    private CategoryScan scanOne(CleanCategory c, CancellationToken t) {
        boolean appRunning = c.processes().stream().anyMatch(running::contains);
        if (c.kind() == CleanCategory.Kind.RECYCLE_BIN) {
            RecycleBinApi.Info info = bin.query();
            long items = info == null ? 0 : info.items();
            long bytes = info == null ? 0 : info.bytes();
            return new CategoryScan(c, List.of(), false, items, bytes, 0, List.of(), false);
        }
        List<Path> roots = roots(c);
        boolean blocked = c.admin() && !admin;
        // on Linux these folders can be looked at without rights, so the size is known
        if (blocked && !com.winx.core.Os.LINUX) {
            return new CategoryScan(c, roots, true, 0, 0, 0, List.of(), appRunning, install(c));
        }
        if (c.kind().byCommand()) {
            List<FileEntry> found = roots.isEmpty() ? List.of() : systemJunk.find(c.kind());
            return new CategoryScan(c, roots, blocked, found.size(), bytes(found), 0, found.stream()
                    .sorted(Comparator.comparingLong(FileEntry::size).reversed()).limit(BIGGEST).toList(), false, install(c));
        }
        long[] count = new long[3]; // files, bytes, kept
        PriorityQueue<FileEntry> top = new PriorityQueue<>(Comparator.comparingLong(FileEntry::size));
        Instant cutoff = cutoff(c, appRunning);
        for (Path root : roots) {
            walk(root, c, cutoff, t, new Visitor() {
                @Override public void file(Path p, BasicFileAttributes a) {
                    count[0]++;
                    count[1] += a.size();
                    top.add(new FileEntry(p, a.size()));
                    if (top.size() > BIGGEST) top.poll();
                }

                @Override public void kept(Path p) {
                    count[2]++;
                }
            });
        }
        List<FileEntry> biggest = new ArrayList<>(top);
        biggest.sort(Comparator.comparingLong(FileEntry::size).reversed());
        return new CategoryScan(c, roots, blocked, count[0], count[1], count[2], List.copyOf(biggest), appRunning, install(c));
    }

    // ================================================================== clean

    public CleanResult clean(List<CategoryScan> chosen, ProgressListener l, CancellationToken t) {
        Instant start = clock.instant();
        long[] total = new long[4]; // freed, deleted, skipped, refused
        Map<String, Long> byCategory = new LinkedHashMap<>();
        boolean cancelled = false;

        for (int i = 0; i < chosen.size(); i++) {
            if (cancelled || t.isCancelled()) {
                cancelled = true;
                l.log(Level.WARN, tr("Остановлено. Уже удалённое не вернуть, остальное не тронуто."));
                break;
            }
            CategoryScan s = chosen.get(i);
            CleanCategory c = s.category();
            l.progress((double) i / chosen.size(), c.title());
            if (s.blocked()) {
                l.log(Level.SKIP, tr("{0} — нужны права администратора", c.title()));
                continue;
            }
            long freedBefore = total[0];
            if (c.kind() == CleanCategory.Kind.RECYCLE_BIN) {
                RecycleBinApi.Info before = bin.query();
                if (bin.empty()) {
                    long bytes = before == null ? 0 : before.bytes();
                    total[0] += bytes;
                    total[1] += before == null ? 0 : before.items();
                    l.log(Level.OK, tr("Корзина очищена · {0}", Format.bytes(bytes)));
                } else {
                    total[2]++;
                    l.log(Level.ERROR, tr("Корзину очистить не удалось"));
                }
            } else if (c.kind().byCommand()) {
                List<FileEntry> before = systemJunk.find(c.kind());
                try {
                    systemJunk.remove(c.kind(), t);
                } catch (CancellationException e) {
                    cancelled = true;
                }
                List<FileEntry> after = systemJunk.find(c.kind());
                total[0] += Math.max(0, bytes(before) - bytes(after));
                total[1] += Math.max(0, before.size() - after.size());
                total[2] += after.size();
            } else {
                List<String> stopped = stopServices(c, l);
                try {
                    cleanCategory(c, s.appRunning(), l, t, total);
                } catch (CancellationException e) {
                    cancelled = true; // what is already deleted still counts
                } finally {
                    startServices(stopped, l);
                }
            }
            long freed = total[0] - freedBefore;
            byCategory.put(c.id(), freed);
            l.log(Level.INFO, tr("{0} · освобождено {1}", c.title(), Format.bytes(freed)));
        }
        l.progress(1, "");
        return new CleanResult(total[0], total[1], total[2], total[3], byCategory, Duration.between(start, clock.instant()), cancelled);
    }

    private static long bytes(List<FileEntry> files) {
        return files.stream().mapToLong(FileEntry::size).sum();
    }

    private void cleanCategory(CleanCategory c, boolean appRunning, ProgressListener l, CancellationToken t, long[] total) {
        Instant cutoff = cutoff(c, appRunning);
        for (Path root : roots(c)) {
            PathGuard guard;
            try {
                guard = new PathGuard(root);
            } catch (IOException e) {
                continue;
            }
            walk(root, c, cutoff, t, new Visitor() {
                @Override public void file(Path p, BasicFileAttributes a) {
                    if (!guard.isAllowed(p)) {
                        total[3]++;
                        AppLog.warn("Cleaner refused (outside " + root + "): " + p);
                        return;
                    }
                    if (delete(p)) {
                        total[0] += a.size();
                        total[1]++;
                    } else {
                        total[2]++;
                    }
                }

                @Override public void leaving(Path dir, BasicFileAttributes a) {
                    // empty sub-folders go too (never the root itself), unless just made
                    if (dir.equals(root) || a.lastModifiedTime().toInstant().isAfter(cutoff)) return;
                    try (var entries = Files.list(dir)) {
                        if (entries.findAny().isPresent() || !guard.isAllowed(dir)) return;
                    } catch (IOException | RuntimeException e) {
                        return;
                    }
                    try {
                        Files.delete(dir);
                    } catch (IOException ignored) {
                        // in use: leave it
                    }
                }
            });
        }
    }

    /** Stops the running services that lock this category's files; returns the ones to start again. */
    private List<String> stopServices(CleanCategory c, ProgressListener l) {
        List<String> stopped = new ArrayList<>();
        for (String name : c.services()) {
            if (!services.isRunning(name)) continue;
            if (services.stop(name)) {
                stopped.add(name);
                l.log(Level.INFO, tr("Служба «{0}» остановлена на время очистки", serviceName(name)));
            } else {
                if (!services.isRunning(name)) stopped.add(name); // stopped later than we waited: start it again all the same
                l.log(Level.WARN, tr("Службу «{0}» остановить не удалось — занятые файлы пропущу", serviceName(name)));
            }
        }
        return stopped;
    }

    private void startServices(List<String> stopped, ProgressListener l) {
        for (String name : stopped) {
            if (services.start(name)) {
                l.log(Level.OK, tr("Служба «{0}» снова запущена", serviceName(name)));
            } else {
                l.log(Level.ERROR, tr("Службу «{0}» запустить не удалось — Windows запустит её сама при следующей проверке обновлений", serviceName(name)));
            }
        }
    }

    private static String serviceName(String name) {
        return SERVICE_NAMES.getOrDefault(name, name);
    }

    /** Deletes one file; a read-only flag is cleared first. False if it is busy or protected. */
    private static boolean delete(Path p) {
        try {
            Files.delete(p);
            return true;
        } catch (NoSuchFileException e) {
            return false;
        } catch (AccessDeniedException e) {
            try {
                if (Boolean.TRUE.equals(Files.getAttribute(p, "dos:readonly"))) {
                    Files.setAttribute(p, "dos:readonly", false);
                    Files.delete(p);
                    return true;
                }
            } catch (IOException | RuntimeException ignored) {
                // still protected
            }
            return false;
        } catch (FileSystemException e) {
            return false; // open in another program
        } catch (IOException e) {
            return false;
        }
    }

    // ================================================================== walking

    private interface Visitor {
        /** A file that may be deleted. */
        void file(Path p, BasicFileAttributes a);

        /** A file kept because it is fresh. */
        default void kept(Path p) {}

        /** After a folder's contents were visited. */
        default void leaving(Path dir, BasicFileAttributes a) {}
    }

    /** Is the category's program on this computer, by its install folders. */
    public CleanCategory.Install install(CleanCategory c) {
        if (c.installedAt() == null || c.installedAt().isEmpty()) return CleanCategory.Install.UNKNOWN;
        for (String pattern : c.installedAt()) {
            if (!Roots.expand(pattern, env).isEmpty()) return CleanCategory.Install.INSTALLED;
        }
        return CleanCategory.Install.NOT_INSTALLED;
    }

    /** Existing roots of a category; a root inside another root of the same category is dropped. */
    List<Path> roots(CleanCategory c) {
        List<Path> all = new ArrayList<>();
        for (String pattern : c.roots()) all.addAll(Roots.expand(pattern, env));
        List<Path> out = new ArrayList<>();
        for (Path p : all) {
            Path n = p.toAbsolutePath().normalize();
            if (all.stream().map(q -> q.toAbsolutePath().normalize()).noneMatch(q -> !q.equals(n) && n.startsWith(q))
                    && !out.contains(n)) {
                out.add(n);
            }
        }
        return out;
    }

    private Instant cutoff(CleanCategory c, boolean appRunning) {
        // Instant.MAX: nothing counts as fresh
        return c.aged() || appRunning ? clock.instant().minus(minAge) : Instant.MAX;
    }

    private static void walk(Path root, CleanCategory c, Instant cutoff, CancellationToken t, Visitor v) {
        PathMatcher match = c.fileGlob() == null ? null : FileSystems.getDefault().getPathMatcher("glob:" + c.fileGlob());
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
                    t.throwIfCancelled();
                    // Java walks into junctions (they look like folders): never leave the root
                    if (!dir.equals(root) && (a.isOther() || a.isSymbolicLink())) return FileVisitResult.SKIP_SUBTREE;
                    // a file glob (thumbnail cache) applies to the root folder only
                    return match != null && !dir.equals(root) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path p, BasicFileAttributes a) {
                    t.throwIfCancelled(); // a folder may hold thousands of files
                    if (!a.isRegularFile() || a.isSymbolicLink() || a.isOther()) return FileVisitResult.CONTINUE;
                    if (match != null && !match.matches(p.getFileName())) return FileVisitResult.CONTINUE;
                    if (cutoff != Instant.MAX && a.lastModifiedTime().toInstant().isAfter(cutoff)) {
                        v.kept(p);
                    } else {
                        v.file(p, a);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path p, IOException e) {
                    return FileVisitResult.CONTINUE; // no access: skip
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                    if (e == null) {
                        try {
                            v.leaving(dir, Files.readAttributes(dir, BasicFileAttributes.class,
                                    java.nio.file.LinkOption.NOFOLLOW_LINKS));
                        } catch (IOException ignored) {
                            // gone or no access
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            AppLog.warn("Cannot walk " + root + ": " + e.getMessage());
        }
    }
}
