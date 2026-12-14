package com.winx.tools.tweaks.logic;

import com.winx.core.AppLog;
import com.winx.core.Os;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/**
 * Background services of Linux that many people can do without. Only the ones listed here are offered: nothing that
 * protects the system, updates it or signs the user in. They are switched with {@code systemctl enable/disable --now}.
 */
public final class LinuxServices {

    /** Runs /bin/sh -c with these arguments as root. */
    public interface Root {
        /** @return false when the user did not give the password */
        boolean run(String script, String... args) throws IOException, InterruptedException;
    }

    /** @param units what belongs together; the first one is the service itself */
    record Kind(String id, String title, String about, List<String> units) {}

    /**
     * @param spare   the device it works for was not found on this computer
     * @param running units of it that start with the system now
     */
    public record Entry(String id, String title, String about, boolean enabled, boolean spare, List<String> units, List<String> running) {

        /** Key in {@link UndoStore}. */
        public String undoKey() {
            return "service:" + id;
        }

        private String unitsKey() {
            return "service-units:" + id;
        }
    }

    static final List<Kind> KINDS = List.of(
            new Kind("cups", tr("Печать"), tr("Нужна, только если вы печатаете на принтере."), List.of("cups.service", "cups.socket", "cups.path", "cups-browsed.service")),
            new Kind("bluetooth", "Bluetooth", tr("Нужен для беспроводных наушников, мышей и геймпадов."), List.of("bluetooth.service")),
            new Kind("modem", tr("Мобильные модемы"), tr("Нужны, только если интернет идёт через модем с SIM-картой."), List.of("ModemManager.service")),
            new Kind("avahi", tr("Поиск устройств в домашней сети"), tr("Сам находит сетевые принтеры, телевизоры и другие компьютеры. Обычный интернет работает и без него."), List.of("avahi-daemon.service", "avahi-daemon.socket")),
            new Kind("wait-online", tr("Ожидание интернета при включении"), tr("Из-за него компьютер может включаться дольше. Не выключайте, если при входе подключаются сетевые папки."), List.of("NetworkManager-wait-online.service")),
            new Kind("samba", tr("Общие папки для Windows (Samba)"), tr("Нужны, если другие компьютеры открывают папки на этом."), List.of("smbd.service", "nmbd.service", "smb.service", "nmb.service")),
            new Kind("docker", "Docker", tr("Нужен для контейнеров. Работающие контейнеры остановятся."), List.of("docker.service", "docker.socket", "containerd.service")),
            new Kind("libvirt", tr("Виртуальные машины (libvirt)"), tr("Нужны для программ вроде «Виртуальные машины» и virt-manager."), List.of("libvirtd.service", "libvirtd.socket", "libvirtd-ro.socket", "libvirtd-admin.socket")),
            new Kind("mysql", "MySQL", tr("База данных. Нужна, если на этом компьютере работает сайт или вы программируете."), List.of("mysql.service")),
            new Kind("mariadb", "MariaDB", tr("База данных. Нужна, если на этом компьютере работает сайт или вы программируете."), List.of("mariadb.service")),
            new Kind("postgresql", "PostgreSQL", tr("База данных. Нужна, если на этом компьютере работает сайт или вы программируете."), List.of("postgresql.service")),
            new Kind("apache", "Apache", tr("Сервер сайтов. Нужен, если на этом компьютере работает сайт или вы программируете."), List.of("apache2.service", "httpd.service")),
            new Kind("nginx", "nginx", tr("Сервер сайтов. Нужен, если на этом компьютере работает сайт или вы программируете."), List.of("nginx.service")));

    /** $1 = units to switch off, $2 = units to switch on, both with spaces between them. */
    private static final String SCRIPT = "[ -z \"$1\" ] || systemctl disable --now $1; [ -z \"$2\" ] || systemctl enable --now $2; exit 0";

    private final Function<String[], String> run;
    private final Root root;
    private final Path sys;

    LinuxServices(Function<String[], String> run, Root root, Path sys) {
        this.run = run;
        this.root = root;
        this.sys = sys;
    }

