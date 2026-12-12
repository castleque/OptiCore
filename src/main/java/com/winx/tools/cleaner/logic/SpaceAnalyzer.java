package com.winx.tools.cleaner.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.stream.Stream;

import static com.winx.core.L.tr;

/**
 * "What takes up space": walks the user's profile (read only) and finds the biggest
 * folders (top level and inside AppData) and the biggest files. Links and junctions are
 * not followed, so nothing is counted twice and the walk never leaves the profile.
 */
public final class SpaceAnalyzer {

    public static final int TOP_FILES = 50;

    public record Item(Path path, long bytes) {}

    public record Result(Path root, List<Item> folders, List<Item> files, long totalBytes) {}

    private SpaceAnalyzer() {}

    public static Result analyze(Path root, ProgressListener l, CancellationToken t) throws IOException {
        Path appData = root.resolve("AppData");
        // folders to report: each top-level child, and each child of AppData\Local / Roaming / LocalLow
        List<Path> groups = new ArrayList<>();
        try (Stream<Path> s = Files.list(root)) {
            s.filter(Roots::isRealDir).filter(p -> !p.equals(appData)).forEach(groups::add);
        }
        for (String sub : List.of("Local", "Roaming", "LocalLow")) {
            Path d = appData.resolve(sub);
            if (!Roots.isRealDir(d)) continue;
            try (Stream<Path> s = Files.list(d)) {
                s.filter(Roots::isRealDir).forEach(groups::add);
            } catch (IOException ignored) {
                // no access
            }
        }
        Map<Path, long[]> sizes = new HashMap<>();
        for (Path g : groups) sizes.put(g, new long[1]);
        PriorityQueue<Item> top = new PriorityQueue<>(Comparator.comparingLong(Item::bytes));
        long[] total = new long[1];
        long[] seen = new long[1];

        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) {
                t.throwIfCancelled();
                if (!dir.equals(root) && (a.isOther() || a.isSymbolicLink())) return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path p, BasicFileAttributes a) {
                if (!a.isRegularFile()) return FileVisitResult.CONTINUE;
                long size = a.size();
                total[0] += size;
                for (Path g = p.getParent(); g != null && g.startsWith(root); g = g.getParent()) {
                    long[] s = sizes.get(g);
                    if (s != null) {
                        s[0] += size;
                        break;
                    }
                }
                top.add(new Item(p, size));
                if (top.size() > TOP_FILES) top.poll();
                if (++seen[0] % 5000 == 0) l.progress(-1, tr("{0} файлов", seen[0]));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path p, IOException e) {
                return FileVisitResult.CONTINUE;
            }
        });

        List<Item> folders = sizes.entrySet().stream()
                .filter(e -> e.getValue()[0] > 0)
                .map(e -> new Item(e.getKey(), e.getValue()[0]))
                .sorted(Comparator.comparingLong(Item::bytes).reversed())
                .limit(30)
                .toList();
        List<Item> files = new ArrayList<>(top);
        files.sort(Comparator.comparingLong(Item::bytes).reversed());
        return new Result(root, folders, List.copyOf(files), total[0]);
    }
}
