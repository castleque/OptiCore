package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.BenchResult;
import javafx.scene.Node;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.winx.core.L.tr;

/** Tool 4: CPU, memory and disk speed in points, plus a stress load on what the user picks (SRS part 7). */
public final class BenchmarkTool implements Tool {

    static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private final AppContext ctx;

    public BenchmarkTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "benchmark"; }
    @Override public String title() { return tr("БЕНЧМАРК"); }
    @Override public String screenTitle() { return tr("Бенчмарк"); }
    @Override public String description() { return tr("Баллы процессора, памяти и диска — и нагрузка на то, что выберете."); }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new BenchmarkView(ctx);
    }

    /** The card on the overview: the latest total score and how it changed since the comparable run before. */
    @Override
    public OverviewCard overviewCard() {
        List<String> lines = new ArrayList<>();
        List<BenchResult> runs = new BenchHistory(ctx.paths().historyFile()).latestRuns(20);
        if (runs.isEmpty()) {
            lines.add(tr("Производительность процессора, памяти и диска."));
            lines.add(tr("Ещё не запускался"));
        } else {
            BenchResult r = runs.get(0);
            BenchResult prev = previous(runs, 0);
            lines.add(tr("Общий балл {0}{1}", points(r.total()), prev == null ? "" : "  " + diff(r.total(), prev.total())));
            lines.add(when(r.time()) + " · " + r.mode().toLowerCase(Locale.ROOT));
        }
        return new OverviewCard(lines, tr("ЗАПУСТИТЬ"));
    }

    /** The next older run with the same tests, or null. */
    static BenchResult previous(List<BenchResult> newestFirst, int index) {
        BenchResult r = newestFirst.get(index);
        for (int i = index + 1; i < newestFirst.size(); i++) if (r.comparable(newestFirst.get(i))) return newestFirst.get(i);
        return null;
    }

    static String when(String iso) {
        return WHEN.format(Instant.parse(iso).atZone(ZoneId.systemDefault()));
    }

    static String points(double v) {
        return String.format(Locale.ROOT, "%,d", Math.round(v)).replace(',', ' ');
    }

    /** "+4.2%" or "−1.1%". */
    static String diff(double now, double before) {
        if (before <= 0) return "";
        double d = (now - before) / before * 100;
        return (d >= 0 ? "+" : "−") + String.format(Locale.ROOT, "%.1f", Math.abs(d)) + "%";
    }
}
