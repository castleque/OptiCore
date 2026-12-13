package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.ProgressListener.Level;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedList;
import java.util.List;

import static com.winx.core.L.tr;

/**
 * Puts files back where a sort operation took them from (SRS FR-S10). Files the user
 * has since deleted or renamed are skipped; category folders the operation created are
 * removed if they are empty again.
 */
public final class SortUndo {

    /** @param left files that are busy now; the sorting can be undone again to bring them back too */
    public record Result(int restored, int skipped, int errors, int removedDirs, boolean cancelled, int left) {}

    /** Puts the files back from the last one to the first. A taken name gets a number; nothing is overwritten. */
    public Result undo(Path journalFile, ProgressListener listener, CancellationToken token) throws IOException {
        SortJournal journal = SortJournal.load(journalFile);
        if (journal.undone()) {
            throw new IOException(tr("Эта сортировка уже отменена"));
        }
        List<SortJournal.Move> moves = journal.moves();
        int restored = 0;
        int skipped = 0;
        int errors = 0;
        boolean cancelled = false;
        LinkedList<SortJournal.Move> left = new LinkedList<>();

        for (int i = moves.size() - 1; i >= 0; i--) {
            if (token.isCancelled()) {
                cancelled = true;
                listener.log(Level.WARN, tr("Остановлено пользователем."));
                break;
            }
            SortJournal.Move m = moves.get(i);
            listener.progress((double) (moves.size() - 1 - i) / moves.size(),
                    tr("{0}  ←  обратно", Path.of(m.from()).getFileName()));
            Path now = Path.of(m.to());
            Path original = Path.of(m.from());
            String name = original.getFileName().toString();
            if (!Files.exists(now, LinkOption.NOFOLLOW_LINKS)) {
                skipped++;
                listener.log(Level.SKIP, tr("{0} — файл удалён или переименован", name));
                continue;
            }
            try {
                Path target = FileNames.freeTarget(original.getParent(), name);
                Files.move(now, target);
                restored++;
                listener.log(Level.OK, name + " ← " + now.getParent().getFileName());
            } catch (FileSystemException e) {
                skipped++;
                left.addFirst(m);
                listener.log(Level.SKIP, tr("{0} — занят другой программой или нет доступа", name));
            } catch (IOException e) {
                errors++;
                left.addFirst(m);
                listener.log(Level.ERROR, name + " — " + e.getMessage());
            }
        }

        int removedDirs = 0;
        if (!cancelled) {
            List<String> dirs = journal.createdDirs();
            for (int i = dirs.size() - 1; i >= 0; i--) {
                Path dir = Path.of(dirs.get(i));
                try {
                    if (Files.deleteIfExists(dir)) removedDirs++;
                } catch (DirectoryNotEmptyException e) {
                    listener.log(Level.SKIP, tr("Папка «{0}» не пуста — оставлена", dir.getFileName()));
                } catch (IOException e) {
                    listener.log(Level.SKIP, tr("Папку «{0}» не удалось удалить", dir.getFileName()));
                }
            }
            (left.isEmpty() ? journal.markUndone() : journal.withMoves(List.copyOf(left))).save(journalFile);
        }
        listener.progress(1, "");
        listener.log(errors > 0 ? Level.WARN : Level.OK,
                tr("Возвращено {0} · пропущено {1} · ошибок {2}", restored, skipped, errors));
        return new Result(restored, skipped, errors, removedDirs, cancelled, left.size());
    }
}
