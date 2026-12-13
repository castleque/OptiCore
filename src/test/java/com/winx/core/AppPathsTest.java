package com.winx.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The data folder, including the move from the old name of the program (WINX). */
class AppPathsTest {

    @TempDir
    Path base;

    @Test
    void oldWinxFolderIsRenamedWithItsFiles() throws Exception {
        Path old = Files.createDirectories(base.resolve("WINX/actions"));
        Files.writeString(base.resolve("WINX/settings.json"), "{}");
        Files.writeString(old.resolve("20261210-120000-sort.json"), "{}");
        Files.writeString(base.resolve("WINX/winx.lock"), "");

        Path dir = AppPaths.dataDirIn(base);
        assertEquals(base.resolve("OptiCore"), dir);
        assertFalse(Files.exists(base.resolve("WINX")));
        assertTrue(Files.exists(dir.resolve("settings.json")));
        assertTrue(Files.exists(dir.resolve("actions/20261210-120000-sort.json")), "undo journals carry over");
        assertFalse(Files.exists(dir.resolve("winx.lock")), "stale lock is dropped");
    }

    @Test
    void existingOptiCoreFolderWins() throws Exception {
        Files.createDirectories(base.resolve("WINX"));
        Files.createDirectories(base.resolve("OptiCore"));
        assertEquals(base.resolve("OptiCore"), AppPaths.dataDirIn(base));
        assertTrue(Files.exists(base.resolve("WINX")), "nothing is merged or deleted");
    }

    @Test
    void freshInstallUsesOptiCore() {
        assertEquals(base.resolve("OptiCore"), AppPaths.dataDirIn(base));
    }
}
