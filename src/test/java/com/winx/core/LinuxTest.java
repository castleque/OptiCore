package com.winx.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** What the program does differently on Linux. */
class LinuxTest {

    @Test
    void downloadsFolderComesFromTheDesktop() {
        assertEquals(Path.of("/home/a/Загрузки"), AppPaths.xdgDownloads("# x\nXDG_DESKTOP_DIR=\"$HOME/Стол\"\nXDG_DOWNLOAD_DIR=\"$HOME/Загрузки\"\n", "/home/a"));
        assertNull(AppPaths.xdgDownloads("XDG_DOWNLOAD_DIR=\"$HOME/\"\n", "/home/a"), "the home folder itself means there is no such folder");
        assertNull(AppPaths.xdgDownloads("", "/home/a"));
    }

    @Test
    void timerRunsTheProgramWithItsFlag() {
        assertEquals("opticore-autosort", TaskScheduler.unit("OptiCore AutoSort"));
        assertTrue(TaskScheduler.serviceText("OptiCore AutoSort", "/home/a/My 100% $x/OptiCore", "--auto-sort")
                .contains("ExecStart=\"/home/a/My 100%% $$x/OptiCore\" --auto-sort\n"));
    }

    @Test
    void trashKeepsWhereTheFileCameFrom(@TempDir Path dir) throws Exception {
        LinuxTrash trash = new LinuxTrash(dir.resolve("Trash"));
        assertEquals(0, trash.query().items());
        Path a = Files.writeString(Files.createDirectories(dir.resolve("one")).resolve("файл 1.txt"), "12345");
        Path b = Files.writeString(Files.createDirectories(dir.resolve("two")).resolve("файл 1.txt"), "123");
        assertTrue(trash.move(a));
        assertTrue(trash.move(b));
        assertFalse(Files.exists(a));
        assertEquals("12345", Files.readString(dir.resolve("Trash/files/файл 1.txt")));
        assertEquals("123", Files.readString(dir.resolve("Trash/files/файл 1.txt.2")));
        String note = Files.readString(dir.resolve("Trash/info/файл 1.txt.trashinfo"));
        assertTrue(note.startsWith("[Trash Info]\nPath="), note);
        assertTrue(note.contains("%D1%84%D0%B0%D0%B9%D0%BB%201.txt\nDeletionDate=2"), note);
        assertEquals(new RecycleBinApi.Info(8, 2), trash.query());
        assertFalse(trash.move(dir.resolve("missing")));
        assertTrue(trash.empty());
        assertEquals(0, Files.list(dir.resolve("Trash/info")).count());
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void emptyingTheTrashDoesNotFollowLinks(@TempDir Path dir) throws Exception {
        Path mine = Files.writeString(Files.createDirectories(dir.resolve("mine")).resolve("keep.txt"), "x");
        Path files = Files.createDirectories(dir.resolve("Trash/files"));
        Files.createSymbolicLink(files.resolve("link"), mine.getParent());
        assertTrue(new LinuxTrash(dir.resolve("Trash")).empty());
        assertTrue(Files.exists(mine));
    }

    /** A real timer of this user: only where the check asks for it. */
    @Test
    @EnabledIfEnvironmentVariable(named = "OPTICORE_SYSTEMD", matches = "1")
    void timerIsSetChangedAndRemoved() {
        String list = "systemctl --user list-timers --all opticore-check.timer";
        assertNull(TaskScheduler.registerTimer("OptiCore Check", "Fri *-*-* 18:00:00", "/bin/true", "--auto-sort"));
        assertTrue(Os.output(10, list.split(" ")).contains("18:00:00"));
        assertNull(TaskScheduler.registerTimer("OptiCore Check", "*-*-* 03:30:00", "/bin/true", "--auto-sort"));
        assertTrue(Os.output(10, list.split(" ")).contains("03:30:00"));
        assertNull(TaskScheduler.remove("OptiCore Check"));
        assertFalse(Os.output(10, list.split(" ")).contains("03:30:00"));
        assertNull(TaskScheduler.remove("OptiCore Check"), "removing twice is not an error");
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void textsNameTheRightSystem() {
        assertEquals("Корзина Linux", L.tr("Корзина Windows"));
    }
}
