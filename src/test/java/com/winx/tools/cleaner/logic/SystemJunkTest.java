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
        SystemJunk junk = new SystemJunk(dir, dir, cmd -> {
            if (cmd[1].equals("list")) return list[0];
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
        assertEquals(List.of(), new SystemJunk(dir, dir, cmd -> null).find(Kind.OLD_SNAPS)); // no Snap here
    }

    @Test
    void theNewestLogStays() throws IOException {
        long mb = 1024 * 1024;
        file("id/system.journal", 90 * mb, 0);
        file("id/system@1.journal", 100 * mb, 30);
        file("id/system@2.journal", 80 * mb, 20);
        file("id/user-1000@3.journal", 150 * mb, 10);
        file("id/notes.txt", 500 * mb, 99);
        SystemJunk junk = new SystemJunk(dir, dir, cmd -> {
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
