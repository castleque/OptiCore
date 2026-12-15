package com.winx.tools.cleaner;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.Os;
import com.winx.core.Privileges;
import com.winx.core.ProgressListener;
import com.winx.core.RecycleBinApi;
import com.winx.core.Settings;
import com.winx.core.TaskRunner;
import com.winx.core.TaskScheduler;
import com.winx.tools.cleaner.logic.CleanCatalog;
import com.winx.tools.cleaner.logic.CleanCategory;
import com.winx.tools.cleaner.logic.CleanHistory;
import com.winx.tools.cleaner.logic.Cleaner;
import com.winx.tools.cleaner.logic.DiskSpace;
import com.winx.tools.cleaner.logic.SpaceAnalyzer;
import com.winx.tools.sorter.logic.SortSchedule;
import com.winx.tools.cleaner.logic.BitLocker;
import com.winx.tools.tweaks.logic.AdminScript;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.tools.tweaks.logic.Maintenance;
import com.winx.ui.components.ConsoleView;
import com.winx.ui.components.FxProgress;
import com.winx.ui.components.Panel;
import com.winx.ui.components.SquareBar;
import com.winx.ui.components.TaskProgressPanel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static com.winx.core.L.tr;

/**
 * Cleaner screen. Scans as soon as it opens (nothing is deleted by a scan), then shows
 * every kind of junk found on this computer by group, with one main button that says how
 * much will be freed. Settings, the schedule and the console are folded away
 * (SRS FR-C01…FR-C13).
 */
final class CleanerView extends VBox {

    private static final double BOTH_OPEN_HEIGHT = 560;
    private static final int MOST_NAMES = 12;

    /** Same order as {@link java.time.DayOfWeek}, index 0 = every day. */
    private static final List<String> DAY_CHOICES = List.of(tr("каждый день"), tr("по понедельникам"), tr("по вторникам"),
            tr("по средам"), tr("по четвергам"), tr("по пятницам"), tr("по субботам"), tr("по воскресеньям"));
    private static final int[] AGE_HOURS = {1, 6, 24, 72, 168};
    private static final List<String> AGE_CHOICES = List.of(tr("1 часа"), tr("6 часов"), tr("суток"), tr("3 дней"), tr("недели"));

    /** One category line. */
    private final class Row {
        final Cleaner.CategoryScan scan;
        final CheckBox check;

        /** One category of the list: the mark, the size, what it is and the link to its files. */
        Row(Cleaner.CategoryScan scan) {
            this.scan = scan;
            CleanCategory c = scan.category();
            check = new CheckBox(c.title());
            check.setSelected(!scan.blocked() && chosen.contains(c.id()));
            check.setDisable(scan.blocked());
            check.selectedProperty().addListener((o, a, v) -> {
                if (syncing) return;
                if (v) chosen.add(c.id()); else chosen.remove(c.id());
                saveChoice();
                updateTotal();
            });
        }

        boolean on() {
            return check.isSelected() && !scan.blocked();
        }

        Node view() {
            CleanCategory c = scan.category();
            check.setMinWidth(Region.USE_PREF_SIZE);
            HBox head = new HBox(8, check);
            head.setAlignment(Pos.CENTER_LEFT);
            if (c.admin()) head.getChildren().add(badge("ADMIN", tr("Нужны права администратора.")));
            if (c.beyondWindows()) {
                head.getChildren().add(badge(tr("СВЕРХ WINDOWS"), tr("Встроенная очистка Windows этого не находит.")));
            }
            Label state = new Label(stateText());
            state.getStyleClass().add(scan.blocked() || scan.appRunning() ? "secondary" : "muted");
            state.setMinWidth(0);
            state.setWrapText(true);
            state.setMinHeight(Region.USE_PREF_SIZE);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label size = new Label(scan.blocked() && scan.bytes() == 0 ? "—" : Format.bytes(scan.bytes()));
            size.getStyleClass().add("summary-total");
            size.setMinWidth(90);
            size.setAlignment(Pos.CENTER_RIGHT);
            Button more = new Button("▸");
            more.setTooltip(new Tooltip(tr("Самые большие файлы и где они лежат")));
            more.setDisable(scan.biggest().isEmpty() || scan.blocked() && !c.kind().byCommand());
            more.setOnAction(e -> CategoryFilesDialog.show(window(), scan));
            head.getChildren().addAll(state, spacer, size);
            if (scan.blocked() && TaskScheduler.exePath().isPresent()) {
                Button now = new Button(tr("[ ОЧИСТИТЬ ]"));
                now.setMinWidth(Region.USE_PREF_SIZE);
                now.setTooltip(new Tooltip(tr("Без перезапуска OptiCore: Windows один раз спросит права администратора.")));
                now.setOnAction(e -> cleanAsAdmin(scan));
                head.getChildren().add(now);
                if (c.kind().byCommand()) head.getChildren().add(more); // what exactly goes is known without rights
            } else {
                head.getChildren().add(more);
            }

            Label about = new Label(c.about());
            about.getStyleClass().addAll("muted", "small");
            about.setWrapText(true);
            VBox box = new VBox(2, head, about);
            box.getStyleClass().add("clean-row");
            return box;
        }

