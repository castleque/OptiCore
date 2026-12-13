package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.ScalingTest;
import com.winx.ui.components.Panel;
import com.winx.ui.components.SquareBar;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** «Потоки»: CPU points on 1, 2, 4 … all threads — how well the cores work together. */
final class ScalingPane extends VBox {

    private final AppContext ctx;
    private final Consumer<Boolean> onBusy;
    private final Button run = new Button(tr("[ ЗАПУСТИТЬ ]"));
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final Label status = new Label();
    private final VBox resultBox = new VBox();
    private final List<ScalingTest.Step> live = new ArrayList<>();
    private int cores = Runtime.getRuntime().availableProcessors() / 2;
    private int logical = Runtime.getRuntime().availableProcessors();

    ScalingPane(AppContext ctx, Consumer<Boolean> onBusy) {
        super(12);
        this.ctx = ctx;
        this.onBusy = onBusy;
        Label about = new Label(tr("Одни и те же задачи процессора на 1, 2, 4 … всех потоках. Идеально: вдвое больше потоков — вдвое больше баллов. Потоки сверх числа ядер (Hyper-Threading / SMT) дают заметно меньше — это нормально. Около 20 секунд."));
        about.getStyleClass().addAll("muted", "small");
        about.setWrapText(true);
        run.getStyleClass().add("primary");
        run.setOnAction(e -> start());
        stop.setOnAction(e -> {
            stop.setDisable(true);
            ctx.taskRunner().cancelCurrent();
        });
        stop.setVisible(false);
        stop.managedProperty().bind(stop.visibleProperty());
        status.getStyleClass().add("result-line");
        status.setWrapText(true);
        for (Button b : List.of(run, stop)) b.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(14, run, stop, status);
        row.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(about, row, resultBox);
        List<ScalingTest.Result> saved = new BenchHistory(ctx.paths().historyFile()).scaling();
        if (!saved.isEmpty()) show(saved.get(saved.size() - 1).steps(), saved.get(saved.size() - 1).verdict());
    }

    void setSystem(int cores, int logical) {
        this.cores = cores;
        this.logical = logical;
    }

    /** Measures the score with a growing number of threads and draws every step as soon as it is ready. */
    private void start() {
        live.clear();
        TaskRunner.Job<ScalingTest.Result> job = (l, t) -> ScalingTest.run(cores, logical, 400, t,
                (s, f) -> Platform.runLater(() -> {
                    live.add(s);
                    status.setText(tr("ИДЁТ · {0}%  ·  {1} потоков: {2} очк.", Math.round(f * 100), s.threads(), BenchmarkTool.points(s.points())));
                    show(live, null);
                }));
        CompletableFuture<ScalingTest.Result> f;
        try {
            f = ctx.taskRunner().submit(tr("Потоки"), true, job, ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(getScene().getWindow(), tr("Подождите"), e.getMessage());
            return;
        }
        busy(true);
        status.setText(tr("ИДЁТ · прогрев…"));
        resultBox.getChildren().clear();
        f.whenComplete((r, err) -> Platform.runLater(() -> {
            busy(false);
            if (err == null) {
                new BenchHistory(ctx.paths().historyFile()).add(r);
                show(r.steps(), r.verdict());
                status.setText(tr("[ OK ] Готово."));
                ctx.actionLog().append("benchmark", tr("Масштабирование по потокам: {0}", r.verdict()));
                return;
            }
            Throwable c = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
            if (c instanceof CancellationException) {
                status.setText(tr("[ -- ] Остановлено."));
            } else {
                AppLog.error("Scaling test failed", c);
                status.setText("[ ERR ] " + c.getMessage());
            }
        }));
    }

    private void busy(boolean on) {
        onBusy.accept(on);
        run.setDisable(on);
        stop.setDisable(false);
        stop.setVisible(on);
    }

    /** Draws the score, the speed-up and the efficiency for each number of threads. */
    private void show(List<ScalingTest.Step> steps, String verdict) {
        GridPane g = new GridPane();
        g.setHgap(16);
        g.setVgap(6);
        String[] heads = {tr("ПОТОКОВ"), tr("БАЛЛЫ"), "", tr("УСКОРЕНИЕ"), tr("ЭФФЕКТИВНОСТЬ")};
        for (int i = 0; i < heads.length; i++) {
            Label h = new Label(heads[i]);
            h.getStyleClass().addAll("muted", "small");
            g.add(h, i, 0);
        }
        double max = steps.stream().mapToDouble(ScalingTest.Step::points).max().orElse(1);
        int y = 1;
        for (ScalingTest.Step s : steps) {
            SquareBar bar = new SquareBar();
            bar.setProgress(s.points() / max);
            GridPane.setHgrow(bar, Priority.ALWAYS);
            Label n = new Label(s.threads() + (s.threads() == cores && cores != logical ? tr(" (ядер)") : ""));
            n.getStyleClass().add("secondary");
            Label p = new Label(BenchmarkTool.points(s.points()));
            p.getStyleClass().add("summary-total");
            Label sp = new Label("×" + String.format(java.util.Locale.ROOT, "%.2f", s.speedup()).replace('.', com.winx.core.L.decimalPoint()));
            sp.getStyleClass().add("secondary");
            Label ef = new Label(Math.round(s.efficiency()) + "%");
            ef.getStyleClass().add("muted");
            g.addRow(y++, n, p, bar, sp, ef);
        }
        ColumnConstraints c = new ColumnConstraints();
        for (int i = 0; i < 5; i++) g.getColumnConstraints().add(i == 2 ? growing() : c);
        Panel panel = new Panel(tr("Масштабирование по потокам"), g);
        if (verdict != null) {
            Label v = new Label(verdict);
            v.getStyleClass().add("secondary");
            v.setWrapText(true);
            panel.getChildren().add(v);
        }
        Label note = new Label(tr("Баллы — в масштабе теста «одно ядро»: один поток среднего ПК 2020 года ≈ 1000."));
        note.getStyleClass().addAll("muted", "small");
        panel.getChildren().add(note);
        resultBox.getChildren().setAll(panel);
    }

    private static ColumnConstraints growing() {
        ColumnConstraints c = new ColumnConstraints();
        c.setHgrow(Priority.ALWAYS);
        c.setMinWidth(160);
        return c;
    }
}
