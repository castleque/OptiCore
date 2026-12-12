package com.winx.tools.check.logic;

import com.sun.jna.platform.win32.Kernel32;
import com.winx.core.AppLog;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.benchmark.logic.HardwareReport;
import com.winx.tools.benchmark.logic.PowerInfo;
import com.winx.tools.benchmark.logic.UpgradeAdvisor;
import com.winx.tools.cleaner.logic.DiskSpace;
import com.winx.tools.tweaks.logic.Battery;
import com.winx.tools.tweaks.logic.Devices;
import com.winx.tools.tweaks.logic.Registry;
import com.winx.tools.tweaks.logic.SecurityStatus;
import com.winx.tools.tweaks.logic.Startup;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * «Проверка ПК»: looks at the whole computer and says what is worth doing on this one, most important
 * first. Only reads. What could not be read is said to be unknown, never "fine".
 */
public final class PcCheck {

    public enum Level {
        PROBLEM("[ !! ]"), ADVICE("[ i ]"), UNKNOWN("[ ?? ]");

        private final String mark;

        Level(String mark) {
            this.mark = mark;
        }

        public String mark() {
            return mark;
        }
    }

    /** What the button next to a finding opens: a tool of OptiCore, or a Windows page when {@code tool} is null. */
    public record Action(String label, String tool, String uri) {

        static Action tool(String label, String id) {
            return new Action(label, id, null);
        }

        static Action windows(String label, String uri) {
            return new Action(label, null, uri);
        }
    }

    /** @param action may be null */
    public record Finding(Level level, String title, String text, Action action) {}

    /** @param fine areas that were checked and are in order */
    public record Report(List<Finding> findings, List<String> fine) {

        public long count(Level l) {
            return findings.stream().filter(f -> f.level() == l).count();
        }

        public String headline() {
            long p = count(Level.PROBLEM);
            long a = count(Level.ADVICE);
            long u = count(Level.UNKNOWN);
            String unknown = u == 0 ? "" : " Проверить не удалось: " + u + ".";
            if (p == 0 && a == 0) {
                return (u == 0 ? "Всё в порядке — исправлять нечего." : "В том, что удалось проверить, проблем нет.") + unknown;
            }
            List<String> parts = new ArrayList<>();
            if (p > 0) parts.add(p + " " + plural(p, "проблема", "проблемы", "проблем"));
            if (a > 0) parts.add(a + " " + plural(a, "совет", "совета", "советов"));
            return "Найдено: " + String.join(", ", parts) + "." + unknown;
        }
    }

    /** Everything the rules look at; null = could not be read. */
    public record Facts(List<SecurityStatus.Check> security, List<Devices.Problem> devices, HardwareReport hardware,
                        PowerInfo power, BenchResult lastBench, List<Startup.Entry> startup, DiskSpace disk,
                        Integer uptimeDays, Boolean updateWaitsForRestart, Battery battery) {}

    /** Programs starting with Windows from which it is worth a look. */
    static final int MANY_STARTUP = 6;
    static final int LONG_UPTIME_DAYS = 14;
    /** Device Manager codes that are not a fault: disabled by the user, unplugged, being removed, waiting for a restart. */
    private static final Set<Integer> NOT_A_FAULT = Set.of(14, 21, 22, 24, 45, 47);
    private static final String REBOOT_KEY =
            "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\WindowsUpdate\\Auto Update\\RebootRequired";

    private PcCheck() {}

    /** Reads everything at once; about five seconds. */
    public static Facts read(Registry reg, BenchResult lastBench) {
        CompletableFuture<List<SecurityStatus.Check>> security = async(() -> SecurityStatus.read(reg));
        CompletableFuture<List<Devices.Problem>> devices = async(Devices::problems);
        CompletableFuture<HardwareReport> hardware = async(HardwareReport::read);
        CompletableFuture<PowerInfo> power = async(PowerInfo::read);
        return new Facts(security.join(), devices.join(), hardware.join(), power.join(), lastBench,
                orNull(() -> Startup.list(reg)), orNull(DiskSpace::system),
                orNull(() -> (int) (Kernel32.INSTANCE.GetTickCount64() / 86_400_000L)),
                orNull(() -> reg.keyExists(Registry.Hive.HKLM, REBOOT_KEY)), orNull(Battery::read));
    }

