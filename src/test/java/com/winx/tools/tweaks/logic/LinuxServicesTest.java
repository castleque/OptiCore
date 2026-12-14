package com.winx.tools.tweaks.logic;

import com.winx.core.Os;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Background services and the power mode of Linux. */
class LinuxServicesTest {

    @TempDir Path dir;
    private final Map<String, String> units = new LinkedHashMap<>();
    private final List<String> asked = new ArrayList<>();
    private boolean password = true;

    private LinuxServices services() {
        return new LinuxServices(cmd -> cmd[0].equals("lpstat") ? "" : units.entrySet().stream()
                .map(e -> "Id=" + e.getKey() + "\nUnitFileState=" + e.getValue() + "\n").collect(Collectors.joining("\n")),
                (script, a) -> {
                    asked.add("off:" + a[0] + " on:" + a[1]);
                    if (!password) return false;
                    for (String u : a[0].split(" ")) units.computeIfPresent(u, (k, v) -> "disabled");
                    for (String u : a[1].split(" ")) units.computeIfPresent(u, (k, v) -> "enabled");
                    return true;
                }, dir);
    }

    private static LinuxServices.Entry entry(LinuxServices s, String id) {
        return s.list().stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void onlyInstalledServicesAreShown() throws Exception {
        units.put("cups.service", "disabled");
        units.put("cups.socket", "enabled");
        units.put("bluetooth.service", "enabled");
        units.put("nginx.service", "disabled");
        units.put("docker.service", "masked");
        units.put("mysql.service", "");
        Files.createDirectories(dir.resolve("bluetooth/hci0"));
        LinuxServices s = services();
        assertEquals(List.of("cups", "bluetooth", "nginx"), s.list().stream().map(LinuxServices.Entry::id).toList());
        assertTrue(entry(s, "cups").enabled());
        assertTrue(entry(s, "cups").spare(), "no printer");
        assertFalse(entry(s, "bluetooth").spare());
        assertFalse(entry(s, "nginx").enabled());
        assertEquals(List.of(), new LinuxServices(cmd -> null, null, dir).list());
    }

    @Test
    void whatWasOnComesBack() throws Exception {
        units.put("docker.service", "enabled");
        units.put("docker.socket", "enabled");
        units.put("containerd.service", "disabled");
        units.put("nginx.service", "disabled");
        LinuxServices s = services();
        UndoStore undo = new UndoStore(dir.resolve("undo.json"));

        Map<LinuxServices.Entry, Boolean> wanted = new LinkedHashMap<>();
        wanted.put(entry(s, "docker"), false);
        wanted.put(entry(s, "nginx"), true);
        assertEquals(List.of(), s.set(undo, wanted));
        assertEquals("true", undo.original("service:docker"));
        assertEquals(List.of(), s.set(undo, Map.of(entry(s, "docker"), true)));
        assertEquals(List.of("off:docker.service docker.socket on:nginx.service", "off: on:docker.service docker.socket"), asked);
        assertEquals("disabled", units.get("containerd.service"));
        assertEquals(Map.of(), undo.all("service:docker"));
        assertEquals(Map.of(), undo.all("service-units:docker"));

        password = false;
        assertNull(s.set(undo, Map.of(entry(s, "docker"), false)));
        assertEquals(Map.of(), undo.all("service:docker"));
    }

    @Test
    void aForeignUnitInTheSavedFileIsNotStarted() throws Exception {
        units.put("nginx.service", "disabled");
        UndoStore undo = new UndoStore(null);
        undo.before("service-units:nginx", "evil.service ; rm");
        LinuxServices s = services();
        s.set(undo, Map.of(entry(s, "nginx"), true));
        assertEquals(List.of("off: on:nginx.service"), asked);
    }

    @Test
    void nothingImportantIsOffered() {
        Set<String> all = new HashSet<>();
        for (LinuxServices.Kind k : LinuxServices.KINDS) {
            for (String u : k.units()) {
                assertTrue(all.add(u), "twice: " + u);
                assertTrue(u.matches("[A-Za-z0-9-]+\\.(service|socket|path)"), u);
                assertFalse(u.matches("(?i)(systemd|dbus|polkit|gdm|sddm|lightdm|ufw|firewalld|apparmor|unattended|packagekit|ssh|NetworkManager\\.).*"), u);
            }
        }
    }

    @Test
    void powerModes() {
        String[] active = {"balanced"};
        LinuxPower p = new LinuxPower(cmd -> {
            if (!cmd[3].startsWith("org.")) return "";
            if (cmd[2].equals("set-property")) active[0] = cmd[8];
            return cmd[6].equals("Profiles") ? "aa{sv} 2 2 \"Profile\" s \"power-saver\" \"Driver\" s \"x\" 2 \"Profile\" s \"balanced\" \"Driver\" s \"x\"" : "s \"" + active[0] + "\"";
        });
        assertEquals(new LinuxPower.State(List.of(LinuxPower.Mode.SAVER, LinuxPower.Mode.BALANCED), LinuxPower.Mode.BALANCED), p.read());
        assertEquals(LinuxPower.Mode.SAVER, p.set(LinuxPower.Mode.SAVER).active());
        assertNull(new LinuxPower(cmd -> null).read());
    }

    /** On the throwaway computer of GitHub: Docker really goes off and comes back, the power mode really changes. */
    @Test
    @EnabledIfEnvironmentVariable(named = "OPTICORE_SYSTEMD", matches = "1")
    void onARealSystem() throws Exception {
        LinuxServices s = LinuxServices.current(false);
        UndoStore undo = new UndoStore(dir.resolve("undo.json"));
        LinuxServices.Entry docker = entry(s, "docker");
        assertTrue(docker.enabled());
        assertEquals(List.of(), s.set(undo, Map.of(docker, false)));
        assertEquals("inactive", Os.output(5, "systemctl", "is-active", "docker.service").strip());
        assertEquals("inactive", Os.output(5, "systemctl", "is-active", "docker.socket").strip());
        assertEquals(List.of(), s.set(undo, Map.of(entry(s, "docker"), true)));
        assertEquals(docker.running(), entry(s, "docker").running());
        assertEquals("active", Os.output(5, "systemctl", "is-active", "docker.service").strip());

        LinuxPower p = new LinuxPower(cmd -> Os.output(15, cmd));
        assertEquals(LinuxPower.Mode.BALANCED, p.read().active());
        assertEquals(LinuxPower.Mode.SAVER, p.set(LinuxPower.Mode.SAVER).active());
        assertEquals(LinuxPower.Mode.BALANCED, p.set(LinuxPower.Mode.BALANCED).active());
    }
}
