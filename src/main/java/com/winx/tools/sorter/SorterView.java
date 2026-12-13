package com.winx.tools.sorter;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.ProgressListener;
import com.winx.core.Settings;
import com.winx.core.TaskRunner;
import com.winx.tools.sorter.logic.LeftoverFinder;
import com.winx.tools.sorter.logic.SortJournal;
import com.winx.tools.sorter.logic.SortPlan;
import com.winx.tools.sorter.logic.SortSchedule;
import com.winx.tools.sorter.logic.SortUndo;
import com.winx.tools.sorter.logic.SorterExecutor;
import com.winx.ui.components.ConsoleView;
import com.winx.ui.components.FxProgress;
import com.winx.ui.components.Panel;
import com.winx.ui.components.TaskProgressPanel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.CheckBoxTableCell;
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
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CancellationException;

import static com.winx.core.L.tr;

/**
 * Sorter screen. The folder is checked as soon as the screen opens, so the user sees the
 * plan straight away: folder on top, files in the middle, one main button at the bottom.
 * Settings, the schedule and the console are folded away until asked for
 * (SRS FR-S01…FR-S14).
 */
final class SorterView extends VBox {

    private static final double BOTH_OPEN_HEIGHT = 560;

    private static final DateTimeFormatter MODIFIED = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm");
    private static final DateTimeFormatter SHORT_WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm");
    private static final int MAX_SKIP_LINES = 200;
    /** Index 0 = every day, 1…7 = DayOfWeek values (Monday = 1). */
    private static final List<String> DAY_CHOICES = List.of(tr("каждый день"), tr("по понедельникам"), tr("по вторникам"),
            tr("по средам"), tr("по четвергам"), tr("по пятницам"), tr("по субботам"), tr("по воскресеньям"));
    /** Same order as {@link SorterExecutor.Grouping}. */
    private static final List<String> GROUPING_CHOICES = List.of(tr("без подпапок"), tr("по месяцам"), tr("по сайтам"));
    /** An automatic sort younger than this is announced when the screen opens. */
    private static final Duration AUTO_NOTICE = Duration.ofHours(24);

    /** One table row: a planned file and whether it is ticked. */
    static final class Row {
        final SortPlan.Item item;
        final BooleanProperty selected = new SimpleBooleanProperty(true);

        Row(SortPlan.Item item) {
            this.item = item;
        }
    }

    private final AppContext ctx;
    private final Settings.Sorter settings;

    // top
    private final Panel invite;
    private final Label folderName = new Label();
    private final Label folderPath = new Label();
    private final Button changeFolder = new Button(tr("[ ИЗМЕНИТЬ ]"));
    private final Button leftoversButton = new Button(tr("[ ЛИШНИЕ ФАЙЛЫ ]"));
    private final ToggleButton settingsToggle = new ToggleButton(tr("[ НАСТРОЙКИ ▾ ]"));
    private final Panel drawer;

    // settings drawer
    private final CheckBox includeOther = new CheckBox(tr("Прочее → «{0}»", com.winx.tools.sorter.logic.SorterRules.OTHER));
    private final ComboBox<String> groupingBox = new ComboBox<>();
    private final Button rulesButton = new Button(tr("[ ПРАВИЛА ]"));
    private final Button defaultFolder = new Button(tr("[ ПАПКА ПО УМОЛЧАНИЮ ]"));
    private final Button wizardButton = new Button(tr("[ ПОШАГОВЫЙ РЕЖИМ ]"));
    private final CheckBox autoCheck = new CheckBox(tr("По расписанию"));
    private final ComboBox<String> dayBox = new ComboBox<>();
    private final ComboBox<String> timeBox = new ComboBox<>();
    private final Label scheduleStatus = new Label();
    private boolean scheduleSyncing;

    // middle
    private final Label resultLine = new Label();
    private final VBox categoryBox = new VBox(4);
    private final Label skippedLabel = new Label();
    private final Map<String, CheckBox> categoryChecks = new LinkedHashMap<>();
    private boolean syncing;
    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private final TableView<Row> table = new TableView<>(rows);
    private final Label tablePlaceholder = new Label();
    private final TaskProgressPanel progress;
    private final HBox main;

