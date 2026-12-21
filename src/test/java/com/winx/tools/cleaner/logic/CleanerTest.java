package com.winx.tools.cleaner.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.RecycleBinApi;
import com.winx.tools.cleaner.logic.CleanCategory.Group;
import com.winx.tools.cleaner.logic.CleanCategory.Kind;
import com.winx.tools.cleaner.logic.CleanCategory.Preset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Cleaner: scanning deletes nothing, PathGuard, links, fresh files, catalog sanity (SRS 5.6). */
class CleanerTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final CancellationToken T = new CancellationToken();

    @TempDir
    Path dir;

    /** A fake Recycle Bin that remembers whether it was emptied. */
    private static final class FakeBin implements Cleaner.RecycleBin {
        boolean emptied;

        @Override public RecycleBinApi.Info query() { return emptied ? new RecycleBinApi.Info(0, 0) : new RecycleBinApi.Info(5000, 3); }
        @Override public boolean empty() { emptied = true; return true; }
    }

    private Cleaner cleaner(boolean admin, Set<String> running, FakeBin bin) {
        Map<String, String> env = Roots.environment(Map.of("TESTROOT", dir.toString()));
        return new Cleaner(env, admin, running, Duration.ofHours(24), CLOCK, bin);
    }

    private static CleanCategory cat(String id, String root, String glob, boolean admin, boolean aged, List<String> procs) {
        return new CleanCategory(id, Group.SYSTEM, id, "", List.of(root), glob, admin, Preset.QUICK, aged, false, procs, Kind.FILES, List.of());
    }

    private Path file(String rel, int bytes, Duration age) throws IOException {
        Path p = dir.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.write(p, new byte[bytes]);
        Files.setLastModifiedTime(p, FileTime.from(NOW.minus(age)));
        return p;
    }

    @Test
    void scanCountsButDeletesNothing() throws IOException {
        Path a = file("cache/a.bin", 100, Duration.ofDays(3));
        Path b = file("cache/sub/b.bin", 50, Duration.ofDays(3));
        List<Cleaner.CategoryScan> s = cleaner(false, Set.of(), new FakeBin())
                .scan(List.of(cat("c", "%TESTROOT%\\cache", null, false, false, List.of())), ProgressListener.NONE, T);
        assertEquals(2, s.get(0).files());
        assertEquals(150, s.get(0).bytes());
        assertEquals(a, s.get(0).biggest().get(0).path());
        assertTrue(Files.exists(a) && Files.exists(b));
    }

    @Test
    void cleanDeletesContentsButKeepsTheRootFolder() throws IOException {
        file("cache/a.bin", 100, Duration.ofDays(3));
        file("cache/sub/deep/b.bin", 50, Duration.ofDays(3));
        Path sub = dir.resolve("cache/sub");
        Files.setLastModifiedTime(sub.resolve("deep"), FileTime.from(NOW.minus(Duration.ofDays(3))));
        Files.setLastModifiedTime(sub, FileTime.from(NOW.minus(Duration.ofDays(3))));
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        List<Cleaner.CategoryScan> s = c.scan(List.of(cat("c", "%TESTROOT%\\cache", null, false, false, List.of())), ProgressListener.NONE, T);
        Cleaner.CleanResult r = c.clean(s, ProgressListener.NONE, T);
        assertEquals(150, r.freedBytes());
        assertEquals(2, r.deletedFiles());
        assertTrue(Files.isDirectory(dir.resolve("cache")), "the folder itself stays");
        try (var left = Files.list(dir.resolve("cache"))) {
            assertEquals(0, left.count(), "empty old sub-folders go too");
        }
    }

    @Test
    void freshFilesAreKeptInAgedCategories() throws IOException {
        Path fresh = file("tmp/new.tmp", 10, Duration.ofHours(2));
        Path old = file("tmp/old.tmp", 20, Duration.ofDays(2));
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        List<Cleaner.CategoryScan> s = c.scan(List.of(cat("t", "%TESTROOT%\\tmp", null, false, true, List.of())), ProgressListener.NONE, T);
        assertEquals(1, s.get(0).files());
        assertEquals(1, s.get(0).keptRecent());
        c.clean(s, ProgressListener.NONE, T);
        assertTrue(Files.exists(fresh));
        assertFalse(Files.exists(old));
    }

    @Test
    void runningProgramKeepsFreshFilesAndIsFlagged() throws IOException {
        file("chrome/fresh", 10, Duration.ofMinutes(5));
        file("chrome/old", 10, Duration.ofDays(5));
        List<Cleaner.CategoryScan> s = cleaner(false, Set.of("chrome.exe"), new FakeBin())
                .scan(List.of(cat("b", "%TESTROOT%\\chrome", null, false, false, List.of("chrome.exe"))), ProgressListener.NONE, T);
        assertTrue(s.get(0).appRunning());
        assertEquals(1, s.get(0).files());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void adminCategoryIsBlockedWithoutRights() throws IOException {
        Path f = file("win/x.log", 10, Duration.ofDays(5));
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        List<Cleaner.CategoryScan> s = c.scan(List.of(cat("w", "%TESTROOT%\\win", null, true, false, List.of())), ProgressListener.NONE, T);
        assertTrue(s.get(0).blocked());
        assertEquals(0, s.get(0).bytes());
        c.clean(s, ProgressListener.NONE, T);
        assertTrue(Files.exists(f), "no crash and nothing deleted without admin rights");
    }

    @Test
    void fileGlobLimitsWhatIsTouched() throws IOException {
        Path thumb = file("explorer/thumbcache_256.db", 10, Duration.ofDays(5));
        Path other = file("explorer/ExplorerStartupLog.etl", 10, Duration.ofDays(5));
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        CleanCategory k = cat("th", "%TESTROOT%\\explorer", "{thumbcache_*,iconcache_*}.db", false, false, List.of());
        c.clean(c.scan(List.of(k), ProgressListener.NONE, T), ProgressListener.NONE, T);
        assertFalse(Files.exists(thumb));
        assertTrue(Files.exists(other));
    }

    @Test
    void wildcardRootsFindEveryProfile() throws IOException {
        file("browser/User Data/Default/Cache/a", 10, Duration.ofDays(5));
        file("browser/User Data/Profile 1/Cache/b", 10, Duration.ofDays(5));
        Path cookies = file("browser/User Data/Default/Cookies", 10, Duration.ofDays(5));
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        CleanCategory k = cat("br", "%TESTROOT%\\browser\\User Data\\*\\Cache", null, false, false, List.of());
        Cleaner.CleanResult r = c.clean(c.scan(List.of(k), ProgressListener.NONE, T), ProgressListener.NONE, T);
        assertEquals(2, r.deletedFiles());
        assertTrue(Files.exists(cookies), "only the Cache folders");
    }

    @Test
    void unknownVariableMeansNoRoots() {
        assertTrue(Roots.expand("%NO_SUCH_VAR%\\Temp", Roots.environment(Map.of())).isEmpty());
    }

    @Test
    void recycleBinIsEmptiedThroughWindows() {
        FakeBin bin = new FakeBin();
        Cleaner c = cleaner(false, Set.of(), bin);
        CleanCategory k = CleanCatalog.find("recycle-bin").orElseThrow();
        List<Cleaner.CategoryScan> s = c.scan(List.of(k), ProgressListener.NONE, T);
        assertEquals(5000, s.get(0).bytes());
        assertFalse(bin.emptied, "scan never empties it");
        Cleaner.CleanResult r = c.clean(s, ProgressListener.NONE, T);
        assertTrue(bin.emptied);
        assertEquals(5000, r.freedBytes());
    }

    // ------------------------------------------------------------ PathGuard and links

    @Test
    void pathGuardRejectsEscapes() throws IOException {
        Path root = Files.createDirectories(dir.resolve("root"));
        Path inside = file("root/a.txt", 1, Duration.ofDays(1));
        Path outside = file("outside.txt", 1, Duration.ofDays(1));
        PathGuard g = new PathGuard(root);
        assertTrue(g.isAllowed(inside));
        assertFalse(g.isAllowed(outside));
        assertFalse(g.isAllowed(root.resolve("..").resolve("outside.txt")), "\"..\" is refused");
        assertFalse(g.isAllowed(root.resolve("..\\..\\Windows\\System32\\kernel32.dll")));
        assertFalse(g.isAllowed(root), "never the root itself");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void junctionsAreNeverFollowed() throws Exception {
        Path root = Files.createDirectories(dir.resolve("cache"));
        Path outside = Files.createDirectories(dir.resolve("precious"));
        Path keep = file("precious/photo.jpg", 100, Duration.ofDays(30));
        Path junction = root.resolve("link");
        Process p = new ProcessBuilder("cmd", "/c", "mklink", "/J", junction.toString(), outside.toString())
                .redirectErrorStream(true).start();
        assumeTrue(p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0, "cannot create a junction here");

        file("cache/junk.tmp", 10, Duration.ofDays(30));
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        List<Cleaner.CategoryScan> s = c.scan(List.of(cat("j", "%TESTROOT%\\cache", null, false, false, List.of())), ProgressListener.NONE, T);
        assertEquals(1, s.get(0).files(), "the junction's target is not counted");
        c.clean(s, ProgressListener.NONE, T);
        assertTrue(Files.exists(keep), "files behind a junction survive");
        assertFalse(new PathGuard(root).isAllowed(junction.resolve("photo.jpg")));
        // a junction as a root itself is not accepted either
        assertTrue(Roots.expand("%TESTROOT%\\cache\\link", Roots.environment(Map.of("TESTROOT", dir.toString()))).isEmpty());
    }

    // ------------------------------------------------------------ catalog

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void catalogNeverTouchesPersonalOrSystemData() {
        Set<String> ids = new HashSet<>();
        for (CleanCategory c : CleanCatalog.all()) {
            assertTrue(ids.add(c.id()), "unique id " + c.id());
            for (String r : c.roots()) {
                String low = r.toLowerCase();
                assertTrue(r.startsWith("%"), "every root starts from a known variable: " + r);
                for (String banned : List.of("cookies", "login data", "history", "sessions", "bookmarks", "prefetch",
                        "winsxs", "system32", "\\documents", "\\desktop", "\\pictures", "\\downloads")) {
                    assertFalse(low.contains(banned), c.id() + " must not touch " + banned + ": " + r);
                }
                assertNotEquals("%userprofile%", low, "never a whole profile");
                if (!c.id().equals("temp-user")) {
                    assertFalse(low.matches("%[a-z()0-9]+%"), c.id() + ": a bare variable is too wide: " + r);
                }
            }
        }
        // SRS defaults: Recycle Bin and Windows Update off in «Быстро»
        assertFalse(CleanCatalog.find("recycle-bin").orElseThrow().inDeep());
        assertFalse(CleanCatalog.find("windows-update").orElseThrow().inQuick());
        assertTrue(CleanCatalog.find("temp-user").orElseThrow().inQuick());
        assertTrue(CleanCatalog.all().stream().filter(CleanCategory::beyondWindows).count() >= 20,
                "most of the catalog is what Windows cleanup does not see");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void temporaryFolderTemplateIsTheOnlyBareTemp() {
        // %TEMP% is the single root that is a bare variable: it is the user's temp folder itself
        assertEquals(List.of("%TEMP%"), CleanCatalog.find("temp-user").orElseThrow().roots());
    }

    // ------------------------------------------------------------ Windows Update services

    /** Records what was stopped and started. */
    private static final class FakeServices implements Cleaner.Services {
        final Set<String> running = new HashSet<>();
        final List<String> calls = new java.util.ArrayList<>();
        boolean refuseStop;

        @Override public boolean isRunning(String n) { return running.contains(n); }
        @Override public boolean stop(String n) { calls.add("stop " + n); if (refuseStop) return false; running.remove(n); return true; }
        @Override public boolean start(String n) { calls.add("start " + n); running.add(n); return true; }
    }

    private Cleaner cleanerWith(FakeServices s) {
        return new Cleaner(Roots.environment(Map.of("TESTROOT", dir.toString())), true, Set.of(), Duration.ofHours(24),
                CLOCK, new FakeBin(), s);
    }

    private static CleanCategory updates(String root) {
        return new CleanCategory("wu", Group.SYSTEM, "wu", "", List.of(root), null, true, Preset.DEEP, true, false,
                List.of(), Kind.FILES, List.of("wuauserv", "bits"));
    }

    @Test
    void updateServicesAreStoppedForCleaningAndStartedAgain() throws IOException {
        Path old = file("SoftwareDistribution/Download/abc/update.cab", 500, Duration.ofDays(10));
        Path fresh = file("SoftwareDistribution/Download/def/new.cab", 50, Duration.ofHours(1));
        FakeServices s = new FakeServices();
        s.running.add("wuauserv"); // BITS is idle: it must not be started by us
        Cleaner c = cleanerWith(s);
        List<Cleaner.CategoryScan> scan = c.scan(List.of(updates("%TESTROOT%\\SoftwareDistribution\\Download")), ProgressListener.NONE, T);
        assertTrue(s.calls.isEmpty(), "a scan never touches services");
        c.clean(scan, ProgressListener.NONE, T);
        assertEquals(List.of("stop wuauserv", "start wuauserv"), s.calls);
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(fresh), "a download in progress is kept");
        assertTrue(s.running.contains("wuauserv"));
    }

    @Test
    void serviceThatWillNotStopIsNotRestartedAndCleaningGoesOn() throws IOException {
        Path old = file("SoftwareDistribution/Download/x.cab", 500, Duration.ofDays(10));
        FakeServices s = new FakeServices();
        s.running.add("wuauserv");
        s.refuseStop = true;
        Cleaner c = cleanerWith(s);
        c.clean(c.scan(List.of(updates("%TESTROOT%\\SoftwareDistribution\\Download")), ProgressListener.NONE, T),
                ProgressListener.NONE, T);
        assertEquals(List.of("stop wuauserv"), s.calls);
        assertFalse(Files.exists(old), "files not in use are still deleted");
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsUpdateCacheIsInTheCatalog() {
        CleanCategory wu = CleanCatalog.find("windows-update").orElseThrow();
        assertEquals("Кэш Windows Update", wu.title());
        assertEquals(List.of("%WINDIR%\\SoftwareDistribution\\Download"), wu.roots(), "only Download, never DataStore");
        assertTrue(wu.admin() && wu.aged() && wu.inDeep() && !wu.inQuick());
        assertEquals(List.of("wuauserv", "bits"), wu.services());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void everyProgramCategorySaysWhichProgramItIs() {
        for (CleanCategory c : CleanCatalog.all()) {
            if (c.group() == Group.SYSTEM) continue;
            assertNotNull(c.app(), c.id());
            assertFalse(c.installedAt().isEmpty(), c.id());
        }
    }

    @Test
    void installedProgramWithNothingToCleanIsNotCalledMissing(@TempDir Path home) throws Exception {
        Path vendor = Files.createDirectories(home.resolve("Vendor"));
        CleanCategory c = new CleanCategory("x", Group.GPU, "Vendor: installers", "", List.of("%HOME%\\Vendor\\Installers"),
                null, false, Preset.QUICK, false, true, List.of(), Kind.FILES, List.of(), "Vendor driver",
                List.of("%HOME%\\Vendor"));
        Cleaner cl = new Cleaner(Roots.environment(Map.of("HOME", home.toString())), false, Set.of(), Duration.ofHours(24),
                CLOCK, new FakeBin());
        assertEquals(CleanCategory.Install.INSTALLED, cl.install(c));
        Files.delete(vendor);
        assertEquals(CleanCategory.Install.NOT_INSTALLED, cl.install(c));
        CleanCategory unknown = new CleanCategory("y", Group.SYSTEM, "y", "", List.of(), null, false, Preset.QUICK,
                false, false, List.of(), Kind.FILES, List.of());
        assertEquals(CleanCategory.Install.UNKNOWN, cl.install(unknown));
    }

    @Test
    void stoppingInTheMiddleStillTellsWhatWasDeleted() throws IOException {
        for (int i = 0; i < 3000; i++) file("cache/" + i + ".bin", 10, Duration.ofDays(3));
        CancellationToken stop = new CancellationToken();
        Cleaner c = cleaner(false, Set.of(), new FakeBin());
        List<Cleaner.CategoryScan> scan = c.scan(List.of(cat("a", "%TESTROOT%\\cache", null, false, false, List.of()),
                cat("b", "%TESTROOT%\\cache", null, false, false, List.of())), ProgressListener.NONE, stop);
        Thread watcher = new Thread(() -> {
            while (dir.resolve("cache").toFile().list().length == 3000) Thread.onSpinWait();
            stop.cancel();
        });
        watcher.start();
        Cleaner.CleanResult r = c.clean(scan, ProgressListener.NONE, stop);
        assertTrue(r.cancelled());
        assertTrue(r.deletedFiles() > 0);
        assertEquals(3000 - dir.resolve("cache").toFile().list().length, r.deletedFiles());
        assertEquals(r.deletedFiles() * 10, r.freedBytes());
    }

    @Test
    void leftoversOfOptiCoreUpdatesGoButNotDuringAnUpdate() throws IOException {
        Path program = Files.createDirectories(dir.resolve("OptiCore"));
        Files.createDirectories(program.resolve("app"));
        Path keep = Files.write(program.resolve("app/OptiCore.cfg"), new byte[7]);
        Path old = file("OptiCore/.update/old/app/winx.jar", 300, Duration.ofMinutes(5));
        file("OptiCore/.update/archive", 200, Duration.ofMinutes(5));
        CleanCategory c = CleanCatalog.find("opticore-updates").orElseThrow();
        assertTrue(c.inQuick(), "ticked by «Быстро»: nothing in it is needed");

        Map<String, String> env = Roots.environment(Map.of());
        Roots.ownFolders(env, true, program, dir.resolve("data"));
        assertFalse(env.containsKey(Roots.PROGRAM), "an update under way keeps its files");
        Cleaner busy = new Cleaner(env, false, Set.of(), Duration.ofHours(24), CLOCK, new FakeBin());
        assertEquals(0, busy.scan(List.of(c), ProgressListener.NONE, T).getFirst().bytes());

        Roots.ownFolders(env, false, program, dir.resolve("data"));
        Cleaner cl = new Cleaner(env, false, Set.of(), Duration.ofHours(24), CLOCK, new FakeBin());
        List<Cleaner.CategoryScan> s = cl.scan(List.of(c), ProgressListener.NONE, T);
        assertEquals(500, s.getFirst().bytes(), "fresh leftovers count too");
        Cleaner.CleanResult r = cl.clean(s, ProgressListener.NONE, T);
        assertEquals(500, r.freedBytes());
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(keep), "the program itself stays");
    }
}
