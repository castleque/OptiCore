package com.winx.ui;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.Os;
import com.winx.core.SystemInfo;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.ui.components.Panel;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** Start screen: logo, a system summary and one card per tool (SRS 2.5). */
public final class OverviewView extends ScrollPane {

    /** Lines of the newest entry shown in the block; the rest are in the dialog. */
    private static final int NEWS_ITEMS = 3;

    private final List<Tool> tools;
    private final Consumer<String> openTool;
    private final VBox sections = new VBox(22);
    private final VBox systemLines = new VBox(3);
    private final Label lowSpaceText = new Label();
    private final HBox lowSpace;
    private final Label updateText = new Label();
    private final HBox update;

    /** @param newVersion a version that can be installed; null when there is none */
    public OverviewView(AppContext ctx, List<Tool> tools, Consumer<String> openTool, String newVersion) {
        this.tools = tools;
        this.openTool = openTool;
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        // Logo and name sit on one line, the name centred on the logo; the name never shrinks.
        HBox mark = Logo.mark();
        Label tagline = new Label(Os.pick("WINDOWS", "LINUX") + " MAINTENANCE TERMINAL  ·  " + News.versionLabel());
        tagline.getStyleClass().addAll("muted", "small");
        tagline.setMinWidth(Region.USE_PREF_SIZE);
        VBox logo = new VBox(10, mark, tagline);
        logo.setMinWidth(Region.USE_PREF_SIZE);

        systemLines.getChildren().add(muted("> READING SYSTEM INFO ..."));
        Panel system = new Panel(tr("Система"), systemLines);
        Panel news = newsPanel(ctx);
        // System and News: two equal columns with the same gap as the tool cards below,
        // so both rows line up; the boxes stretch to the same height.
        for (Panel p : List.of(system, news)) {
            p.setMinWidth(0);
            p.setMaxWidth(Double.MAX_VALUE);
            p.setMaxHeight(Double.MAX_VALUE);
        }
        GridPane info = twoColumns();
        info.add(system, 0, 0);
        info.add(news, 1, 0);
        VBox top = new VBox(18, logo, info);

        Button free = new Button(tr("[ ОСВОБОДИТЬ МЕСТО ]"));
        free.getStyleClass().add("primary");
        free.setMinWidth(Region.USE_PREF_SIZE);
        free.setOnAction(e -> openTool.accept("cleaner"));
        lowSpaceText.getStyleClass().add("bright");
        lowSpaceText.setWrapText(true);
        lowSpaceText.setMinWidth(0);
        Region lowGap = new Region();
        HBox.setHgrow(lowGap, Priority.ALWAYS);
        lowSpace = new HBox(12, lowSpaceText, lowGap, free);
        lowSpace.setAlignment(Pos.CENTER_LEFT);
        lowSpace.getStyleClass().add("notice-row");

        Button toUpdate = new Button(tr("[ ОБНОВИТЬ ]"));
        toUpdate.getStyleClass().add("primary");
        toUpdate.setMinWidth(Region.USE_PREF_SIZE);
        toUpdate.setOnAction(e -> openTool.accept(MainWindow.UPDATE));
        updateText.getStyleClass().add("bright");
        updateText.setWrapText(true);
        updateText.setMinWidth(0);
        Region updateGap = new Region();
        HBox.setHgrow(updateGap, Priority.ALWAYS);
        update = new HBox(12, updateText, updateGap, toUpdate);
        update.setAlignment(Pos.CENTER_LEFT);
        update.getStyleClass().add("notice-row");
        update.managedProperty().bind(update.visibleProperty());
        showUpdate(newVersion);

        VBox content = new VBox(22, top, update, recoveryNotice(), lowSpace, sections);
        if (Os.LINUX) content.getChildren().remove(2); // restore points are a part of Windows
        content.getStyleClass().add("content");
        setContent(content);

        refresh();
        ctx.systemSnapshot().thenAccept(s -> Platform.runLater(() -> showSystem(s)));
    }

    /** The line about a new version; null hides it. */
    void showUpdate(String version) {
        update.setVisible(version != null);
        if (version != null) updateText.setText(tr("[ ↑ ]  Вышла версия {0}. Поставить её можно прямо здесь.", version));
    }

    /** Rebuilds the cards (cheap). Called every time the screen is opened. */
    public void refresh() {
        com.winx.tools.cleaner.logic.DiskSpace d = com.winx.tools.cleaner.logic.DiskSpace.system();
        lowSpace.setManaged(d.low());
        lowSpace.setVisible(d.low());
        lowSpaceText.setText(String.format(Locale.ROOT, tr("[ !! ]  Мало места на диске %s: свободно %s из %s (%d%%). Windows начинает тормозить, когда свободно меньше 10%%."),
                d.drive(), Format.bytes(d.free()), Format.bytes(d.total()), Math.round(d.freeFraction() * 100)));
        // one heading and a two-column grid per group; card numbers follow the sidebar (Ctrl+2…)
        sections.getChildren().clear();
        for (com.winx.tools.ToolSection section : com.winx.tools.ToolSection.values()) {
            List<Tool> inSection = tools.stream().filter(t -> t.section() == section && t.primary()).toList();
            if (inSection.isEmpty()) continue;
            Label title = new Label(section.title());
            title.getStyleClass().add("section-title");
            GridPane grid = twoColumns();
            for (int i = 0; i < inSection.size(); i++) {
                Tool t = inSection.get(i);
                grid.add(card(t, tools.stream().filter(Tool::primary).toList().indexOf(t)), i % 2, i / 2);
            }
            sections.getChildren().add(new VBox(12, title, grid));
        }
    }