    /** @param admin OptiCore itself runs as root: no password is needed */
    public static LinuxServices current(boolean admin) {
        return new LinuxServices(cmd -> Os.output(20, cmd), (script, args) -> {
            List<String> cmd = new ArrayList<>(List.of("/bin/sh", "-c", script, "opticore"));
            if (!admin) cmd.add(0, "pkexec");
            cmd.addAll(Arrays.asList(args));
            Process p = Os.command(cmd.toArray(String[]::new)).redirectErrorStream(true).start();
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            int code = p.waitFor();
            if (!out.isEmpty()) AppLog.info("systemctl: " + out);
            return code != 126 && code != 127;
        }, Path.of("/sys/class"));
    }

    /** The services of the list that are installed here. */
    public List<Entry> list() {
        Map<String, String> states = states();
        List<Entry> out = new ArrayList<>();
        for (Kind k : KINDS) {
            List<String> there = k.units().stream().filter(states::containsKey).toList();
            if (there.isEmpty()) continue;
            List<String> running = there.stream().filter(u -> states.get(u).startsWith("enabled")).toList();
            out.add(new Entry(k.id(), k.title(), k.about(), !running.isEmpty(), !running.isEmpty() && spare(k.id()), there, running));
        }
        return out;
    }

    /** Unit → "enabled" or "disabled". Units that are not installed, or cannot be switched, are left out. */
    private Map<String, String> states() {
        List<String> cmd = new ArrayList<>(List.of("systemctl", "show", "--no-pager", "--property=Id,UnitFileState", "--"));
        KINDS.forEach(k -> cmd.addAll(k.units()));
        String text = run.apply(cmd.toArray(String[]::new));
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String block : text.split("\\R\\s*\\R")) {
            Map<String, String> v = block.lines().filter(l -> l.contains("="))
                    .collect(Collectors.toMap(l -> l.substring(0, l.indexOf('=')), l -> l.substring(l.indexOf('=') + 1).strip(), (a, b) -> a));
            if (v.getOrDefault("UnitFileState", "").matches("enabled|enabled-runtime|disabled")) out.put(v.get("Id"), v.get("UnitFileState"));
        }
        return out;
    }

    private boolean spare(String id) {
        return switch (id) {
            case "bluetooth" -> names("bluetooth").isEmpty();
            case "modem" -> names("wwan").isEmpty() && names("net").stream().noneMatch(n -> n.startsWith("ww"));
            case "cups" -> {
                String printers = run.apply(new String[]{"lpstat", "-e"});
                yield printers != null && printers.isBlank();
            }
            default -> false;
        };
    }

    private List<String> names(String folder) {
        String[] n = new File(sys.toFile(), folder).list();
        return n == null ? List.of() : List.of(n);
    }

    /**
     * Switches services on or off with one question for the password.
     *
     * @return the ones that did not change; null when the password was not given
     */
    public List<Entry> set(UndoStore undo, Map<Entry, Boolean> wanted) throws IOException, InterruptedException {
        List<String> off = new ArrayList<>();
        List<String> on = new ArrayList<>();
        wanted.forEach((e, want) -> {
            undo.before(e.unitsKey(), String.join(" ", e.running()));
            undo.before(e.undoKey(), String.valueOf(e.enabled()));
            if (want) on.addAll(toStart(e, undo.original(e.unitsKey())));
            else off.addAll(e.running());
        });
        boolean allowed = false;
        try {
            allowed = root.run(SCRIPT, String.join(" ", off), String.join(" ", on));
        } finally {
            Map<String, Boolean> now = list().stream().collect(Collectors.toMap(Entry::id, Entry::enabled));
            for (Entry e : wanted.keySet()) {
                undo.after(e.undoKey(), String.valueOf(now.getOrDefault(e.id(), e.enabled())));
                if (undo.original(e.undoKey()) == null) undo.forget(e.unitsKey());
            }
        }
        if (!allowed) return null;
        Map<String, Boolean> now = list().stream().collect(Collectors.toMap(Entry::id, Entry::enabled));
        return wanted.entrySet().stream().filter(e -> !e.getValue().equals(now.get(e.getKey().id()))).map(Map.Entry::getKey).toList();
    }

    /** The units that were on before OptiCore switched them off. The saved file could be anybody's: only units of this service count. */
    private static List<String> toStart(Entry e, String saved) {
        List<String> before = Arrays.stream((saved == null ? "" : saved).split(" ")).filter(e.units()::contains).toList();
        return before.isEmpty() ? List.of(e.units().get(0)) : before;
    }
}
