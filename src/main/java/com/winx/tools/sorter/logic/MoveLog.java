package com.winx.tools.sorter.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.winx.core.AppLog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Notes of a sorting that is still going on ({@code actions/<time>-sort.part}): every move is written here
 * before it is made. If the program or the computer is switched off in the middle, {@link #recover} turns
 * the notes into an ordinary journal, so the sorting can still be undone.
 */
final class MoveLog implements AutoCloseable {

    static final String SUFFIX = "-sort.part";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    /** Notes reach the disk at least this often: enough for a power cut, and it does not slow the sorting. */
    private static final long FORCE_EVERY_NS = 300_000_000L;

    /** One line of the file: the first has folder and createdAt, the others a new folder or a move. */
    private record Line(String folder, String createdAt, String dir, String from, String to) {}

    private final Path file;
    private final FileChannel channel;
    private long forced = System.nanoTime();

    /** Starts the notes. An error here means that nothing has been moved yet. */
    MoveLog(Path file, String folder, String createdAt) throws IOException {
        this.file = file;
        this.channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try {
            channel.tryLock(); // tells another copy of OptiCore that this sorting is alive
            write(new Line(folder, createdAt, null, null, null));
        } catch (IOException | RuntimeException e) {
            channel.close();
            Files.deleteIfExists(file);
            throw e;
        }
    }

    void created(Path dir) throws IOException {
        write(new Line(null, null, dir.toString(), null, null));
    }

    /** Call before the move. */
    void moving(Path from, Path to) throws IOException {
        write(new Line(null, null, null, from.toString(), to.toString()));
    }

    private void write(Line line) throws IOException {
        ByteBuffer b = ByteBuffer.wrap((GSON.toJson(line) + "\n").getBytes(StandardCharsets.UTF_8));
        while (b.hasRemaining()) channel.write(b);
        if (System.nanoTime() - forced > FORCE_EVERY_NS) {
            channel.force(false);
            forced = System.nanoTime();
        }
    }

    /** Stops writing. The file stays until {@link #delete}. */
    @Override
    public void close() throws IOException {
        channel.close();
    }

    /** The real journal is saved: the notes are not needed any more. */
    void delete() throws IOException {
        channel.close();
        Files.deleteIfExists(file);
    }

    /** Makes journals of the sortings that were cut short. One that is still going on is left alone. */
    static void recover(Path actionsDir) {
        if (!Files.isDirectory(actionsDir)) return;
        List<Path> parts = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(actionsDir, "*" + SUFFIX)) {
            ds.forEach(parts::add);
        } catch (IOException | RuntimeException e) {
            return;
        }
        for (Path p : parts) {
            try {
                recoverOne(p);
            } catch (IOException | RuntimeException e) {
                AppLog.warn("Cannot recover " + p.getFileName() + ": " + e.getMessage());
            }
        }
    }

    private static void recoverOne(Path part) throws IOException {
        String text;
        try (FileChannel ch = FileChannel.open(part, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            try (FileLock lock = ch.tryLock()) {
                if (lock == null) return;
                ByteBuffer b = ByteBuffer.allocate((int) ch.size());
                while (b.hasRemaining() && ch.read(b) >= 0) { /* read on */ }
                text = new String(b.array(), 0, b.position(), StandardCharsets.UTF_8);
            }
        } catch (OverlappingFileLockException e) {
            return; // this very program is sorting now
        }
        String name = part.getFileName().toString();
        Path journal = part.resolveSibling(name.substring(0, name.length() - SUFFIX.length()) + SortJournal.SUFFIX);
        if (!Files.exists(journal)) {
            SortJournal j = read(text);
            if (j != null && !j.moves().isEmpty()) {
                j.save(journal);
                AppLog.info("Recovered a sorting that was cut short: " + j.moves().size() + " files");
            }
        }
        Files.deleteIfExists(part);
    }

    /** The moves that really happened, or null when there is nothing readable. */
    static SortJournal read(String text) {
        String folder = null;
        String createdAt = null;
        List<String> dirs = new ArrayList<>();
        List<SortJournal.Move> moves = new ArrayList<>();
        for (String s : text.split("\n")) {
            Line l;
            try {
                l = GSON.fromJson(s, Line.class);
            } catch (JsonParseException e) {
                continue; // the last line may be cut off
            }
            if (l == null) continue;
            if (l.folder() != null) {
                folder = l.folder();
                createdAt = l.createdAt();
            } else if (l.dir() != null) {
                dirs.add(l.dir());
            } else if (l.from() != null && l.to() != null && Files.exists(Path.of(l.to()), LinkOption.NOFOLLOW_LINKS)) {
                // a name of a file that could not be moved stays free, so the next file may have taken it
                moves.removeIf(m -> m.to().equals(l.to()));
                moves.add(new SortJournal.Move(l.from(), l.to()));
            }
        }
        return folder == null || createdAt == null ? null : new SortJournal(folder, createdAt, dirs, moves, false);
    }
}