    private static <T> CompletableFuture<T> async(Supplier<T> s) {
        CompletableFuture<T> f = new CompletableFuture<>();
        Thread t = new Thread(() -> f.complete(orNull(s)), "pc-check");
        t.setDaemon(true);
        t.start();
        return f;
    }

    private static <T> T orNull(Supplier<T> s) {
        try {
            return s.get();
        } catch (RuntimeException | LinkageError e) {
            AppLog.error("PC check: one part failed", e);
            return null;
        }
    }

    // ================================================================== rules

    public static Report evaluate(Facts f) {
        List<Finding> out = new ArrayList<>();
        List<String> fine = new ArrayList<>();
        security(f, out, fine);
        hardware(f, out, fine);
        disk(f, out, fine);
        devices(f, out, fine);
        power(f, out, fine);
        battery(f, out, fine);
        startup(f, out, fine);
        if (Boolean.TRUE.equals(f.updateWaitsForRestart())) {
            out.add(new Finding(Level.ADVICE, "Обновление Windows ждёт перезагрузки",
                    "Пока компьютер не перезагружен, обновление установлено не до конца.",
                    Action.windows("ОТКРЫТЬ", "ms-settings:windowsupdate")));
        } else if (f.uptimeDays() != null && f.uptimeDays() >= LONG_UPTIME_DAYS) {
            out.add(new Finding(Level.ADVICE, "Windows не перезагружалась " + f.uptimeDays() + " "
                    + plural(f.uptimeDays(), "день", "дня", "дней"),
                    "Если компьютер стал медленнее, перезагрузите его: Пуск → Питание → «Перезагрузка». "
                            + "«Завершение работы» при включённом «Быстром запуске» перезапускает Windows не полностью.", null));
        }
        out.sort(Comparator.comparing(Finding::level)); // stable: the rules above go in order of importance
        return new Report(List.copyOf(out), List.copyOf(fine));
    }

    private static void security(Facts f, List<Finding> out, List<String> fine) {
        if (f.security() == null) {
            out.add(unknown("Защита Windows"));
            return;
        }
        for (SecurityStatus.Check c : f.security()) {
            if (c.ok()) fine.add(c.title());
            else if (c.detail().startsWith("не удалось")) out.add(unknown(c.title()));
            else out.add(new Finding(Level.PROBLEM, c.title(), sentence(c.detail()), Action.windows("ОТКРЫТЬ", c.uri())));
        }
    }

    private static void hardware(Facts f, List<Finding> out, List<String> fine) {
        HardwareReport hw = f.hardware();
        if (hw == null) {
            out.add(unknown("Память и диски"));
            return;
        }
        if (hw.modules().isEmpty()) out.add(unknown("Планки памяти"));
        if (hw.disks().isEmpty()) out.add(unknown("Состояние дисков"));
        boolean memoryFine = !hw.modules().isEmpty();
        boolean disksFine = !hw.disks().isEmpty();
        for (UpgradeAdvisor.Advice a : UpgradeAdvisor.advise(hw, f.lastBench(), null)) {
            if (a.title().equals(UpgradeAdvisor.LOW_SPACE)) continue; // disk() says it, with the size
            boolean important = a.level() == UpgradeAdvisor.Level.CRITICAL || a.level() == UpgradeAdvisor.Level.IMPORTANT;
            // other tips ("SATA SSD is fine", "two video cards") are not worth anyone's attention here
            if (!important && !(a.title().equals(UpgradeAdvisor.SLOW_RAM) && !hw.laptop())) continue;
            String low = a.title().toLowerCase(Locale.ROOT);
            if (low.contains("памят")) memoryFine = false;
            if (low.contains("диск")) disksFine = false;
            out.add(new Finding(a.level() == UpgradeAdvisor.Level.CRITICAL ? Level.PROBLEM : Level.ADVICE, a.title(), a.text(), null));
        }
        if (memoryFine) fine.add("Память");
        if (disksFine) fine.add("Состояние дисков");
    }

    private static void disk(Facts f, List<Finding> out, List<String> fine) {
        DiskSpace d = f.disk();
        if (d == null || d.total() <= 0) {
            out.add(unknown("Свободное место"));
        } else if (d.low()) {
            out.add(new Finding(Level.PROBLEM, "Мало места на диске " + d.drive(), "Свободно "
                    + UpgradeAdvisor.size(d.free()) + " из " + UpgradeAdvisor.size(d.total())
                    + ". Когда свободно меньше 10%, Windows может тормозить и не устанавливать обновления.",
                    Action.tool("ОЧИСТИТЬ", "cleaner")));
        } else {
            fine.add("Свободное место");
        }
    }

