package com.winx.tools.cleaner;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.Settings;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.cleaner.logic.CleanCatalog;
import com.winx.tools.cleaner.logic.CleanCategory;
import com.winx.tools.cleaner.logic.CleanHistory;
import com.winx.tools.cleaner.logic.Cleaner;
import com.winx.tools.cleaner.logic.DiskSpace;
import com.winx.tools.cleaner.logic.Roots;
import com.winx.tools.sorter.logic.SortSchedule;
import javafx.scene.Node;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Tool 2: deletes junk, caches and temporary files (SRS part 5), including what Windows itself skips. */
public final class CleanerTool implements Tool {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private final AppContext ctx;

    public CleanerTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "cleaner"; }
    @Override public String title() { return "ОЧИСТКА"; }
    @Override public String screenTitle() { return "Очистка"; }
    @Override public String description() { return "Удаляет кэши и временные файлы, в том числе те, что Windows не чистит."; }
    @Override public boolean requiresAdmin() { return false; }
    @Override public com.winx.tools.ToolSection section() { return com.winx.tools.ToolSection.OPTIMIZATION; }

    @Override
    public Node createView() {
        return new CleanerView(ctx);
    }

    @Override
    public OverviewCard overviewCard() {
        List<String> lines = new ArrayList<>();
        DiskSpace d = DiskSpace.system();
        String disk = d.drive() + " свободно " + Format.bytes(d.free()) + " (" + Math.round(d.freeFraction() * 100) + "%)";
        lines.add(d.low() ? "[ !! ] Мало места: " + disk : "Диск " + disk);
        lines.add(new CleanHistory(ctx.paths().historyFile()).latest()
                .map(e -> "Последняя: " + WHEN.format(Instant.parse(e.time()).atZone(ZoneId.systemDefault()))
                        + " · освобождено " + Format.bytes(e.freedBytes()) + (e.auto() ? " (авто)" : ""))
                .orElse("Ещё не запускалась"));
        Settings.Schedule s = ctx.settings().cleaner.schedule;
        if (s.enabled) {
            lines.add("Авто: " + SortSchedule.describeRun(SortSchedule.of(s.day, s.time).nextRun(LocalDateTime.now())));
        }
        return new OverviewCard(lines, d.low() ? "ОСВОБОДИТЬ МЕСТО" : "ЗАПУСТИТЬ");
    }

    /** Ticked categories; the «Быстро» set until the user changes it. */
    static List<CleanCategory> selected(Settings.Cleaner s) {
        if (s.selected == null) return CleanCatalog.all().stream().filter(CleanCategory::inQuick).toList();
        return CleanCatalog.all().stream().filter(c -> s.selected.contains(c.id())).toList();
    }

    static Cleaner cleaner(Settings.Cleaner s, boolean admin, Clock clock) {
        return new Cleaner(Roots.environment(System.getenv()), admin, Roots.runningPrograms(),
                Duration.ofHours(s.minAgeHours), clock, Cleaner.RecycleBin.WINDOWS);
    }

    static CleanHistory.Entry entry(Cleaner.CleanResult r, boolean auto, long freeBefore, long freeAfter) {
        return new CleanHistory.Entry(Instant.now().toString(), r.freedBytes(), r.deletedFiles(), r.skippedFiles(),
                auto, freeBefore, freeAfter);
    }

    /** Task Scheduler XML for automatic cleaning. */
    static String taskXml(Settings.Schedule s, String exe) {
        return SortSchedule.of(s.day, s.time).taskXml(exe, java.time.LocalDate.now(), AutoClean.FLAG,
                "OptiCore: automatic cleaning of caches and temporary files");
    }

    /** Russian plural: 1 файл, 2 файла, 5 файлов. */
    static String files(long n) {
        long mod100 = n % 100;
        long mod10 = n % 10;
        if (mod100 >= 11 && mod100 <= 14) return "файлов";
        if (mod10 == 1) return "файл";
        if (mod10 >= 2 && mod10 <= 4) return "файла";
        return "файлов";
    }

    static String percent(double f) {
        return String.format(Locale.ROOT, "%d%%", Math.round(f * 100));
    }
}
