package com.winx.tools.sorter.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static com.winx.tools.sorter.logic.SorterTestFiles.*;
import static org.junit.jupiter.api.Assertions.*;

/** The plan of sorting: what is skipped, and that planning changes nothing on the disk. */
class SorterPlannerTest {

    @TempDir
    Path dir;

    private SortPlan scan(boolean includeOther) throws Exception {
        return planner(includeOther).scan(dir, ProgressListener.NONE, new CancellationToken());
    }

    @Test
    void plansByCategoryAndChangesNothing() throws Exception {
        file(dir, "photo.jpg", 100);
        file(dir, "report.pdf", 200);
        file(dir, "song.MP3", 300);
        file(dir, "weird.xyz", 10);
        Files.createDirectory(dir.resolve("Документы"));
        file(dir.resolve("Документы"), "old.pdf", 5);
        List<String> before = tree(dir);

        SortPlan plan = scan(true);

        assertEquals(before, tree(dir), "scan must not touch the disk");
        assertEquals(4, plan.items().size(), "only top-level files are planned");
        Map<String, SortPlan.CategoryStats> stats = plan.byCategory();
        assertEquals(new SortPlan.CategoryStats(1, 100), stats.get("Изображения"));
        assertEquals(new SortPlan.CategoryStats(1, 200), stats.get("Документы"));
        assertEquals(new SortPlan.CategoryStats(1, 300), stats.get("Музыка"));
        assertEquals(new SortPlan.CategoryStats(1, 10), stats.get(SorterRules.OTHER));
        assertEquals(610, plan.totalBytes());
        assertEquals("Изображения", plan.items().get(0).category(), "items follow category order");
    }

    @Test
    void skipsPartialRecentHiddenAndOfficeLockFiles() throws Exception {
        file(dir, "movie.mkv.crdownload", 10);
        file(dir, "setup.exe.part", 10);
        file(dir, "fresh.pdf", 10, NOW.minus(Duration.ofSeconds(10)));
        file(dir, "~$report.docx", 10);
        Path hidden = file(dir, "secret.txt", 10);
        Files.setAttribute(hidden, "dos:hidden", true);
        file(dir, "ok.pdf", 10, NOW.minus(Duration.ofSeconds(61)));

        SortPlan plan = scan(true);

        assertEquals(List.of("ok.pdf"), plan.items().stream().map(SortPlan.Item::fileName).toList());
        Map<String, SortPlan.Reason> reasons = new java.util.HashMap<>();
        plan.skipped().forEach(s -> reasons.put(s.path().getFileName().toString(), s.reason()));
        assertEquals(SortPlan.Reason.PARTIAL, reasons.get("movie.mkv.crdownload"));
        assertEquals(SortPlan.Reason.PARTIAL, reasons.get("setup.exe.part"));
        assertEquals(SortPlan.Reason.TOO_RECENT, reasons.get("fresh.pdf"));
        assertEquals(SortPlan.Reason.OFFICE_LOCK, reasons.get("~$report.docx"));
        assertEquals(SortPlan.Reason.HIDDEN, reasons.get("secret.txt"));
    }

    @Test
    void unknownFilesAreSkippedWhenOtherIsOff() throws Exception {
        file(dir, "weird.xyz", 10);
        SortPlan plan = scan(false);
        assertTrue(plan.items().isEmpty());
        assertEquals(SortPlan.Reason.NO_RULE, plan.skipped().get(0).reason());
    }

    @Test
    void fiveHundredFilesScanInUnderASecond() throws Exception {
        String[] ext = {"jpg", "pdf", "mp4", "zip", "exe", "txt", "xyz", "java"};
        for (int i = 0; i < 500; i++) file(dir, "file" + i + "." + ext[i % ext.length], 1);
        long t = System.nanoTime();
        SortPlan plan = scan(true);
        long ms = (System.nanoTime() - t) / 1_000_000;
        assertEquals(500, plan.items().size());
        assertTrue(ms < 1000, "scan took " + ms + " ms");
    }
}
