package com.winx.tools.tweaks.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Programs that start by themselves on Linux, and the answers of systemd-analyze. */
class LinuxStartTest {

    @TempDir Path dir;

    private LinuxAutostart autostart(String desktop) {
        return new LinuxAutostart(dir.resolve("own"), List.of(dir.resolve("shared")), desktop);
    }

    private Path file(String folder, String name, String text) throws IOException {
        return Files.writeString(Files.createDirectories(dir.resolve(folder)).resolve(name), text);
    }

    private static List<String> names(LinuxAutostart a) {
        return a.list().entries().stream().map(e -> e.name() + (e.enabled() ? "+" : "-")).toList();
    }

    @Test
    void showsWhatReallyStartsHere() throws IOException {
        file("own", "telegram.desktop", "[Desktop Entry]\nName=Telegram\nName[ru]=Телеграм\nExec=telegram -autostart\n[Desktop Action x]\nName=Other\nHidden=true\n");
        file("own", "gone.desktop", "[Desktop Entry]\nHidden=true\n");
        file("own", "gnome-off.desktop", "[Desktop Entry]\nName=Discord\nExec=discord\nX-GNOME-Autostart-enabled=false\n");
        file("shared", "kde.desktop", "[Desktop Entry]\nName=KDE only\nExec=k\nOnlyShowIn=KDE;\n");
        file("shared", "no-program.desktop", "[Desktop Entry]\nName=Missing\nExec=m\nTryExec=/no/such/program\n");
        file("shared", "printer.desktop", "[Desktop Entry]\nName=Printers\nExec=system-config-printer-applet\n");
        file("shared", "settings.desktop", "[Desktop Entry]\nName=Settings part\nExec=s\nNoDisplay=true\n");
        file("shared", "nm-applet.desktop", "[Desktop Entry]\nName=Network\nExec=nm-applet\n");
        file("shared", "readme.txt", "x");

        LinuxAutostart gnome = autostart("ubuntu:GNOME");
        assertEquals(List.of("Discord-", "Printers+", "Телеграм+"), names(gnome));
        assertEquals(List.of("Network", "Settings part"), gnome.list().system());
        assertEquals(List.of("Discord+", "KDE only+", "Printers+", "Телеграм+"), names(autostart("KDE"))); // the GNOME line means nothing there
        assertEquals(List.of(), new LinuxAutostart(dir.resolve("none"), List.of(), null).list().entries());
    }

    @Test
    void switchesOffAndBackWithoutTouchingTheSystem() throws IOException {
        String system = "[Desktop Entry]\nName=Printers\nExec=p\n\n[Other]\nHidden=false\n";
        String mine = "[Desktop Entry]\r\nName=Chat\r\nExec=chat\r\nX-GNOME-Autostart-enabled=false\r\n";
        Path shared = file("shared", "p.desktop", system);
        Path own = file("own", "c.desktop", mine);
        LinuxAutostart a = autostart("GNOME");
        UndoStore undo = new UndoStore(dir.resolve("undo.json"));
        List<LinuxAutostart.Entry> all = a.list().entries(); // Chat is off, Printers is on

        assertEquals(List.of(), a.set(undo, Map.of(all.get(0), true, all.get(1), false)));
        assertEquals(List.of("Chat+", "Printers-"), names(a));
        assertEquals(system, Files.readString(shared));
        assertEquals("false", undo.original("autostart:c.desktop"));
        assertEquals("true", undo.original("autostart:p.desktop"));
        assertEquals("[Desktop Entry]\r\nName=Chat\r\nExec=chat\r\n", Files.readString(own));

        all = a.list().entries();
        assertEquals(List.of(), a.set(undo, Map.of(all.get(0), false, all.get(1), true)));
        assertEquals(List.of("Chat-", "Printers+"), names(a));
        assertFalse(Files.exists(dir.resolve("own/p.desktop")), "the user's copy is not needed any more");
        assertNull(undo.original("autostart:c.desktop"));
        assertNull(undo.original("autostart:p.desktop"));
        assertTrue(Files.readString(own).startsWith("[Desktop Entry]\r\nHidden=true\nName=Chat"));
    }

    @Test
    void onlyTheStateOfTheEntryChanges() {
        assertEquals("# a\n[Desktop Entry]\nHidden=true\nExec=x\n", LinuxAutostart.switched("# a\n[Desktop Entry]\nExec=x\nHidden=false\n", false));
        assertEquals("[Desktop Entry]\nExec=x\n[Desktop Action a]\nHidden=true", LinuxAutostart.switched("[Desktop Entry]\nHidden=true\nExec=x\n[Desktop Action a]\nHidden=true", true));
    }

    @Test
    void readsTheStartOfTheSystem() {
        String time = "Startup finished in 4.103s (firmware) + 2.5s (loader) + 1.2s (kernel) + 3.8s (initrd) + 3min 5.250s (userspace) = 3min 16.853s \ngraphical.target reached after 1min 5.1s in userspace.\n";
        String blame = "     1min 2.020s plymouth-quit-wait.service\n5.400s snapd.service\n 2.001s dev-nvme0n1p2.device\n 900ms my own.service\n  812ms lenovo.service\n   95ms ufw.service\n";
        String chain = "The time when unit became active or started is printed after the \"@\" character.\n\ngraphical.target @1min 5.1s\n└─multi-user.target @1min 5.1s\n  └─snapd.service @2.1s +5.4s\n    └─basic.target @2.0s\n";
        BootTime b = BootTime.read(cmd -> switch (cmd[cmd.length - 1]) {
            case "time" -> time;
            case "blame" -> blame;
            case "critical-chain" -> chain;
            default -> "Id=lenovo.service\nDescription=Lenovo fan control\n";
        });
        assertEquals(76_703, b.totalMs()); // without the jobs that went on in the background
        assertEquals(List.of(4103L, 2500L, 5000L, 65_100L), List.copyOf(b.parts().values()));
        assertEquals(List.of("plymouth-quit-wait.service", "snapd.service", "lenovo.service"), b.services().stream().map(BootTime.Service::name).toList());
        assertEquals(List.of(false, true, false), b.services().stream().map(BootTime.Service::holds).toList());
        assertEquals("Lenovo fan control", b.services().get(2).about());

        assertTrue(BootTime.parse(time, blame, "graphical.target @7.4s\n`-multi-user.target @7.4s\n  `-snapd.service @2.1s +5.4s\n").services().get(1).holds());
        assertNull(BootTime.read(cmd -> null));
        assertNull(BootTime.parse("", null, null)); // not finished yet
        assertEquals(1500, BootTime.parse("Startup finished in 1.5s (userspace)", null, null).totalMs());
    }
}
