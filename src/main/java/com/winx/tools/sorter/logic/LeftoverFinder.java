package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds files in the sorted folder that are probably not needed: exact duplicates
 * (same content, e.g. {@code report.pdf} and {@code report (1).pdf}) and old installers.
 * Looks into the category folders too (a few levels deep). Reads only; deleting is
 * up to the UI, which sends files to the Recycle Bin.
 */
public final class LeftoverFinder {

    /** Installers are usually not needed a month after installing. */
    public static final Duration INSTALLER_AGE = Duration.ofDays(30);
    public static final Set<String> INSTALLER_EXTENSIONS = com.winx.core.Os.pick(
            Set.of("exe", "msi", "msix", "appx", "msixbundle"), Set.of("deb", "rpm", "flatpakref", "run"));

    /** Downloads → category → month/site: three levels are enough. */
    private static final int MAX_DEPTH = 3;
    private static final int BUFFER = 64 * 1024;
    /** "name (1).ext", "name (12).ext", "name - Copy.ext", "name - копия.ext". */
    private static final Pattern COPY_SUFFIX = Pattern.compile("(?iu).*( \\(\\d+\\)| - (copy|копия)( \\(\\d+\\))?)(\\.[^.]*)?$");

    public record FileInfo(Path path, long size, Instant modified) {}

    /** Files with identical content; the first one is the one to keep. */
    public record DuplicateGroup(List<FileInfo> files) {
        public FileInfo keep() {
            return files.get(0);
        }

        public List<FileInfo> extra() {
            return files.subList(1, files.size());
        }

        public long extraBytes() {
            return extra().stream().mapToLong(FileInfo::size).sum();
        }
    }

    public record Result(List<DuplicateGroup> duplicates, List<FileInfo> oldInstallers) {
        public boolean isEmpty() {
            return duplicates.isEmpty() && oldInstallers.isEmpty();
        }

        /** The one copy that stays when its duplicates go: deleting it too would leave nothing. */
        public boolean lastCopy(FileInfo f) {
            return duplicates.stream().anyMatch(g -> g.keep().equals(f));
        }
    }

    private final Clock clock;

    public LeftoverFinder(Clock clock) {
        this.clock = clock;
    }

    public Result find(Path folder, ProgressListener listener, CancellationToken token) throws IOException {
        listener.progress(-1, "");
        List<FileInfo> files = listFiles(folder, token);

        Instant old = clock.instant().minus(INSTALLER_AGE);
        List<FileInfo> installers = files.stream()
                .filter(f -> INSTALLER_EXTENSIONS.contains(SorterRules.extension(f.path().getFileName().toString())))
                .filter(f -> f.modified().isBefore(old))
                .sorted(Comparator.comparing(FileInfo::modified))
                .toList();

        // only files that share a size can be equal: hash just those
        Map<Long, List<FileInfo>> bySize = new HashMap<>();
        for (FileInfo f : files) {
            if (f.size() > 0) bySize.computeIfAbsent(f.size(), k -> new ArrayList<>()).add(f);
        }
        List<FileInfo> candidates = bySize.values().stream().filter(l -> l.size() > 1).flatMap(List::stream).toList();
        long total = candidates.stream().mapToLong(FileInfo::size).sum();
        long done = 0;

        Map<String, List<FileInfo>> byHash = new LinkedHashMap<>();
        for (FileInfo f : candidates) {
            token.throwIfCancelled();
            listener.progress(total == 0 ? 1 : (double) done / total, f.path().getFileName().toString());
            String hash = hash(f.path(), token);
            done += f.size();
            if (hash != null) byHash.computeIfAbsent(f.size() + ":" + hash, k -> new ArrayList<>()).add(f);
        }

        List<DuplicateGroup> groups = new ArrayList<>();
        for (List<FileInfo> same : byHash.values()) {
            if (same.size() < 2) continue;
            List<FileInfo> ordered = new ArrayList<>(same);
            ordered.sort(KEEP_FIRST);
            groups.add(new DuplicateGroup(List.copyOf(ordered)));
        }
        groups.sort(Comparator.comparingLong(DuplicateGroup::extraBytes).reversed());
        listener.progress(1, "");
        return new Result(List.copyOf(groups), installers);
    }

    /** Keep the copy without "(1)" in the name; among equals, the oldest; then the shortest path. */
    static final Comparator<FileInfo> KEEP_FIRST = Comparator
            .comparing((FileInfo f) -> COPY_SUFFIX.matcher(f.path().getFileName().toString()).matches())
            .thenComparing(FileInfo::modified)
            .thenComparingInt(f -> f.path().toString().length())
            .thenComparing(f -> f.path().toString());

    private static List<FileInfo> listFiles(Path folder, CancellationToken token) throws IOException {
        List<FileInfo> out = new ArrayList<>();
        Files.walkFileTree(folder, Set.of(), MAX_DEPTH, new java.nio.file.SimpleFileVisitor<>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
                // Java walks into junctions (they look like folders); never leave the sorted folder
                return a.isOther() && !dir.equals(folder)
                        ? java.nio.file.FileVisitResult.SKIP_SUBTREE : java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path p, BasicFileAttributes basic) {
                token.throwIfCancelled();
                BasicFileAttributes a = attributes(p);
                if (a == null || !a.isRegularFile()) return java.nio.file.FileVisitResult.CONTINUE;
                if (a instanceof DosFileAttributes dos && (dos.isHidden() || dos.isSystem())) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
                String name = p.getFileName().toString();
                if (!SorterPlanner.PARTIAL_EXTENSIONS.contains(SorterRules.extension(name)) && !name.startsWith("~$")) {
                    out.add(new FileInfo(p, a.size(), a.lastModifiedTime().toInstant()));
                }
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFileFailed(Path p, IOException e) {
                return java.nio.file.FileVisitResult.CONTINUE; // no access: skip it
            }
        });
        return out;
    }

    /** Attributes without following links. Not every disk has the Windows ones, then the common ones are taken. */
    private static BasicFileAttributes attributes(Path p) {
        try {
            return Files.readAttributes(p, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (UnsupportedOperationException | IOException e) {
            try {
                return Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException ex) {
                return null;
            }
        }
    }

    /** SHA-256 of the content, or null if the file cannot be read (open in another program). */
    static String hash(Path p, CancellationToken token) {
        try (InputStream in = Files.newInputStream(p)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[BUFFER];
            for (int n; (n = in.read(buf)) > 0; ) {
                token.throwIfCancelled();
                md.update(buf, 0, n);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (IOException e) {
            return null;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
