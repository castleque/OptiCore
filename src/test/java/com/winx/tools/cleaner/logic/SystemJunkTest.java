package com.winx.tools.cleaner.logic;

import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.tools.cleaner.logic.CleanCategory.Kind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Old Snap versions and the old system log: counted by us, removed by the commands of the system. */
class SystemJunkTest {

    private static final String LIST = """
            Name       Version    Rev    Tracking         Publisher   Notes
            bare       1.0        5      latest/stable    canonical** base
            firefox    128.0-1    4650   latest/stable/…  mozilla**   disabled
            firefox    129.0-1    4698   latest/stable/…  mozilla**   -
            core20     20240416   2318   latest/stable    canonical** base,disabled
            my_second  1          x2     -                -           disabled,classic
            disabled   1.0        7      latest/stable    someone     -
            """;

    @TempDir Path dir;
    private final List<String> done = new ArrayList<>();

    private void file(String name, long size, int age) throws IOException {
        Path p = dir.resolve(name);
        Files.createDirectories(p.getParent());
        try (RandomAccessFile f = new RandomAccessFile(p.toFile(), "rw")) {
            f.setLength(size);
        }
        assertTrue(p.toFile().setLastModified(System.currentTimeMillis() - age * 86_400_000L));
    }

    private Cleaner.CleanResult clean(Kind kind, SystemJunk junk) {
        Cleaner c = new Cleaner(Map.of("X", dir.toString()), true, Set.of(), Duration.ZERO, Clock.systemDefaultZone(), null);
        c.systemJunk = junk;
        CleanCategory category = new CleanCategory("x", CleanCategory.Group.SYSTEM, "x", "", List.of("%X%"), null, true,
                CleanCategory.Preset.DEEP, false, false, List.of(), kind, List.of());
        return c.clean(c.scan(List.of(category), ProgressListener.NONE, new CancellationToken()), ProgressListener.NONE, new CancellationToken());
    }

    @Test
    void removesOnlyVersionsOutOfUse() throws IOException {
        file("firefox_4650.snap", 1000, 1);
        file("firefox_4698.snap", 2000, 1);
        file("core20_2318.snap", 300, 1);
        String[] list = {LIST};
        SystemJunk junk = new SystemJunk(dir, dir, cmd -> list[0], cmd -> {
            done.add(String.join(" ", cmd));
            if (done.size() == 2) list[0] = "my_second  1  x2  -  -  disabled\n"; // the third one does not go
            return "";
        });
        assertEquals(List.of("firefox_4650.snap", "core20_2318.snap", "my_second_x2.snap"),
                junk.find(Kind.OLD_SNAPS).stream().map(f -> f.path().getFileName().toString()).toList());
        Cleaner.CleanResult r = clean(Kind.OLD_SNAPS, junk);
        assertEquals(List.of("snap remove firefox --revision=4650", "snap remove core20 --revision=2318", "snap remove my_second --revision=x2"), done);
        assertEquals(1300, r.freedBytes());
        assertEquals(2, r.deletedFiles());
        assertEquals(1, r.skippedFiles());
        assertEquals(List.of(), new SystemJunk(dir, dir, cmd -> null, null).find(Kind.OLD_SNAPS)); // no Snap here
    }

    private static String names(List<Cleaner.FileEntry> found) {
        return String.join(" ", found.stream().map(f -> f.path() + "=" + f.size()).toList());
    }

    @Test
    void unneededPackagesAreThoseOfApt() {
        String[] plan = {"Reading package lists...\nThe following packages will be REMOVED:\n  a b\nRemv linux-image-5.15.0-91-generic [5.15.0-91.101]\nRemv libold1:i386 [2] []\n"};
        SystemJunk junk = new SystemJunk(dir, dir, cmd -> cmd[0].equals("apt-get") ? plan[0] : "linux-image-5.15.0-91-generic 14000\nlibold1 10\nlibold1 12\nodd \n",
                cmd -> {
                    done.add(String.join(" ", cmd));
                    plan[0] = "";
                    return "";
                });
        assertEquals("linux-image-5.15.0-91-generic=14336000 libold1=12288", names(junk.find(Kind.UNUSED_PACKAGES)));
        Cleaner.CleanResult r = clean(Kind.UNUSED_PACKAGES, junk);
        assertEquals(14_348_288, r.freedBytes());
        assertEquals(1, done.size());
        assertTrue(done.get(0).endsWith(" autoremove"));

        // the whole desktop, the kernel in use or a broken system: nothing is offered and nothing is done
        for (String bad : List.of("Remv a [1]\nRemv gnome-shell [42]", "Remv ubuntu-desktop [1]", "Remv linux-image-" + System.getProperty("os.version") + " [1]",
                "Remv a [1]\nInst b [1]", "Remv linux-generic-hwe-22.04 [1]")) {
            plan[0] = bad;
            assertEquals(List.of(), junk.find(Kind.UNUSED_PACKAGES), bad);
            junk.remove(Kind.UNUSED_PACKAGES, new CancellationToken());
        }
        assertEquals(1, done.size());
    }

    @Test
    void unusedPartsOfFlatpak() {
        String table = "\n\n        ID                                  Branch    Op\n 1.     org.gnome.Platform.Locale           45        r\n 2. [-] org.freedesktop.Platform.GL.default\t23.08\tr\n\nProceed with these changes to the system installation? [Y/n]: n\n";
        SystemJunk junk = new SystemJunk(dir, dir, cmd -> cmd[1].equals("uninstall") ? table : "org.gnome.Platform.Locale\t45\t1.2\u00a0MB\norg.kde.Platform\t6\t3 GB\n", null);
        assertEquals("org.gnome.Platform.Locale 45=1200000 org.freedesktop.Platform.GL.default 23.08=0", names(junk.find(Kind.UNUSED_FLATPAK)));
        assertEquals(List.of(), new SystemJunk(dir, dir, cmd -> "Nothing unused to uninstall\n", null).find(Kind.UNUSED_FLATPAK));
        assertEquals(512, SystemJunk.bytes("512 bytes"));
        assertEquals(17_900, SystemJunk.bytes("17.9?kB"));
        assertEquals(0, SystemJunk.bytes("?"));
    }

    @Test
    void theNewestLogStays() throws IOException {
        long mb = 1024 * 1024;
        file("id/system.journal", 90 * mb, 0);
        file("id/system@1.journal", 100 * mb, 30);
        file("id/system@2.journal", 80 * mb, 20);
        file("id/user-1000@3.journal", 150 * mb, 10);
        file("id/notes.txt", 500 * mb, 99);
        SystemJunk junk = new SystemJunk(dir, dir, null, cmd -> {
            done.add(String.join(" ", cmd));
            dir.resolve("id/system@1.journal").toFile().delete();
            dir.resolve("id/system@2.journal").toFile().delete();
            return "";
        });
        assertEquals(2, junk.find(Kind.SYSTEM_LOG).size()); // 330 MB: 230 without the first one, 150 without the second
        Cleaner.CleanResult r = clean(Kind.SYSTEM_LOG, junk);
        assertEquals(List.of("journalctl --vacuum-size=200M"), done);
        assertEquals(180 * mb, r.freedBytes());
        assertEquals(0, r.skippedFiles());
        assertEquals(List.of(), junk.find(Kind.SYSTEM_LOG));
    }
}