    // bottom
    private final Label totalLabel = new Label();
    private final Button refreshButton = new Button(tr("[ ОБНОВИТЬ ]"));
    private final Button historyButton = new Button(tr("[ ОТМЕНИТЬ ПРОШЛУЮ ]"));
    private final Button sortButton = new Button(tr("[ РАЗЛОЖИТЬ ]"));
    private final Label autoLine = new Label();
    private final ToggleButton consoleToggle = new ToggleButton(tr("[ ПОДРОБНЕЕ ▾ ]"));
    private final ConsoleView console = new ConsoleView();

    private final List<Node> fullScreen;
    private final SorterWizard wizard;

    private SortPlan plan;
    private boolean busy;
    private boolean undoable;
    /** Another task is running; the folder is read when it ends. */
    private boolean waiting;
    /** The automatic sort already announced, so it is said once. */
    private Path announcedAuto;

    SorterView(AppContext ctx) {
        super(12);
        this.ctx = ctx;
        this.settings = ctx.settings().sorter;

        invite = buildInvite();
        drawer = buildDrawer();
        buildTable();

        Panel categories = new Panel(tr("Категории"), categoryBox, skippedLabel);
        categories.setMinWidth(250);
        categories.setPrefWidth(250);
        skippedLabel.getStyleClass().addAll("muted", "small");
        skippedLabel.setWrapText(true);
        ScrollPane catScroll = new ScrollPane(categories);
        catScroll.setFitToWidth(true);
        catScroll.setMinWidth(262);
        catScroll.setMaxWidth(262);
        catScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        main = new HBox(12, catScroll, table);
        HBox.setHgrow(table, Priority.ALWAYS);
        VBox.setVgrow(main, Priority.ALWAYS);

        progress = new TaskProgressPanel(() -> ctx.taskRunner().cancelCurrent());
        VBox.setVgrow(progress, Priority.ALWAYS);
        showProgress(false);

        resultLine.getStyleClass().add("result-line");
        resultLine.setWrapText(true);
        hideWhenEmpty(resultLine);

        console.setPrefHeight(140);
        console.setMinHeight(100);
        console.managedProperty().bind(consoleToggle.selectedProperty());
        console.visibleProperty().bind(consoleToggle.selectedProperty());
        consoleToggle.selectedProperty().addListener((o, a, on) -> {
            consoleToggle.setText(on ? tr("[ ПОДРОБНЕЕ ▴ ]") : tr("[ ПОДРОБНЕЕ ▾ ]"));
            foldOther(on, settingsToggle);
        });

        fullScreen = List.of(invite, folderRow(), drawer, resultLine, main, progress, bottomBar(), footer(), console);
        getChildren().setAll(fullScreen);
        wizard = new SorterWizard(ctx, this::closeWizard);
        VBox.setVgrow(wizard, Priority.ALWAYS);

        showFolder();
        clearPlan("");
        // Check the folder whenever the screen is shown: files arrive all the time.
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

    /** Step-by-step offer, shown only to someone who has never sorted. */
    private Panel buildInvite() {
        Label title = new Label(tr("Сортировать файлы пошагово"));
        title.getStyleClass().add("wizard-invite-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button start = new Button(tr("[ ЗАПУСТИТЬ  → ]"));
        start.setMinWidth(Region.USE_PREF_SIZE);
        start.setOnAction(e -> openWizard());
        HBox row = new HBox(16, title, spacer, start);
        row.setAlignment(Pos.CENTER_LEFT);
        Panel panel = new Panel(null, row);
        panel.getStyleClass().add("wizard-invite");
        return panel;
    }

    /** The folder being sorted and the button to change it. */
    private HBox folderRow() {
        Label caption = new Label(tr("ПАПКА"));
        caption.getStyleClass().add("muted");
        folderName.getStyleClass().add("folder-name");
        folderPath.getStyleClass().addAll("muted", "small");
        folderPath.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        folderPath.setMinWidth(0);
        folderPath.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(folderPath, Priority.ALWAYS);

        changeFolder.setOnAction(e -> chooseFolder());
        leftoversButton.setOnAction(e -> findLeftovers());
        leftoversButton.setTooltip(new Tooltip(tr("Найти дубликаты и старые установщики.")));
        settingsToggle.selectedProperty().addListener((o, a, on) -> {
            settingsToggle.setText(on ? tr("[ НАСТРОЙКИ ▴ ]") : tr("[ НАСТРОЙКИ ▾ ]"));
            foldOther(on, consoleToggle);
        });
        for (Region r : List.of(caption, folderName, changeFolder, leftoversButton, settingsToggle)) {
            r.setMinWidth(Region.USE_PREF_SIZE);
        }
        HBox row = new HBox(10, caption, folderName, folderPath, changeFolder, leftoversButton, settingsToggle);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Everything that is set once and then forgotten. */
    private Panel buildDrawer() {
        includeOther.setSelected(settings.includeOther);
        includeOther.selectedProperty().addListener((o, a, v) -> {
            settings.includeOther = v;
            ctx.saveSettings();
            scan();
        });

        Label inside = new Label(tr("Внутри папок"));
        inside.getStyleClass().add("secondary");
        groupingBox.getItems().setAll(GROUPING_CHOICES);
        groupingBox.getSelectionModel().select(SorterTool.grouping(settings).ordinal());
        groupingBox.valueProperty().addListener((o, a, v) -> {
            settings.grouping = SorterExecutor.Grouping.values()[groupingBox.getSelectionModel().getSelectedIndex()].name();
            ctx.saveSettings();
            table.refresh(); // the "→ ПАПКА" column changes
        });
        groupingBox.setTooltip(new Tooltip(tr("«По сайтам»: Архивы\\github.com — откуда файл скачан.")));

        rulesButton.setOnAction(e -> {
            if (SorterRulesDialog.show(window(), settings)) {
                ctx.saveSettings();
                scan();
            }
        });
        defaultFolder.setOnAction(e -> {
            settings.folder = null;
            ctx.saveSettings();
            showFolder();
            scan();
        });
        wizardButton.setOnAction(e -> openWizard());

        Region spacer1 = new Region();
        HBox.setHgrow(spacer1, Priority.ALWAYS);
        HBox where = new HBox(12, includeOther, inside, groupingBox, spacer1, rulesButton);
        where.setAlignment(Pos.CENTER_LEFT);

        Region spacer2 = new Region();
        HBox.setHgrow(spacer2, Priority.ALWAYS);
        HBox other = new HBox(8, spacer2, defaultFolder, wizardButton);
        other.setAlignment(Pos.CENTER_LEFT);

        for (Region r : List.of(includeOther, inside, groupingBox, rulesButton, defaultFolder, wizardButton)) {
            r.setMinWidth(Region.USE_PREF_SIZE);
        }
        Panel panel = new Panel(tr("Настройки"), where, scheduleRow(), other);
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
        historyButton.setOnAction(e -> openHistory());
        historyButton.setTooltip(new Tooltip(tr("Вернуть файлы на места: последнюю сортировку или любую из прошлых.")));
        sortButton.getStyleClass().add("primary");
        sortButton.setOnAction(e -> sort());
        for (Region r : List.of(refreshButton, historyButton, sortButton)) r.setMinWidth(Region.USE_PREF_SIZE);
        HBox bar = new HBox(8, totalLabel, spacer, refreshButton, historyButton, sortButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        return bar;
    }

    /** When the next automatic sorting is, and the switch of the console. */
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

    private void buildTable() {
        table.setEditable(true);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        tablePlaceholder.setWrapText(true);
        tablePlaceholder.setMaxWidth(420);
        table.setPlaceholder(tablePlaceholder);

        TableColumn<Row, Boolean> pick = new TableColumn<>("");
        pick.setCellValueFactory(c -> c.getValue().selected);
        pick.setCellFactory(CheckBoxTableCell.forTableColumn(pick));
        pick.setEditable(true);
        pick.setSortable(false);
        pick.setMinWidth(38);
        pick.setMaxWidth(38);

        TableColumn<Row, String> name = new TableColumn<>(tr("ФАЙЛ"));
        name.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().item.fileName()));
        name.setPrefWidth(320);

        TableColumn<Row, Long> size = new TableColumn<>(tr("РАЗМЕР"));
        size.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyObjectWrapper<>(c.getValue().item.size()));
        size.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(Long v, boolean empty) {
                super.updateItem(v, empty);
                setText(empty || v == null ? null : Format.bytes(v));
            }
        });

