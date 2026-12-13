package com.winx.tools.cleaner;

import com.winx.tools.cleaner.logic.CleanCategory;
import com.winx.tools.cleaner.logic.Cleaner;
import com.winx.tools.cleaner.logic.Roots;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The part of the cleaner that runs with administrator rights touches only the known folders. */
class AdminCleanTest {

    @TempDir Path dir;

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void onlyKnownAdminCategories() {
        assertNotNull(AdminClean.category("temp-windows"));
        assertNull(AdminClean.category("temp-user"), "cleaned in the window itself");
        assertNull(AdminClean.category("C:\\"));
        assertEquals("unknown category", AdminClean.run(List.of(AdminClean.FLAG + "..\\..")));
        assertEquals("\"C:\\O C\\OptiCore.exe\" --clean-only=temp-windows --min-age=24",
                AdminClean.command("C:\\O C\\OptiCore.exe", AdminClean.category("temp-windows"), 24));
    }

    /** %WINDIR% points at a test folder: the fresh file stays, the old one goes, and the report says so. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void cleansWindowsTempByTheSameRules() throws Exception {
        Path temp = Files.createDirectories(dir.resolve("Temp"));
        Path old = Files.write(temp.resolve("old.log"), new byte[1000]);
        Files.setLastModifiedTime(old, FileTime.from(Instant.now().minus(Duration.ofDays(3))));
        Path fresh = Files.write(temp.resolve("fresh.log"), new byte[10]);
        CleanCategory c = AdminClean.category("temp-windows");
        Cleaner cleaner = new Cleaner(Roots.environment(Map.of("WINDIR", dir.toString())), true, Set.of(), Duration.ofHours(24),
                Clock.systemUTC(), Cleaner.RecycleBin.WINDOWS);
        AdminClean.Report r = AdminClean.parse("x\r\n" + AdminClean.clean(cleaner, c) + "\r\n");
        assertEquals(new AdminClean.Report(1000, 1, 0), r);
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(fresh));
        assertNull(AdminClean.parse("no rights"));
    }
}
