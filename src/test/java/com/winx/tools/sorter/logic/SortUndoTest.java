package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.winx.tools.sorter.logic.SorterTestFiles.*;
import static org.junit.jupiter.api.Assertions.*;

/** Undoing of a sorting, also when the user has changed something since. */
class SortUndoTest {

    @TempDir
    Path dir;
    @TempDir
    Path journals;

    private SorterExecutor.Result sort() throws Exception {
        SortPlan plan = planner(true).scan(dir, ProgressListener.NONE, new CancellationToken());
        return new SorterExecutor(journals, true, CLOCK).execute(dir, plan.items(), ProgressListener.NONE, new CancellationToken());
    }

    private SortUndo.Result undo(Path journal) throws Exception {
        return new SortUndo().undo(journal, ProgressListener.NONE, new CancellationToken());
    }

    @Test
    void restoresEverythingAndRemovesCreatedFolders() throws Exception {
        file(dir, "photo.jpg", 1);
        file(dir, "report.pdf", 2);
        file(dir, "weird.xyz", 3);
        List<String> before = tree(dir);

        SorterExecutor.Result r = sort();
        assertNotEquals(before, tree(dir));
        SortUndo.Result u = undo(r.journal());

        assertEquals(3, u.restored());
        assertEquals(before, tree(dir), "folder is exactly as it was");
        assertTrue(SortJournal.load(r.journal()).undone());
        assertTrue(SortJournal.latestUndoable(journals).isEmpty());
    }

    @Test
    void skipsFilesTheUserDeletedAndKeepsFoldersTheyUse() throws Exception {
        file(dir, "a.pdf", 1);
        file(dir, "b.pdf", 1);
        SorterExecutor.Result r = sort();
        Path month = Files.list(dir.resolve("Документы")).findFirst().orElseThrow();
        Files.delete(month.resolve("a.pdf"));
        Files.writeString(month.resolve("mine.txt"), "user file");

        SortUndo.Result u = undo(r.journal());

        assertEquals(1, u.restored());
        assertEquals(1, u.skipped());
        assertTrue(Files.exists(dir.resolve("b.pdf")));
        assertTrue(Files.exists(month.resolve("mine.txt")), "non-empty folder is kept");
    }

    @Test
    void originalNameTakenGetsSuffix() throws Exception {
        file(dir, "a.pdf", 1);
        SorterExecutor.Result r = sort();
        Files.writeString(dir.resolve("a.pdf"), "new download with same name");

        undo(r.journal());

        assertEquals("new download with same name", Files.readString(dir.resolve("a.pdf")));
        assertTrue(Files.exists(dir.resolve("a (1).pdf")));
    }

    @Test
    void cannotUndoTwiceAndLatestPicksNewest() throws Exception {
        file(dir, "a.pdf", 1);
        SorterExecutor.Result first = sort();
        assertEquals(first.journal(), SortJournal.latestUndoable(journals).orElseThrow());
        undo(first.journal());
        assertThrows(IOException.class, () -> undo(first.journal()));
    }
}
