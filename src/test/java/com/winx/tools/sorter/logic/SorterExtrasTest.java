package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static com.winx.tools.sorter.logic.SorterTestFiles.*;
import static org.junit.jupiter.api.Assertions.*;

/** Name rules, sorting by site, sort history, duplicates and old installers. */
class SorterExtrasTest {

    @TempDir
    Path dir;
    @TempDir
    Path journals;

    // ------------------------------------------------------------ name rules

    @Test
    void nameRulesComeBeforeExtensions() {
        SorterRules r = new SorterRules(SorterRules.defaults(),
                List.of(new SorterRules.NameRule("Счёт*", "Документы / Счета"),
                        new SorterRules.NameRule("screenshot_*.png", "Скриншоты")), true);
        assertEquals(Optional.of("Документы\\Счета"), r.categoryFor("СЧЁТ-2026-12.pdf"));
        assertEquals(Optional.of("Скриншоты"), r.categoryFor("Screenshot_2026.PNG"));
        assertEquals(Optional.of("Изображения"), r.categoryFor("photo.png"));
        // rule folders are listed before «Другое»
        assertEquals(SorterRules.OTHER, r.categories().get(r.categories().size() - 1));
        assertTrue(r.categories().contains("Документы\\Счета"));
    }

    @Test
    void globMatchesWholeNameOnly() {
        assertTrue(SorterRules.glob("a?c.*").matcher("abc.txt").matches());
        assertFalse(SorterRules.glob("abc").matcher("abcd").matches());
        assertTrue(SorterRules.glob("(1)*[x].txt").matcher("(1) and [x].txt").matches(), "regex characters are literal");
    }

    @Test
    void badFoldersAreRejected() {
        assertEquals("Документы\\Счета", SorterRules.cleanFolder(" Документы\\\\Счета/ "));
        assertNull(SorterRules.cleanFolder("..\\Windows"));
        assertNull(SorterRules.cleanFolder("C:\\Windows"));
        assertNull(SorterRules.cleanFolder("a*b"));
        assertNull(SorterRules.cleanFolder("   "));
        assertNull(SorterRules.cleanFolder("name."));
    }

    @Test
    void invalidNameRulesAreIgnored() {
        SorterRules r = new SorterRules(SorterRules.defaults(),
                List.of(new SorterRules.NameRule("*", "..\\up"), new SorterRules.NameRule("", "X")), false);
        assertEquals(Optional.of("Документы"), r.categoryFor("a.pdf"));
        assertEquals(Optional.empty(), r.categoryFor("a.xyz"));
    }

    @Test
    void nameRuleFolderWithSubfolderIsCreatedAndUndone() throws Exception {
        file(dir, "Счёт 15.pdf", 5);
        SorterRules rules = new SorterRules(SorterRules.defaults(),
                List.of(new SorterRules.NameRule("Счёт*", "Документы\\Счета")), true);
        SortPlan plan = new SorterPlanner(rules, SorterPlanner.DEFAULT_MIN_AGE, CLOCK)
                .scan(dir, ProgressListener.NONE, new CancellationToken());
        SorterExecutor.Result r = new SorterExecutor(journals, SorterExecutor.Grouping.NONE, CLOCK)
                .execute(dir, plan.items(), ProgressListener.NONE, new CancellationToken());
        assertEquals(List.of("Документы", "Документы/Счета", "Документы/Счета/Счёт 15.pdf"), tree(dir));
        new SortUndo().undo(r.journal(), ProgressListener.NONE, new CancellationToken());
        assertEquals(List.of("Счёт 15.pdf"), tree(dir));
    }

    // ------------------------------------------------------------ download site

    @Test
    void siteComesFromReferrerThenHost() {
        assertEquals("github.com", DownloadSource.siteFrom("[ZoneTransfer]\r\nZoneId=3\r\n"
                + "ReferrerUrl=https://github.com/user/repo/releases\r\n"
                + "HostUrl=https://objects.githubusercontent.com/x/y.zip\r\n"));
        assertEquals("example.org", DownloadSource.siteFrom("ZoneId=3\nHostUrl=https://www.Example.org/file.pdf\n"));
        assertNull(DownloadSource.siteFrom("ZoneId=3\nHostUrl=about:internet\n"));
        assertNull(DownloadSource.siteFrom(""));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void readsMarkOfTheWebFromTheFile() throws Exception {
        Path f = file(dir, "setup.zip", 3);
        // java.nio refuses ':' in a path; java.io writes the alternate stream (NTFS)
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(f + ":Zone.Identifier")) {
            out.write("[ZoneTransfer]\nZoneId=3\nHostUrl=https://dl.example.com/setup.zip\n".getBytes());
        }
        assertEquals("dl.example.com", DownloadSource.site(f));
        assertNull(DownloadSource.site(file(dir, "plain.txt", 1)));
    }

