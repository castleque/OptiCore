package com.winx.tools.sorter;

import com.winx.core.AppPaths;
import com.winx.core.Settings;
import com.winx.tools.sorter.logic.SortJournal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

/** Sorting by the schedule, without a window. */
class AutoSortTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    @TempDir
    Path downloads;
    @TempDir
    Path data;

    private void file(String name) throws Exception {
        Path p = downloads.resolve(name);
        Files.write(p, new byte[10]);
        Files.setLastModifiedTime(p, FileTime.from(NOW.minusSeconds(3600)));
    }

    @Test
    void sortsWithSavedOptionsAndLeavesAnUndoJournal() throws Exception {
        file("photo.jpg");
        file("report.pdf");
        file("weird.xyz");
        Settings.Sorter s = new Settings.Sorter();
        s.folder = downloads.toString();
        s.includeOther = false; // unknown types stay where they are

        AutoSort.Outcome o = AutoSort.sortOnce(new AppPaths(data), s, Clock.fixed(NOW, ZoneId.of("UTC")));

        assertNotNull(o);
        assertEquals(2, o.moved());
        assertTrue(o.logLine().startsWith("Автосортировка: перемещено 2 файла"), o.logLine());
        assertTrue(Files.exists(downloads.resolve("Изображения/photo.jpg")));
        assertTrue(Files.exists(downloads.resolve("Документы/report.pdf")));
        assertTrue(Files.exists(downloads.resolve("weird.xyz")));
        assertTrue(SortJournal.latest(new AppPaths(data).actionsDir()).orElseThrow().auto());
    }

    @Test
    void nothingToSortGivesNoLogLine() throws Exception {
        Settings.Sorter s = new Settings.Sorter();
        s.folder = downloads.toString();
        assertNull(AutoSort.sortOnce(new AppPaths(data), s, Clock.fixed(NOW, ZoneId.of("UTC"))));
    }

    @Test
    void missingFolderIsNotAnError() throws Exception {
        Settings.Sorter s = new Settings.Sorter();
        s.folder = downloads.resolve("nope").toString();
        assertNull(AutoSort.sortOnce(new AppPaths(data), s, Clock.fixed(NOW, ZoneId.of("UTC"))));
    }
}
