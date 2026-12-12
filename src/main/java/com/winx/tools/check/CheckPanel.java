package com.winx.tools.check;

import com.sun.jna.platform.win32.Shell32;
import com.sun.jna.platform.win32.WinUser;
import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.ProgressListener;
import com.winx.core.SystemInfo;
import com.winx.core.TaskRunner;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.check.logic.PcCheck;
import com.winx.tools.check.logic.SpeedMeasure;
import com.winx.tools.tweaks.logic.WinRegistry;
import com.winx.ui.components.FxProgress;
import com.winx.ui.components.Panel;
import com.winx.ui.components.TaskProgressPanel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** «Проверка ПК» on the Overview: one button, what was found on this computer, and a speed test before and after. */
public final class CheckPanel extends VBox {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final AppContext ctx;
    private final Consumer<String> openTool;
    private final SpeedMeasure measure;

    private final Label headline = label("Что стоит исправить именно на этом компьютере?", "summary-total");
    private final Label about = label("Проверяет защиту, драйверы, диски, память, питание, батарею и автозапуск. Только смотрит, "
            + "ничего не меняет. Займёт несколько секунд.", "muted", "small");
    private final Button run = button("ПРОВЕРИТЬ КОМПЬЮТЕР", this::check);
    private final VBox findings = new VBox(12);
    private final VBox speed = new VBox(8);
    private final TaskProgressPanel progress;
    private boolean checked;
    private boolean recheck;
    private boolean busy;

    public CheckPanel(AppContext ctx, Consumer<String> openTool) {
        this.ctx = ctx;
        this.openTool = openTool;
        this.measure = new SpeedMeasure(ctx.paths().dataDir().resolve("measure.json"));
        progress = new TaskProgressPanel(() -> ctx.taskRunner().cancelCurrent());
        progress.setVisible(false);
        progress.setManaged(false);

        run.getStyleClass().add("primary");
        VBox text = new VBox(4, headline, about);
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox top = new HBox(16, text, run);
        top.setAlignment(Pos.CENTER_LEFT);
        for (VBox b : List.of(findings, speed)) {
            b.setVisible(false);
            b.managedProperty().bind(b.visibleProperty());
        }
        Panel panel = new Panel("Проверка ПК", top, findings, speed, progress);
        panel.setSpacing(14);
        getChildren().add(panel);
        showSpeed(null);
    }

    /** The Overview is open again: when the user went to fix something, look once more. */
    public void shown() {
        if (recheck && !busy && ctx.taskRunner().current().isEmpty()) check();
    }

    // ================================================================== check

    private void check() {
        recheck = false;
        boolean started = submit("Проверка ПК", false, ProgressListener.NONE, (l, t) -> {
            List<BenchResult> last = new BenchHistory(ctx.paths().historyFile()).latestRuns(1);
            return PcCheck.evaluate(PcCheck.read(new WinRegistry(), last.isEmpty() ? null : last.get(0)));
        }, (r, e) -> {
            run.setText("[ ПРОВЕРИТЬ СНОВА ]");
            if (r == null) {
                headline.setText("Проверка не получилась: " + (e == null ? "причина неизвестна" : e.getMessage()));
                return;
            }
            checked = true;
            show(r);
            showSpeed(null);
        });
        if (started) run.setText("[ ПРОВЕРЯЮ… ]");
    }

    private void show(PcCheck.Report r) {
        headline.setText(r.headline());
        about.setText("Проверено в " + LocalTime.now().format(TIME) + (r.findings().isEmpty() ? "." : ". Важное — сверху."));
        findings.getChildren().setAll(r.findings().stream().map(this::row).toList());
        if (!r.fine().isEmpty()) findings.getChildren().add(label("[ OK ]  " + String.join("  ·  ", r.fine()), "muted", "small"));
        findings.setVisible(true);
        ctx.actionLog().append("check", "Проверка ПК: " + r.headline());
    }

    private Node row(PcCheck.Finding f) {
        boolean problem = f.level() == PcCheck.Level.PROBLEM;
        Label mark = new Label(f.level().mark());
        mark.setMinWidth(50);
        mark.getStyleClass().add(problem ? "summary-total" : "muted");
        VBox text = new VBox(3, label(f.title(), problem ? "summary-total" : "secondary"), label(f.text(), "muted", "small"));
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(8, mark, text);
        row.setAlignment(Pos.TOP_LEFT);
        if (f.action() != null) {
            Button b = button(f.action().label(), () -> open(f.action()));
            HBox.setMargin(b, new Insets(0, 0, 0, 8));
            row.getChildren().add(b);
        }
        return row;
    }

