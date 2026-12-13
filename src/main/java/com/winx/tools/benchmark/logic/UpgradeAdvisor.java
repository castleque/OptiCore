package com.winx.tools.benchmark.logic;

import com.winx.core.Os;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.winx.core.L.tr;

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
                out.add(new Advice(Level.TIP, tr("Две видеокарты"),
                        Os.LINUX ? tr("В ноутбуке встроенная и отдельная {0}. Игры должны запускаться на отдельной: в меню приложений нажмите правой кнопкой на игру и выберите запуск на дискретной видеокарте.", strong)
                                : tr("В ноутбуке встроенная и отдельная {0}. Игры должны запускаться на отдельной: Параметры → Система → Дисплей → Графика → выберите игру → «Высокая производительность».", strong)));
            }
        }
        if (power != null && power.warning() != null) {
            out.add(new Advice(Level.IMPORTANT, tr("Режим питания ограничивает компьютер"), power.warning()));
        }
        if (last != null) {
            BenchResult.TestResult single = last.get(BenchTest.CPU_SINGLE);
            if (single != null && single.score() < 600) {
                out.add(new Advice(Level.TIP, tr("Процессор слабее среднего"),
                        tr("Одно ядро — {0} баллов (1000 — средний ПК 2020 года). Программы и игры, которые упираются в процессор, будут медленными; помогает только замена процессора или компьютера.", Math.round(single.score()))));
            }
        }
        if (out.stream().noneMatch(a -> a.level() != Level.OK && a.level() != Level.TIP)) {
            out.add(new Advice(Level.OK, tr("Узких мест не видно"),
                    tr("По тому, что сообщает Windows, ничего срочно менять не нужно.")));
        }
        out.sort(Comparator.comparing(Advice::level));
        return List.copyOf(out);
    }

    /** Advice about memory: one module instead of two, different modules, too little memory. */
    private static void memory(HardwareReport hw, List<Advice> out) {
        List<HardwareReport.Module> m = hw.modules();
        double gb = hw.ramTotalBytes() / (double) GB;
        if (!m.isEmpty()) {
            if (hw.singleChannel()) {
                HardwareReport.Module one = m.get(0);
                boolean oneSlot = hw.slots() == 1;
                out.add(new Advice(oneSlot ? Level.TIP : Level.IMPORTANT, tr("Память работает в одноканальном режиме"),
                        tr("Установлена одна планка ({0}{1}{2}, слот «{3}»). {4}", size(one.bytes()), one.type().isEmpty() ? "" : " " + one.type(), one.speedMhz() > 0 ? ", " + one.speedMhz() + " MHz" : "", one.slot(), oneSlot ? tr("По данным BIOS слот один — вторую планку не добавить.")
                                : tr("Поставьте вторую такую же — того же объёма и частоты: скорость памяти вырастет почти вдвое, заметнее всего ускорятся встроенная графика и игры. {0}{1}", hw.slots() > 1 ? tr("Слотов по данным BIOS: {0}.", hw.slots()) : "", hw.laptop() ? tr(" В некоторых ноутбуках вторая память распаяна или слота нет — проверьте по модели{0}.", hw.model().isEmpty() ? "" : " «" + hw.model() + "»") : ""))));
            } else {
                long distinct = m.stream().map(HardwareReport.Module::bytes).distinct().count();
                if (distinct > 1) {
                    out.add(new Advice(Level.TIP, tr("Планки разного объёма"),
                            tr("Установлены {0}. Часть памяти может работать в одноканальном режиме; лучше пара одинаковых.", String.join(" + ", m.stream().map(x -> size(x.bytes())).toList()))));
                }
            }
            HardwareReport.Module slow = m.stream().filter(x -> x.configuredMhz() > 0 && x.speedMhz() > 0
                    && x.configuredMhz() < x.speedMhz() * 0.95).findFirst().orElse(null);
            if (slow != null) {
                out.add(new Advice(Level.TIP, tr("Память работает медленнее, чем умеет"),
                        tr("Сейчас {0} MHz, а планка рассчитана на {1} MHz. {2}", slow.configuredMhz(), slow.speedMhz(), hw.laptop() ? tr("В ноутбуке частоту обычно задаёт производитель и поменять её нельзя.")
                                : tr("Включите профиль XMP или EXPO в BIOS материнской платы."))));
            }
        }
        if (gb > 0 && gb <= 4.5) {
            out.add(new Advice(Level.CRITICAL, tr("Очень мало памяти"), Os.LINUX ? tr("Установлено {0} — для браузера с вкладками этого мало. Нужно хотя бы 8 GB, лучше 16 GB.", size(hw.ramTotalBytes()))
                    : tr("Установлено {0} — для Windows 10/11 и браузера этого мало. Нужно хотя бы 8 GB, лучше 16 GB.", size(hw.ramTotalBytes()))));
        } else if (gb > 0 && gb <= 8.5) {
            out.add(new Advice(hw.ramUsedPct() >= 80 ? Level.IMPORTANT : Level.TIP, tr("8 GB памяти — впритык"),
                    tr("Сейчас занято {0}%. Для браузера с вкладками и игр комфортно 16 GB.", Math.round(hw.ramUsedPct()))));
        } else if (hw.ramUsedPct() >= 90) {
            out.add(new Advice(Level.TIP, tr("Память почти вся занята"), tr("Сейчас занято {0}% — закройте лишние программы или посмотрите, кто ест память.", Math.round(hw.ramUsedPct()))));
        }
    }

    /** Advice about disks: Windows on a hard disk, an old type of SSD, a disk that reports problems. */
    private static void disks(HardwareReport hw, BenchResult last, List<Advice> out) {
        HardwareReport.Disk sys = hw.systemDisk();
        if (sys != null && sys.media().equals("HDD")) {
            out.add(new Advice(Level.CRITICAL, tr("Windows стоит на жёстком диске (HDD)"),
                    tr("Замена системного диска на SSD — самый заметный апгрейд: Windows и программы будут запускаться в разы быстрее.")));
        } else if (sys != null && sys.kind().equals("SATA SSD")) {
            out.add(new Advice(Level.TIP, tr("Системный диск — SATA SSD"),
                    tr("Это нормально для работы. Если на плате есть слот M.2 NVMe, такой диск быстрее в 3–6 раз на больших файлах.")));
        }
        for (HardwareReport.Disk d : hw.disks()) {
            if (!d.health().isEmpty() && !d.health().equalsIgnoreCase("Healthy") && !d.health().equals("0")) {
                out.add(new Advice(Level.CRITICAL, tr("Диск сообщает о проблемах: {0}", d.name()),
                        tr("Состояние по Windows — «{0}». Сохраните важные файлы на другой диск или в облако как можно скорее.", d.health())));
            }
        }
        if (hw.systemDiskFreePct() >= 0 && hw.systemDiskFreePct() < 10) {
            out.add(new Advice(Level.IMPORTANT, tr("На системном диске мало места"),
                    tr("Свободно {0}%. Windows тормозит, когда места меньше 10%: освободите место во вкладке «Очистка».", String.format(Locale.ROOT, "%.0f", hw.systemDiskFreePct()))));
        }
        if (last != null && sys != null && !sys.media().equals("HDD")) {
            BenchResult.TestResult read = last.get(BenchTest.DISK_READ);
            if (read != null && read.value() < 150 && last.disk() != null && last.disk().toUpperCase(Locale.ROOT)
                    .startsWith(Os.systemRoot().toUpperCase(Locale.ROOT))) {
                out.add(new Advice(Level.IMPORTANT, tr("Системный диск читает медленно"),
                        tr("В последнем тесте — {0} MB/s, для SSD это очень мало. Проверьте, не заполнен ли он почти полностью, и обновите драйвер контроллера дисков.", Math.round(read.value()))));
            }
        }
    }

    public static String size(long bytes) {
        double gb = bytes / (double) GB;
        return gb >= 1 ? (gb == Math.rint(gb) ? String.valueOf((long) gb) : String.format(Locale.ROOT, "%.1f", gb)) + " GB"
                : bytes / (1024 * 1024) + " MB";
    }
}
