package com.winx.tools.sorter.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.winx.core.SettingsStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Record of one sort operation ({@code actions/<time>-sort.json}), enough to undo it
 * (SRS FR-S09, FR-S10).
 *
 * @param createdDirs folders this operation created, parents before children
 * @param moves       every file moved, in order
 * @param undone      set once the operation has been undone
 * @param auto        made by the scheduled automatic sort
 */
public record SortJournal(String folder, String createdAt, List<String> createdDirs, List<Move> moves, boolean undone,
                          boolean auto) {

    public SortJournal(String folder, String createdAt, List<String> createdDirs, List<Move> moves, boolean undone) {
        this(folder, createdAt, createdDirs, moves, undone, false);
    }

    /** A journal file together with its contents. */
    public record Entry(Path file, SortJournal journal) {}

    public record Move(String from, String to) {}

    static final String SUFFIX = "-sort.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public Instant createdAtInstant() {
        return Instant.parse(createdAt);
    }

    public SortJournal markUndone() {
        return new SortJournal(folder, createdAt, createdDirs, moves, true, auto);
    }

    /** The same sorting with only these moves left to undo. */
    SortJournal withMoves(List<Move> left) {
        return new SortJournal(folder, createdAt, createdDirs, left, undone, auto);
    }

    public SortJournal markAuto() {
        return new SortJournal(folder, createdAt, createdDirs, moves, undone, true);
    }

    public void save(Path file) throws IOException {
        SettingsStore.writeAtomically(file, GSON.toJson(this));
    }

    /** Reads a journal. A broken one is an error: guessing where the files were is not safe. */
    public static SortJournal load(Path file) throws IOException {
        try {
            SortJournal j = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), SortJournal.class);
            if (j == null || j.moves() == null) {
                throw new IOException("Empty journal " + file);
            }
            return j;
        } catch (JsonParseException e) {
            throw new IOException("Broken journal " + file, e);
        }
    }

    /** The newest sort journal that has not been undone yet. */
    public static Optional<Path> latestUndoable(Path actionsDir) {
        return all(actionsDir).stream().filter(p -> {
            try {
                return !load(p).undone();
            } catch (IOException e) {
                return false;
            }
        }).findFirst();
    }

    /** Sorts that can still be undone, newest first, at most {@code max}. */
    public static List<Entry> undoable(Path actionsDir, int max) {
        List<Entry> out = new ArrayList<>();
        for (Path p : all(actionsDir)) {
            if (out.size() >= max) break;
            try {
                SortJournal j = load(p);
                if (!j.undone()) out.add(new Entry(p, j));
            } catch (IOException ignored) {
                // skip a broken journal
            }
        }
        return out;
    }

    /** True if no sort has ever been made (shows the step-by-step offer to newcomers). */
    public static boolean none(Path actionsDir) {
        return all(actionsDir).isEmpty();
    }

    /** The newest sort journal, undone or not (for the Overview card). */
    public static Optional<SortJournal> latest(Path actionsDir) {
        for (Path p : all(actionsDir)) {
            try {
                return Optional.of(load(p));
            } catch (IOException ignored) {
                // try the next one
            }
        }
        return Optional.empty();
    }

    /** Sort journals, newest first. File names start with a sortable timestamp. */
    private static List<Path> all(Path actionsDir) {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(actionsDir)) {
            return result;
        }
        MoveLog.recover(actionsDir); // a sorting cut short by a power cut can be undone too
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(actionsDir, "*" + SUFFIX)) {
            ds.forEach(result::add);
        } catch (IOException ignored) {
            // no journals
        }
        result.sort(Comparator.comparing((Path p) -> timestampOf(p))
                .thenComparingInt(SortJournal::indexOf)
                .reversed());
        return result;
    }

    /** "20261207-180000-2-sort.json" → "20261207-180000". */
    private static String timestampOf(Path p) {
        String base = baseName(p);
        int dash = base.indexOf('-', base.indexOf('-') + 1);
        return dash < 0 ? base : base.substring(0, dash);
    }

    /** Same-second journals get "-1", "-2"…; the first one has none (0). */
    private static int indexOf(Path p) {
        String base = baseName(p);
        String ts = timestampOf(p);
        if (base.length() <= ts.length() + 1) return 0;
        try {
            return Integer.parseInt(base.substring(ts.length() + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String baseName(Path p) {
        String name = p.getFileName().toString();
        return name.endsWith(SUFFIX) ? name.substring(0, name.length() - SUFFIX.length()) : name;
    }
}
