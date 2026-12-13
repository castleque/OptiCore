package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.benchmark.logic.BenchTest;
import com.winx.tools.benchmark.logic.StressTest;
import com.winx.ui.components.Panel;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.winx.core.L.tr;

/** «Сравнение»: past runs and the change to the previous run with the same tests (SRS FR-B10). */
final class ComparePane extends VBox {

    private static final int ROWS = 10;

    private final BenchHistory history;
    private final GridPane runs = new GridPane();
    private final GridPane stress = new GridPane();
    private final Label runsEmpty = new Label(tr("Тестов пока не было."));
    private final Label stressEmpty = new Label(tr("Нагрузку пока не запускали."));

    ComparePane(AppContext ctx) {
        super(14);
        history = new BenchHistory(ctx.paths().historyFile());
        for (GridPane g : List.of(runs, stress)) {
            g.setHgap(18);
            g.setVgap(4);
        }
        runsEmpty.getStyleClass().add("muted");
        stressEmpty.getStyleClass().add("muted");
        Label hint = new Label(tr("Δ — изменение общего балла к предыдущему запуску с теми же тестами: удобно сравнивать до и после чистки, обновления драйверов или апгрейда."));
        hint.getStyleClass().addAll("muted", "small");
        hint.setWrapText(true);
        getChildren().addAll(new Panel(tr("Тесты · последние {0}", ROWS), hint, runsEmpty, runs),
                new Panel(tr("Нагрузка · последние 5"), stressEmpty, stress));
    }

    /** Draws the saved runs again, newest first, each with the difference from the comparable run before it. */
    void refresh() {
        List<BenchResult> all = history.latestRuns(100);
        runs.getChildren().clear();
        show(runsEmpty, runs, all.isEmpty());
        if (!all.isEmpty()) {
            header(runs, tr("КОГДА"), tr("РЕЖИМ"), tr("ОБЩИЙ"), "Δ", "CPU", "RAM", tr("ДИСК"));
            for (int i = 0; i < Math.min(ROWS, all.size()); i++) {
                BenchResult r = all.get(i);
                BenchResult prev = BenchmarkTool.previous(all, i);
                cells(runs, i + 1, i == 0, BenchmarkTool.when(r.time()), r.mode(), BenchmarkTool.points(r.total()),
                        prev == null ? "—" : BenchmarkTool.diff(r.total(), prev.total()),
                        block(r, BenchTest.Block.CPU), block(r, BenchTest.Block.RAM), block(r, BenchTest.Block.DISK));
            }
        }
        List<StressTest.Result> st = new ArrayList<>(history.stress());
        Collections.reverse(st);
        stress.getChildren().clear();
        show(stressEmpty, stress, st.isEmpty());
        if (!st.isEmpty()) {
            header(stress, tr("КОГДА"), tr("ДЛИТ."), "CPU", tr("НАЧАЛО → КОНЕЦ"), tr("ОШИБКИ"), tr("ЧТО"));
            for (int i = 0; i < Math.min(5, st.size()); i++) {
                StressTest.Result r = st.get(i);
                Double drop = r.cpuDropPct();
                cells(stress, i + 1, i == 0, BenchmarkTool.when(r.time()), Format.duration(Duration.ofSeconds(Math.round(r.seconds()))),
                        r.cpuAvg() == null ? "—" : BenchmarkTool.points(r.cpuAvg()),
                        drop == null ? "—" : BenchmarkTool.diff(r.cpuEnd(), r.cpuStart()),
                        String.valueOf(r.cpuErrors() + r.ramErrors()), r.what());
            }
        }
    }

    private static String block(BenchResult r, BenchTest.Block b) {
        Double v = r.block(b);
        return v == null ? "—" : BenchmarkTool.points(v);
    }

    private static void show(Label empty, GridPane grid, boolean isEmpty) {
        empty.setManaged(isEmpty);
        empty.setVisible(isEmpty);
        grid.setManaged(!isEmpty);
        grid.setVisible(!isEmpty);
    }

    private static void header(GridPane g, String... names) {
        for (int c = 0; c < names.length; c++) {
            Label h = new Label(names[c]);
            h.getStyleClass().addAll("muted", "small");
            g.add(h, c, 0);
        }
    }

    private static void cells(GridPane g, int row, boolean newest, String... values) {
        for (int c = 0; c < values.length; c++) {
            Label l = new Label(values[c]);
            l.getStyleClass().add(newest ? "summary-total" : "secondary");
            g.add(l, c, row);
        }
    }
}
