package com.winx.tools.benchmark.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** "What to upgrade": plain advice from what is installed and, when there is one, the last benchmark. */
public final class UpgradeAdvisor {

    public enum Level {
        CRITICAL("[ XX ]"), IMPORTANT("[ !! ]"), TIP("[ i ]"), OK("[ OK ]");

        private final String mark;

        Level(String mark) {
            this.mark = mark;
        }

        public String mark() {
            return mark;
        }
    }

    public record Advice(Level level, String title, String text) {}

    /** Titles «Проверка ПК» handles in its own way. */
    public static final String LOW_SPACE = "На системном диске мало места";
    public static final String SLOW_RAM = "Память работает медленнее, чем умеет";

    private static final long GB = 1024L * 1024 * 1024;

    private UpgradeAdvisor() {}

    /** @param last may be null; @param power may be null */
    public static List<Advice> advise(HardwareReport hw, BenchResult last, PowerInfo power) {
        List<Advice> out = new ArrayList<>();
        memory(hw, out);
        disks(hw, last, out);
        if (hw.gpus().size() >= 2 && hw.laptop()) {
            String strong = hw.gpus().stream().filter(g -> g.matches("(?i).*(nvidia|geforce|rtx|gtx|radeon rx|arc a).*"))
                    .findFirst().orElse(null);
            if (strong != null) {
                out.add(new Advice(Level.TIP, "Две видеокарты",
                        "В ноутбуке встроенная и отдельная " + strong + ". Игры должны запускаться на отдельной: "
                                + "Параметры → Система → Дисплей → Графика → выберите игру → «Высокая производительность»."));
            }
        }
        if (power != null && power.warning() != null) {
            out.add(new Advice(Level.IMPORTANT, "Режим питания ограничивает компьютер", power.warning()));
        }
        if (last != null) {
            BenchResult.TestResult single = last.get(BenchTest.CPU_SINGLE);
            if (single != null && single.score() < 600) {
                out.add(new Advice(Level.TIP, "Процессор слабее среднего",
                        "Одно ядро — " + Math.round(single.score()) + " баллов (1000 — средний ПК 2020 года). Программы и игры, "
                                + "которые упираются в процессор, будут медленными; помогает только замена процессора или компьютера."));
            }
        }
        if (out.stream().noneMatch(a -> a.level() != Level.OK && a.level() != Level.TIP)) {
            out.add(new Advice(Level.OK, "Узких мест не видно",
                    "По тому, что сообщает Windows, ничего срочно менять не нужно."));
        }
        out.sort(Comparator.comparing(Advice::level));
        return List.copyOf(out);
    }

