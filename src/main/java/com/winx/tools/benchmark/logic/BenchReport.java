package com.winx.tools.benchmark.logic;

import com.winx.core.DeviceType;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static com.winx.core.L.tr;

/** Plain-text report of a benchmark run: to copy into a chat or forum, or to save as a file. */
public final class BenchReport {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private BenchReport() {}

    /**
     * @param hw     may be null
     * @param advice may be empty
     * @param power  may be null
     */
    public static String text(BenchResult r, HardwareReport hw, List<UpgradeAdvisor.Advice> advice, PowerInfo power, String version) {
        StringBuilder s = new StringBuilder();
        s.append("OptiCore ").append(version).append(tr(" · бенчмарк · "))
                .append(WHEN.format(Instant.parse(r.time()).atZone(ZoneId.systemDefault()))).append('\n');
        s.append(tr("Режим «")).append(r.mode()).append(tr("», повторов ")).append(r.repeats()).append('\n');
        if (hw != null) {
            s.append('\n').append(tr("КОМПЬЮТЕР\n"));
            s.append(tr("Тип: ")).append(DeviceType.describe(hw.device(), "", hw.model())).append('\n');
            s.append(tr("Процессор: ")).append(hw.cpu()).append(" (").append(hw.cores()).append(tr(" ядер / ")).append(hw.threads()).append(tr(" потоков)\n"));
            s.append(tr("Память: ")).append(UpgradeAdvisor.size(hw.ramTotalBytes()));
            if (!hw.modules().isEmpty()) {
                s.append(tr(", планок ")).append(hw.modules().size());
                HardwareReport.Module m = hw.modules().get(0);
                if (!m.type().isEmpty()) s.append(", ").append(m.type());
                if (m.configuredMhz() > 0) s.append(" ").append(m.configuredMhz()).append(" MHz");
                if (hw.singleChannel()) s.append(tr(" (одноканальный режим)"));
            }
            s.append('\n');
            for (HardwareReport.Disk d : hw.disks()) {
                s.append(tr("Диск: ")).append(d.name()).append(" — ").append(d.kind()).append(", ").append(UpgradeAdvisor.size(d.bytes()))
                        .append(d.system() ? tr(", системный") : "").append('\n');
            }
            for (String g : hw.gpus()) s.append(tr("Видеокарта: ")).append(g).append('\n');
        } else if (r.machine() != null) {
            s.append(tr("Компьютер: ")).append(r.machine()).append('\n');
        } else if (r.cpu() != null && !r.cpu().isEmpty()) {
            s.append(tr("Процессор: ")).append(r.cpu()).append('\n');
        }
        if (power != null) s.append(tr("Питание: ")).append(power.label()).append('\n');

        s.append('\n').append(tr("ОБЩИЙ БАЛЛ: ")).append(Math.round(r.total())).append(" — ").append(Grade.of(r.total()).label()).append('\n')
                .append(Grade.verdict(r)).append('\n');
        for (Uses.Row x : Uses.of(r)) s.append(x.title()).append(' ').append(x.rating().mark()).append(' ').append(x.text()).append('\n');
        r.blocks().forEach((k, v) -> s.append(k.equals("DISK") ? tr("ДИСК") : k).append(": ").append(Math.round(v)).append(" — ").append(Grade.of(v).label()).append('\n'));
        s.append('\n');
        for (BenchResult.TestResult t : r.tests()) {
            s.append(t.test().title()).append(": ").append(BenchmarkRunner.fmt(t.value())).append(' ').append(t.test().unit())
                    .append(" — ").append(Math.round(t.score())).append(tr(" баллов")).append(", ").append(Grade.of(t.score()).label())
                    .append(t.note().isEmpty() ? "" : " (" + t.note() + ")").append('\n');
        }
        if (r.tests().stream().anyMatch(t -> t.test().block() == BenchTest.Block.DISK)) {
            s.append(tr("Диск теста: ")).append(r.disk()).append(tr(", файл ")).append(r.fileMb()).append(" MB\n");
        }
        for (String w : r.warnings()) s.append("[ !! ] ").append(w).append('\n');
        for (String k : r.skipped()) s.append("[ -- ] ").append(k).append('\n');
        if (advice != null && !advice.isEmpty()) {
            s.append('\n').append(tr("ЧТО УЛУЧШИТЬ\n"));
            for (UpgradeAdvisor.Advice a : advice) s.append(a.level().mark()).append(' ').append(a.title()).append(". ").append(a.text()).append('\n');
        }
        return s.toString().strip();
    }
}
