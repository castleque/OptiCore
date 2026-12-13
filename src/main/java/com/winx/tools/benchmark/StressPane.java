package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.Os;
import com.winx.core.Privileges;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import com.winx.core.SystemInfo;
import com.winx.core.TaskRunner;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.BenchmarkRunner;
import com.winx.tools.benchmark.logic.CpuTask;
import com.winx.tools.benchmark.logic.DiskBench;
import com.winx.tools.benchmark.logic.StressTest;
import com.winx.ui.components.LineGraph;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/**
 * «Нагрузка»: load exactly what the user wants — CPU (how many threads, which job), memory
 * (how much), disk (which, read or read+write) — for a set time, and watch speed, clock,
 * temperature and errors live.
 */
final class StressPane extends VBox {

    private static final int[] MINUTES = {1, 5, 10, 15, 30, 60, 0};

    /** Ready-made checks: what to load and for how long. */
    enum Preset {
        COOLING(tr("ПРОВЕРКА ОХЛАЖДЕНИЯ"), 10, tr("Все потоки на матрицах — они греют сильнее всего. 10 минут: держит ли ноутбук или ПК скорость, не падает ли частота.")),
        OVERCLOCK(tr("ПРОВЕРКА РАЗГОНА"), 30, tr("Процессор (все задачи по очереди) и память вместе, 30 минут, остановка на первой ошибке. Так проверяют стабильность после разгона или андервольта.")),
        MEMORY(tr("ПРОВЕРКА ПАМЯТИ"), 15, tr("Только память: максимум, что можно занять, 15 минут, остановка на первой ошибке. Ищет сбоящую планку. Для полной проверки всё же нужен MemTest86 с загрузочной флешки."));

        final String label;
        final int minutes;
        final String about;

        Preset(String label, int minutes, String about) {
            this.label = label;
            this.minutes = minutes;
            this.about = about;
        }
    }
    private static final int[] RAM_MB = {256, 512, 1024, 2048, 4096, 8192, 16384, 32768};

    private final AppContext ctx;
    private final Settings.Benchmark settings;
    private final Consumer<Boolean> onBusy;
    private final Runnable onSaved;

    private final CheckBox cpu = new CheckBox(tr("Процессор"));
    private final ComboBox<String> threadsBox = new ComboBox<>();
    private final ComboBox<String> taskBox = new ComboBox<>();
    private final CheckBox ram = new CheckBox(tr("Память"));
    private final ComboBox<String> ramBox = new ComboBox<>();
    private final Label ramHint = new Label();
    private final CheckBox disk = new CheckBox(tr("Диск"));
    private final ComboBox<String> diskBox = new ComboBox<>();
    private final ComboBox<String> diskMode = new ComboBox<>();
    private final ComboBox<String> durationBox = new ComboBox<>();
    private final CheckBox stopOnError = new CheckBox(tr("Остановить на первой ошибке"));
    private final Label presetAbout = new Label();
    private final Button runButton = new Button(tr("[ ЗАПУСТИТЬ НАГРУЗКУ ]"));
    private final Button stopButton = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final VBox setup = new VBox(12);

    private final Label clock = new Label("—");
    private final Label cpuNow = value();
    private final Label cpuDrift = value();
    private final Label load = value();
    private final Label freq = value();
    private final Label temp = value();
    private final Label ramNow = value();
    private final Label diskNow = value();
    private final Label errors = value();
    private final Label graphCaption = new Label();
    private final LineGraph graph = new LineGraph();
    private final VBox livePanel;
    private final Label status = new Label();
    private final VBox resultBox = new VBox();

    private int cpuThreads = Runtime.getRuntime().availableProcessors();
    private StressTest.Config running;
    private final List<Double> firstCpu = new ArrayList<>();
    private final List<double[]> points = new ArrayList<>();

