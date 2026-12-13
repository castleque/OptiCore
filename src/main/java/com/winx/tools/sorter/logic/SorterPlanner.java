package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.winx.core.L.tr;

/**
 * Builds a {@link SortPlan} for the top level of a folder. Reads only names, attributes
 * and the "downloaded from" mark; never changes anything (SRS FR-S02, FR-S05, FR-S06).
 */
public final class SorterPlanner {

    /** Extensions of downloads still in progress. */
    public static final Set<String> PARTIAL_EXTENSIONS =
            Set.of("crdownload", "part", "partial", "download", "tmp", "!ut", "opdownload");

    /** Default "still downloading?" window. */
    public static final Duration DEFAULT_MIN_AGE = Duration.ofSeconds(60);

    private final SorterRules rules;
    private final Duration minAge;
    private final Clock clock;

    public SorterPlanner(SorterRules rules, Duration minAge, Clock clock) {
        this.rules = rules;
        this.minAge = minAge;
        this.clock = clock;
    }

    public SortPlan scan(Path folder, ProgressListener listener, CancellationToken token) throws IOException {
        listener.progress(-1, "");
        Instant tooNew = clock.instant().minus(minAge);
        List<SortPlan.Item> items = new ArrayList<>();
        List<SortPlan.Skipped> skipped = new ArrayList<>();

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder)) {
            for (Path p : entries) {
                token.throwIfCancelled();
                BasicFileAttributes attrs = readAttributes(p);
                if (attrs == null || attrs.isDirectory()) {
                    continue; // sub-folders, including category folders, are never touched
                }
                String name = p.getFileName().toString();
                SortPlan.Reason reason = skipReason(name, attrs, tooNew);
                if (reason != null) {
                    skipped.add(new SortPlan.Skipped(p, reason));
                    continue;
                }
                Optional<String> category = rules.categoryFor(name);
                if (category.isEmpty()) {
                    skipped.add(new SortPlan.Skipped(p, SortPlan.Reason.NO_RULE));
                    continue;
                }
                items.add(new SortPlan.Item(p, name, attrs.size(), attrs.lastModifiedTime().toInstant(), category.get(),
                        DownloadSource.site(p)));
            }
        }

        List<String> order = rules.categories();
        items.sort(Comparator.<SortPlan.Item>comparingInt(i -> order.indexOf(i.category()))
                .thenComparing(i -> i.fileName().toLowerCase()));
        skipped.sort(Comparator.comparing(s -> s.path().getFileName().toString().toLowerCase()));

        listener.progress(1, "");
        listener.log(Level.INFO, tr("Найдено к сортировке: {0}, пропущено: {1}", items.size(), skipped.size()));
        return new SortPlan(folder, List.copyOf(items), List.copyOf(skipped));
    }

    /** Quick count for the Overview card: files that a scan would sort. */
    public int countSortable(Path folder) {
        try {
            return scan(folder, ProgressListener.NONE, new CancellationToken()).items().size();
        } catch (IOException e) {
            return -1;
        }
    }

    /** Why a file has to stay where it is, or null when it may be moved. */
    private SortPlan.Reason skipReason(String name, BasicFileAttributes attrs, Instant tooNew) {
        if (attrs.isSymbolicLink() || attrs.isOther()) {
            return SortPlan.Reason.LINK;
        }
        if (attrs instanceof DosFileAttributes dos && (dos.isHidden() || dos.isSystem())) {
            return SortPlan.Reason.HIDDEN;
        }
        if (com.winx.core.Os.LINUX && name.startsWith(".")) {
            return SortPlan.Reason.HIDDEN;
        }
        if (name.startsWith("~$")) {
            return SortPlan.Reason.OFFICE_LOCK;
        }
        if (PARTIAL_EXTENSIONS.contains(SorterRules.extension(name))) {
            return SortPlan.Reason.PARTIAL;
        }
        if (attrs.lastModifiedTime().toInstant().isAfter(tooNew)) {
            return SortPlan.Reason.TOO_RECENT;
        }
        return null;
    }

    /** DOS attributes on Windows (hidden/system flags), basic ones elsewhere; null if unreadable. */
    private static BasicFileAttributes readAttributes(Path p) {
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
}
