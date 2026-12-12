package com.winx.ui;

import com.winx.AppContext;
import com.winx.core.Privileges;
import com.winx.core.Settings;
import com.winx.ui.components.Panel;
import com.winx.ui.components.ViewHeader;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Application settings. Every change is applied and saved immediately. */
public final class SettingsView extends ScrollPane {

    public SettingsView(AppContext ctx, Consumer<Boolean> onScanlines, IntConsumer onStatusPeriod) {
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        Settings.Ui ui = ctx.settings().ui;

        CheckBox boot = new CheckBox("Загрузочная последовательность при запуске");
        boot.setSelected(ui.bootSequence);
        boot.selectedProperty().addListener((o, a, v) -> {
            ui.bootSequence = v;
            ctx.saveSettings();
        });

        CheckBox scan = new CheckBox("Эффект ЭЛТ-монитора (полосы поверх окна)");
        scan.setSelected(ui.scanlines);
        scan.selectedProperty().addListener((o, a, v) -> {
            ui.scanlines = v;
            ctx.saveSettings();
            onScanlines.accept(v);
        });

        CheckBox pixel = new CheckBox("Пиксельный шрифт терминала (после перезапуска)");
        pixel.setSelected(ui.pixelFont);
        pixel.selectedProperty().addListener((o, a, v) -> {
            ui.pixelFont = v;
            ctx.saveSettings();
        });

        HBox themeRow = choice("Тема", List.of("ТЁМНАЯ", "БЕЛАЯ"), ui.lightTheme ? 1 : 0, i -> {
            ui.lightTheme = i == 1;
            ctx.saveSettings();
            Theme.setLight(ui.lightTheme);
        });

        // interface zoom: [ - ]  150%  [ + ]
        Label zoomValue = new Label();
        zoomValue.setMinWidth(60);
        zoomValue.setAlignment(Pos.CENTER);
        zoomValue.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> UiScale.percent(UiScale.get()), UiScale.zoomProperty()));
        Label zoomFit = new Label();
        zoomFit.getStyleClass().add("muted");
        zoomFit.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
                () -> UiScale.appliedProperty().get() + 0.005 < UiScale.get()
                        ? "Сейчас " + UiScale.percent(UiScale.appliedProperty().get()) + ": больше в это окно не помещается. Разверните окно, чтобы увидеть " + UiScale.percent(UiScale.get()) + "."
                        : "",
                UiScale.zoomProperty(), UiScale.appliedProperty()));
        Button smaller = new Button("[ - ]");
        smaller.setOnAction(e -> UiScale.set(UiScale.get() - UiScale.STEP));
        Button bigger = new Button("[ + ]");
        bigger.setOnAction(e -> UiScale.set(UiScale.get() + UiScale.STEP));
        Button reset = new Button("[ 100% ]");
        reset.setOnAction(e -> UiScale.set(1));
        smaller.disableProperty().bind(UiScale.zoomProperty().lessThanOrEqualTo(UiScale.MIN));
        bigger.disableProperty().bind(UiScale.zoomProperty().greaterThanOrEqualTo(UiScale.MAX));
        HBox zoomButtons = new HBox(10, new Label("Масштаб интерфейса"), smaller, zoomValue, bigger, reset);
        zoomButtons.setAlignment(Pos.CENTER_LEFT);
        zoomButtons.getChildren().forEach(n -> ((javafx.scene.layout.Region) n).setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE));
        zoomFit.managedProperty().bind(zoomFit.textProperty().isNotEmpty());
        zoomFit.visibleProperty().bind(zoomFit.managedProperty());
        VBox zoomRow = new VBox(6, zoomButtons, zoomFit);

        Spinner<Integer> period = new Spinner<>(2, 10, ui.statusBarRefreshSec);
        period.setPrefWidth(80);
        period.valueProperty().addListener((o, a, v) -> {
            ui.statusBarRefreshSec = v;
            ctx.saveSettings();
            onStatusPeriod.accept(v);
        });
        HBox periodRow = new HBox(10, new Label("Обновление строки статуса, с"), period);
        periodRow.setAlignment(Pos.CENTER_LEFT);

        Panel uiPanel = new Panel("Интерфейс", themeRow, zoomRow,
                hint("Также: Ctrl + колесо мыши, Ctrl и +/−, Ctrl+0 — сбросить. Пиксельный шрифт самый чёткий на 100% и 200%."),
                boot, scan, pixel, periodRow,
                hint("Эффекты статичные и не нагружают процессор в простое."));

        Label mode = new Label(ctx.admin() ? "[ OK ]  Запущено от имени администратора" : "[ -- ]  Обычный режим (USER MODE)");
        VBox rightsBox = new VBox(8, mode);
        if (!ctx.admin()) {
            Button elevate = new Button("[ ПЕРЕЗАПУСТИТЬ ОТ ИМЕНИ АДМИНИСТРАТОРА ]");
            elevate.setOnAction(e -> {
                if (Privileges.relaunchAsAdmin()) {
                    Platform.exit();
                } else {
                    WinxDialog.info(getScene().getWindow(), "Права администратора",
                            "Перезапуск отменён или не удался. OptiCore продолжает работать в обычном режиме.");
                }
            });
            rightsBox.getChildren().addAll(elevate,
                    hint("Нужно только для части функций очистки, помеченных [ADMIN]."));
        }
        Panel rights = new Panel("Права", rightsBox);

        Label dataPath = new Label(ctx.paths().dataDir().toString());
        dataPath.getStyleClass().add("secondary");
        Button openData = new Button("[ ОТКРЫТЬ ПАПКУ ]");
        openData.setOnAction(e -> Desktop.openFolder(ctx.paths().dataDir()));
        Panel data = new Panel("Данные", dataPath, openData,
                hint("Настройки, история и журнал. OptiCore ничего не отправляет в интернет."));

        Label aboutText = new Label("OptiCore " + News.versionLabel() + "\nУтилита обслуживания Windows.\nJava " + Runtime.version().feature()
                + " · JavaFX " + System.getProperty("javafx.runtime.version", "?"));
        aboutText.getStyleClass().add("secondary");
        // The same live logo as on the Overview, with the version info under it.
        Panel aboutPanel = new Panel("О программе", Logo.mark(), aboutText);

        VBox content = new VBox(16,
                new ViewHeader("Настройки", "Внешний вид, права и данные приложения."),
                uiPanel, rights, data, aboutPanel);
        content.getStyleClass().add("content");
        content.setMaxWidth(760);
        setContent(content);
    }

    /** "Тема  [ ТЁМНАЯ ] [ БЕЛАЯ ]": the chosen one is filled. */
    private static HBox choice(String label, List<String> options, int selected, IntConsumer onSelect) {
        HBox row = new HBox(10, new Label(label));
        row.setAlignment(Pos.CENTER_LEFT);
        List<Button> buttons = options.stream().map(o -> new Button("[ " + o + " ]")).toList();
        IntConsumer mark = n -> {
            for (int i = 0; i < buttons.size(); i++) {
                buttons.get(i).getStyleClass().remove("primary");
                if (i == n) buttons.get(i).getStyleClass().add("primary");
            }
        };
        mark.accept(selected);
        for (int i = 0; i < buttons.size(); i++) {
            int n = i;
            buttons.get(i).setOnAction(e -> {
                mark.accept(n);
                onSelect.accept(n);
            });
        }
        row.getChildren().addAll(buttons);
        return row;
    }

    private static Label hint(String text) {
        Label l = new Label(text);
        l.getStyleClass().addAll("muted", "small");
        l.setWrapText(true);
        return l;
    }
}