    StressPane(AppContext ctx, Consumer<Boolean> onBusy, Runnable onSaved) {
        super(12);
        this.ctx = ctx;
        this.settings = ctx.settings().benchmark;
        this.onBusy = onBusy;
        this.onSaved = onSaved;

        status.getStyleClass().add("result-line");
        status.setWrapText(true);
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());

        setup.getChildren().addAll(presetRow(), choicePanel(), runRow());
        livePanel = livePanel();
        livePanel.setManaged(false);
        livePanel.setVisible(false);
        getChildren().addAll(setup, stopRow(), livePanel, status, resultBox);
        refresh();
    }

    void setSystem(SystemInfo.Snapshot s) {
        cpuThreads = s.logicalThreads();
        List<String> t = new ArrayList<>();
        t.add(tr("все ({0})", cpuThreads));
        for (int i = cpuThreads - 1; i >= 1; i--) t.add(String.valueOf(i));
        threadsBox.getItems().setAll(t);
        threadsBox.getSelectionModel().select(settings.stressThreads <= 0 || settings.stressThreads >= cpuThreads ? 0
                : cpuThreads - settings.stressThreads);
        List<String> disks = s.disks().stream().map(SystemInfo.Disk::root).toList();
        diskBox.getItems().setAll(disks);
        String chosen = settings.disk != null && disks.contains(settings.disk) ? settings.disk
                : s.systemDisk() == null ? null : s.systemDisk().root();
        if (chosen != null) diskBox.getSelectionModel().select(chosen);

        // memory: what the app may take, and leave the system 1 GB of what is free now
        long heap = Runtime.getRuntime().maxMemory() / DiskBench.MB - 400;
        long free = freeRamMb() - 1024;
        long limit = Math.max(256, Math.min(heap, free));
        List<String> sizes = new ArrayList<>();
        for (int mb : RAM_MB) if (mb <= limit) sizes.add(mbText(mb));
        if (sizes.isEmpty()) sizes.add(mbText(256));
        ramBox.getItems().setAll(sizes);
        String want = mbText(settings.stressRamMb);
        ramBox.getSelectionModel().select(sizes.contains(want) ? want : sizes.get(Math.min(sizes.size() - 1, 2)));
        ramHint.setText(tr("доступно до {0} (свободно в системе {1})", mbText((int) limit), mbText((int) freeRamMb())));
    }

    // ================================================================== layout

    private Panel choicePanel() {
        taskBox.getItems().add(tr("все задачи по очереди"));
        for (CpuTask t : CpuTask.values()) taskBox.getItems().add(t.title());
        taskBox.getSelectionModel().select(0);
        if (settings.stressTask != null) {
            for (CpuTask t : CpuTask.values()) if (t.name().equals(settings.stressTask)) taskBox.getSelectionModel().select(t.title());
        }
        diskMode.getItems().setAll(tr("только чтение"), tr("запись и чтение"));
        diskMode.getSelectionModel().select(settings.stressDiskWrite ? 1 : 0);
        for (int m : MINUTES) durationBox.getItems().add(m == 0 ? tr("до остановки") : tr("{0} мин", m));
        durationBox.getSelectionModel().select(0);
        for (int i = 0; i < MINUTES.length; i++) if (MINUTES[i] == settings.stressMinutes) durationBox.getSelectionModel().select(i);
        cpu.setSelected(settings.stressCpu);
        ram.setSelected(settings.stressRam);
        disk.setSelected(settings.stressDisk);

        cpu.setTooltip(new Tooltip(tr("Считает задачи бенчмарка без остановки и проверяет каждый ответ.\nНеверный ответ — признак нестабильного разгона или перегрева.")));
        ram.setTooltip(new Tooltip(tr("Заполняет выбранный объём памяти и читает обратно, снова и снова.\nПрочитано не то, что записано — признак сбоя памяти.")));
        disk.setTooltip(new Tooltip(tr("Читает (и, если выбрано, пишет) временный файл 1 GB без остановки.\nФайл удаляется после нагрузки.")));
        diskMode.setTooltip(new Tooltip(tr("«Запись и чтение» постоянно пишет на диск — для SSD это расходует ресурс записи.\n«Только чтение» записывает файл один раз.")));
        taskBox.setTooltip(new Tooltip(tr("SHA-256 и простые числа — целочисленные операции, матрицы — вещественные (греют сильнее всего),\nсжатие — смешанная нагрузка с памятью.")));
        ramHint.getStyleClass().addAll("muted", "small");

        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(10);
        g.addRow(0, cpu, TestPane.labeled(tr("ПОТОКОВ"), threadsBox), TestPane.labeled(tr("ЗАДАЧА"), taskBox));
        g.addRow(1, ram, TestPane.labeled(tr("ОБЪЁМ"), ramBox), ramHint);
        g.addRow(2, disk, TestPane.labeled(tr("ДИСК"), diskBox), TestPane.labeled(tr("РЕЖИМ"), diskMode));
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(120);
        g.getColumnConstraints().add(c0);

        threadsBox.disableProperty().bind(cpu.selectedProperty().not());
        taskBox.disableProperty().bind(cpu.selectedProperty().not());
        ramBox.disableProperty().bind(ram.selectedProperty().not());
        diskBox.disableProperty().bind(disk.selectedProperty().not());
        diskMode.disableProperty().bind(disk.selectedProperty().not());
        for (CheckBox c : List.of(cpu, ram, disk)) c.selectedProperty().addListener((o, a, b) -> refresh());

        Label hint = new Label(tr("Отметьте, что нагружать: можно одно, можно всё сразу. Нагрузка не ставит баллы — она показывает, держит ли компьютер скорость, не перегревается ли и нет ли ошибок."));
        hint.getStyleClass().addAll("muted", "small");
        hint.setWrapText(true);
        return new Panel(tr("Что нагружать"), hint, g);
    }

    /** Buttons that fill in all the options of a typical check at once. */
    private VBox presetRow() {
        FlowPane row = new FlowPane(8, 8); // long names go to the next line in a narrow window
        row.setAlignment(Pos.CENTER_LEFT);
        Label caption = new Label(tr("ГОТОВЫЕ ПРОВЕРКИ"));
        caption.getStyleClass().add("muted");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        row.getChildren().add(caption);
        for (Preset p : Preset.values()) {
            Button b = new Button(tr("[ {0} · {1} МИН ]", p.label, p.minutes));
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setTooltip(new Tooltip(p.about));
            b.setOnAction(e -> applyPreset(p));
            row.getChildren().add(b);
        }
        presetAbout.getStyleClass().addAll("muted", "small");
        presetAbout.setWrapText(true);
        presetAbout.managedProperty().bind(presetAbout.textProperty().isNotEmpty());
        presetAbout.visibleProperty().bind(presetAbout.managedProperty());
        return new VBox(6, row, presetAbout);
    }

    /** Fills in the choices; the user still presses [ ЗАПУСТИТЬ ] and can change anything first. */
    void applyPreset(Preset p) {
        cpu.setSelected(p != Preset.MEMORY);
        ram.setSelected(p != Preset.COOLING);
        disk.setSelected(false);
        if (!threadsBox.getItems().isEmpty()) threadsBox.getSelectionModel().select(0);
        taskBox.getSelectionModel().select(p == Preset.COOLING ? CpuTask.MATRIX.title() : taskBox.getItems().get(0));
        if (!ramBox.getItems().isEmpty()) {
            int last = ramBox.getItems().size() - 1;
            ramBox.getSelectionModel().select(p == Preset.MEMORY ? last : Math.min(last, 2));
        }
        for (int i = 0; i < MINUTES.length; i++) if (MINUTES[i] == p.minutes) durationBox.getSelectionModel().select(i);
        stopOnError.setSelected(p != Preset.COOLING || stopOnError.isSelected());
        presetAbout.setText(tr("{0}: {1} Нажмите [ ЗАПУСТИТЬ НАГРУЗКУ ].", p.label, p.about));
    }

    /** Duration, "stop on the first error" and the start button. */
    private HBox runRow() {
        runButton.getStyleClass().add("primary");
        runButton.setMinWidth(Region.USE_PREF_SIZE);
        runButton.setOnAction(e -> start());
        stopOnError.setSelected(settings.stressStopOnError);
        stopOnError.setMinWidth(Region.USE_PREF_SIZE);
        stopOnError.setTooltip(new Tooltip(tr("Одной ошибки достаточно, чтобы понять: компьютер нестабилен. Дальше гонять нет смысла.")));
        HBox row = new HBox(14, TestPane.labeled(tr("ДЛИТЕЛЬНОСТЬ"), durationBox), stopOnError, runButton);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Shown only while the test runs: the stop button and the clock. */
    private HBox stopRow() {
        stopButton.setMinWidth(Region.USE_PREF_SIZE);
        stopButton.setOnAction(e -> {
            stopButton.setDisable(true);
            stopButton.setText(tr("[ ОСТАНАВЛИВАЮ… ]"));
            ctx.taskRunner().cancelCurrent();
        });
        clock.getStyleClass().add("summary-total");
        HBox row = new HBox(14, stopButton, clock);
        row.setAlignment(Pos.CENTER_LEFT);
        row.managedProperty().bind(stopButton.visibleProperty());
        row.visibleProperty().bind(stopButton.visibleProperty());
        stopButton.setVisible(false);
        return row;
    }

    /** Numbers that change during the test. */
    private VBox livePanel() {
        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(6);
        add(g, 0, 0, "CPU", cpuNow);
        add(g, 1, 0, tr("К НАЧАЛУ"), cpuDrift);
        add(g, 2, 0, tr("ЗАГРУЗКА CPU"), load);
        add(g, 0, 1, tr("ЧАСТОТА"), freq);
        add(g, 1, 1, tr("ТЕМПЕРАТУРА"), temp);
        add(g, 2, 1, tr("ОШИБКИ"), errors);
        add(g, 0, 2, "RAM", ramNow);
        add(g, 1, 2, tr("ДИСК"), diskNow);
        for (int i = 0; i < 3; i++) {
            ColumnConstraints l = new ColumnConstraints();
            l.setMinWidth(Region.USE_PREF_SIZE);
            ColumnConstraints v = new ColumnConstraints();
            v.setMinWidth(Region.USE_PREF_SIZE);
            v.setHgrow(Priority.SOMETIMES);
            g.getColumnConstraints().addAll(l, v);
        }
        graphCaption.getStyleClass().add("muted");
        return new Panel(tr("Сейчас"), g, graphCaption, graph);
    }

    private static void add(GridPane g, int col, int row, String name, Label value) {
        Label n = new Label(name);
        n.getStyleClass().add("muted");
        g.add(n, col * 2, row);
        g.add(value, col * 2 + 1, row);
    }

    private static Label value() {
        Label l = new Label("—");
        l.getStyleClass().add("summary-total");
        return l;
    }

    private void refresh() {
        runButton.setDisable(!(cpu.isSelected() || ram.isSelected() || disk.isSelected()));
    }

    // ================================================================== running

    private StressTest.Config config() {
        int threads = threadsBox.getSelectionModel().getSelectedIndex() <= 0 ? cpuThreads : Integer.parseInt(threadsBox.getValue());
        int ti = taskBox.getSelectionModel().getSelectedIndex();
        CpuTask task = ti <= 0 ? null : CpuTask.values()[ti - 1];
        int mb = parseMb(ramBox.getValue());
        String root = diskBox.getValue() == null ? "C:\\" : diskBox.getValue();
        int minutes = MINUTES[Math.max(0, durationBox.getSelectionModel().getSelectedIndex())];
        return new StressTest.Config(cpu.isSelected(), threads, task, ram.isSelected(), mb, disk.isSelected(), root,
                1024 * DiskBench.MB, diskMode.getSelectionModel().getSelectedIndex() == 1, minutes * 60, stopOnError.isSelected());
    }

    /** Asks before a test that writes to the disk without a break, then starts the load. */
    private void start() {
        StressTest.Config cfg = config();
        if (cfg.disk() && cfg.diskWrite() && !WinxDialog.confirm(getScene().getWindow(), tr("Нагрузка диска"),
                tr("Режим «запись и чтение» пишет на диск без остановки — для SSD это расходует ресурс записи (примерно 1–2 GB в секунду). Продолжить?"), tr("Продолжить"), false)) {
            return;
        }
        save(cfg);
        running = cfg;
        StressTest.Listener live = new StressTest.Listener() {
            @Override public void sample(StressTest.Sample s) {
                Platform.runLater(() -> onSample(s));
            }

            @Override public void log(String line) {
                if (line.startsWith("[ ERR ]")) Platform.runLater(() -> status.setText(line));
            }
        };
        TaskRunner.Job<StressTest.Result> job = (listener, token) -> StressTest.run(cfg, token, live);
        CompletableFuture<StressTest.Result> future;
        try {
            future = ctx.taskRunner().submit(tr("Нагрузка"), false, job, ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(getScene().getWindow(), tr("Подождите"), e.getMessage());
            return;
        }
        setBusy(true);
        firstCpu.clear();
        points.clear();
        status.setText("");
        resultBox.getChildren().clear();
        for (Label l : List.of(cpuNow, cpuDrift, load, freq, temp, ramNow, diskNow, errors)) l.setText("—");
        errors.setText("0");
        graphCaption.setText(cfg.cpu() ? tr("Скорость CPU, очков") : cfg.ram() ? tr("Скорость памяти, GB/s") : tr("Скорость диска, MB/s"));
        graph.reset(cfg.durationSec() > 0 ? cfg.durationSec() : 60, cfg.cpu() ? tr("очк.") : cfg.ram() ? "GB/s" : "MB/s");
        clock.setText(tr("ИДЁТ · 00:00{0}", cfg.durationSec() > 0 ? tr(" из {0}", Format.duration(Duration.ofSeconds(cfg.durationSec()))) : ""));
        future.whenComplete((r, error) -> Platform.runLater(() -> finish(r, error)));
    }

    /** Updates the live numbers. The average of the first seconds is the base the later speed is compared with. */
    private void onSample(StressTest.Sample s) {
        StressTest.Config cfg = running;
        clock.setText(tr("ИДЁТ · {0}{1}", Format.duration(Duration.ofSeconds(Math.round(s.sec()))), cfg.durationSec() > 0 ? tr(" из {0}", Format.duration(Duration.ofSeconds(cfg.durationSec()))) : ""));
        if (s.cpuPoints() != null) {
            cpuNow.setText(tr("{0} очк.", BenchmarkTool.points(s.cpuPoints())));
            if (s.sec() > 3 && firstCpu.size() < 15) firstCpu.add(s.cpuPoints());
            if (firstCpu.size() >= 5) {
                double base = firstCpu.stream().mapToDouble(Double::doubleValue).average().orElse(0);
                cpuDrift.setText(base > 0 ? BenchmarkTool.diff(s.cpuPoints(), base) : "—");
            }
        }
        load.setText(Math.round(s.telemetry().loadPct()) + " %");
        freq.setText(s.telemetry().freqMhz() > 0 ? Math.round(s.telemetry().freqMhz()) + " MHz" : "—");
        temp.setText(s.telemetry().tempC() == null ? tr("— (Windows не сообщает)") : Math.round(s.telemetry().tempC()) + " °C");
        if (s.ramGBps() != null) ramNow.setText(BenchmarkRunner.fmt(s.ramGBps()) + " GB/s");
        if (s.diskMBps() != null) diskNow.setText(BenchmarkRunner.fmt(s.diskMBps()) + " MB/s");
        errors.setText(String.valueOf(s.errors()));
        Double v = cfg.cpu() ? s.cpuPoints() : cfg.ram() ? s.ramGBps() : s.diskMBps();
        if (v != null) {
            points.add(new double[]{s.sec(), v});
            double width = cfg.durationSec() > 0 ? cfg.durationSec() : Math.max(60, Math.ceil(s.sec() / 60) * 60);
            graph.show(points, width);
        }
    }

    /** Saves the result to the history and the log, then shows it. */
    private void finish(StressTest.Result r, Throwable error) {
        setBusy(false);
        if (error != null) {
            Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
            com.winx.core.AppLog.error("Stress failed", cause);
            status.setText("[ ERR ] " + cause.getMessage());
            return;
        }
        new BenchHistory(ctx.paths().historyFile()).add(r);
        long errs = r.cpuErrors() + r.ramErrors();
        ctx.actionLog().append("benchmark", tr("Нагрузка {0}: {1}, ошибок {2}", r.what(), Format.duration(Duration.ofSeconds(Math.round(r.seconds()))), errs));
        status.setText(tr("{0}{1} через {2}{3}", errs > 0 ? "[ ERR ] " : "[ OK ] ", r.stoppedByUser() ? tr("Нагрузка остановлена") : tr("Нагрузка завершена"), Format.duration(Duration.ofSeconds(Math.round(r.seconds()))), errs > 0 ? tr(" — найдены ошибки: {0}", errs) : tr(" — ошибок нет")));
        showResult(r);
        onSaved.run();
    }

    /** Draws the result. A big drop of the processor speed is explained as possible overheating. */
    private void showResult(StressTest.Result r) {
        GridPane g = new GridPane();
        g.setHgap(18);
        g.setVgap(5);
        int row = 0;
        row = line(g, row, tr("НАГРУЗКА"), r.what());
        row = line(g, row, tr("ДЛИТЕЛЬНОСТЬ"), Format.duration(Duration.ofSeconds(Math.round(r.seconds()))));
        if (r.cpuAvg() != null) {
            row = line(g, row, tr("CPU В СРЕДНЕМ"), tr("{0} очк.", BenchmarkTool.points(r.cpuAvg())));
            Double drop = r.cpuDropPct();
            if (drop != null) {
                String verdict = drop < -10 ? tr(" — скорость заметно упала: похоже на перегрев (троттлинг)")
                        : drop < -4 ? tr(" — небольшое снижение к концу") : tr(" — скорость держится");
                row = line(g, row, tr("НАЧАЛО → КОНЕЦ"), BenchmarkTool.points(r.cpuStart()) + " → "
                        + BenchmarkTool.points(r.cpuEnd()) + "  (" + BenchmarkTool.diff(r.cpuEnd(), r.cpuStart()) + ")" + verdict);
            } else {
                row = line(g, row, tr("НАЧАЛО → КОНЕЦ"), tr("нужно хотя бы 35 секунд нагрузки"));
            }
            row = line(g, row, tr("ОШИБКИ CPU"), r.cpuErrors() == 0 ? tr("нет") : tr("{0} — процессор нестабилен", r.cpuErrors()));
        }
        if (r.ramAvgGBps() != null) {
            row = line(g, row, tr("RAM В СРЕДНЕМ"), BenchmarkRunner.fmt(r.ramAvgGBps()) + " GB/s");
            row = line(g, row, tr("ОШИБКИ ПАМЯТИ"), r.ramErrors() == 0 ? tr("нет") : tr("{0} — память сбоит", r.ramErrors()));
        }
        if (r.diskAvgMBps() != null) row = line(g, row, tr("ДИСК В СРЕДНЕМ"), BenchmarkRunner.fmt(r.diskAvgMBps()) + " MB/s");
        if (r.minFreqMhz() != null) row = line(g, row, tr("ЧАСТОТА CPU"), BenchmarkTool.points(r.minFreqMhz()) + "–"
                + BenchmarkTool.points(r.maxFreqMhz()) + " MHz");
        row = line(g, row, tr("ТЕМПЕРАТУРА"), r.maxTempC() == null ? (ctx.admin() || Os.LINUX
                ? tr("Windows не сообщает: датчик этого процессора недоступен программам без своего драйвера")
                : tr("Windows не сообщает без прав администратора")) : tr("до {0} °C", Math.round(r.maxTempC())));
        if (r.problem() != null) line(g, row, tr("ЗАМЕЧАНИЕ"), r.problem());
        Panel panel = new Panel(tr("Итог нагрузки"), g);
        if (r.maxTempC() == null && !ctx.admin() && !Os.LINUX) panel.getChildren().add(adminRow());
        resultBox.getChildren().setAll(panel);
    }

    /** Temperature needs administrator rights on most PCs; even then some sensors stay hidden. */
    private VBox adminRow() {
        Button b = new Button(tr("[ ПЕРЕЗАПУСТИТЬ С ПРАВАМИ АДМИНИСТРАТОРА ]"));
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> {
            if (Privileges.relaunchAsAdmin()) {
                Platform.exit();
            } else {
                WinxDialog.info(getScene().getWindow(), tr("Права администратора"), tr("Перезапуск отменён."));
            }
        });
        Label note = new Label(tr("С правами администратора OptiCore может прочитать температуру процессора. На части ноутбуков Windows не отдаёт её никому, кроме программ производителя, — тогда она так и останется пустой."));
        note.getStyleClass().addAll("muted", "small");
        note.setWrapText(true);
        return new VBox(6, note, b);
    }

    /** Adds a "name: value" row and returns the number of the next one. */
    private static int line(GridPane g, int row, String name, String value) {
        Label n = new Label(name);
        n.getStyleClass().add("muted");
        n.setMinWidth(Region.USE_PREF_SIZE);
        Label v = new Label(value);
        v.getStyleClass().add("secondary");
        v.setWrapText(true);
        g.addRow(row, n, v);
        return row + 1;
    }

    private void setBusy(boolean on) {
        onBusy.accept(on);
        setup.setDisable(on);
        stopButton.setDisable(false);
        stopButton.setText(tr("[ ОСТАНОВИТЬ ]"));
        stopButton.setVisible(on);
        livePanel.setManaged(true);
        livePanel.setVisible(true);
    }

    /** Remembers the chosen options. "All threads" is saved as 0, so it stays true on another computer. */
    private void save(StressTest.Config c) {
        settings.stressCpu = c.cpu();
        settings.stressThreads = c.cpuThreads() >= cpuThreads ? 0 : c.cpuThreads();
        settings.stressTask = c.cpuTask() == null ? null : c.cpuTask().name();
        settings.stressRam = c.ram();
        settings.stressRamMb = c.ramMb();
        settings.stressDisk = c.disk();
        settings.stressDiskWrite = c.diskWrite();
        settings.stressMinutes = c.durationSec() / 60;
        settings.stressStopOnError = c.stopOnError();
        settings.disk = c.diskRoot();
        ctx.saveSettings();
    }

    static String mbText(int mb) {
        return mb >= 1024 && mb % 1024 == 0 ? mb / 1024 + " GB" : mb + " MB";
    }

    static int parseMb(String text) {
        if (text == null) return 1024;
        String[] p = text.split(" ");
        int n = Integer.parseInt(p[0]);
        return p[1].equals("GB") ? n * 1024 : n;
    }

    private static long freeRamMb() {
        try {
            return new oshi.SystemInfo().getHardware().getMemory().getAvailable() / DiskBench.MB;
        } catch (RuntimeException | LinkageError e) {
            return 2048;
        }
    }
}
