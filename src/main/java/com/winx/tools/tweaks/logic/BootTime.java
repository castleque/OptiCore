package com.winx.tools.tweaks.logic;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/**
 * How long the last start of Linux took and what took the longest. The numbers are those of systemd-analyze;
 * nothing is measured or changed here.
 *
 * @param totalMs  from switching on to the sign-in screen
 * @param parts    the stages in their order, title → milliseconds
 * @param services the slowest ones, slowest first
 */
public record BootTime(long totalMs, Map<String, Long> parts, List<Service> services) {

    /** @param holds the others waited for it, so the start was longer because of it */
    public record Service(String name, long ms, boolean holds, String about) {}

    private static final int MOST = 12;
    private static final long FROM_MS = 300;

    private static final String TIME = "(?:\\d+(?:\\.\\d+)?(?:h|min|ms|us|s)\\s*)+";
    private static final Pattern PART = Pattern.compile("(" + TIME + ")\\((firmware|loader|kernel|initrd|userspace)\\)");
    /** The desktop is there; "finished" may come minutes later, when the last job in the background has ended. */
    private static final Pattern DESKTOP = Pattern.compile("graphical\\.target reached after (" + TIME + ") in userspace");
    private static final Pattern ONE = Pattern.compile("(\\d+(?:\\.\\d+)?)(h|min|ms|us|s)");
    private static final Pattern BLAME = Pattern.compile("\\s*(" + TIME + ")(\\S+)\\s*");
    /** "  └─snapd.service @5.1s +5.4s" or "  `-snapd.service…": the unit had its own time, the others waited for it. */
    private static final Pattern CHAIN = Pattern.compile("^\\s*(?:└─|`-)?(\\S+) (?:@.*)?\\+\\d");

    /** Asks systemd. Null when this system has none, or the start has not ended yet. */
    public static BootTime read(Function<String[], String> run) {
        BootTime b = parse(run.apply(new String[]{"systemd-analyze", "time"}),
                run.apply(new String[]{"systemd-analyze", "--no-pager", "blame"}),
                run.apply(new String[]{"systemd-analyze", "--no-pager", "critical-chain"}));
        if (b == null) return null;
        List<String> unknown = b.services().stream().filter(s -> s.about().isEmpty()).map(Service::name).toList();
        if (unknown.isEmpty()) return b;
        List<String> ask = new ArrayList<>(List.of("systemctl", "show", "--no-pager", "--property=Id,Description", "--"));
        ask.addAll(unknown);
        Map<String, String> own = descriptions(run.apply(ask.toArray(String[]::new)));
        return new BootTime(b.totalMs(), b.parts(), b.services().stream()
                .map(s -> s.about().isEmpty() ? new Service(s.name(), s.ms(), s.holds(), own.getOrDefault(s.name(), "")) : s).toList());
    }

    static BootTime parse(String time, String blame, String chain) {
        if (time == null) return null;
        Map<String, Long> parts = new LinkedHashMap<>();
        Matcher m = PART.matcher(time);
        Matcher desktop = DESKTOP.matcher(time);
        String ready = desktop.find() ? desktop.group(1) : null;
        while (m.find()) {
            String title = switch (m.group(2)) {
                case "firmware" -> tr("Проверка железа (BIOS/UEFI)");
                case "loader" -> tr("Меню выбора системы");
                case "userspace" -> tr("Службы и программы");
                default -> tr("Ядро системы"); // initrd belongs to it
            };
            parts.merge(title, ms(ready != null && m.group(2).equals("userspace") ? ready : m.group(1)), Long::sum);
        }
        if (parts.isEmpty()) return null;
        long total = parts.values().stream().mapToLong(Long::longValue).sum();

        Set<String> holding = chain == null ? Set.of() : chain.lines().map(CHAIN::matcher).filter(Matcher::find).map(c -> c.group(1)).collect(Collectors.toSet());
        List<Service> services = new ArrayList<>();
        for (String line : blame == null ? List.<String>of() : blame.lines().toList()) {
            Matcher b = BLAME.matcher(line);
            if (!b.matches() || services.size() == MOST) continue;
            String unit = b.group(2);
            long ms = ms(b.group(1));
            if (ms < FROM_MS || unit.endsWith(".device")) continue; // a device is only the time until it was found
            services.add(new Service(unit, ms, holding.contains(unit), about(unit)));
        }
        return new BootTime(total, parts, services);
    }

