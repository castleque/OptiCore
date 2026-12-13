package com.winx.tools.sorter;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.Settings;
import com.winx.core.TaskRunner;
import com.winx.tools.sorter.logic.SortJournal;
import com.winx.tools.sorter.logic.SortPlan;
import com.winx.tools.sorter.logic.SortUndo;
import com.winx.tools.sorter.logic.SorterExecutor;
import com.winx.ui.Desktop;
import com.winx.ui.components.FxProgress;
import com.winx.ui.components.TaskProgressPanel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/**
 * Step-by-step mode of the sorter for people who don't want to read a table:
 * 1) which folder, 2) what was found (big tiles, click to keep in place), 3) done, with
 * one button to put everything back. Uses the same planner, executor and journal as the
 * full screen, so an undo here and there is the same thing.
 */
final class SorterWizard extends VBox {

    private final AppContext ctx;
    private final Settings.Sorter settings;
    private final Runnable onExit;

    private final Label steps = new Label();
    private final Button exit = new Button(tr("[ ВЫЙТИ ]"));
    private final VBox body = new VBox(18);
    private final TaskProgressPanel progress;

    private SortPlan plan;
    /** Category → whether its files will be moved. Insertion order = order of the tiles. */
    private final Map<String, Boolean> chosen = new LinkedHashMap<>();
    private boolean busy;

