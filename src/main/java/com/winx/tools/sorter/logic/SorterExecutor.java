package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.Format;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static com.winx.core.L.tr;

/**
 * Moves the chosen files into their category folders and writes a journal so the
 * operation can be undone (SRS FR-S04, FR-S07…FR-S11). Never overwrites a file.
 */
public final class SorterExecutor {

    private static final DateTimeFormatter JOURNAL_NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    /** Outcome shown to the user and written to the action log. */
    public record Result(int moved, long movedBytes, int skipped, int errors, boolean cancelled,
                         Duration duration, Path journal) {}

    /** Sub-folders inside each category folder. */
    public enum Grouping {
        NONE, MONTH, SITE;

        /** Settings value → enum; unknown or null → NONE. */
        public static Grouping parse(String s) {
            try {
                return s == null ? NONE : valueOf(s);
            } catch (IllegalArgumentException e) {
                return NONE;
            }
        }
    }

    private final Path journalDir;
    private final Grouping grouping;
    private final Clock clock;

    public SorterExecutor(Path journalDir, Grouping grouping, Clock clock) {
        this.journalDir = journalDir;
        this.grouping = grouping;
        this.clock = clock;
    }

    public SorterExecutor(Path journalDir, boolean groupByMonth, Clock clock) {
        this(journalDir, groupByMonth ? Grouping.MONTH : Grouping.NONE, clock);
    }

    /** Folder a file goes to, relative to the sorted folder, e.g. {@code Изображения\2026-12}. */
    public static String targetName(SortPlan.Item item, Grouping grouping) {
        return switch (grouping) {
            case NONE -> item.category();
            case MONTH -> item.category() + "\\" + MONTH.format(item.modified().atZone(ZoneId.systemDefault()));
            case SITE -> item.category() + "\\" + (item.site() != null ? item.site() : DownloadSource.UNKNOWN);
        };
    }

    public Result execute(Path folder, List<SortPlan.Item> items, ProgressListener listener, CancellationToken token)
            throws IOException {
        Instant start = clock.instant();
        List<String> createdDirs = new ArrayList<>();
        List<SortJournal.Move> moves = new ArrayList<>();
        int skipped = 0;
        int errors = 0;
        long bytes = 0;
        boolean cancelled = false;
        if (items.isEmpty()) return new Result(0, 0, 0, 0, false, Duration.ZERO, null);
        Path journalFile = newJournalFile(start);
        // without the notes there would be no way back, so an error here stops before the first move
        MoveLog notes = new MoveLog(notesOf(journalFile), folder.toString(), start.toString());
        try (notes) {
            for (int i = 0; i < items.size(); i++) {
                if (token.isCancelled()) {
                    cancelled = true;
                    listener.log(Level.WARN, tr("Остановлено пользователем. Уже перемещённые файлы можно вернуть."));
                    break;
                }
                SortPlan.Item item = items.get(i);
                listener.progress((double) i / items.size(), item.fileName() + "  →  " + item.category());

                Path targetDir = targetDir(folder, item);
                try {
                    createDirectories(folder, targetDir, createdDirs, notes);
                    Path target = FileNames.freeTarget(targetDir, item.fileName());
                    notes.moving(item.source(), target);
                    Files.move(item.source(), target);
                    moves.add(new SortJournal.Move(item.source().toString(), target.toString()));
                    bytes += item.size();
                    String shown = folder.relativize(target).toString();
                    listener.log(Level.OK, item.fileName() + " → " + shown);
                } catch (NoSuchFileException e) {
                    skipped++;
                    listener.log(Level.SKIP, tr("{0} — файл исчез", item.fileName()));
                } catch (FileAlreadyExistsException e) {
                    // a file appeared with the same name between the check and the move
                    skipped++;
                    listener.log(Level.SKIP, tr("{0} — имя занято, файл не тронут", item.fileName()));
                } catch (FileSystemException e) {
                    // on Windows a file open in another program fails here
                    skipped++;
                    listener.log(Level.SKIP, tr("{0} — занят другой программой или нет доступа", item.fileName()));
                } catch (IOException e) {
                    errors++;
                    listener.log(Level.ERROR, item.fileName() + " — " + e.getMessage());
                }
            }

        }
        Path journal = null;
        if (!moves.isEmpty()) {
            new SortJournal(folder.toString(), start.toString(), createdDirs, moves, false).save(journalFile);
            journal = journalFile;
        }
        notes.delete();
        listener.progress(1, "");
        Duration took = Duration.between(start, clock.instant());
        listener.log(errors > 0 ? Level.WARN : Level.OK, String.format(tr("Перемещено %d (%s) · пропущено %d · ошибок %d"),
                moves.size(), Format.bytes(bytes), skipped, errors));
        return new Result(moves.size(), bytes, skipped, errors, cancelled, took, journal);
    }

    private Path targetDir(Path folder, SortPlan.Item item) {
        Path dir = folder;
        for (String part : targetName(item, grouping).split("[\\\\/]")) {
            if (!part.isBlank()) dir = dir.resolve(part);
        }
        return dir;
    }

    /** Creates {@code dir} under {@code root}, remembering every folder that did not exist. */
    private static void createDirectories(Path root, Path dir, List<String> created, MoveLog notes) throws IOException {
        Deque<Path> missing = new ArrayDeque<>();
        for (Path p = dir; p != null && !p.equals(root) && !Files.exists(p, LinkOption.NOFOLLOW_LINKS); p = p.getParent()) {
            missing.push(p);
        }
        for (Path p : missing) {
            notes.created(p);
            Files.createDirectory(p);
            created.add(p.toString());
        }
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(tr("«{0}» существует, но это не папка", root.relativize(dir)));
        }
    }

    /** A free name with the date for the journal. Two sortings within one second do not mix. */
    private Path newJournalFile(Instant start) throws IOException {
        Files.createDirectories(journalDir);
        String base = JOURNAL_NAME.format(start.atZone(ZoneId.systemDefault()));
        Path file = journalDir.resolve(base + SortJournal.SUFFIX);
        for (int n = 1; Files.exists(file) || Files.exists(notesOf(file)); n++) {
            file = journalDir.resolve(base + "-" + n + SortJournal.SUFFIX);
        }
        return file;
    }

    private static Path notesOf(Path journalFile) {
        String name = journalFile.getFileName().toString();
        return journalFile.resolveSibling(name.substring(0, name.length() - SortJournal.SUFFIX.length()) + MoveLog.SUFFIX);
    }
}
