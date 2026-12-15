package com.winx.tools.tweaks.logic;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.winx.tools.tweaks.logic.Registry.Hive.HKCU;
import static com.winx.tools.tweaks.logic.Registry.Hive.HKLM;
import static org.junit.jupiter.api.Assertions.*;

/** 12.9: every installed app in «Выпиливание», Edge with its own setup.exe, the menu delay picker. */
class RemovalTest {

    @Test
    void allInstalledAppsAreShownExceptWhatWindowsNeeds() {
        String json = "[{\"Name\":\"5319275A.WhatsAppDesktop\",\"Title\":\"WhatsApp\",\"Bytes\":229000000},"
                + "{\"Name\":\"Microsoft.WindowsStore\",\"Title\":\"Microsoft Store\",\"Bytes\":1},"
                + "{\"Name\":\"Microsoft.LanguageExperiencePackru-RU\",\"Title\":\"Пакет\",\"Bytes\":1},"
                + "{\"Name\":\"Microsoft.MicrosoftEdge.Stable\",\"Title\":\"Edge\",\"Bytes\":1},"
                + "{\"Name\":\"MicrosoftCorporationII.WinAppRuntime.Main.2\",\"Title\":\"x\",\"Bytes\":1},"
                + "{\"Name\":\"Microsoft.BingNews\",\"Title\":\"News\",\"Bytes\":5},"
                + "{\"Name\":\"Microsoft.WindowsCalculator\",\"Title\":\"Калькулятор Windows\",\"Bytes\":19000000},"
                + "{\"Name\":\"WinRAR.ShellExtension\",\"Title\":\"\",\"Bytes\":28000},"
                + "{\"Name\":\"bad'; rm\",\"Title\":\"x\",\"Bytes\":1}]";
        List<Debloat.Installed> l = Debloat.others(json);
        assertEquals(List.of("WhatsApp", "Калькулятор Windows", "WinRAR.ShellExtension"), l.stream().map(Debloat.Installed::title).toList());
        assertEquals(229000000L, l.get(0).bytes());
        assertFalse(Debloat.removeOne("Microsoft.WindowsStore"), "the Store is never removed");
    }

    @Test
    void appsRemovedFromTheFullListAreRemembered() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("undo");
        UndoStore undo = new UndoStore(dir.resolve("u.json"));
        undo.before("app:5319275A.WhatsAppDesktop", "WhatsApp");
        undo.before("app:Microsoft.BingNews", "removed");
        List<Debloat.App> r = Debloat.removed(undo, java.util.Set.of("Other"));
        assertEquals(List.of("Новости (Microsoft Start)", "WhatsApp"), r.stream().map(Debloat.App::title).toList());
    }

    @Test
    void edgeGoesOnlyByItsOwnSetup() {
        FakeRegistry reg = new FakeRegistry();
        assertNull(Edge.removeCommands(reg));
        reg.set(HKLM, Edge.UNINSTALL, "UninstallString", "\"C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\159.0.4402.55\\Installer\\setup.exe\" --uninstall --msedge --channel=stable --system-level --verbose-logging");
        List<String> c = Edge.removeCommands(reg);
        assertEquals("\"C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\159.0.4402.55\\Installer\\setup.exe\" --uninstall --msedge --channel=stable --system-level --verbose-logging --force-uninstall", c.get(0));
        assertTrue(c.get(1).contains("DoNotUpdateToEdgeWithChromium"));
        reg.set(HKLM, Edge.UNINSTALL, "UninstallString", "\"C:\\Temp\\evil.exe\" --uninstall");
        assertNull(Edge.removeCommands(reg));
        reg.set(HKLM, Edge.UNINSTALL, "UninstallString", "\"C:\\x&del\\Microsoft\\Edge\\Application\\1.0\\Installer\\setup.exe\"");
        assertNull(Edge.removeCommands(reg));
        assertTrue(Edge.browser("Helium.SSZ", "Helium"));
        assertFalse(Edge.browser("Microsoft Edge", "Microsoft Edge"));
        assertFalse(Edge.browser("IEXPLORE.EXE", "Internet Explorer"));
        assertTrue(Edge.HELIUM.startsWith("https://"));
    }

    @Test
    void menuDelayIsWrittenAndToldToWindows() {
        FakeRegistry reg = new FakeRegistry();
        assertEquals(MenuDelay.WINDOWS, MenuDelay.read(reg));
        List<Integer> told = new ArrayList<>();
        MenuDelay.set(reg, 20, ms -> told.add(ms));
        assertEquals("20", reg.get(HKCU, MenuDelay.KEY, MenuDelay.NAME));
        assertEquals(20, MenuDelay.read(reg));
        assertEquals(List.of(20), told);
        assertThrows(IllegalArgumentException.class, () -> MenuDelay.set(reg, -1, ms -> true));
        reg.set(HKCU, MenuDelay.KEY, MenuDelay.NAME, "junk");
        assertEquals(MenuDelay.WINDOWS, MenuDelay.read(reg));
        assertTrue(MenuDelay.CHOICES.containsAll(List.of(0, 20, 400)));
    }

    @Test
    void newSwitchesAreInTheirSections() {
        assertEquals(Section.CUSTOM, TweakCatalog.find("welcome-tips-off").orElseThrow().section());
        assertEquals(Section.PRIVACY, TweakCatalog.find("diagtrack-off").orElseThrow().section());
        assertEquals(Section.BACKGROUND, TweakCatalog.find("early-features-off").orElseThrow().section());
        assertTrue(TweakCatalog.find("diagtrack-off").orElseThrow().admin());
        assertTrue(TweakCatalog.find("menu-delay").isEmpty(), "the picker replaced it");
        assertTrue(TweakCatalog.retired().stream().anyMatch(t -> t.id().equals("menu-delay")), "an earlier change can still be undone");
    }
}
