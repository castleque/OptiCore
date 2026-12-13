package com.winx.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Settings survive a restart, and a broken file never stops the program. */
class SettingsStoreTest {

    @TempDir
    Path dir;

    @Test
    void missingFileGivesDefaults() {
        Settings s = new SettingsStore(dir.resolve("settings.json")).load();
        assertTrue(s.ui.bootSequence);
        assertFalse(s.ui.scanlines);
        assertEquals(2, s.ui.statusBarRefreshSec);
        assertNull(s.window.x);
    }

    @Test
    void savesAndLoadsBack() {
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Settings s = new Settings();
        s.ui.scanlines = true;
        s.window.x = 120.0;
        s.window.width = 1400;
        store.save(s);

        Settings loaded = store.load();
        assertTrue(loaded.ui.scanlines);
        assertEquals(120.0, loaded.window.x);
        assertEquals(1400, loaded.window.width);
        assertFalse(Files.exists(dir.resolve("settings.json.tmp")), "temp file must be moved into place");
    }

    @Test
    void brokenFileIsQuarantinedAndDefaultsUsed() throws Exception {
        Path file = dir.resolve("settings.json");
        Files.writeString(file, "{ this is not json ");
        Settings s = new SettingsStore(file).load();

        assertTrue(s.ui.bootSequence);
        assertTrue(Files.exists(dir.resolve("settings.json.broken")));
        assertFalse(Files.exists(file));
    }

    @Test
    void missingFieldsKeepDefaultsAndValuesAreClamped() throws Exception {
        Path file = dir.resolve("settings.json");
        Files.writeString(file, "{ \"ui\": { \"statusBarRefreshSec\": 0 } }");
        Settings s = new SettingsStore(file).load();

        assertTrue(s.ui.bootSequence, "field absent from file keeps its default");
        assertEquals(2, s.ui.statusBarRefreshSec, "out-of-range value is clamped");
        assertNotNull(s.window);
    }
}