        private String stateText() {
            if (scan.blocked()) return tr("нужны права администратора");
            if (scan.category().kind() == CleanCategory.Kind.RECYCLE_BIN || scan.category().kind().byCommand()) {
                return scan.files() + " " + objects(scan.files());
            }
            String s = scan.files() + " " + CleanerTool.files(scan.files());
            if (scan.appRunning()) s = tr("[ !! ] открыт — свежие файлы пропущу  ·  {0}", s);
            if (scan.keptRecent() > 0) s += tr("  ·  свежих не трогаю: {0}", scan.keptRecent());
            return s;
        }
    }

    private final AppContext ctx;
    private final Settings.Cleaner settings;
    private final Set<String> chosen;

    // top
    private final Label resultLine = new Label();
    /** Another task is running; the search starts when it ends. */
    private boolean waiting;
    private String waitText = "";
    private final Label foundLabel = new Label();
    private final Button quickButton = new Button(tr("[ БЫСТРО ]"));
    private final Button deepButton = new Button(tr("[ ТЩАТЕЛЬНО ]"));
    private final ToggleButton settingsToggle = new ToggleButton(tr("[ НАСТРОЙКИ ▾ ]"));
    private final SquareBar diskBar = new SquareBar();
    private final Label diskLabel = new Label();
    private final HBox adminRow;
    private final Label adminText = new Label();

    // drawer
    private final ComboBox<String> ageBox = new ComboBox<>();
    private final CheckBox autoCheck = new CheckBox(tr("По расписанию"));
    private final ComboBox<String> dayBox = new ComboBox<>();
    private final ComboBox<String> timeBox = new ComboBox<>();
    private final Label scheduleStatus = new Label();
    private boolean scheduleSyncing;

    // middle
    private final VBox listBox = new VBox(14);
    private final ScrollPane listScroll = new ScrollPane(listBox);
    private final TaskProgressPanel progress;
    private final List<Row> rows = new ArrayList<>();
    private boolean syncing;

    // bottom
    private final Label totalLabel = new Label();
    private final Button refreshButton = new Button(tr("[ ОБНОВИТЬ ]"));
    private final Button spaceButton = new Button(tr("[ ЧТО ЗАНИМАЕТ МЕСТО ]"));
    private final Button cleanButton = new Button(tr("[ ОЧИСТИТЬ ]"));
    private final Label autoLine = new Label();
    private final ToggleButton consoleToggle = new ToggleButton(tr("[ ПОДРОБНЕЕ ▾ ]"));
    private final ConsoleView console = new ConsoleView();

    private boolean busy;
    private boolean scanned;
    private final VBox bitLockerBox = new VBox(2);
    private BitLocker.State bitLocker; // null until Windows has said
    private boolean bitLockerAsked;

    CleanerView(AppContext ctx) {
        super(12);
        this.ctx = ctx;
        this.settings = ctx.settings().cleaner;
        this.chosen = new LinkedHashSet<>(CleanerTool.selected(settings).stream().map(CleanCategory::id).toList());

        resultLine.getStyleClass().add("result-line");
        resultLine.setWrapText(true);
        resultLine.managedProperty().bind(resultLine.textProperty().isNotEmpty());
        resultLine.visibleProperty().bind(resultLine.managedProperty());

        adminRow = buildAdminRow();
        Panel drawer = buildDrawer();

        listScroll.setFitToWidth(true);
        listScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        listBox.getStyleClass().add("clean-list");
        VBox.setVgrow(listScroll, Priority.ALWAYS);

        progress = new TaskProgressPanel(() -> ctx.taskRunner().cancelCurrent());
        VBox.setVgrow(progress, Priority.ALWAYS);
        showProgress(false);

        console.setPrefHeight(140);
        console.setMinHeight(100);
        console.managedProperty().bind(consoleToggle.selectedProperty());
        console.visibleProperty().bind(consoleToggle.selectedProperty());
        consoleToggle.selectedProperty().addListener((o, a, on) -> {
            consoleToggle.setText(on ? tr("[ ПОДРОБНЕЕ ▴ ]") : tr("[ ПОДРОБНЕЕ ▾ ]"));
            foldOther(on, settingsToggle);
        });

        getChildren().setAll(headerRow(), diskRow(), drawer, adminRow, resultLine, listScroll, progress,
                bottomBar(), footer(), console);
        showDisk(null);
        updateTotal();
        // another screen may be working: look again as soon as it has finished
        ctx.taskRunner().addListener(now -> {
            if (now.isEmpty()) Platform.runLater(() -> {
                if (waiting && getScene() != null) rescan();
            });
        });
        sceneProperty().addListener((o, a, scene) -> {
            if (scene != null) onShown();
        });
    }

    // ================================================================== layout

    /** In a low window there is no room for the settings and the details at once: opening one closes the other. */
    private void foldOther(boolean opened, ToggleButton other) {
        if (opened && getHeight() > 0 && getHeight() < BOTH_OPEN_HEIGHT) other.setSelected(false);
    }