    /** The card of a tool: its lines, a button and the key that opens it. */
    private Panel card(Tool tool, int index) {
        OverviewCard data = tool.overviewCard();
        VBox lines = new VBox(3);
        data.lines().forEach(l -> lines.getChildren().add(secondary(l)));

        Button action = new Button("[ " + data.actionLabel() + " ]");
        action.setOnAction(e -> openTool.accept(tool.id()));
        Label key = muted(index + 2 <= 5 ? "CTRL+" + (index + 2) : "");
        key.getStyleClass().add("small");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bottom = new HBox(action, spacer, key);
        bottom.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(bottom, new javafx.geometry.Insets(6, 0, 0, 0));

        Panel card = new Panel(tool.cardTitle(), lines, bottom);
        card.getStyleClass().add("card");
        card.setMinHeight(132);
        card.setMaxWidth(Double.MAX_VALUE);
        return card;
    }

    /** Two equal columns, 14 px apart: the grid of the tool cards and of System / News. */
    private static GridPane twoColumns() {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(14);
        ColumnConstraints col = new ColumnConstraints();
        col.setPercentWidth(50);
        col.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(col, col);
        javafx.scene.layout.RowConstraints row = new javafx.scene.layout.RowConstraints();
        row.setFillHeight(true);
        grid.getRowConstraints().add(row);
        return grid;
    }

    /** Under System and News: a reminder to make a Windows restore point before changing anything. */
    private HBox recoveryNotice() {
        Label text = new Label(tr("[ !! ]  Перед очисткой и оптимизацией создайте точку восстановления Windows. Если после изменений что-то пойдёт не так, систему можно будет вернуть к сегодняшнему состоянию."));
        text.getStyleClass().add("secondary");
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMinHeight(Region.USE_PREF_SIZE);
        Button create = new Button(tr("[ СОЗДАТЬ ТОЧКУ ВОССТАНОВЛЕНИЯ ]"));
        create.setMinWidth(Region.USE_PREF_SIZE);
        create.setTooltip(new javafx.scene.control.Tooltip(
                tr("Откроется окно Windows «Защита системы»: нажмите «Создать…» и введите любое имя.\nWindows попросит права администратора.")));
        create.setOnAction(e -> {
            if (!Desktop.openSystemProtection()) {
                com.winx.ui.components.WinxDialog.info(getScene().getWindow(), tr("Точка восстановления"),
                        tr("Окно «Защита системы» не открылось. Его можно найти так: Пуск → «Создание точки восстановления»."));
            }
        });
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(12, text, gap, create);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("notice-row");
        return row;
    }

    /** «Новости»: the newest change, a НОВОЕ mark until opened, and the full list in a dialog. */
    private Panel newsPanel(AppContext ctx) {
        List<News.Entry> all = News.here(News.all());
        VBox body = new VBox(8);
        if (all.isEmpty()) {
            body.getChildren().add(muted(tr("Пока пусто.")));
            return new Panel(tr("Новости"), body);
        }
        News.Entry latest = all.get(0);
        body.getChildren().add(NewsDialog.entry(latest, NEWS_ITEMS));

        Label fresh = new Label(tr("НОВОЕ"));
        fresh.getStyleClass().add("badge");
        boolean unseen = !latest.key().equals(ctx.settings().ui.newsSeen);
        fresh.setVisible(unseen);
        fresh.setManaged(unseen);
        Button more = new Button(tr("[ ВСЕ ИЗМЕНЕНИЯ · {0} ]", all.size()));
        more.setMinWidth(Region.USE_PREF_SIZE);
        more.setOnAction(e -> {
            NewsDialog.show(getScene().getWindow(), all);
            ctx.settings().ui.newsSeen = latest.key();
            ctx.saveSettings();
            fresh.setVisible(false);
            fresh.setManaged(false);
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Region push = new Region();
        VBox.setVgrow(push, Priority.ALWAYS);
        HBox bottom = new HBox(10, fresh, spacer, more);
        bottom.setAlignment(Pos.CENTER_LEFT);
        Panel panel = new Panel(tr("Новости"), body, push, bottom);
        panel.setSpacing(6);
        return panel;
    }

    /** Shows the facts about the computer once they have been collected. */
    private void showSystem(SystemInfo.Snapshot s) {
        systemLines.getChildren().setAll(
                row("PC  ", s.deviceLabel()),
                row("OS  ", s.os()),
                row("CPU ", s.cpuName()),
                row("    ", tr("{0} ядер · {1} потоков", s.physicalCores(), s.logicalThreads())),
                row("RAM ", Format.bytes(s.ramTotalBytes())));
        SystemInfo.Disk d = s.systemDisk();
        if (d != null) {
            systemLines.getChildren().add(row("DISK", String.format(Locale.ROOT, tr("%s свободно %s из %s"),
                    d.root(), Format.bytes(d.freeBytes()), Format.bytes(d.totalBytes()))));
        }
    }

    /** A line "key value" of the system panel. */
    private static HBox row(String key, String value) {
        Label k = muted(key);
        k.setMinWidth(Region.USE_PREF_SIZE);
        Label v = new Label(value);
        v.setWrapText(true);
        v.setMaxWidth(320);
        HBox row = new HBox(10, k, v);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        return l;
    }

    private static Label secondary(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("secondary");
        l.setWrapText(true);
        return l;
    }
}
