package com.winx.tools.sorter;

import com.winx.AppContext;
import com.winx.core.AppPaths;
import com.winx.core.Settings;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.sorter.logic.SortJournal;
import com.winx.tools.sorter.logic.SorterExecutor;
import com.winx.tools.sorter.logic.SorterPlanner;
import com.winx.tools.sorter.logic.SorterRules;
import javafx.scene.Node;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Tool 1: sorts the Downloads folder into category folders (SRS part 4). */
public final class SorterTool implements Tool {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private final AppContext ctx;

    public SorterTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "sorter"; }
    @Override public String title() { return "СОРТИРОВКА"; }
    @Override public String screenTitle() { return "Сортировка загрузок"; }
    @Override public String description() { return "Раскладывает «Загрузки» по папкам."; }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new SorterView(ctx);
    }

    @Override
    public OverviewCard overviewCard() {
        Settings.Sorter s = ctx.settings().sorter;
        Path folder = folder(s);
        List<String> lines = new ArrayList<>();
        if (Files.isDirectory(folder)) {
            int n = planner(s).countSortable(folder);
            lines.add(n == 0 ? "[ OK ] Всё разложено" : "Не разобрано: " + n + " " + files(n));
        } else {
            lines.add("[ !! ] Папка не найдена");
        }
        lines.add(SortJournal.latest(ctx.paths().actionsDir())
                .map(j -> "Последняя: " + WHEN.format(j.createdAtInstant().atZone(ZoneId.systemDefault()))
                        + " · " + j.moves().size() + " " + files(j.moves().size()) + (j.undone() ? " (отменена)" : ""))
                .orElse("Ещё не запускалась"));
        if (s.schedule.enabled) {
            lines.add("Авто: " + com.winx.tools.sorter.logic.SortSchedule.describeRun(
                    com.winx.tools.sorter.logic.SortSchedule.of(s.schedule.day, s.schedule.time)
                            .nextRun(java.time.LocalDateTime.now())));
        }
        return new OverviewCard(lines, "ЗАПУСТИТЬ");
    }

    /** Folder chosen in settings, or the user's Downloads. */
    static Path folder(Settings.Sorter s) {
        return s.folder != null && !s.folder.isBlank() ? Path.of(s.folder) : AppPaths.downloadsDir();
    }

    static SorterRules rules(Settings.Sorter s) {
        List<SorterRules.NameRule> byName = s.nameRules == null ? List.of()
                : s.nameRules.stream().map(r -> new SorterRules.NameRule(r.pattern, r.folder)).toList();
        return new SorterRules(s.rules != null ? s.rules : SorterRules.defaults(), byName, s.includeOther);
    }

    static SorterExecutor.Grouping grouping(Settings.Sorter s) {
        return SorterExecutor.Grouping.parse(s.grouping);
    }

    static SorterPlanner planner(Settings.Sorter s) {
        return planner(s, Clock.systemDefaultZone());
    }

    static SorterPlanner planner(Settings.Sorter s, Clock clock) {
        return new SorterPlanner(rules(s), SorterPlanner.DEFAULT_MIN_AGE, clock);
    }

    /** Russian plural: 1 файл, 2 файла, 5 файлов. */
    static String files(int n) {
        int mod100 = n % 100;
        int mod10 = n % 10;
        if (mod100 >= 11 && mod100 <= 14) return "файлов";
        if (mod10 == 1) return "файл";
        if (mod10 >= 2 && mod10 <= 4) return "файла";
        return "файлов";
    }
}
