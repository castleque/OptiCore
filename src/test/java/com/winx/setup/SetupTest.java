package com.winx.setup;

import com.winx.core.Settings;
import com.winx.core.SettingsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SetupTest {

    @TempDir Path dir;

    /** A folder like the one jpackage makes. */
    private Path program(String name, String version) throws IOException {
        Path p = dir.resolve(name);
        Files.createDirectories(p.resolve("app"));
        Files.createDirectories(p.resolve("runtime/bin"));
        Files.writeString(p.resolve("OptiCore.exe"), "exe " + version);
        Files.writeString(p.resolve("app/winx.jar"), "jar " + version);
        Files.writeString(p.resolve("runtime/bin/java.dll"), "dll " + version);
        return p;
    }

    private static Setup.Problem.Kind refused(Path folder) {
        try {
            Setup.checkFolder(folder);
            return null;
        } catch (Setup.Problem p) {
            return p.kind;
        }
    }

    @Test
    void aNewOrEmptyFolderWillDo() throws IOException {
        assertNull(refused(dir.resolve("new/OptiCore")));
        Files.createDirectories(dir.resolve("empty"));
        assertNull(refused(dir.resolve("empty")));
    }

    @Test
    void aFolderWithOtherFilesIsRefusedBecauseRemovalDeletesIt() throws IOException {
        Files.createDirectories(dir.resolve("docs"));
        Files.writeString(dir.resolve("docs/thesis.docx"), "years of work");
        assertEquals(Setup.Problem.Kind.NOT_EMPTY, refused(dir.resolve("docs")));
        assertEquals(Setup.Problem.Kind.EMPTY, refused(Path.of("")));
        assertEquals(Setup.Problem.Kind.RELATIVE, refused(Path.of("OptiCore")));
    }

    @Test
    void aFolderJavaCannotStartFromIsRefused() {
        String cp = System.getProperty("sun.jnu.encoding");
        try {
            System.setProperty("sun.jnu.encoding", "windows-1252");
            assertEquals(Setup.Problem.Kind.LETTERS, refused(dir.resolve("Мои программы")));
            assertNull(refused(dir.resolve("My Apps")));
            System.setProperty("sun.jnu.encoding", "windows-1251");
            assertNull(refused(dir.resolve("Мои программы")), "Cyrillic is fine on a Russian Windows");
            assertEquals(Setup.Problem.Kind.LETTERS, refused(dir.resolve("Өңүр")), "Kyrgyz letters are not");
        } finally {
            System.setProperty("sun.jnu.encoding", cp);
        }
    }

    @Test
    void anEarlierInstallationIsReplacedAndOtherFilesInItStay() throws IOException {
        Path from = program("new", "13.6");
        Path to = program("installed", "13.5");
        Files.writeString(to.resolve("notes.txt"), "mine");
        Files.writeString(to.resolve("app/old-library.jar"), "gone in 13.6");
        assertNull(refused(to));

        List<Double> steps = new ArrayList<>();
        Setup.copyProgram(from, to, steps::add);

        assertEquals("exe 13.6", Files.readString(to.resolve("OptiCore.exe")));
        assertEquals("dll 13.6", Files.readString(to.resolve("runtime/bin/java.dll")));
        assertFalse(Files.exists(to.resolve("app/old-library.jar")), "the files of the old version go");
        assertEquals("mine", Files.readString(to.resolve("notes.txt")));
        assertEquals(1.0, steps.getLast());
        for (int i = 1; i < steps.size(); i++) assertTrue(steps.get(i) >= steps.get(i - 1), "the bar never goes back");
    }

    @Test
    void theProgramIsCopiedIntoAFreshFolder() throws IOException {
        Path to = dir.resolve("Programs/OptiCore");
        Setup.copyProgram(program("new", "13.6"), to, f -> {});
        assertTrue(Setup.isProgram(to));
        assertEquals(List.of("OptiCore.exe", "app", "runtime"),
                Setup.programNames(to).stream().map(Path::toString).sorted().toList());
    }

    @Test
    void theFirstStartGetsTheChosenLanguageAndTheme() throws IOException {
        Path file = dir.resolve("data/settings.json");
        Setup.saveSettings(file, new Setup.Choice("ky", true, dir, true, true, false));
        Settings s = new SettingsStore(file).load();
        assertEquals("ky", s.ui.language);
        assertTrue(s.ui.lightTheme);
        assertFalse(s.autostart);
        assertEquals("ky", s.sorter.folderLanguage, "a new user gets the folders in their language");
    }

    @Test
    void anEarlierUserKeepsTheNamesOfTheirFolders() throws IOException {
        Path file = dir.resolve("data/settings.json");
        Files.createDirectories(file.getParent());
        SettingsStore store = new SettingsStore(file);
        Settings before = store.load();
        before.ui.language = "ru";
        before.sorter.folderLanguage = "ru";
        before.ui.pixelFont = false;
        store.save(before);

        Setup.saveSettings(file, new Setup.Choice("en", false, dir, true, true, true));
        Settings s = store.load();
        assertEquals("en", s.ui.language);
        assertEquals("ru", s.sorter.folderLanguage);
        assertFalse(s.ui.pixelFont, "the rest of the settings stays");
    }

    @Test
    void theNameOfTheRemoveShortcutIsInTheLanguageOfTheUser() {
        assertEquals("Удалить OptiCore", Setup.removeName("ru"));
        assertEquals("Uninstall OptiCore", Setup.removeName("en"));
        assertEquals("OptiCore өчүрүү", Setup.removeName("ky"));
    }
}