    private HBox headerRow() {
        Label caption = new Label(tr("МОЖНО ОСВОБОДИТЬ"));
        caption.getStyleClass().add("muted");
        foundLabel.getStyleClass().add("big-number");
        quickButton.setTooltip(new Tooltip(tr("Только самое безопасное: временные файлы, миниатюры, кэш браузеров.")));
        deepButton.setTooltip(new Tooltip(tr("Всё, кроме Корзины и того, что долго скачивать заново\n(кэш шейдеров Steam, Gradle, Maven, NuGet).")));
        quickButton.setOnAction(e -> applyPreset(false));
        deepButton.setOnAction(e -> applyPreset(true));
        settingsToggle.selectedProperty().addListener((o, a, on) -> {
            settingsToggle.setText(on ? tr("[ НАСТРОЙКИ ▴ ]") : tr("[ НАСТРОЙКИ ▾ ]"));
            foldOther(on, consoleToggle);
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        for (Region r : List.of(caption, foundLabel, quickButton, deepButton, settingsToggle)) {
            r.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox row = new HBox(10, caption, foundLabel, spacer, quickButton, deepButton, settingsToggle);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** How full the system disk is. */
    private HBox diskRow() {
        Label caption = new Label(tr("ДИСК {0}", DiskSpace.system().drive()));
        caption.getStyleClass().add("muted");
        caption.setMinWidth(Region.USE_PREF_SIZE);
        diskBar.setPrefWidth(300);
        diskBar.setMinWidth(100);
        diskBar.setMaxWidth(360);
        diskLabel.getStyleClass().add("secondary");
        diskLabel.setMinWidth(Region.USE_PREF_SIZE); // the squares give way, not the numbers
        HBox row = new HBox(10, caption, diskBar, diskLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void addNote(List<String> names, String caption) {
        if (names.isEmpty()) return;
        Label l = new Label(caption + String.join(", ", names) + ".");
        l.getStyleClass().addAll("muted", "small");
        l.setWrapText(true);
        listBox.getChildren().add(l);
    }

    /** Shown without administrator rights: explains the [ADMIN] categories and offers a restart. */
    private HBox buildAdminRow() {
        Button elevate = new Button(tr("[ ПЕРЕЗАПУСТИТЬ С ПРАВАМИ АДМИНИСТРАТОРА ]"));
        elevate.setMinWidth(Region.USE_PREF_SIZE);
        elevate.setOnAction(e -> {
            if (Privileges.relaunchAsAdmin()) {
                Platform.exit();
            } else {
                WinxDialog.info(window(), tr("Права администратора"),
                        tr("Перезапуск отменён. Категории [ADMIN] останутся недоступны."));
            }
        });
        adminText.getStyleClass().add("secondary");
        adminText.setWrapText(true);
        adminText.setMinWidth(0);
        adminText.setMinHeight(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(10, adminText, spacer, elevate);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("notice-row");
        row.setManaged(false);
        row.setVisible(false);
        return row;
    }

    /** Settings of the cleaner that are hidden until they are needed. */
    private Panel buildDrawer() {
        Label keep = new Label(tr("Не трогать файлы моложе"));
        keep.getStyleClass().add("secondary");
        ageBox.getItems().setAll(AGE_CHOICES);
        int ageIndex = 2;
        for (int i = 0; i < AGE_HOURS.length; i++) if (AGE_HOURS[i] == settings.minAgeHours) ageIndex = i;
        ageBox.getSelectionModel().select(ageIndex);
        ageBox.valueProperty().addListener((o, a, v) -> {
            settings.minAgeHours = AGE_HOURS[ageBox.getSelectionModel().getSelectedIndex()];
            ctx.saveSettings();
            scan();
        });
        Label keepHint = new Label(tr("— для временных файлов, обновлений и открытых программ"));
        keepHint.getStyleClass().add("muted");
        keepHint.setMinWidth(0);
        for (Region r : List.of(keep, ageBox)) r.setMinWidth(Region.USE_PREF_SIZE);
        HBox ageRow = new HBox(10, keep, ageBox, keepHint);
        ageRow.setAlignment(Pos.CENTER_LEFT);

        Panel panel = new Panel(tr("Настройки"), ageRow, scheduleRow());
        panel.setSpacing(10);
        panel.managedProperty().bind(settingsToggle.selectedProperty());
        panel.visibleProperty().bind(settingsToggle.selectedProperty());
        return panel;
    }

    /** The total on the left, the buttons on the right. */
    private HBox bottomBar() {
        totalLabel.getStyleClass().add("summary-total");
        totalLabel.setMinWidth(0);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        refreshButton.setOnAction(e -> scan());
        spaceButton.setOnAction(e -> analyzeSpace());
        spaceButton.setTooltip(new Tooltip(tr("Самые большие папки и файлы в вашей папке пользователя. Только просмотр.")));
        cleanButton.getStyleClass().add("primary");
        cleanButton.setOnAction(e -> clean());
        for (Region r : List.of(refreshButton, spaceButton, cleanButton)) r.setMinWidth(Region.USE_PREF_SIZE);
        HBox bar = new HBox(8, totalLabel, spacer, refreshButton, spaceButton, cleanButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    /** When the next automatic cleaning is, and the switch of the console. */
    private HBox footer() {
        autoLine.getStyleClass().addAll("muted", "small");
        autoLine.setMinWidth(0);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        consoleToggle.getStyleClass().add("link-button");
        consoleToggle.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(8, autoLine, spacer, consoleToggle);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Label badge(String text, String tip) {
        Label b = new Label(text);
        b.getStyleClass().add("badge");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    // ================================================================== schedule

    private HBox scheduleRow() {
        Label caption = new Label(tr("Авто"));
        caption.getStyleClass().add("secondary");
        Settings.Schedule sch = settings.schedule;
        autoCheck.setSelected(sch.enabled);
        autoCheck.setTooltip(new Tooltip(tr("Работает, даже когда OptiCore закрыт. Корзину и категории [ADMIN]\nавтоочистка не трогает. Если компьютер был выключен, очистит при включении.")));
        dayBox.getItems().setAll(DAY_CHOICES);
        dayBox.getSelectionModel().select(sch.day == null ? 0 : DayOfWeek.valueOf(sch.day).getValue());
        List<String> times = new ArrayList<>(SortSchedule.timeChoices());
        if (!times.contains(sch.time)) {
            times.add(sch.time);
            times.sort(null);
        }
        timeBox.getItems().setAll(times);
        timeBox.getSelectionModel().select(sch.time);
        timeBox.setVisibleRowCount(10);
        Label at = new Label(tr("в"));
        at.getStyleClass().add("secondary");
        for (Region r : List.of(caption, autoCheck, dayBox, timeBox, at)) r.setMinWidth(Region.USE_PREF_SIZE);
        scheduleStatus.getStyleClass().add("muted");
        scheduleStatus.setMinWidth(0);

        autoCheck.selectedProperty().addListener((o, a, v) -> { if (!scheduleSyncing) applySchedule(); });
        dayBox.valueProperty().addListener((o, a, v) -> { if (!scheduleSyncing) applySchedule(); });
        timeBox.valueProperty().addListener((o, a, v) -> { if (!scheduleSyncing) applySchedule(); });

        if (TaskScheduler.exePath().isEmpty()) {
            autoCheck.setDisable(true);
            refreshScheduleControls();
            scheduleStatus.setText(Os.pick(tr("Только в OptiCore.exe"), tr("Только в установленной программе")));
        } else if (sch.enabled) {
            applySchedule(); // keeps the task pointing at this OptiCore.exe
        } else {
            refreshScheduleControls();
        }
        HBox row = new HBox(10, caption, autoCheck, dayBox, at, timeBox, scheduleStatus);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Saves the schedule and creates or deletes the task in the Windows scheduler in the background. */
    private void applySchedule() {
        Settings.Schedule sch = settings.schedule;
        sch.enabled = autoCheck.isSelected();
        int d = dayBox.getSelectionModel().getSelectedIndex();
        sch.day = d <= 0 ? null : DayOfWeek.of(d).name();
        if (timeBox.getValue() != null) sch.time = timeBox.getValue();
        ctx.saveSettings();

        boolean enable = sch.enabled;
        Optional<String> exe = TaskScheduler.exePath();
        if (exe.isEmpty()) return;
        refreshScheduleControls();
        if (enable) scheduleStatus.setText(tr("Настраиваю…"));
        String xml = CleanerTool.taskXml(sch, exe.get());
        Thread.ofVirtual().name("schedule").start(() -> {
            String error = !enable ? TaskScheduler.remove(AutoClean.TASK_NAME)
                    : Os.LINUX ? TaskScheduler.registerTimer(AutoClean.TASK_NAME, SortSchedule.of(sch.day, sch.time).systemdCalendar(), exe.get(), AutoClean.FLAG)
                    : TaskScheduler.register(AutoClean.TASK_NAME, xml);
            Platform.runLater(() -> {
                if (error != null && enable) {
                    scheduleSyncing = true;
                    autoCheck.setSelected(false);
                    scheduleSyncing = false;
                    settings.schedule.enabled = false;
                    ctx.saveSettings();
                }
                refreshScheduleControls();
                if (error != null) scheduleStatus.setText("[ !! ] " + error.lines().findFirst().orElse(error));
            });
        });
    }

    /** Shows the next run and lets the day and the time be chosen only while the schedule is on. */
    private void refreshScheduleControls() {
        boolean on = autoCheck.isSelected();
        dayBox.setDisable(!on);
        timeBox.setDisable(!on);
        String next = on ? SortSchedule.describeRun(SortSchedule.of(settings.schedule.day, settings.schedule.time)
                .nextRun(LocalDateTime.now())) : null;
        scheduleStatus.setText(on ? tr("Следующий раз: {0}", next) : tr("Выключено"));
        autoLine.setText(on
                ? tr("АВТО: {0} в {1}  ·  следующий раз {2}", DAY_CHOICES.get(Math.max(0, dayBox.getSelectionModel().getSelectedIndex())), settings.schedule.time, next)
                : tr("АВТО: выключено  ·  включается в настройках"));
    }

    // ================================================================== state

    private void onShown() {
        refreshScheduleControls();
        if (!busy) {
            showDisk(null);
            if (!scanned) scan();
        }
    }

    /** @param expectedFree after-cleaning estimate; null = none */
    private void showDisk(Long expectedFree) {
        DiskSpace d = DiskSpace.system();
        diskBar.setProgress(d.total() <= 0 ? -1 : 1 - d.freeFraction());
        String text = tr("свободно {0} из {1} ({2})", Format.bytes(d.free()), Format.bytes(d.total()), CleanerTool.percent(d.freeFraction()));
        if (expectedFree != null && expectedFree > d.free()) text += tr("  →  после очистки ≈ {0}", Format.bytes(expectedFree));
        if (d.low()) text = tr("[ !! ] мало места · {0}", text);
        diskLabel.setText(text);
    }

    private void showScan(List<Cleaner.CategoryScan> scans) {
        scanned = true;
        rows.clear();
        listBox.getChildren().clear();
        Map<CleanCategory.Group, List<Row>> byGroup = new LinkedHashMap<>();
        List<String> nothing = new ArrayList<>();    // program installed, its junk folders are empty or gone
        List<String> notInstalled = new ArrayList<>(); // program not on this computer
        List<String> noFolders = new ArrayList<>();    // cannot tell, the folders just are not there
        int blocked = 0;
        long blockedHint = 0;
        for (Cleaner.CategoryScan s : scans) {
            if (!s.present()) {
                switch (s.install()) {
                    case INSTALLED -> nothing.add(s.category().title());
                    case NOT_INSTALLED -> {
                        String app = s.category().app() == null ? s.category().title() : s.category().app();
                        if (!notInstalled.contains(app)) notInstalled.add(app);
                    }
                    default -> noFolders.add(s.category().title());
                }
                continue;
            }
            if (s.blocked()) blocked++;
            Row r = new Row(s);
            rows.add(r);
            byGroup.computeIfAbsent(s.category().group(), g -> new ArrayList<>()).add(r);
        }
        byGroup.forEach((group, list) -> {
            long bytes = list.stream().mapToLong(r -> r.scan.bytes()).sum();
            Label title = new Label(group.label().toUpperCase(Locale.ROOT));
            title.getStyleClass().add("section-title");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label sum = new Label(Format.bytes(bytes));
            sum.getStyleClass().add("muted");
            HBox head = new HBox(8, title, spacer, sum);
            head.setAlignment(Pos.CENTER_LEFT);
            VBox groupBox = new VBox(8, head);
            for (Row r : list) {
                groupBox.getChildren().add(r.view());
                if (r.scan.category().id().equals("temp-windows")) groupBox.getChildren().add(storeRow());
            }
            listBox.getChildren().add(groupBox);
        });
        if (!Os.LINUX) {
            listBox.getChildren().add(bitLockerBox);
            showBitLocker();
        }
        addNote(nothing, tr("Установлено, но чистить нечего: "));
        addNote(noFolders, tr("Папок для очистки нет: "));
        addNote(notInstalled, tr("Не установлено на этом компьютере: "));
        boolean showAdmin = blocked > 0 && !ctx.admin() && !Os.LINUX; // there each line has its own button
        adminRow.setManaged(showAdmin);
        adminRow.setVisible(showAdmin);
        adminText.setText(tr("[ ADMIN ] Ещё {0} {1} только с правами администратора: системные временные файлы, обновления, установщики драйверов.", blocked, blocked == 1 ? tr("категория доступна") : tr("категорий доступны")));

        long beyond = scans.stream().filter(s -> s.category().beyondWindows()).mapToLong(Cleaner.CategoryScan::bytes).sum();
        long all = scans.stream().filter(s -> !s.blocked()).mapToLong(Cleaner.CategoryScan::bytes).sum();
        foundLabel.setText(Format.bytes(all));
        if (resultLine.getText().isEmpty() && beyond > 0) {
            resultLine.setText(tr("Из них {0} — то, что встроенная очистка Windows не находит (метка «СВЕРХ WINDOWS»).", Format.bytes(beyond)));
        }
        updateTotal();
    }

    private List<Cleaner.CategoryScan> selectedScans() {
        return rows.stream().filter(Row::on).map(r -> r.scan).toList();
    }

    private void updateTotal() {
        List<Cleaner.CategoryScan> sel = selectedScans();
        long bytes = sel.stream().mapToLong(Cleaner.CategoryScan::bytes).sum();
        totalLabel.setText(rows.isEmpty() ? "" : tr("ВЫБРАНО  {0} из {1}  ·  {2}", sel.size(), rows.stream().filter(r -> !r.scan.blocked()).count(), Format.bytes(bytes)));
        cleanButton.setText(bytes > 0 ? tr("[ ОЧИСТИТЬ {0} ]", Format.bytes(bytes)) : tr("[ ОЧИСТИТЬ ]"));
        if (scanned && !busy) showDisk(DiskSpace.system().free() + bytes);
        refreshButtons();
    }

    private void refreshButtons() {
        cleanButton.setDisable(busy || selectedScans().stream().noneMatch(s -> s.bytes() > 0 || s.files() > 0));
        for (Node n : List.of(refreshButton, spaceButton, quickButton, deepButton, ageBox)) n.setDisable(busy);
        rows.forEach(r -> r.check.setDisable(busy || r.scan.blocked()));
    }

    private void applyPreset(boolean deep) {
        syncing = true;
        for (Row r : rows) {
            CleanCategory c = r.scan.category();
            boolean on = !r.scan.blocked() && (deep ? c.inDeep() : c.inQuick());
            r.check.setSelected(on);
        }
        syncing = false;
        // presets also cover categories not on this computer, so they work when an app is installed later
        chosen.clear();
        CleanCatalog.all().stream().filter(c -> deep ? c.inDeep() : c.inQuick()).forEach(c -> chosen.add(c.id()));
        saveChoice();
        updateTotal();
    }

    private void saveChoice() {
        settings.selected = new ArrayList<>(chosen);
        ctx.saveSettings();
    }

    // ================================================================== actions

    /** Counts only: nothing is deleted (SRS FR-C02). */
    private void scan() {
        if (busy) return;
        console.getItems().clear();
        resultLine.setText("");
        rescan();
    }

    private void rescan() {
        var other = ctx.taskRunner().current();
        waiting = other.isPresent();
        if (waiting) {
            if (resultLine.getText().isEmpty()) {
                waitText = tr("[ .. ] Сейчас идёт: {0}. Поищу мусор, когда закончится.", other.get().name());
                resultLine.setText(waitText);
            }
            return;
        }
        if (resultLine.getText().equals(waitText)) resultLine.setText("");
        progress.start(tr("Ищу мусор"), 0);
        Cleaner cleaner = CleanerTool.cleaner(settings, ctx.admin(), Clock.systemDefaultZone());
        run(tr("Поиск мусора"), progressAdapter(), (l, t) -> cleaner.scan(CleanCatalog.all(), l, t), this::showScan);
    }

    private void clean() {
        List<Cleaner.CategoryScan> sel = selectedScans();
        if (sel.isEmpty()) return;
        long bytes = sel.stream().mapToLong(Cleaner.CategoryScan::bytes).sum();
        long files = sel.stream().filter(s -> s.category().kind() != CleanCategory.Kind.RECYCLE_BIN)
                .mapToLong(Cleaner.CategoryScan::files).sum();
        boolean bin = sel.stream().anyMatch(s -> s.category().kind() == CleanCategory.Kind.RECYCLE_BIN);
        List<String> running = sel.stream().filter(Cleaner.CategoryScan::appRunning).map(s -> s.category().title()).toList();
        // Short on purpose: one question and at most a few one-line notes.
        StringBuilder msg = new StringBuilder(tr("Удалить {0} {1} · {2}?\n\nБез Корзины. Пароли, история и документы не трогаются.", files, CleanerTool.files(files), Format.bytes(bytes)));
        if (bin) msg.append(tr("\nКорзина тоже будет очищена."));
        if (sel.stream().anyMatch(s -> !s.category().services().isEmpty())) {
            msg.append(tr("\nСлужбы обновления остановятся на время очистки."));
        }
        if (!running.isEmpty()) {
            String names = running.size() <= 2 ? String.join(", ", running)
                    : tr("{0}, {1} и ещё {2}", running.get(0), running.get(1), running.size() - 2);
            msg.append(tr("\nОткрыты ")).append(names).append(tr(": их свежие файлы пропущу."));
        }
        if (!WinxDialog.confirm(window(), tr("Очистка"), msg.toString(), tr("Очистить"), true)) return;

        long freeBefore = DiskSpace.system().free();
        resultLine.setText("");
        console.getItems().clear();
        progress.start(tr("Удаляю мусор"), sel.size());
        Cleaner cleaner = CleanerTool.cleaner(settings, ctx.admin(), Clock.systemDefaultZone());
        run(tr("Очистка"), progressAdapter(), (l, t) -> cleaner.clean(sel, l, t), r -> {
            long freeAfter = DiskSpace.system().free();
            new CleanHistory(ctx.paths().historyFile()).add(CleanerTool.entry(r, false, freeBefore, freeAfter));
            String line = tr("Освобождено {0} · удалено {1} {2} · пропущено {3} · {4}", Format.bytes(r.freedBytes()), r.deletedFiles(), CleanerTool.files(r.deletedFiles()), r.skippedFiles(), Format.duration(r.took()));
            ctx.actionLog().append("cleaner", line + (r.cancelled() ? tr(" (остановлено)") : ""));
            resultLine.setText(r.cancelled() ? tr("[ -- ] Остановлено. Освобождено {0} · удалено {1} {2}", Format.bytes(r.freedBytes()), r.deletedFiles(), CleanerTool.files(r.deletedFiles())) : tr("[ OK ] Освобождено {0} · удалено {1} {2}{3}  ·  диск {4} {5} → {6}", Format.bytes(r.freedBytes()), r.deletedFiles(), CleanerTool.files(r.deletedFiles()), r.skippedFiles() > 0 ? tr(" · занято {0}", r.skippedFiles()) : "", DiskSpace.system().drive(), Format.bytes(freeBefore), Format.bytes(freeAfter)));
            rescan();
        });
    }

    /** One [ADMIN] category, cleaned by a second OptiCore with administrator rights and no window. */
    private void cleanAsAdmin(Cleaner.CategoryScan scan) {
        CleanCategory c = scan.category();
        String exe = TaskScheduler.exePath().orElseThrow();
        boolean named = c.kind().byCommand() && c.kind() != CleanCategory.Kind.SYSTEM_LOG;
        if (named && scan.files() == 0) {
            WinxDialog.info(window(), c.title(), tr("Удалять нечего."));
            return;
        }
        String msg = !named ? tr("{0}\n\nФайлы удаляются без Корзины. Windows спросит права администратора.", c.about())
                : tr("{0}\n\nБудет удалено: {1}\n\nСистема попросит пароль.", c.about(), names(scan));
        if (!WinxDialog.confirm(window(), c.title(), msg, tr("Очистить"), true)) return;
        long freeBefore = DiskSpace.system().free();
        startFixed(tr("Удаляю мусор"));
        run(tr("Очистка"), progressAdapter(), (l, t) -> AdminClean.start(new AdminScript(30 * 60_000L), exe, c, settings.minAgeHours), r -> {
            if (r.declined()) {
                resultLine.setText(tr("[ -- ] Права администратора не даны — ничего не изменено."));
                return;
            }
            AdminClean.Report rep = r.report();
            if (rep == null) {
                resultLine.setText(tr("[ ERR ] Не удалось: ") + c.title() + ".");
                return;
            }
            new CleanHistory(ctx.paths().historyFile()).add(new CleanHistory.Entry(java.time.Instant.now().toString(), rep.freed(), rep.deleted(),
                    rep.skipped(), false, freeBefore, DiskSpace.system().free()));
            String line = tr("{0} · освобождено {1}", c.title(), Format.bytes(rep.freed())) + (rep.skipped() > 0 ? tr(" · занято {0}", rep.skipped()) : "");
            ctx.actionLog().append("cleaner", line);
            resultLine.setText("[ OK ] " + line);
            if (Os.LINUX) rescan(); // its size was on the screen
        });
    }

    /** The biggest ones by name, the rest by number; all of them are behind the arrow. */
    private static String names(Cleaner.CategoryScan s) {
        List<String> first = s.biggest().stream().limit(MOST_NAMES).map(f -> f.path().getFileName().toString().replaceFirst("\\.snap$", "")).toList();
        String text = String.join(", ", first);
        return s.files() > first.size() ? tr("{0} и ещё {1}", text, s.files() - first.size()) : text;
    }

    /** WinSxS is not a folder to delete from: only Windows itself knows which versions are spare. */
    private Node storeRow() {
        Label title = new Label(tr("Папка WinSxS"));
        title.getStyleClass().add("summary-total");
        title.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button now = new Button(tr("[ ОЧИСТИТЬ WINSXS ]"));
        now.setMinWidth(Region.USE_PREF_SIZE);
        now.setOnAction(e -> cleanStore());
        HBox head = new HBox(8, title, badge("ADMIN", tr("Нужны права администратора.")), spacer, now);
        head.setAlignment(Pos.CENTER_LEFT);
        Label about = new Label(tr("Прежние версии файлов Windows, оставшиеся после обновлений. Убирает их сама Windows, обычно за 5–20 минут. Сколько освободится, станет видно в конце."));
        about.getStyleClass().addAll("muted", "small");
        about.setWrapText(true);
        VBox box = new VBox(2, head, about);
        box.getStyleClass().add("clean-row");
        return box;
    }

    /** Encryption of the system drive: its state, and a button while it is on. */
    private void showBitLocker() {
        if (bitLocker == null && !bitLockerAsked) {
            bitLockerAsked = true;
            CompletableFuture.supplyAsync(BitLocker::state).whenComplete((st, e) -> Platform.runLater(() -> {
                bitLocker = st;
                bitLockerAsked = false;
                if (st != null) showBitLocker();
            }));
        }
        bitLockerBox.getChildren().clear();
        bitLockerBox.getStyleClass().setAll("clean-row");
        if (bitLocker == null || bitLocker == BitLocker.State.NONE) {
            bitLockerBox.setManaged(false);
            bitLockerBox.setVisible(false);
            return;
        }
        bitLockerBox.setManaged(true);
        bitLockerBox.setVisible(true);
        Label title = new Label("BitLocker");
        title.getStyleClass().add("summary-total");
        title.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, title, badge("ADMIN", tr("Нужны права администратора.")), spacer);
        head.setAlignment(Pos.CENTER_LEFT);
        if (bitLocker.canTurnOff()) {
            Button off = new Button(tr("[ ОТКЛЮЧИТЬ BITLOCKER ]"));
            off.setMinWidth(Region.USE_PREF_SIZE);
            off.setOnAction(e -> turnOffBitLocker());
            head.getChildren().add(off);
        }
        Label about = new Label(tr("Шифрование диска {0} — {1}. Без него диск и процессор не тратят силы на шифрование — это заметно на слабых ПК. Но если компьютер украдут, файлы можно будет прочитать, просто вынув диск.", BitLocker.drive(), bitLocker.label()));
        about.getStyleClass().addAll("muted", "small");
        about.setWrapText(true);
        bitLockerBox.getChildren().addAll(head, about);
    }

    private void turnOffBitLocker() {
        if (!WinxDialog.confirm(window(), "BitLocker",
                tr("Диск {0} будет расшифрован. Это идёт в фоне от нескольких минут до пары часов; компьютером можно пользоваться и даже перезагружать его. Windows больше не станет включать шифрование сама.\n\nПосле этого файлы на диске может прочитать любой, у кого он окажется в руках. Включить BitLocker снова можно в Параметрах.\n\nWindows спросит права администратора.", BitLocker.drive()), tr("Отключить"), true)) return;
        resultLine.setText(tr("Отключаю BitLocker…"));
        CompletableFuture.supplyAsync(() -> {
            try {
                return new AdminScript(5 * 60_000L).run(BitLocker.offCommands());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return -1;
            }
        }).whenComplete((code, e) -> {
            BitLocker.State st = BitLocker.state();
            Platform.runLater(() -> {
                if (code != null && code == TweakEngine.DECLINED) resultLine.setText(tr("[ -- ] Права администратора не даны."));
                else if (st == BitLocker.State.DECRYPTING || st == BitLocker.State.OFF) {
                    resultLine.setText(tr("[ OK ] BitLocker отключается: диск расшифровывается в фоне."));
                    ctx.actionLog().append("cleaner", tr("BitLocker отключён на диске {0}", BitLocker.drive()));
                } else resultLine.setText(tr("[ ERR ] BitLocker не отключился."));
                if (st != null) bitLocker = st;
                showBitLocker();
            });
        });
    }

    /** Removes old versions of Windows files. They cannot be brought back, so it asks first. */
    private void cleanStore() {
        if (!WinxDialog.confirm(window(), tr("Папка WinSxS"),
                tr("Windows удалит прежние версии своих файлов, оставшиеся после обновлений. Вернуть их нельзя, но для работы они не нужны. Не выключайте компьютер, пока это идёт. Остановить уборку из OptiCore нельзя.\n\nWindows спросит права администратора."), tr("Очистить"), false)) return;
        startFixed(tr("Очистка WinSxS"));
        run(tr("Очистка WinSxS"), progressAdapter(),
                (l, t) -> Maintenance.cleanStore(new AdminScript(3 * 3600_000L), () -> DiskSpace.system().free(), s -> l.progress(-1, s)), v -> {
            resultLine.setText(switch (v.mark()) {
                case OK -> "[ OK ] ";
                case WARN -> "[ !! ] ";
                case ERROR -> "[ ERR ] ";
                case DECLINED -> "[ -- ] ";
            } + v.text());
            if (v.mark() != Maintenance.Mark.DECLINED) ctx.actionLog().append("cleaner", tr("Очистка WinSxS") + ": " + v.text());
        });
    }

    /** Progress of work in another process: it cannot be stopped from here. */
    private void startFixed(String verb) {
        resultLine.setText("");
        progress.start(verb, 0);
        progress.cannotStop();
    }

    /** "Что занимает место": read-only walk of the user's profile. */
    private void analyzeSpace() {
        Path home = Path.of(System.getProperty("user.home"));
        resultLine.setText("");
        progress.start(tr("Смотрю, что занимает место в {0}", home), 0);
        run(tr("Анализ места"), progressAdapter(), (l, t) -> SpaceAnalyzer.analyze(home, l, t), result -> {
            List<SpaceAnalyzer.Item> trash = SpaceDialog.show(window(), result);
            if (trash.isEmpty()) {
                showDisk(null);
                updateTotal();
                return;
            }
            int moved = 0;
            long bytes = 0;
            for (SpaceAnalyzer.Item i : trash) {
                try {
                    if (RecycleBinApi.moveToTrash(i.path())) {
                        moved++;
                        bytes += i.bytes();
                    }
                } catch (RuntimeException ex) {
                    console.appendAll(List.of(ConsoleView.line(ProgressListener.Level.ERROR, ex.getMessage())));
                }
            }
            String line = tr("В Корзину: {0} {1} ({2})", moved, CleanerTool.files(moved), Format.bytes(bytes));
            ctx.actionLog().append("cleaner", line);
            resultLine.setText(tr("[ OK ] {0}. Место освободится, когда Корзина будет очищена.", line));
            rescan();
        });
    }

    private void showProgress(boolean on) {
        progress.setManaged(on);
        progress.setVisible(on);
        listScroll.setManaged(!on);
        listScroll.setVisible(!on);
    }

    // ================================================================== plumbing

    private FxProgress progressAdapter() {
        return new FxProgress(progress::update, console::appendAll);
    }

    /** Runs a long job on the common queue: shows its progress, locks the buttons and passes the result to onDone. */
    private <T> void run(String name, FxProgress fx, TaskRunner.Job<T> job, java.util.function.Consumer<T> onDone) {
        CompletableFuture<T> future;
        try {
            future = ctx.taskRunner().submit(name, false, job, fx);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            return;
        }
        busy = true;
        showProgress(true);
        refreshButtons();
        future.whenComplete((result, error) -> {
            fx.flush();
            Platform.runLater(() -> {
                busy = false;
                showProgress(false);
                refreshButtons();
                if (error == null) {
                    onDone.accept(result);
                } else {
                    Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                    if (cause instanceof CancellationException) {
                        resultLine.setText(tr("[ -- ] Остановлено"));
                    } else {
                        resultLine.setText("[ ERR ] " + cause.getMessage());
                        console.appendAll(List.of(ConsoleView.line(ProgressListener.Level.ERROR,
                                cause.getClass().getSimpleName() + ": " + cause.getMessage())));
                    }
                }
                updateTotal();
            });
        });
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    /** "1 объект, 2 объекта, 5 объектов" for the Recycle Bin. */
    private static String objects(long n) {
        return com.winx.core.L.plural(n, tr("объект"), tr("объекта"), tr("объектов"));
    }
}
