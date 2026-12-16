package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import com.winx.core.SystemInfo;
import com.winx.core.TaskRunner;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.BenchReport;
import com.winx.tools.benchmark.logic.HardwareReport;
import com.winx.tools.benchmark.logic.PowerInfo;
import com.winx.tools.benchmark.logic.UpgradeAdvisor;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.benchmark.logic.BenchTest;
import com.winx.tools.benchmark.logic.BenchmarkRunner;
import com.winx.tools.benchmark.logic.DiskBench;
import com.winx.ui.components.ConsoleView;
import com.winx.ui.components.FxProgress;
import com.winx.ui.components.Panel;
import com.winx.ui.components.SquareBar;
import com.winx.ui.components.TaskProgressPanel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** «Тест»: presets, a tick for every test, options, the run itself and the scores (SRS FR-B02…FR-B09). */
final class TestPane extends VBox {

    enum Preset {
        FULL(tr("ПОЛНЫЙ"), tr("Все тесты, 3 повтора, медиана. Около 35 секунд.")),
        QUICK(tr("БЫСТРЫЙ"), tr("Все тесты по одному разу, файл 256 MB. Около 10 секунд, точность ниже.")),
        CPU("CPU", tr("Только процессор: одно ядро и все ядра.")),
        RAM("RAM", tr("Только память: скорость и задержка.")),
        DISK(tr("ДИСК"), tr("Только диск: запись, чтение, случайные 4K и 4K с очередью 32.")),
        CUSTOM(tr("СВОЙ"), tr("Отмеченные вручную тесты."));

        final String label;
        final String about;

        Preset(String label, String about) {
            this.label = label;
            this.about = about;
        }

        Set<BenchTest> tests() {
            return switch (this) {
                case FULL, QUICK -> EnumSet.allOf(BenchTest.class);
                case CPU -> EnumSet.of(BenchTest.CPU_SINGLE, BenchTest.CPU_MULTI);
                case RAM -> EnumSet.of(BenchTest.RAM_BANDWIDTH, BenchTest.RAM_LATENCY);
                case DISK -> EnumSet.of(BenchTest.DISK_WRITE, BenchTest.DISK_READ, BenchTest.DISK_RANDOM, BenchTest.DISK_RANDOM_Q32);
                case CUSTOM -> EnumSet.noneOf(BenchTest.class);
            };
        }
    }

    private final AppContext ctx;
    private final Settings.Benchmark settings;
    private final Consumer<Boolean> onBusy;
    private final Runnable onSaved;
    private final BenchHistory history;

    private final Map<Preset, Button> presetButtons = new EnumMap<>(Preset.class);
    private final Map<BenchTest, CheckBox> checks = new EnumMap<>(BenchTest.class);
    private final ComboBox<String> threadsBox = new ComboBox<>();
    private final ComboBox<String> diskBox = new ComboBox<>();
    private final ComboBox<String> fileBox = new ComboBox<>();
    private final ComboBox<String> repeatsBox = new ComboBox<>();
    private final ComboBox<String> cooldownBox = new ComboBox<>();
    private final Label presetAbout = new Label();
    private final Label estimate = new Label();
    private final Button runButton = new Button(tr("[ ЗАПУСТИТЬ ТЕСТ ]"));
    private final TaskProgressPanel progress;
    private final ConsoleView console = new ConsoleView();
    private final Label status = new Label();
    private final VBox resultBox = new VBox();
    private final VBox setup = new VBox(12);

    private Preset preset = Preset.FULL;
    private int cpuThreads = Runtime.getRuntime().availableProcessors();
    private boolean busy;
    private boolean applying;

    TestPane(AppContext ctx, Consumer<Boolean> onBusy, Runnable onSaved) {
        super(12);
        this.ctx = ctx;
        this.settings = ctx.settings().benchmark;
        this.onBusy = onBusy;
        this.onSaved = onSaved;
        this.history = new BenchHistory(ctx.paths().historyFile());

        progress = new TaskProgressPanel(() -> ctx.taskRunner().cancelCurrent());
        progress.setStoppingText(tr("Останавливаю тест…"));
        progress.setManaged(false);
        progress.setVisible(false);
        console.setPrefHeight(170);
        console.setMinHeight(120);
        console.setManaged(false);
        console.setVisible(false);
        status.getStyleClass().add("result-line");
        status.setWrapText(true);
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());

