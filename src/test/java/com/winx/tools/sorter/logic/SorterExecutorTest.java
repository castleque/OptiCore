package com.winx.tools.sorter.logic;

import com.sun.nio.file.ExtendedOpenOption;
import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.winx.tools.sorter.logic.SorterTestFiles.*;
import static org.junit.jupiter.api.Assertions.*;

/** Moving of files: nothing is overwritten, and the journal holds everything that was moved. */
class SorterExecutorTest {

    @TempDir
    Path dir;
    @TempDir
    Path journals;

    private SortPlan plan() throws Exception {
        return planner(true).scan(dir, ProgressListener.NONE, new CancellationToken());
    }

    private SorterExecutor.Result run(List<SortPlan.Item> items, boolean byMonth) throws Exception {
        return new SorterExecutor(journals, byMonth, CLOCK).execute(dir, items, ProgressListener.NONE, new CancellationToken());
    }

    @Test
    void movesFilesIntoCategoriesAndWritesJournal() throws Exception {
        file(dir, "photo.jpg", 100);
        file(dir, "report.pdf", 200);
        file(dir, "weird.xyz", 10);

        SorterExecutor.Result r = run(plan().items(), false);

        assertEquals(3, r.moved());
        assertEquals(310, r.movedBytes());
        assertEquals(List.of("Документы", "Документы/report.pdf", "Другое", "Другое/weird.xyz",
                "Изображения", "Изображения/photo.jpg"), tree(dir));

        SortJournal j = SortJournal.load(r.journal());
        assertEquals(3, j.moves().size());
        assertEquals(3, j.createdDirs().size());
        assertFalse(j.undone());
    }

    @Test
    void neverOverwritesExistingFiles() throws Exception {
        Files.createDirectory(dir.resolve("Документы"));
        Files.writeString(dir.resolve("Документы/report.pdf"), "OLD");
        Files.writeString(dir.resolve("Документы/report (1).pdf"), "OLD1");
        file(dir, "report.pdf", 3);

        run(plan().items(), false);

        assertEquals("OLD", Files.readString(dir.resolve("Документы/report.pdf")));
        assertEquals("OLD1", Files.readString(dir.resolve("Документы/report (1).pdf")));
        assertTrue(Files.exists(dir.resolve("Документы/report (2).pdf")));
    }

    @Test
    void onlySelectedItemsAreMoved() throws Exception {
        file(dir, "a.pdf", 1);
        file(dir, "b.pdf", 1);
        SortPlan plan = plan();
        run(plan.items().subList(0, 1), false);
        assertTrue(Files.exists(dir.resolve("Документы/a.pdf")));
        assertTrue(Files.exists(dir.resolve("b.pdf")));
    }

    @Test
    void groupsByMonth() throws Exception {
        file(dir, "photo.jpg", 1, Instant.parse("2026-03-15T10:00:00Z"));
        SorterExecutor.Result r = run(plan().items(), true);
        assertTrue(Files.exists(dir.resolve("Изображения/2026-03/photo.jpg")));
        assertEquals(2, SortJournal.load(r.journal()).createdDirs().size());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void lockedFileIsSkippedNotFailed() throws Exception {
        Path locked = file(dir, "busy.pdf", 1);
        file(dir, "free.pdf", 1);
        SortPlan plan = plan();
        try (FileChannel ch = FileChannel.open(locked, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE)) {
            SorterExecutor.Result r = run(plan.items(), false);
            assertEquals(1, r.moved());
            assertEquals(1, r.skipped());
            assertEquals(0, r.errors());
        }
        assertTrue(Files.exists(locked), "locked file stays in place");
    }

    @Test
    void cancellationStopsAndKeepsJournalOfWhatMoved() throws Exception {
        for (int i = 0; i < 5; i++) file(dir, "f" + i + ".pdf", 1);
        CancellationToken token = new CancellationToken();
        AtomicInteger logged = new AtomicInteger();
        ProgressListener cancelAfterTwo = new ProgressListener() {
            @Override public void progress(double f, String s) {}
            @Override public void log(Level level, String m) {
                if (level == Level.OK && logged.incrementAndGet() == 2) token.cancel();
            }
        };
        SorterExecutor.Result r = new SorterExecutor(journals, false, CLOCK).execute(dir, plan().items(), cancelAfterTwo, token);
        assertTrue(r.cancelled());
        assertEquals(2, r.moved());
        assertEquals(2, SortJournal.load(r.journal()).moves().size());
    }

    @Test
    void fileWithCategoryNameBlocksOnlyThatCategory() throws Exception {
        file(dir, "Документы", 1); // a file (no extension) named like the folder we need
        file(dir, "report.pdf", 1);
        file(dir, "photo.jpg", 1);
        SorterExecutor.Result r = run(plan().items(), false);
        assertEquals(1, r.errors(), "report.pdf cannot go into a file");
        assertTrue(Files.exists(dir.resolve("Изображения/photo.jpg")));
        assertTrue(Files.exists(dir.resolve("report.pdf")));
    }
}