    private static void memory(HardwareReport hw, List<Advice> out) {
        List<HardwareReport.Module> m = hw.modules();
        double gb = hw.ramTotalBytes() / (double) GB;
        if (!m.isEmpty()) {
            if (hw.singleChannel()) {
                HardwareReport.Module one = m.get(0);
                boolean oneSlot = hw.slots() == 1;
                out.add(new Advice(oneSlot ? Level.TIP : Level.IMPORTANT, "Память работает в одноканальном режиме",
                        "Установлена одна планка (" + size(one.bytes()) + (one.type().isEmpty() ? "" : " " + one.type())
                                + (one.speedMhz() > 0 ? ", " + one.speedMhz() + " MHz" : "") + ", слот «" + one.slot() + "»). "
                                + (oneSlot ? "По данным BIOS слот один — вторую планку не добавить."
                                : "Поставьте вторую такую же — того же объёма и частоты: скорость памяти вырастет почти вдвое, "
                                + "заметнее всего ускорятся встроенная графика и игры. "
                                + (hw.slots() > 1 ? "Слотов по данным BIOS: " + hw.slots() + "." : "")
                                + (hw.laptop() ? " В некоторых ноутбуках вторая память распаяна или слота нет — проверьте по модели"
                                + (hw.model().isEmpty() ? "" : " «" + hw.model() + "»") + "." : ""))));
            } else {
                long distinct = m.stream().map(HardwareReport.Module::bytes).distinct().count();
                if (distinct > 1) {
                    out.add(new Advice(Level.TIP, "Планки разного объёма",
                            "Установлены " + String.join(" + ", m.stream().map(x -> size(x.bytes())).toList())
                                    + ". Часть памяти может работать в одноканальном режиме; лучше пара одинаковых."));
                }
            }
            HardwareReport.Module slow = m.stream().filter(x -> x.configuredMhz() > 0 && x.speedMhz() > 0
                    && x.configuredMhz() < x.speedMhz() * 0.95).findFirst().orElse(null);
            if (slow != null) {
                out.add(new Advice(Level.TIP, SLOW_RAM,
                        "Сейчас " + slow.configuredMhz() + " MHz, а планка рассчитана на " + slow.speedMhz() + " MHz. "
                                + (hw.laptop() ? "В ноутбуке частоту обычно задаёт производитель и поменять её нельзя."
                                : "Включите профиль XMP или EXPO в BIOS материнской платы.")));
            }
        }
        if (gb > 0 && gb <= 4.5) {
            out.add(new Advice(Level.CRITICAL, "Очень мало памяти", "Установлено " + size(hw.ramTotalBytes())
                    + " — для Windows 10/11 и браузера этого мало. Нужно хотя бы 8 GB, лучше 16 GB."));
        } else if (gb > 0 && gb <= 8.5) {
            out.add(new Advice(hw.ramUsedPct() >= 80 ? Level.IMPORTANT : Level.TIP, "8 GB памяти — впритык",
                    "Сейчас занято " + Math.round(hw.ramUsedPct()) + "%. Для браузера с вкладками и игр комфортно 16 GB."));
        } else if (hw.ramUsedPct() >= 90) {
            out.add(new Advice(Level.TIP, "Память почти вся занята", "Сейчас занято " + Math.round(hw.ramUsedPct())
                    + "% — закройте лишние программы или посмотрите, кто ест память."));
        }
    }

    private static void disks(HardwareReport hw, BenchResult last, List<Advice> out) {
        HardwareReport.Disk sys = hw.systemDisk();
        if (sys != null && sys.media().equals("HDD")) {
            out.add(new Advice(Level.CRITICAL, "Windows стоит на жёстком диске (HDD)",
                    "Замена системного диска на SSD — самый заметный апгрейд: Windows и программы будут запускаться в разы быстрее."));
        } else if (sys != null && sys.kind().equals("SATA SSD")) {
            out.add(new Advice(Level.TIP, "Системный диск — SATA SSD",
                    "Это нормально для работы. Если на плате есть слот M.2 NVMe, такой диск быстрее в 3–6 раз на больших файлах."));
        }
        for (HardwareReport.Disk d : hw.disks()) {
            if (!d.health().isEmpty() && !d.health().equalsIgnoreCase("Healthy") && !d.health().equals("0")) {
                out.add(new Advice(Level.CRITICAL, "Диск сообщает о проблемах: " + d.name(),
                        "Состояние по Windows — «" + d.health() + "». Сохраните важные файлы на другой диск или в облако как можно скорее."));
            }
        }
        if (hw.systemDiskFreePct() >= 0 && hw.systemDiskFreePct() < 10) {
            out.add(new Advice(Level.IMPORTANT, LOW_SPACE,
                    "Свободно " + String.format(Locale.ROOT, "%.0f", hw.systemDiskFreePct()) + "%. Windows тормозит, когда места меньше 10%: "
                            + "освободите место во вкладке «Очистка»."));
        }
        if (last != null && sys != null && !sys.media().equals("HDD")) {
            BenchResult.TestResult read = last.get(BenchTest.DISK_READ);
            if (read != null && read.value() < 150 && last.disk() != null && last.disk().toUpperCase(Locale.ROOT)
                    .startsWith(System.getenv().getOrDefault("SystemDrive", "C:").toUpperCase(Locale.ROOT))) {
                out.add(new Advice(Level.IMPORTANT, "Системный диск читает медленно",
                        "В последнем тесте — " + Math.round(read.value()) + " MB/s, для SSD это очень мало. Проверьте, не заполнен ли он "
                                + "почти полностью, и обновите драйвер контроллера дисков."));
            }
        }
    }

    public static String size(long bytes) {
        double gb = bytes / (double) GB;
        return gb >= 1 ? (gb == Math.rint(gb) ? String.valueOf((long) gb) : String.format(Locale.ROOT, "%.1f", gb)) + " GB"
                : bytes / (1024 * 1024) + " MB";
    }
}