    /** "1min 2.345s" → 62345. */
    static long ms(String text) {
        double sum = 0;
        Matcher m = ONE.matcher(text);
        while (m.find()) {
            sum += Double.parseDouble(m.group(1)) * switch (m.group(2)) {
                case "h" -> 3_600_000;
                case "min" -> 60_000;
                case "s" -> 1000;
                case "ms" -> 1;
                default -> 0.001;
            };
        }
        return Math.round(sum);
    }

    /** Blocks of Id= and Description= with an empty line between them. */
    static Map<String, String> descriptions(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        for (String block : text.split("\\R\\s*\\R")) {
            String id = null;
            String about = null;
            for (String line : block.lines().toList()) {
                if (line.startsWith("Id=")) id = line.substring(3).strip();
                if (line.startsWith("Description=")) about = line.substring(12).strip();
            }
            if (id != null && about != null && !about.equals(id)) out.put(id, about);
        }
        return out;
    }

    /** What a well-known service is for; empty when it is not known here. */
    static String about(String unit) {
        String n = unit.replaceFirst("\\.(service|mount|socket|target|timer|path|swap)$", "");
        if (n.startsWith("snap-") && unit.endsWith(".mount")) return tr("Подключает одну из программ Snap. Чем их меньше, тем быстрее включение.");
        if (n.startsWith("systemd-fsck")) return tr("Проверяет диск на ошибки. Нужна.");
        return switch (n) {
            case "NetworkManager-wait-online", "systemd-networkd-wait-online" -> tr("Ждёт, пока появится интернет. Домашнему компьютеру обычно не нужна, но без неё могут не подключиться сетевые папки.");
            case "plymouth-quit-wait" -> tr("Показывает заставку, пока всё остальное загружается. Сама ничего не задерживает.");
            case "NetworkManager", "systemd-networkd", "systemd-resolved", "wpa_supplicant" -> tr("Подключает интернет. Нужна.");
            case "snapd", "snapd.seeded", "snapd.apparmor" -> tr("Магазин и программы Snap.");
            case "apt-daily", "apt-daily-upgrade", "unattended-upgrades", "packagekit", "dnf-makecache", "dnf5-makecache" -> tr("Ищет и ставит обновления системы в фоне. Включению почти не мешает.");
            case "fwupd", "fwupd-refresh" -> tr("Ищет обновления для устройств компьютера.");
            case "man-db", "logrotate", "fstrim", "e2scrub_reap", "e2scrub_all", "plocate-updatedb", "dpkg-db-backup" -> tr("Время от времени обслуживает систему в фоне.");
            case "docker", "containerd", "podman" -> tr("Контейнеры Docker. Нужны только тем, кто с ними работает.");
            case "mysql", "mariadb", "postgresql", "mongod", "redis-server", "apache2", "httpd", "nginx" -> tr("База данных или сервер сайтов. Нужны только тем, кто с ними работает.");
            case "libvirtd", "vboxdrv", "virtualbox", "vmware" -> tr("Виртуальные машины. Нужны только тем, кто с ними работает.");
            case "cups", "cups-browsed" -> tr("Печать. Нужна, если есть принтер.");
            case "bluetooth" -> tr("Наушники, мыши и другие устройства Bluetooth.");
            case "ModemManager" -> tr("Мобильные модемы с SIM-картой.");
            case "avahi-daemon" -> tr("Находит принтеры и другие компьютеры в домашней сети.");
            case "gdm", "gdm3", "lightdm", "sddm", "display-manager" -> tr("Экран входа. Нужен.");
            case "accounts-daemon", "polkit", "dbus", "dbus-broker", "udisks2", "upower", "systemd-logind" -> tr("Часть рабочего стола. Нужна.");
            case "cloud-init", "cloud-init-local", "cloud-config", "cloud-final" -> tr("Настройка облачных серверов. Домашнему компьютеру не нужна.");
            case "gpu-manager", "nvidia-persistenced", "switcheroo-control" -> tr("Готовит видеокарту к работе.");
            case "ufw", "firewalld", "nftables", "apparmor", "auditd" -> tr("Защита системы. Нужна.");
            default -> n.startsWith("systemd-") ? tr("Часть самой системы. Нужна.") : "";
        };
    }
}