        setup.getChildren().addAll(presetRow(), testsPanel(), optionsRow(), runRow());
        getChildren().addAll(setup, progress, console, status, resultBox);

        Set<BenchTest> saved = savedTests();
        applyTests(saved);
        preset = match(saved);
        refreshPreset();
        List<BenchResult> runs = history.latestRuns(20);
        if (!runs.isEmpty()) showResult(runs.get(0), BenchmarkTool.previous(runs, 0));
    }

    /** Fills the lists of threads and disks once the facts about the computer are known. */
    void setSystem(SystemInfo.Snapshot s) {
        cpuThreads = s.logicalThreads();
        List<String> threads = new ArrayList<>();
        threads.add(tr("все ({0})", cpuThreads));
        for (int i = cpuThreads - 1; i >= 1; i--) threads.add(String.valueOf(i));
        threadsBox.getItems().setAll(threads);
        threadsBox.getSelectionModel().select(settings.threads <= 0 || settings.threads >= cpuThreads ? 0
                : cpuThreads - settings.threads);
        List<String> disks = s.disks().stream().map(SystemInfo.Disk::root).toList();
        diskBox.getItems().setAll(disks);
        String chosen = settings.disk != null && disks.contains(settings.disk) ? settings.disk
                : s.systemDisk() == null ? null : s.systemDisk().root();
        if (chosen != null) diskBox.getSelectionModel().select(chosen);
        refreshEstimate();
    }

    // ================================================================== layout

    private HBox presetRow() {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        Label caption = new Label(tr("РЕЖИМ"));
        caption.getStyleClass().add("muted");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        row.getChildren().add(caption);
        for (Preset p : Preset.values()) {
            if (p == Preset.CUSTOM) continue;
            Button b = new Button("[ " + p.label + " ]");
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setTooltip(new Tooltip(p.about));
            b.setOnAction(e -> choosePreset(p));
            presetButtons.put(p, b);
            row.getChildren().add(b);
        }
        return row;
    }

    /** The list of tests grouped by block: processor, memory, disk. */
    private Panel testsPanel() {
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(6);
        int row = 0;
        BenchTest.Block last = null;
        for (BenchTest t : BenchTest.values()) {
            if (t.block() != last) {
                last = t.block();
                Label head = new Label(last.label());
                head.getStyleClass().add("section-title");
                grid.add(head, 0, row++, 2, 1);
            }
            CheckBox c = new CheckBox(t.title());
            c.setMinWidth(Region.USE_PREF_SIZE);
            c.selectedProperty().addListener((o, a, b) -> {
                if (applying) return;
                preset = match(selected());
                refreshPreset();
            });
            Label about = new Label(t.about());
            about.getStyleClass().addAll("muted", "small");
            checks.put(t, c);
            grid.add(c, 0, row);
            grid.add(about, 1, row++);
        }
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(Region.USE_PREF_SIZE);
        grid.getColumnConstraints().add(c0);
        presetAbout.getStyleClass().addAll("muted", "small");
        presetAbout.setWrapText(true);
        return new Panel(tr("Что тестировать"), grid, presetAbout);
    }

    /** Options that make a test longer but more exact. */
    private FlowPane optionsRow() {
        fileBox.getItems().setAll("256 MB", "1 GB", "4 GB");
        fileBox.getSelectionModel().select(settings.fileMb == 256 ? 0 : settings.fileMb == 4096 ? 2 : 1);
        repeatsBox.getItems().setAll("1", "3", "5");
        repeatsBox.getSelectionModel().select(String.valueOf(settings.repeats));
        threadsBox.setTooltip(new Tooltip(tr("Сколько потоков нагружает тест «все ядра». Меньше — чтобы проверить, как CPU работает частично.")));
        diskBox.setTooltip(new Tooltip(tr("Диск для теста. Временный файл удаляется сразу после теста.")));
        fileBox.setTooltip(new Tooltip(tr("Размер тестового файла. Больше — точнее для дисков с большим кэшем, но дольше.")));
        repeatsBox.setTooltip(new Tooltip(tr("Каждый тест повторяется, в зачёт идёт средний (медиана) результат.")));
        cooldownBox.getItems().setAll(tr("нет"), tr("15 с"), tr("30 с"), tr("60 с"));
        cooldownBox.getSelectionModel().select(switch (settings.cooldownSec) {
            case 15 -> 1;
            case 30 -> 2;
            case 60 -> 3;
            default -> 0;
        });
        cooldownBox.setTooltip(new Tooltip(tr("Пауза между тестом одного ядра и всех ядер и после процессора.\nНагретый процессор снижает частоту — пауза делает результат честнее, особенно на ноутбуке.")));
        for (ComboBox<String> b : List.of(threadsBox, diskBox, fileBox, repeatsBox, cooldownBox)) {
            b.valueProperty().addListener((o, a, v) -> refreshEstimate());
        }
        FlowPane row = new FlowPane(14, 8, labeled(tr("ПОТОКОВ"), threadsBox), labeled(tr("ДИСК"), diskBox),
                labeled(tr("ФАЙЛ"), fileBox), labeled(tr("ПОВТОРОВ"), repeatsBox), labeled(tr("ОСТЫВАНИЕ"), cooldownBox));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private HBox runRow() {
        runButton.getStyleClass().add("primary");
        runButton.setMinWidth(Region.USE_PREF_SIZE);
        runButton.setOnAction(e -> start());
        estimate.getStyleClass().add("muted");
        HBox row = new HBox(14, runButton, estimate);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    static HBox labeled(String caption, Region control) {
        Label l = new Label(caption);
        l.getStyleClass().add("muted");
        l.setMinWidth(Region.USE_PREF_SIZE);
        control.setMinWidth(Region.USE_PREF_SIZE);
        HBox box = new HBox(8, l, control);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    // ================================================================== presets

    private void choosePreset(Preset p) {
        preset = p;
        applyTests(p.tests());
        refreshPreset();
    }

    private void applyTests(Set<BenchTest> tests) {
        applying = true;
        checks.forEach((t, c) -> c.setSelected(tests.contains(t)));
        applying = false;
    }

    /** The preset whose tests are exactly these; QUICK stays QUICK while all tests are ticked. */
    private Preset match(Set<BenchTest> tests) {
        if (preset == Preset.QUICK && tests.equals(Preset.QUICK.tests())) return Preset.QUICK;
        for (Preset p : List.of(Preset.FULL, Preset.CPU, Preset.RAM, Preset.DISK)) if (p.tests().equals(tests)) return p;
        return Preset.CUSTOM;
    }

    /** Marks the chosen mode. The quick one has fixed options, so their lists are switched off. */
    private void refreshPreset() {
        presetButtons.forEach((p, b) -> {
            b.getStyleClass().remove("primary");
            if (p == preset) b.getStyleClass().add("primary");
        });
        presetAbout.setText(tr("Режим «{0}»: {1}", preset.label, preset.about));
        boolean quick = preset == Preset.QUICK;
        fileBox.setDisable(quick);
        repeatsBox.setDisable(quick);
        refreshEstimate();
    }

    private Set<BenchTest> selected() {
        Set<BenchTest> s = EnumSet.noneOf(BenchTest.class);
        checks.forEach((t, c) -> {
            if (c.isSelected()) s.add(t);
        });
        return s;
    }

    private Set<BenchTest> savedTests() {
        if (settings.tests == null) return EnumSet.allOf(BenchTest.class);
        Set<BenchTest> s = EnumSet.noneOf(BenchTest.class);
        for (String n : settings.tests) {
            try {
                s.add(BenchTest.valueOf(n));
            } catch (IllegalArgumentException ignored) {
                // a test of an older version
            }
        }
        // 5.3 added 4K with queue 32: whoever ran the random 4K test before gets it too
        if (!settings.testsV53 && s.contains(BenchTest.DISK_RANDOM)) {
            s.add(BenchTest.DISK_RANDOM_Q32);
        }
        return s.isEmpty() ? EnumSet.allOf(BenchTest.class) : s;
    }

    /** Turns the controls on the screen into the options of the runner. */
    private BenchmarkRunner.Options options() {
        Set<BenchTest> tests = selected();
        int threads = threadsBox.getSelectionModel().getSelectedIndex() <= 0 ? cpuThreads
                : Integer.parseInt(threadsBox.getValue());
        String disk = diskBox.getValue() == null ? com.winx.core.Os.systemRoot() : diskBox.getValue();
        int cool = switch (cooldownBox.getSelectionModel().getSelectedIndex()) {
            case 1 -> 15;
            case 2 -> 30;
            case 3 -> 60;
            default -> 0;
        };
        if (preset == Preset.QUICK) return BenchmarkRunner.Options.quick(tests, threads, disk).withCooldown(cool);
        long file = switch (fileBox.getSelectionModel().getSelectedIndex()) {
            case 0 -> 256;
            case 2 -> 4096;
            default -> 1024;
        } * DiskBench.MB;
        BenchmarkRunner.Options o = BenchmarkRunner.Options.full(tests, threads, disk, file, preset.label);
        int repeats = repeatsBox.getValue() == null ? 3 : Integer.parseInt(repeatsBox.getValue());
        return new BenchmarkRunner.Options(o.mode(), tests, threads, disk, file, repeats, o.warmupMs(), o.cpuMsPerTask(),
                o.ramMs(), o.randomMs(), cool);
    }

    private void refreshEstimate() {
        if (selected().isEmpty()) {
            estimate.setText(tr("Отметьте хотя бы один тест."));
            runButton.setDisable(true);
            return;
        }
        runButton.setDisable(busy);
        estimate.setText(tr("Займёт около {0} с", Math.max(5, Math.round(options().estimateSec() / 5.0) * 5)));
    }

    // ================================================================== running

    private void start() {
        BenchmarkRunner.Options o = options();
        saveChoices(o);
        String cpu = ctx.systemSnapshot().getNow(null) == null ? "" : ctx.systemSnapshot().getNow(null).cpuName();
        FxProgress fx = new FxProgress(progress::update, console::appendAll);
        TaskRunner.Job<BenchResult> job = (listener, token) -> new BenchmarkRunner(o, cpu, listener, token).run();
        CompletableFuture<BenchResult> future;
        try {
            // pauses the status bar and other background refreshes (SRS FR-B11)
            future = ctx.taskRunner().submit(tr("Бенчмарк"), true, job, fx);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(getScene().getWindow(), tr("Подождите"), e.getMessage());
            return;
        }
        setBusy(true);
        console.getItems().clear();
        progress.start(tr("Бенчмарк · {0}", o.mode().toLowerCase(Locale.ROOT)), 0);
        status.setText("");
        future.whenComplete((r, error) -> {
            fx.flush();
            Platform.runLater(() -> finish(r, error));
        });
    }

    /** Saves the result and compares it with the latest run that had the same options. */
    private void finish(BenchResult r, Throwable error) {
        setBusy(false);
        if (error == null) {
            r = r.withMachine(machineText());
            List<BenchResult> before = history.latestRuns(50);
            history.add(r);
            BenchResult prev = before.stream().filter(r::comparable).findFirst().orElse(null);
            ctx.actionLog().append("benchmark", tr("Бенчмарк «{0}»: общий балл {1}{2}", r.mode(), BenchmarkTool.points(r.total()), blocksText(r)));
            showResult(r, prev);
            status.setText(tr("[ OK ] Готово: общий балл {0}{1}", BenchmarkTool.points(r.total()), prev == null ? "" : tr(" ({0} к прошлому такому же тесту)", BenchmarkTool.diff(r.total(), prev.total()))));
            onSaved.run();
            return;
        }
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (cause instanceof CancellationException) {
            status.setText(tr("[ -- ] Тест остановлен. Результат не сохранён, временный файл удалён."));
        } else {
            com.winx.core.AppLog.error("Benchmark failed", cause);
            status.setText("[ ERR ] " + cause.getMessage());
            console.appendAll(List.of(ConsoleView.line(ProgressListener.Level.ERROR,
                    cause.getClass().getSimpleName() + ": " + cause.getMessage())));
        }
    }

    /** The computer the test ran on, saved with the result: "Ноутбук · Firebat … · AMD Ryzen 7 … · 8 ядер / 16 потоков · RAM 31.3 GB". */
    private String machineText() {
        SystemInfo.Snapshot s = ctx.systemSnapshot().getNow(null);
        if (s == null) return null;
        return tr("{0}  ·  {1}  ·  {2} ядер / {3} потоков  ·  RAM {4}", s.deviceLabel(), s.cpuName(), s.physicalCores(), s.logicalThreads(), Format.bytes(s.ramTotalBytes()));
    }

    /** Locks the options while a test is running. */
    private void setBusy(boolean on) {
        busy = on;
        onBusy.accept(on);
        setup.setDisable(on);
        progress.setManaged(on);
        progress.setVisible(on);
        console.setManaged(true);
        console.setVisible(true);
        if (on) resultBox.getChildren().clear();
        refreshEstimate();
    }

    /** Remembers the choice for the next time. The quick mode does not overwrite the file size and the repeats. */
    private void saveChoices(BenchmarkRunner.Options o) {
        settings.tests = o.tests().stream().map(Enum::name).toList();
        settings.testsV53 = true;
        settings.threads = o.threads() >= cpuThreads ? 0 : o.threads();
        settings.disk = o.diskRoot();
        settings.cooldownSec = o.cooldownSec();
        if (preset != Preset.QUICK) {
            settings.fileMb = (int) (o.fileBytes() / DiskBench.MB);
            settings.repeats = o.repeats();
        }
        ctx.saveSettings();
    }

    // ================================================================== result

    private void showResult(BenchResult r, BenchResult prev) {
        resultBox.getChildren().clear();
        Label caption = new Label(tr("ОБЩИЙ БАЛЛ"));
        caption.getStyleClass().add("muted");
        Label total = new Label(BenchmarkTool.points(r.total()));
        total.getStyleClass().add("big-number");
        Label change = new Label(prev == null ? "" : tr("{0} к прошлому такому же тесту ({1})", BenchmarkTool.diff(r.total(), prev.total()), BenchmarkTool.when(prev.time())));
        change.getStyleClass().add("secondary");
        Label grade = new Label("[ " + com.winx.tools.benchmark.logic.Grade.of(r.total()).label().toUpperCase() + " ]");
        grade.getStyleClass().add("rating-badge");
        HBox head = new HBox(14, caption, total, grade, change);
        head.setAlignment(Pos.BASELINE_LEFT);
        Label verdict = new Label(com.winx.tools.benchmark.logic.Grade.verdict(r));
        verdict.getStyleClass().add("secondary");
        verdict.setWrapText(true);
        verdict.setMinHeight(Region.USE_PREF_SIZE);
        verdict.setPadding(new javafx.geometry.Insets(0, 0, 6, 0));

        GridPane blocks = new GridPane();
        blocks.setHgap(14);
        blocks.setVgap(8);
        int row = 0;
        for (BenchTest.Block b : BenchTest.Block.values()) {
            Double score = r.block(b);
            if (score == null) continue;
            Label name = new Label(b.label());
            name.getStyleClass().add("summary-total");
            name.setMinWidth(50);
            SquareBar bar = new SquareBar();
            bar.setProgress(logScale(score));
            bar.setPrefWidth(260);
            bar.setMaxWidth(300);
            Label pts = new Label(BenchmarkTool.points(score));
            pts.getStyleClass().add("metric-big");
            pts.setMinWidth(Region.USE_PREF_SIZE);
            Label details = new Label(details(r, b));
            details.getStyleClass().add("secondary");
            details.setWrapText(true);
            details.setMinWidth(0);
            Label g = new Label("[ " + com.winx.tools.benchmark.logic.Grade.of(score).label().toUpperCase() + " ]");
            g.getStyleClass().add("rating-badge");
            g.setMinWidth(Region.USE_PREF_SIZE);
            Double before = prev == null ? null : prev.block(b);
            Label d = new Label(before == null ? "" : BenchmarkTool.diff(score, before));
            d.getStyleClass().add("muted");
            blocks.addRow(row++, name, bar, pts, g, d, details);
        }
        ColumnConstraints[] cc = new ColumnConstraints[6];
        for (int i = 0; i < 6; i++) {
            cc[i] = new ColumnConstraints();
            cc[i].setMinWidth(Region.USE_PREF_SIZE);
        }
        cc[1].setMinWidth(160);
        cc[5].setHgrow(Priority.ALWAYS);
        cc[5].setMinWidth(0);
        blocks.getColumnConstraints().addAll(cc);

        GridPane tests = new GridPane();
        tests.setHgap(18);
        tests.setVgap(4);
        int y = 0;
        for (BenchResult.TestResult t : r.tests()) {
            Label n = new Label(t.test().title());
            n.getStyleClass().add("secondary");
            Label v = new Label(BenchmarkRunner.fmt(t.value()) + " " + t.test().unit());
            v.getStyleClass().add("summary-total");
            Label s = new Label(tr("{0} баллов · {1}", BenchmarkTool.points(t.score()), com.winx.tools.benchmark.logic.Grade.of(t.score()).label()));
            s.getStyleClass().add("muted");
            Label note = new Label(t.note().isEmpty() ? "" : "(" + t.note() + ")");
            note.getStyleClass().addAll("muted", "small");
            tests.addRow(y++, n, v, s, note);
        }
        VBox skipped = new VBox(2);
        for (String w : r.warnings()) {
            Label l = new Label("[ !! ] " + w);
            l.getStyleClass().add("secondary");
            l.setWrapText(true);
            skipped.getChildren().add(l);
        }
        for (String sk : r.skipped()) {
            Label l = new Label("[ -- ] " + sk);
            l.getStyleClass().add("muted");
            skipped.getChildren().add(l);
        }
        Label meta = new Label(tr("{0}  ·  режим «{1}»  ·  {2} потоков{3}  ·  повторов {4}", BenchmarkTool.when(r.time()), r.mode(), r.threads(), r.tests().stream().anyMatch(t -> t.test().block() == BenchTest.Block.DISK)
                ? tr("  ·  диск {0}, файл {1}", r.disk(), StressPane.mbText((int) r.fileMb())) : "", r.repeats()));
        meta.getStyleClass().addAll("muted", "small");
        meta.setWrapText(true);
        Label machine = new Label(r.machine() == null || r.machine().isBlank() ? ""
                : tr("ВАШ КОМПЬЮТЕР: {0}", r.machine()));
        machine.getStyleClass().add("secondary");
        machine.setWrapText(true);
        machine.managedProperty().bind(machine.textProperty().isNotEmpty());
        machine.visibleProperty().bind(machine.managedProperty());
        Region div = new Region();
        div.getStyleClass().add("divider");
        GridPane uses = new GridPane();
        uses.setHgap(18);
        uses.setVgap(6);
        int u = 0;
        for (com.winx.tools.benchmark.logic.Uses.Row x : com.winx.tools.benchmark.logic.Uses.of(r)) {
            Label t = new Label(x.title());
            t.setMinWidth(Region.USE_PREF_SIZE);
            Label m = new Label(x.rating().mark());
            m.getStyleClass().add("rating-badge");
            m.setMinWidth(Region.USE_PREF_SIZE);
            Label why = new Label(x.text());
            why.getStyleClass().add("secondary");
            why.setWrapText(true);
            why.setMinWidth(0);
            GridPane.setHgrow(why, Priority.ALWAYS);
            uses.addRow(u++, t, m, why);
        }
        Region div2 = new Region();
        div2.getStyleClass().add("divider");
        uses.setVisible(u > 0);
        uses.setManaged(u > 0);
        div2.setVisible(u > 0);
        div2.setManaged(u > 0);
        resultBox.getChildren().add(new Panel(tr("Результат"), head, verdict, blocks, div2, uses, div, tests, skipped, machine, meta, exportRow(r)));
    }

    // ================================================================== export

    private HBox exportRow(BenchResult r) {
        Button copy = new Button(tr("[ КОПИРОВАТЬ ОТЧЁТ ]"));
        Button save = new Button(tr("[ СОХРАНИТЬ В ФАЙЛ ]"));
        Label done = new Label();
        done.getStyleClass().addAll("muted", "small");
        copy.setTooltip(new Tooltip(tr("Текст с результатом и сведениями о компьютере — вставить в чат или на форум.")));
        copy.setOnAction(e -> report(r, text -> {
            javafx.scene.input.ClipboardContent c = new javafx.scene.input.ClipboardContent();
            c.putString(text);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);
            done.setText(tr("Скопировано в буфер обмена."));
        }));
        save.setOnAction(e -> report(r, text -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle(tr("Сохранить отчёт бенчмарка"));
            fc.setInitialFileName("OptiCore-benchmark-" + r.time().substring(0, 10) + ".txt");
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(tr("Текст"), "*.txt"));
            java.io.File f = fc.showSaveDialog(getScene().getWindow());
            if (f == null) return;
            try {
                java.nio.file.Files.writeString(f.toPath(), text.replace("\n", "\r\n"), java.nio.charset.StandardCharsets.UTF_8);
                done.setText(tr("Сохранено: {0}", f));
            } catch (java.io.IOException ex) {
                done.setText(tr("[ ERR ] Не удалось сохранить: {0}", ex.getMessage()));
            }
        }));
        for (Button b : List.of(copy, save)) b.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(10, copy, save, done);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Reads the hardware (1–4 s) off the UI thread, then hands the report text over on it. */
    private void report(BenchResult r, Consumer<String> then) {
        CompletableFuture.supplyAsync(() -> {
            HardwareReport hw = null;
            PowerInfo power = null;
            try {
                hw = HardwareReport.read();
                power = PowerInfo.read();
            } catch (RuntimeException | LinkageError e) {
                com.winx.core.AppLog.warn("Report without hardware: " + e.getMessage());
            }
            List<UpgradeAdvisor.Advice> advice = hw == null ? List.of() : UpgradeAdvisor.advise(hw, r, power);
            return BenchReport.text(r, hw, advice, power, com.winx.ui.News.versionLabel());
        }).whenComplete((text, err) -> Platform.runLater(() -> {
            if (text != null) then.accept(text);
        }));
    }

    /** One line per block, as in SRS FR-B09: "single 1 210 · multi 9 840". */
    private static String details(BenchResult r, BenchTest.Block b) {
        List<String> p = new ArrayList<>();
        for (BenchResult.TestResult t : r.tests()) {
            if (t.test().block() != b) continue;
            p.add(switch (t.test()) {
                case CPU_SINGLE -> tr("одно ядро {0}", BenchmarkTool.points(t.score()));
                case CPU_MULTI -> tr("все ядра {0}", BenchmarkTool.points(t.score()));
                case DISK_RANDOM -> "4K " + BenchmarkRunner.fmt(t.value()) + " IOPS";
                case DISK_RANDOM_Q32 -> "4K Q32 " + BenchmarkRunner.fmt(t.value()) + " IOPS";
                case DISK_WRITE -> tr("запись {0} MB/s", BenchmarkRunner.fmt(t.value()));
                case DISK_READ -> tr("чтение {0} MB/s", BenchmarkRunner.fmt(t.value()));
                default -> BenchmarkRunner.fmt(t.value()) + " " + t.test().unit();
            });
        }
        return String.join("  ·  ", p);
    }

    /** Log scale, so an old HDD and a fast NVMe both fit: 100 points is empty, 30 000 is full. */
    static double logScale(double score) {
        if (score <= 100) return 0;
        return Math.min(1, Math.log(score / 100) / Math.log(300));
    }

    private static String blocksText(BenchResult r) {
        StringBuilder s = new StringBuilder();
        r.blocks().forEach((k, v) -> s.append(" · ").append(k.equals("DISK") ? tr("ДИСК") : k).append(' ')
                .append(BenchmarkTool.points(v)));
        return s.toString();
    }
}