        TableColumn<Row, String> modified = new TableColumn<>(tr("ИЗМЕНЁН"));
        modified.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                MODIFIED.format(c.getValue().item.modified().atZone(ZoneId.systemDefault()))));

        TableColumn<Row, String> target = new TableColumn<>(tr("→ ПАПКА"));
        target.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                SorterExecutor.targetName(c.getValue().item, SorterTool.grouping(settings))));

        fixWidth(size, 90);
        fixWidth(modified, 125);
        fixWidth(target, 170);
        name.setMinWidth(110);
        table.getColumns().setAll(List.of(pick, name, size, modified, target));
        // In a narrow window the date goes first: name, size and target folder matter more.
        table.widthProperty().addListener((o, a, w) -> modified.setVisible(w.doubleValue() >= 560));
    }

    private static void fixWidth(TableColumn<?, ?> column, double width) {
        column.setMinWidth(width);
        column.setPrefWidth(width);
        column.setMaxWidth(width);
    }

    private static void hideWhenEmpty(Label l) {
        l.managedProperty().bind(l.textProperty().isNotEmpty());
        l.visibleProperty().bind(l.managedProperty());
    }

    // ================================================================== schedule

    /** Automatic sorting by a Windows scheduled task: on/off, day and time. */
    private HBox scheduleRow() {
        Label caption = new Label(tr("Авто"));
        caption.getStyleClass().add("secondary");

        Settings.Schedule sch = settings.schedule;
        autoCheck.setSelected(sch.enabled);
        autoCheck.setTooltip(new Tooltip(tr("Работает, даже когда OptiCore закрыт.\nЕсли компьютер был выключен, разложит при включении.")));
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

        if (com.winx.core.TaskScheduler.exePath().isEmpty()) {
            autoCheck.setDisable(true);
            refreshScheduleControls();
            scheduleStatus.setText(com.winx.core.Os.pick(tr("Только в OptiCore.exe"), tr("Только в установленной программе")));
        } else if (sch.enabled) {
            // re-register on every start: keeps the task pointing at this OptiCore.exe
            applySchedule();
        } else {
            refreshScheduleControls();
        }

        HBox row = new HBox(10, caption, autoCheck, dayBox, at, timeBox, scheduleStatus);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Saves the schedule and creates, updates or removes the Windows task in the background. */
    private void applySchedule() {
        Settings.Schedule sch = settings.schedule;
        sch.enabled = autoCheck.isSelected();
        int d = dayBox.getSelectionModel().getSelectedIndex();
        sch.day = d <= 0 ? null : DayOfWeek.of(d).name();
        if (timeBox.getValue() != null) sch.time = timeBox.getValue();
        ctx.saveSettings();

        SortSchedule schedule = SortSchedule.of(sch.day, sch.time);
        boolean enable = sch.enabled;
        Optional<String> exe = com.winx.core.TaskScheduler.exePath();
        if (exe.isEmpty()) return;
        refreshScheduleControls();
        if (enable) scheduleStatus.setText(tr("Настраиваю…"));
        Thread.ofVirtual().name("schedule").start(() -> {
            String error = enable && com.winx.core.Os.LINUX
                    ? com.winx.core.TaskScheduler.registerTimer(SortSchedule.TASK_NAME, schedule.systemdCalendar(), exe.get(), SortSchedule.AUTO_SORT_FLAG)
                    : enable ? com.winx.core.TaskScheduler.register(SortSchedule.TASK_NAME, schedule.taskXml(exe.get(), java.time.LocalDate.now()))
                    : com.winx.core.TaskScheduler.remove(SortSchedule.TASK_NAME);
            Platform.runLater(() -> {
                if (error != null && enable) {
                    scheduleSyncing = true;
                    autoCheck.setSelected(false);
                    scheduleSyncing = false;
                    settings.schedule.enabled = false;
                    ctx.saveSettings();
                }
                refreshScheduleControls();
                if (error != null) {
                    scheduleStatus.setText("[ !! ] " + error.lines().findFirst().orElse(error));
                }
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

    private Path folder() {
        return SorterTool.folder(settings);
    }

    private void showFolder() {
        Path f = folder();
        boolean isDefault = settings.folder == null || settings.folder.isBlank();
        folderName.setText(isDefault ? tr("Загрузки") : String.valueOf(f.getFileName() != null ? f.getFileName() : f));
        folderPath.setText(f.toString());
        Tooltip.install(folderPath, new Tooltip(f.toString()));
    }

    /** Called each time the screen appears. */
    private void onShown() {
        boolean newcomer = SortJournal.none(ctx.paths().actionsDir());
        invite.setManaged(newcomer);
        invite.setVisible(newcomer);
        announceAutoSort();
        refreshScheduleControls();
        if (getChildren().contains(main) && !busy) scan();
    }

    /** "Сортировка прошла сама" — once per automatic sort, for a day. */
    private void announceAutoSort() {
        SortJournal.undoable(ctx.paths().actionsDir(), 1).stream().findFirst().ifPresent(e -> {
            SortJournal j = e.journal();
            if (!j.auto() || e.file().equals(announcedAuto)) return;
            if (Duration.between(j.createdAtInstant(), Instant.now()).compareTo(AUTO_NOTICE) > 0) return;
            announcedAuto = e.file();
            int n = j.moves().size();
            resultLine.setText(tr("[ OK ] Автосортировка {0}: разложено {1} {2}. Вернуть — [ ОТМЕНИТЬ ПРОШЛУЮ ].", SHORT_WHEN.format(j.createdAtInstant().atZone(ZoneId.systemDefault())), n, SorterTool.files(n)));
        });
    }

    /** Empties the table and explains why it is empty. */
    private void clearPlan(String hint) {
        plan = null;
        rows.clear();
        categoryChecks.clear();
        categoryBox.getChildren().setAll(muted("—"));
        skippedLabel.setText("");
        tablePlaceholder.setText(hint);
        refreshUndoable();
        updateTotal();
    }

    /** Shows what will go where. Nothing has been moved yet: the user may take any file or category out. */
    private void showPlan(SortPlan p) {
        plan = p;
        rows.setAll(p.items().stream().map(Row::new).toList());
        rows.forEach(r -> r.selected.addListener((o, a, v) -> onRowToggled(r)));

        categoryChecks.clear();
        categoryBox.getChildren().clear();
        p.byCategory().forEach((category, stats) -> {
            CheckBox cb = new CheckBox(category);
            cb.setSelected(true);
            cb.selectedProperty().addListener((o, a, v) -> onCategoryToggled(category, v));
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label info = new Label(stats.files() + "  ·  " + Format.bytes(stats.bytes()));
            info.getStyleClass().add("secondary");
            HBox line = new HBox(8, cb, spacer, info);
            line.setAlignment(Pos.CENTER_LEFT);
            line.getStyleClass().add("category-row");
            categoryChecks.put(category, cb);
            categoryBox.getChildren().add(line);
        });
        if (categoryChecks.isEmpty()) {
            categoryBox.getChildren().add(muted(tr("Нечего раскладывать")));
        }
        skippedLabel.setText(p.skipped().isEmpty() ? "" : tr("Не трогаю: {0} (см. «Подробнее»)", p.skipped().size()));
        tablePlaceholder.setText(tr("[ OK ] Всё разложено."));
        updateTotal();
    }

    private void onCategoryToggled(String category, boolean on) {
        if (syncing) return;
        syncing = true;
        rows.stream().filter(r -> r.item.category().equals(category)).forEach(r -> r.selected.set(on));
        syncing = false;
        updateTotal();
    }

    private void onRowToggled(Row row) {
        if (syncing) return; // a category checkbox is flipping many rows; it updates the total once
        syncing = true;
        String cat = row.item.category();
        List<Row> inCat = rows.stream().filter(r -> r.item.category().equals(cat)).toList();
        long on = inCat.stream().filter(r -> r.selected.get()).count();
        CheckBox cb = categoryChecks.get(cat);
        if (cb != null) {
            cb.setIndeterminate(on > 0 && on < inCat.size());
            cb.setSelected(on == inCat.size());
        }
        syncing = false;
        updateTotal();
    }

    private List<SortPlan.Item> selectedItems() {
        return rows.stream().filter(r -> r.selected.get()).map(r -> r.item).toList();
    }

    private void updateTotal() {
        List<SortPlan.Item> sel = selectedItems();
        long bytes = sel.stream().mapToLong(SortPlan.Item::size).sum();
        totalLabel.setText(plan == null || rows.isEmpty() ? ""
                : tr("ВЫБРАНО  {0} из {1}  ·  {2}", sel.size(), rows.size(), Format.bytes(bytes)));
        sortButton.setText(sel.isEmpty() ? tr("[ РАЗЛОЖИТЬ ]")
                : tr("[ РАЗЛОЖИТЬ {0} {1} ]", sel.size(), SorterTool.files(sel.size()).toUpperCase(Locale.ROOT)));
        refreshButtons();
    }

    /** Re-reads whether there is a sort to undo (disk access: only after operations). */
    private void refreshUndoable() {
        undoable = SortJournal.latestUndoable(ctx.paths().actionsDir()).isPresent();
        refreshButtons();
    }

    private void refreshButtons() {
        sortButton.setDisable(busy || plan == null || selectedItems().isEmpty());
        historyButton.setDisable(busy || !undoable);
        for (Node n : List.of(refreshButton, changeFolder, leftoversButton, defaultFolder, rulesButton,
                includeOther, groupingBox, wizardButton)) {
            n.setDisable(busy);
        }
        table.setEditable(!busy);
    }

    // ================================================================== actions

    /** Checks the folder (a quick read, no changes). Silent: the table shows "Смотрю папку…". */
    private void scan() {
        console.getItems().clear();
        rescan();
    }

    /** Like {@link #scan()}, but keeps the console: used right after sorting, so its log stays readable. */
    private void rescan() {
        if (busy) return;
        Path folder = folder();
        if (!Files.isDirectory(folder)) {
            clearPlan(tr("Папки «{0}» нет. Нажмите [ ИЗМЕНИТЬ ].", folder));
            return;
        }
        var other = ctx.taskRunner().current();
        waiting = other.isPresent();
        if (waiting) {
            clearPlan(tr("Сейчас идёт: {0}. Посмотрю папку, когда закончится.", other.get().name()));
            return;
        }
        clearPlan(tr("Смотрю папку…"));
        run(tr("Сканирование"), false, progressAdapter(), (l, t) -> {
            SortPlan p = SorterTool.planner(settings).scan(folder, l, t);
            int shown = 0;
            for (SortPlan.Skipped s : p.skipped()) {
                if (shown++ == MAX_SKIP_LINES) {
                    l.log(ProgressListener.Level.SKIP, tr("... и ещё {0}", p.skipped().size() - MAX_SKIP_LINES));
                    break;
                }
                l.log(ProgressListener.Level.SKIP, s.path().getFileName() + " — " + s.reason().label());
            }
            return p;
        }, this::showPlan);
    }

    /** Moves the selected files and writes a journal, with which everything can be put back. */
    private void sort() {
        List<SortPlan.Item> items = selectedItems();
        if (items.isEmpty()) return;
        Path folder = plan.folder();
        resultLine.setText("");
        console.getItems().clear();
        progress.start(tr("Раскладываю файлы"), items.size());
        SorterExecutor executor = new SorterExecutor(ctx.paths().actionsDir(), SorterTool.grouping(settings), Clock.systemDefaultZone());
        run(tr("Сортировка"), true, progressAdapter(), (l, t) -> executor.execute(folder, items, l, t), r -> {
            String line = String.format(Locale.ROOT, tr("Перемещено %d %s (%s) · пропущено %d · ошибок %d"),
                    r.moved(), SorterTool.files(r.moved()), Format.bytes(r.movedBytes()), r.skipped(), r.errors());
            resultLine.setText(tr("{0}{1}. Вернуть — [ ОТМЕНИТЬ ПРОШЛУЮ ].", r.errors() > 0 ? "[ !! ] " : "[ OK ] ", line));
            if (r.moved() > 0) {
                ctx.actionLog().append("sorter", line + (r.cancelled() ? tr(" (остановлено)") : "") + " · " + folder);
            }
            invite.setManaged(false);
            invite.setVisible(false);
            rescan();
        });
    }

    /** Lets the user choose one of the past sortings and puts its files back. */
    private void openHistory() {
        List<SortJournal.Entry> entries = SortJournal.undoable(ctx.paths().actionsDir(), SortHistoryDialog.MAX_ENTRIES);
        if (entries.isEmpty()) {
            refreshUndoable();
            return;
        }
        SortJournal.Entry chosen = SortHistoryDialog.show(window(), entries);
        if (chosen == null) return;
        String when = SHORT_WHEN.format(chosen.journal().createdAtInstant().atZone(ZoneId.systemDefault()));
        int n = chosen.journal().moves().size();
        resultLine.setText("");
        console.getItems().clear();
        progress.start(tr("Возвращаю файлы на место"), n);
        run(tr("Отмена сортировки"), true, progressAdapter(), (l, t) -> new SortUndo().undo(chosen.file(), l, t), r -> {
            String line = tr("Возвращено {0} {1} · пропущено {2} · ошибок {3}", r.restored(), SorterTool.files(r.restored()), r.skipped(), r.errors());
            resultLine.setText((r.errors() + r.left() > 0 ? "[ !! ] " : "[ OK ] ") + line
                    + (r.left() > 0 ? tr(". Остались занятые файлы: закройте их и нажмите [ ОТМЕНИТЬ ПРОШЛУЮ ] ещё раз.") : ""));
            ctx.actionLog().append("sorter", tr("Отменена сортировка от {0}: {1}", when, line));
            rescan();
        });
    }

    /** Duplicates and old installers → the user picks → Recycle Bin. */
    private void findLeftovers() {
        Path folder = folder();
        if (!Files.isDirectory(folder)) return;
        resultLine.setText("");
        console.getItems().clear();
        progress.start(tr("Ищу дубликаты и старые установщики"), 0);
        run(tr("Поиск лишних файлов"), true, progressAdapter(),
                (l, t) -> new LeftoverFinder(Clock.systemDefaultZone()).find(folder, l, t), result -> {
                    if (result.isEmpty()) {
                        resultLine.setText(tr("[ OK ] Дубликатов и старых установщиков нет."));
                        rescan();
                        return;
                    }
                    List<LeftoverFinder.FileInfo> chosen = LeftoversDialog.show(window(), folder, result);
                    if (chosen.isEmpty()) {
                        rescan();
                        return;
                    }
                    progress.start(tr("Отправляю в Корзину"), chosen.size());
                    run(tr("Корзина"), true, progressAdapter(), (l, t) -> RecycleBin.moveAll(chosen, l, t), r -> {
                        String line = tr("В Корзину: {0} {1} ({2}){3}", r.moved(), SorterTool.files(r.moved()), Format.bytes(r.bytes()), r.failed() > 0 ? tr(" · не удалось {0}", r.failed()) : "");
                        resultLine.setText(tr("{0}{1}. Их можно восстановить из Корзины.", r.failed() > 0 ? "[ !! ] " : "[ OK ] ", line));
                        if (r.moved() > 0) ctx.actionLog().append("sorter", line + " · " + folder);
                        rescan();
                    });
                });
    }

    /** Chooses another folder, remembers it and looks through it at once. */
    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(tr("Папка для сортировки"));
        File current = folder().toFile();
        if (current.isDirectory()) chooser.setInitialDirectory(current);
        File chosen = chooser.showDialog(window());
        if (chosen != null) {
            settings.folder = chosen.getAbsolutePath();
            ctx.saveSettings();
            showFolder();
            resultLine.setText("");
            scan();
        }
    }

    private void openWizard() {
        if (busy) return;
        wizard.restart();
        getChildren().setAll(wizard);
    }

    private void closeWizard() {
        getChildren().setAll(fullScreen);
        settingsToggle.setSelected(false);
        showFolder();
        resultLine.setText("");
        onShown();
    }

    /** While a long job runs the big progress block takes the place of the table. */
    private void showProgress(boolean on) {
        progress.setManaged(on);
        progress.setVisible(on);
        main.setManaged(!on);
        main.setVisible(!on);
    }

    // ================================================================== plumbing

    private FxProgress progressAdapter() {
        return new FxProgress(progress::update, console::appendAll);
    }

    /**
     * Runs a job through the shared TaskRunner and handles busy/cancel/error uniformly.
     *
     * @param bigProgress true: show the progress block instead of the table (sort, undo…);
     *                    false: a quick job, the table just says "Смотрю папку…"
     */
    private <T> void run(String name, boolean bigProgress, FxProgress fx, TaskRunner.Job<T> job,
                         java.util.function.Consumer<T> onDone) {
        CompletableFuture<T> future;
        try {
            future = ctx.taskRunner().submit(name, false, job, fx);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            return;
        }
        busy = true;
        showProgress(bigProgress);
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
                    if (plan == null) clearPlan("");
                }
                refreshUndoable();
            });
        });
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private static Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        return l;
    }
}
