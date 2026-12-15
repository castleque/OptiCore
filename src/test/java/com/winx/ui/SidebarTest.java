package com.winx.ui;

import com.winx.core.Settings;
import com.winx.core.SettingsStore;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Sections of the menu fold away and come back; what is folded is remembered. */
class SidebarTest {

    @TempDir Path dir;

    @BeforeAll
    static void toolkit() {
        try {
            Platform.startup(() -> {});
        } catch (IllegalStateException already) {
            // another test started it
        }
    }

    private static <T> T fx(java.util.concurrent.Callable<T> c) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(c.call());
            } catch (Exception e) {
                f.completeExceptionally(e);
            }
        });
        return f.get(10, TimeUnit.SECONDS);
    }

    @Test
    void sectionsFoldAndOpenWhenNeeded() throws Exception {
        Set<String> folded = new LinkedHashSet<>(Set.of("TOOLS"));
        int[] saved = {0};
        List<String> opened = new java.util.ArrayList<>();
        Sidebar s = fx(() -> new Sidebar(List.of(new Sidebar.Entry("overview", "ОБЗОР", null),
                Sidebar.Entry.section("OPTIMIZATION", "ОПТИМИЗАЦИЯ"), new Sidebar.Entry("cleaner", "ОЧИСТКА", null),
                Sidebar.Entry.section("TOOLS", "ИНСТРУМЕНТЫ"), new Sidebar.Entry("sorter", "СОРТИРОВКА", null)),
                List.of(new Sidebar.Entry("settings", "НАСТРОЙКИ", null)), "v1", opened::add, folded, () -> saved[0]++));
        assertTrue(fx(() -> s.folded("TOOLS")));
        fx(() -> { s.fold("OPTIMIZATION", true); return 0; });
        assertEquals(Set.of("TOOLS", "OPTIMIZATION"), folded);
        assertEquals(1, saved[0]);
        fx(() -> { s.select("sorter"); return 0; }); // Ctrl+key or a card of the Overview
        assertEquals(Set.of("OPTIMIZATION"), folded);
        assertEquals(List.of("sorter"), opened);
        fx(() -> { s.select("settings"); return 0; });
        assertEquals(Set.of("OPTIMIZATION"), folded);
        fx(() -> { s.fold("OPTIMIZATION", true); return 0; }); // already folded: nothing to save
        assertEquals(2, saved[0]);
    }

    @Test
    void theSettingsRememberIt() {
        SettingsStore store = new SettingsStore(dir.resolve("settings.json"));
        Settings s = store.load();
        assertTrue(s.ui.foldedSections.isEmpty());
        s.ui.foldedSections.add("TOOLS");
        store.save(s);
        assertEquals(Set.of("TOOLS"), store.load().ui.foldedSections);
    }
}