    private static void devices(Facts f, List<Finding> out, List<String> fine) {
        if (f.devices() == null) {
            out.add(unknown("Устройства и драйверы"));
            return;
        }
        List<Devices.Problem> bad = f.devices().stream().filter(p -> !NOT_A_FAULT.contains(p.code())).toList();
        if (bad.isEmpty()) {
            fine.add("Устройства и драйверы");
            return;
        }
        boolean allMissing = bad.stream().allMatch(p -> p.code() == 28);
        List<String> names = bad.stream().map(Devices.Problem::name).distinct().toList();
        String list = String.join(", ", names.subList(0, Math.min(3, names.size()))) + (names.size() > 3 ? " и другие" : "");
        String model = f.hardware() == null || f.hardware().model() == null ? "" : f.hardware().model().strip();
        out.add(new Finding(Level.PROBLEM, bad.size() + " " + plural(bad.size(), "устройство", "устройства", "устройств")
                + (allMissing ? " без драйвера" : " с ошибкой"), list + ". Они могут не работать. Драйверы ищите на сайте производителя"
                + (model.isEmpty() ? "" : " для «" + model + "»") + " или в «Необязательных обновлениях» Windows.",
                Action.tool("ПОКАЗАТЬ", "tweaks-devices")));
    }

    private static void power(Facts f, List<Finding> out, List<String> fine) {
        PowerInfo p = f.power();
        if (p == null || p.plan() == null && p.mode() == null) {
            out.add(unknown("Режим питания"));
        } else if (p.warning() == null) {
            fine.add("Режим питания");
        } else {
            boolean laptop = f.hardware() != null && f.hardware().laptop();
            out.add(new Finding(Level.ADVICE, "Питание настроено на экономию", "Сейчас: " + p.label()
                    + ". Процессор может работать медленнее, чем умеет. "
                    + (laptop ? "От батареи это нормально, а от розетки лучше сбалансированный режим."
                    : "Для настольного ПК лучше сбалансированный режим."), Action.tool("ИЗМЕНИТЬ", "tweaks-power")));
        }
    }

    private static void battery(Facts f, List<Finding> out, List<String> fine) {
        if (f.hardware() == null || !f.hardware().laptop()) return; // a desktop may have a UPS, not ours to judge
        Battery b = f.battery();
        if (b == null) {
            out.add(new Finding(Level.UNKNOWN, "Износ батареи", "Ноутбук не сообщает Windows ёмкость батареи.", null));
        } else if (b.worn()) {
            out.add(new Finding(Level.ADVICE, "Батарея износилась: осталось " + b.percent() + "% ёмкости",
                    (b.capacity().isEmpty() ? "" : sentence(b.capacity()) + " ") + "От батареи ноутбук работает меньше, чем новый; "
                            + "время работы вернёт только её замена. Если корпус вздулся, не заряжайте ноутбук и отнесите его в сервис.",
                    Action.tool("ПОДРОБНЕЕ", "tweaks-power")));
        } else {
            fine.add("Батарея (" + b.percent() + "% ёмкости)");
        }
    }

    private static void startup(Facts f, List<Finding> out, List<String> fine) {
        if (f.startup() == null) {
            out.add(unknown("Автозапуск"));
            return;
        }
        long on = f.startup().stream().filter(Startup.Entry::enabled).count();
        if (on < MANY_STARTUP) {
            fine.add("Автозапуск (" + on + ")");
            return;
        }
        out.add(new Finding(Level.ADVICE, "С Windows запускается " + on + " " + plural(on, "программа", "программы", "программ"),
                "Из-за этого Windows может дольше загружаться, а часть памяти занята с самого начала. Выключите те, что не нужны сразу.",
                Action.tool("ВЫБРАТЬ", "tweaks-background")));
    }

    private static Finding unknown(String what) {
        return new Finding(Level.UNKNOWN, what, "Windows не ответила — состояние неизвестно. Попробуйте проверить ещё раз.", null);
    }

    private static String sentence(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1) + (s.endsWith(".") ? "" : ".");
    }

    /** 1 программа, 2 программы, 5 программ. */
    static String plural(long n, String one, String few, String many) {
        long d = n % 10;
        long h = n % 100;
        if (d == 1 && h != 11) return one;
        return d >= 2 && d <= 4 && (h < 12 || h > 14) ? few : many;
    }
}