    SorterWizard(AppContext ctx, Runnable onExit) {
        super(22);
        this.ctx = ctx;
        this.settings = ctx.settings().sorter;
        this.onExit = onExit;
        this.progress = new TaskProgressPanel(() -> ctx.taskRunner().cancelCurrent());

        steps.getStyleClass().add("wizard-steps");
        exit.setMinWidth(Region.USE_PREF_SIZE);
        exit.setOnAction(e -> {
            if (!busy) onExit.run();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(12, steps, spacer, exit);
        header.setAlignment(Pos.CENTER_LEFT);

        body.setMaxWidth(760);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("plain-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(header, scroll);
    }

    /** Opens the wizard at step 1. */
    void restart() {
        plan = null;
        chosen.clear();
        stepFolder();
    }

    // ------------------------------------------------------------------ step 1: folder

    private void stepFolder() {
        setStep(1);
        Label folder = new Label(folder().toString());
        folder.getStyleClass().add("wizard-folder");
        folder.setWrapText(true);
        folder.setMaxWidth(Double.MAX_VALUE);

        Button next = bigPrimary(tr("[ ДАЛЬШЕ  → ]"), this::scan);
        Button other = new Button(tr("[ ДРУГАЯ ПАПКА ]"));
        other.getStyleClass().add("big");
        other.setOnAction(e -> chooseFolder());

        show(question(tr("Какую папку разобрать?")),
                text(tr("Ничего не удаляется.")),
                folder,
                row(next, other));
        next.requestFocus();
    }

    /** Looks through the folder and opens the next step with what it has found. */
    private void scan() {
        Path folder = folder();
        if (!Files.isDirectory(folder)) {
            WinxDialog.info(window(), tr("Папка не найдена"), tr("Папки «{0}» нет. Выберите другую.", folder));
            return;
        }
        progress.start(tr("Смотрю, что лежит в папке"), 0);
        show(progress);
        run(tr("Сканирование"), (l, t) -> SorterTool.planner(settings).scan(folder, l, t), p -> {
            plan = p;
            chosen.clear();
            p.byCategory().keySet().forEach(c -> chosen.put(c, true));
            stepPlan();
        }, this::stepFolder);
    }

    // ------------------------------------------------------------------ step 2: what was found

    private void stepPlan() {
        setStep(2);
        if (plan.items().isEmpty()) {
            show(question(tr("Здесь уже порядок")),
                    text(plan.skipped().isEmpty()
                            ? tr("Нечего раскладывать.")
                            : tr("Нечего раскладывать.")),
                    row(bigPrimary(tr("[ ГОТОВО ]"), onExit), back(this::stepFolder)));
            return;
        }

        FlowPane tiles = new FlowPane(12, 12);
        plan.byCategory().forEach((category, stats) -> tiles.getChildren().add(tile(category, stats)));

        Button go = bigPrimary("", this::sort);
        updateGoButton(go);
        tiles.getChildren().forEach(n -> n.addEventHandler(javafx.scene.input.MouseEvent.MOUSE_CLICKED,
                e -> updateGoButton(go)));

        Label hint = text(tr("Щелчок по плитке — не трогать."));
        Label safe = muted(tr("Можно вернуть одной кнопкой."));
        show(question(tr("Вот что я нашёл")), hint, tiles, row(go, back(this::stepFolder)), safe);
        go.requestFocus();
    }

    /** A big button for a category. A click decides whether its files will be moved. */
    private Node tile(String category, SortPlan.CategoryStats stats) {
        Label name = new Label(category);
        name.getStyleClass().add("wizard-tile-name");
        Label count = new Label(stats.files() + " " + SorterTool.files(stats.files()) + " · " + Format.bytes(stats.bytes()));
        count.getStyleClass().add("secondary");
        Label mark = new Label();
        VBox tile = new VBox(name, count, mark);
        tile.getStyleClass().add("wizard-tile");
        tile.setPrefWidth(230);
        Runnable paint = () -> {
            boolean on = chosen.get(category);
            mark.setText(on ? "[x]" : tr("[ ] не трогать"));
            mark.getStyleClass().setAll("label", on ? "secondary" : "muted");
            if (on) tile.getStyleClass().remove("off");
            else if (!tile.getStyleClass().contains("off")) tile.getStyleClass().add("off");
        };
        paint.run();
        tile.setOnMouseClicked(e -> {
            chosen.put(category, !chosen.get(category));
            paint.run();
        });
        return tile;
    }

    private void updateGoButton(Button go) {
        int n = selectedItems().size();
        go.setText(n == 0 ? tr("[ НИЧЕГО НЕ ВЫБРАНО ]") : tr("[ РАЗЛОЖИТЬ {0} {1} ]", n, SorterTool.files(n).toUpperCase()));
        go.setDisable(n == 0);
    }

    private List<SortPlan.Item> selectedItems() {
        return plan.items().stream().filter(i -> chosen.getOrDefault(i.category(), false)).toList();
    }

    // ------------------------------------------------------------------ step 3: move and result

    private void sort() {
        List<SortPlan.Item> items = selectedItems();
        if (items.isEmpty()) return;
        Path folder = plan.folder();
        SorterExecutor executor = new SorterExecutor(ctx.paths().actionsDir(), SorterTool.grouping(settings), Clock.systemDefaultZone());
        setStep(3);
        progress.start(tr("Раскладываю файлы"), items.size());
        show(progress);
        run(tr("Сортировка"), (l, t) -> executor.execute(folder, items, l, t), r -> {
            if (r.moved() > 0) {
                ctx.actionLog().append("sorter", tr("Мастер: перемещено {0} {1} ({2}){3} · {4}", r.moved(), SorterTool.files(r.moved()), Format.bytes(r.movedBytes()), r.cancelled() ? tr(" (остановлено)") : "", folder));
            }
            stepDone(r);
        }, this::stepPlan);
    }

    /** The last step: how much was sorted, what was skipped, and the way back. */
    private void stepDone(SorterExecutor.Result r) {
        setStep(3);
        Label big = new Label(String.valueOf(r.moved()));
        big.getStyleClass().add("big-number");
        Label what = text(tr("{0} разложено ({1})", SorterTool.files(r.moved()), Format.bytes(r.movedBytes())));
        HBox number = new HBox(14, big, what);
        number.setAlignment(Pos.CENTER_LEFT);

        StringBuilder extra = new StringBuilder();
        if (r.cancelled()) extra.append(tr("Остановлено.\n"));
        if (r.skipped() > 0) extra.append(tr("Пропущено ")).append(r.skipped()).append("\n");
        if (r.errors() > 0) extra.append(tr("Ошибок: ")).append(r.errors()).append("\n");

        Button open = bigPrimary(tr("[ ОТКРЫТЬ ПАПКУ ]"), () -> Desktop.openFolder(plan.folder()));
        Button undo = new Button(tr("[ ВЕРНУТЬ ]"));
        undo.getStyleClass().add("big");
        undo.setDisable(r.moved() == 0);
        undo.setOnAction(e -> undo());
        Button done = new Button(tr("[ ГОТОВО ]"));
        done.getStyleClass().add("big");
        done.setOnAction(e -> onExit.run());

        show(question(r.moved() > 0 ? tr("Готово!") : tr("Ничего не перенесено")),
                number,
                muted(extra.toString().strip()),
                row(open, undo, done));
        open.requestFocus();
    }

    /** Puts the files of the latest sorting back. */
    private void undo() {
        var journalFile = SortJournal.latestUndoable(ctx.paths().actionsDir());
        if (journalFile.isEmpty()) return;
        progress.start(tr("Возвращаю файлы на место"), 0);
        show(progress);
        run(tr("Отмена сортировки"), (l, t) -> new SortUndo().undo(journalFile.get(), l, t), r -> {
            ctx.actionLog().append("sorter", tr("Мастер: отменена сортировка, возвращено {0} {1}", r.restored(), SorterTool.files(r.restored())));
            Label big = new Label(String.valueOf(r.restored()));
            big.getStyleClass().add("big-number");
            HBox number = new HBox(14, big, text(tr("{0} возвращено", SorterTool.files(r.restored()))));
            number.setAlignment(Pos.CENTER_LEFT);
            show(question(r.left() > 0 ? tr("Вернулось не всё") : tr("Всё как было")), number,
                    muted(r.skipped() + r.errors() > 0 ? tr("Не вернулось: {0}", r.skipped() + r.errors())
                            + (r.left() > 0 ? tr(". Закройте программы, где открыты эти файлы, и отмените сортировку ещё раз.") : "") : ""),
                    row(bigPrimary(tr("[ ГОТОВО ]"), onExit)));
        }, this::stepFolder);
    }

    // ------------------------------------------------------------------ plumbing

    private <T> void run(String name, TaskRunner.Job<T> job, Consumer<T> onDone, Runnable onFail) {
        FxProgress fx = new FxProgress((f, step) -> progress.update(f, step), lines -> { });
        CompletableFuture<T> future;
        try {
            future = ctx.taskRunner().submit(name, false, job, fx);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            onFail.run();
            return;
        }
        setBusy(true);
        future.whenComplete((result, error) -> {
            fx.flush();
            Platform.runLater(() -> {
                setBusy(false);
                if (error == null) {
                    onDone.accept(result);
                    return;
                }
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                if (!(cause instanceof CancellationException)) {
                    WinxDialog.info(window(), tr("Что-то пошло не так"), String.valueOf(cause.getMessage()));
                }
                onFail.run();
            });
        });
    }

    private void setBusy(boolean b) {
        busy = b;
        exit.setDisable(b);
    }

    /** Chooses another folder and goes back to the first step with it. */
    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(tr("Какую папку разобрать"));
        File current = folder().toFile();
        if (current.isDirectory()) chooser.setInitialDirectory(current);
        File picked = chooser.showDialog(window());
        if (picked != null) {
            settings.folder = picked.getAbsolutePath();
            ctx.saveSettings();
            stepFolder();
        }
    }

    private Path folder() {
        return SorterTool.folder(settings);
    }

    private void setStep(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 3; i++) sb.append(i <= n ? "■ " : "□ ");
        steps.setText(tr("{0}  ШАГ {1} ИЗ 3", sb, n));
    }

    private void show(Node... nodes) {
        body.getChildren().setAll(nodes);
    }

    private Button bigPrimary(String text, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().addAll("primary", "big");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    private Button back(Runnable action) {
        Button b = new Button(tr("[ ←  НАЗАД ]"));
        b.getStyleClass().add("big");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static HBox row(Node... nodes) {
        HBox row = new HBox(10, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        for (Node n : nodes) if (n instanceof Region r) r.setMinWidth(Region.USE_PREF_SIZE);
        return row;
    }

    private static Label question(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("wizard-question");
        return l;
    }

    private static Label text(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("wizard-text");
        l.setWrapText(true);
        return l;
    }

    private static Label muted(String s) {
        Label l = new Label(s);
        l.getStyleClass().add("muted");
        l.setWrapText(true);
        l.setManaged(!s.isBlank());
        l.setVisible(!s.isBlank());
        return l;
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
