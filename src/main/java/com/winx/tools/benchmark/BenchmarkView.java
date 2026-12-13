package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.Format;
import com.winx.core.SystemInfo;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.winx.core.L.tr;

/** Benchmark screen: system facts, warnings and three tabs — test, stress load, comparison. */
final class BenchmarkView extends VBox {

    private final Label system = new Label(tr("Читаю сведения о системе…"));
    private final HBox battery = new HBox();
    private final ToggleButton testTab = new ToggleButton(tr("[ ТЕСТ ]"));
    private final ToggleButton stressTab = new ToggleButton(tr("[ НАГРУЗКА ]"));
    private final ToggleButton compareTab = new ToggleButton(tr("[ СРАВНЕНИЕ ]"));
    private final ToggleButton hardwareTab = new ToggleButton(tr("[ ЖЕЛЕЗО ]"));
    private final ToggleButton scalingTab = new ToggleButton(tr("[ ПОТОКИ ]"));
    private final ToggleButton gpuTab = new ToggleButton(tr("[ ГРАФИКА ]"));
    private final HBox powerRow = new HBox();
    private final TestPane test;
    private final StressPane stress;
    private final ComparePane compare;
    private final HardwarePane hardware;
    private final ScalingPane scaling;
    private final GpuPane gpu;

    BenchmarkView(AppContext ctx) {
        super(12);
        compare = new ComparePane(ctx);
        test = new TestPane(ctx, this::setBusy, compare::refresh);
        stress = new StressPane(ctx, this::setBusy, compare::refresh);
        hardware = new HardwarePane(ctx);
        scaling = new ScalingPane(ctx, this::setBusy);
        gpu = new GpuPane(ctx, this::setBusy);
        powerRow.getStyleClass().add("notice-row");
        powerRow.setManaged(false);
        powerRow.setVisible(false);

        system.getStyleClass().add("secondary");
        system.setWrapText(true);
        system.setMinHeight(Region.USE_PREF_SIZE);

        battery.getStyleClass().add("notice-row");
        Label bat = new Label(tr("[ !! ]  Ноутбук работает от батареи — результат обычно ниже. Подключите зарядку для честного замера."));
        bat.setWrapText(true);
        bat.setMinWidth(0);
        bat.setMinHeight(Region.USE_PREF_SIZE);
        battery.getChildren().add(bat);
        battery.setManaged(false);
        battery.setVisible(false);

        Label warn = new Label(tr("[ !! ]  Закройте тяжёлые программы: они занижают результат. Во время теста компьютер может шуметь и греться."));
        warn.getStyleClass().add("secondary");
        warn.setWrapText(true);
        warn.setMinWidth(0);
        warn.setMinHeight(Region.USE_PREF_SIZE);
        HBox warnRow = new HBox(warn);
        warnRow.getStyleClass().add("notice-row");

        ToggleGroup tabs = new ToggleGroup();
        for (ToggleButton b : tabs()) {
            b.setToggleGroup(tabs);
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        testTab.setSelected(true);
        tabs.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) a.setSelected(true); // one tab is always open
            else show();
        });
        HBox tabRow = new HBox(8, testTab, stressTab, scalingTab, gpuTab, hardwareTab, compareTab);
        tabRow.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(14, system, battery, powerRow, warnRow, tabRow, test, stress, scaling, gpu, hardware, compare);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
        show();

        ctx.systemSnapshot().thenAccept(s -> Platform.runLater(() -> showSystem(s)));
        CompletableFuture.supplyAsync(BenchmarkView::onBattery).thenAccept(b -> Platform.runLater(() -> {
            battery.setManaged(b);
            battery.setVisible(b);
        }));
        CompletableFuture.supplyAsync(() -> com.winx.tools.benchmark.logic.PowerInfo.read().warning()).thenAccept(w -> Platform.runLater(() -> {
            if (w == null) return;
            Label l = new Label("[ !! ]  " + w);
            l.setWrapText(true);
            l.setMinWidth(0);
            l.setMinHeight(Region.USE_PREF_SIZE);
            powerRow.getChildren().setAll(l);
            powerRow.setManaged(true);
            powerRow.setVisible(true);
        }));
    }

    private void showSystem(SystemInfo.Snapshot s) {
        if (s == null) return;
        system.setText(tr("{0}  ·  {1}  ·  {2} ядер / {3} потоков  ·  RAM {4}  ·  Java {5}", s.deviceLabel(), s.cpuName(), s.physicalCores(), s.logicalThreads(), Format.bytes(s.ramTotalBytes()), Runtime.version().feature()));
        test.setSystem(s);
        stress.setSystem(s);
        scaling.setSystem(s.physicalCores(), s.logicalThreads());
    }

    private List<ToggleButton> tabs() {
        return List.of(testTab, stressTab, scalingTab, gpuTab, hardwareTab, compareTab);
    }

    /** Shows the pane of the chosen tab. Panes load their data when they are opened for the first time. */
    private void show() {
        List<Node> panes = List.of(test, stress, scaling, gpu, hardware, compare);
        List<ToggleButton> buttons = tabs();
        for (int i = 0; i < panes.size(); i++) {
            boolean on = buttons.get(i).isSelected();
            panes.get(i).setManaged(on);
            panes.get(i).setVisible(on);
        }
        if (compareTab.isSelected()) compare.refresh();
        if (hardwareTab.isSelected()) hardware.opened();
        if (gpuTab.isSelected()) gpu.opened();
    }

    /** While something runs, the other tabs cannot start a second job. */
    private void setBusy(boolean busy) {
        for (ToggleButton b : tabs()) if (!b.isSelected() && b != hardwareTab) b.setDisable(busy);
    }

    /** True when a laptop runs on its battery (SRS FR-B12). */
    private static boolean onBattery() {
        try {
            for (var p : new oshi.SystemInfo().getHardware().getPowerSources()) {
                if (p.getMaxCapacity() > 0 && !p.isPowerOnLine() && p.isDischarging()) return true;
            }
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("Power source unknown: " + e.getMessage());
        }
        return false;
    }
}