    private void open(PcCheck.Action a) {
        recheck = true;
        if (a.tool() != null) {
            openTool.accept(a.tool());
            return;
        }
        try {
            Shell32.INSTANCE.ShellExecute(null, "open", a.uri(), null, null, WinUser.SW_SHOWNORMAL);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Cannot open " + a.uri(), e);
        }
    }

    // ================================================================== before and after

    /** @param note shown under the numbers, e.g. why a test stopped; may be null */
    private void showSpeed(String note) {
        SpeedMeasure.Saved s = measure.saved();
        speed.setVisible(checked || s.before() != null);
        speed.getChildren().setAll(label("ЗАМЕР ДО И ПОСЛЕ", "panel-title"));
        HBox buttons = new HBox(10);
        buttons.setAlignment(Pos.CENTER_LEFT);
        if (s.before() == null) {
            speed.getChildren().add(label("Станет ли компьютер быстрее? Замерьте скорость сейчас, потом внесите изменения и замерьте "
                    + "снова. Проверяются процессор и память, около 35 секунд. Закройте тяжёлые программы.", "muted", "small"));
            buttons.getChildren().add(button("ЗАМЕРИТЬ «ДО»", () -> measure(true)));
        } else {
            String line = "До: " + points(s.before());
            if (s.after() == null) {
                speed.getChildren().addAll(label(line, "secondary"), label("Теперь внесите изменения и замерьте ещё раз. "
                        + "Замер сохранён, компьютер можно перезагрузить.", "muted", "small"));
            } else {
                SpeedMeasure.Verdict v = SpeedMeasure.compare(s.before(), s.after());
                speed.getChildren().addAll(label(line + "   ·   После: " + points(s.after()), "secondary"), label(v.text(), "summary-total"));
                v.notes().forEach(n -> speed.getChildren().add(label("[ !! ]  " + n, "muted", "small")));
            }
            buttons.getChildren().addAll(button(s.after() == null ? "ЗАМЕРИТЬ «ПОСЛЕ»" : "ЗАМЕРИТЬ «ПОСЛЕ» ЕЩЁ РАЗ", () -> measure(false)),
                    button("НАЧАТЬ ЗАНОВО", () -> {
                        measure.clear();
                        showSpeed(null);
                    }));
        }
        if (note != null) speed.getChildren().add(label(note, "secondary"));
        speed.getChildren().add(buttons);
    }

    private static String points(SpeedMeasure.Run r) {
        return Math.round(r.total()) + " баллов (" + WHEN.format(Instant.parse(r.time()).atZone(ZoneId.systemDefault())) + ")";
    }

    private void measure(boolean before) {
        SystemInfo.Snapshot s = ctx.systemSnapshot().getNow(null);
        String cpu = s == null ? "" : s.cpuName();
        FxProgress fx = new FxProgress(progress::update, lines -> { });
        boolean started = submit("Замер скорости", true, fx,
                (l, t) -> SpeedMeasure.run(cpu, Runtime.getRuntime().availableProcessors(), l, t), (r, e) -> {
                    fx.flush();
                    showProgress(false);
                    if (r != null) {
                        if (before) measure.before(r);
                        else measure.after(r);
                        ctx.actionLog().append("check", "Замер «" + (before ? "до" : "после") + "»: "
                                + Math.round(r.total()) + " баллов");
                    }
                    showSpeed(e == null ? null : e instanceof CancellationException ? "Замер остановлен, результат не сохранён."
                            : "Замер не получился: " + e.getMessage());
                });
        if (started) {
            progress.start("Замер скорости", 0);
            showProgress(true);
        }
    }

    private void showProgress(boolean on) {
        progress.setVisible(on);
        progress.setManaged(on);
    }

    // ================================================================== common

    /** @return false when something else is running; the user is told */
    private <T> boolean submit(String name, boolean quiet, ProgressListener l, TaskRunner.Job<T> job, BiConsumer<T, Throwable> done) {
        CompletableFuture<T> f;
        try {
            f = ctx.taskRunner().submit(name, quiet, job, l);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(getScene().getWindow(), "Подождите", e.getMessage());
            return false;
        }
        setBusy(true);
        f.whenComplete((v, e) -> Platform.runLater(() -> {
            setBusy(false);
            Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
            if (cause != null && !(cause instanceof CancellationException)) AppLog.error(name + " failed", cause);
            done.accept(v, cause);
        }));
        return true;
    }

    private void setBusy(boolean on) {
        busy = on;
        run.setDisable(on);
        speed.setDisable(on);
    }

    private static Button button(String text, Runnable action) {
        Button b = new Button("[ " + text + " ]");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static Label label(String text, String... styles) {
        Label l = new Label(text);
        l.getStyleClass().addAll(styles);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }
}