    @Test
    void groupsBySite() throws Exception {
        SortPlan.Item a = new SortPlan.Item(dir.resolve("a.zip"), "a.zip", 1, NOW, "Архивы", "github.com");
        SortPlan.Item b = new SortPlan.Item(dir.resolve("b.zip"), "b.zip", 1, NOW, "Архивы", null);
        assertEquals("Архивы\\github.com", SorterExecutor.targetName(a, SorterExecutor.Grouping.SITE));
        assertEquals("Архивы\\" + DownloadSource.UNKNOWN, SorterExecutor.targetName(b, SorterExecutor.Grouping.SITE));
        assertEquals("Архивы", SorterExecutor.targetName(a, SorterExecutor.Grouping.NONE));
        assertEquals(SorterExecutor.Grouping.NONE, SorterExecutor.Grouping.parse("junk"));
    }

    // ------------------------------------------------------------ history

    @Test
    void historyListsSortsThatCanBeUndone() throws Exception {
        assertTrue(SortJournal.none(journals));
        file(dir, "a.pdf", 1);
        SortPlan p1 = planner(true).scan(dir, ProgressListener.NONE, new CancellationToken());
        Path j1 = new SorterExecutor(journals, false, CLOCK).execute(dir, p1.items(), ProgressListener.NONE, new CancellationToken()).journal();
        file(dir, "b.jpg", 1);
        SortPlan p2 = planner(true).scan(dir, ProgressListener.NONE, new CancellationToken());
        Path j2 = new SorterExecutor(journals, false, CLOCK).execute(dir, p2.items(), ProgressListener.NONE, new CancellationToken()).journal();
        SortJournal.load(j2).markAuto().save(j2);

        List<SortJournal.Entry> list = SortJournal.undoable(journals, 10);
        assertEquals(2, list.size());
        assertEquals(j2, list.get(0).file());
        assertTrue(list.get(0).journal().auto());
        assertFalse(list.get(1).journal().auto());
        assertFalse(SortJournal.none(journals));

        // undo the OLDER sort: only its file comes back
        new SortUndo().undo(j1, ProgressListener.NONE, new CancellationToken());
        assertTrue(Files.exists(dir.resolve("a.pdf")));
        assertTrue(Files.exists(dir.resolve("Изображения/b.jpg")));
        assertEquals(List.of(j2), SortJournal.undoable(journals, 10).stream().map(SortJournal.Entry::file).toList());
    }

    // ------------------------------------------------------------ leftovers

    @Test
    void findsDuplicatesAndKeepsTheOriginal() throws Exception {
        Files.createDirectories(dir.resolve("Документы"));
        Files.writeString(dir.resolve("report (1).pdf"), "SAME CONTENT");
        Files.writeString(dir.resolve("Документы/report.pdf"), "SAME CONTENT");
        Files.writeString(dir.resolve("other.pdf"), "SAME CONTENT!"); // different size
        Files.writeString(dir.resolve("twin.txt"), "DIFFERENT 12"); // same size as SAME CONTENT, other bytes

        LeftoverFinder.Result r = new LeftoverFinder(CLOCK).find(dir, ProgressListener.NONE, new CancellationToken());

        assertEquals(1, r.duplicates().size());
        LeftoverFinder.DuplicateGroup g = r.duplicates().get(0);
        assertEquals(dir.resolve("Документы/report.pdf"), g.keep().path());
        assertTrue(r.lastCopy(g.keep()), "deleting it too would leave nothing");
        assertFalse(r.lastCopy(g.extra().get(0)));
        assertEquals(List.of(dir.resolve("report (1).pdf")), g.extra().stream().map(LeftoverFinder.FileInfo::path).toList());
        assertEquals(12, g.extraBytes());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void findsOnlyOldInstallers() throws Exception {
        file(dir, "old-setup.exe", 10, NOW.minus(Duration.ofDays(45)));
        file(dir, "new-setup.msi", 10, NOW.minus(Duration.ofDays(3)));
        file(dir, "old-photo.jpg", 10, NOW.minus(Duration.ofDays(400)));

        LeftoverFinder.Result r = new LeftoverFinder(CLOCK).find(dir, ProgressListener.NONE, new CancellationToken());

        assertEquals(List.of(dir.resolve("old-setup.exe")), r.oldInstallers().stream().map(LeftoverFinder.FileInfo::path).toList());
    }

    @Test
    void emptyFilesAreNotDuplicates() throws Exception {
        file(dir, "a.txt", 0);
        file(dir, "b.txt", 0);
        assertTrue(new LeftoverFinder(CLOCK).find(dir, ProgressListener.NONE, new CancellationToken()).isEmpty());
    }
}
