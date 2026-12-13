package com.winx.ui;

import com.winx.AppContext;
import com.winx.core.L;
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

import static com.winx.core.L.tr;

/** Application settings. Every change is applied and saved immediately. */
public final class SettingsView extends ScrollPane {

    public SettingsView(AppContext ctx, Consumer<Boolean> onScanlines, IntConsumer onStatusPeriod) {
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        Settings.Ui ui = ctx.settings().ui;

        CheckBox boot = new CheckBox(tr("Загрузочная последовательность при запуске"));
        boot.setSelected(ui.bootSequence);
        boot.selectedProperty().addListener((o, a, v) -> {
            ui.bootSequence = v;
            ctx.saveSettings();
        });

        CheckBox scan = new CheckBox(tr("Эффект ЭЛТ-монитора (полосы поверх окна)"));
        scan.setSelected(ui.scanlines);
        scan.selectedProperty().addListener((o, a, v) -> {
            ui.scanlines = v;
            ctx.saveSettings();
            onScanlines.accept(v);
        });

        CheckBox pixel = new CheckBox(tr("Пиксельный шрифт терминала (после перезапуска)"));
        pixel.setSelected(ui.pixelFont);
        pixel.selectedProperty().addListener((o, a, v) -> {
            ui.pixelFont = v;
            ctx.saveSettings();
        });

        HBox languageRow = choice("Тил · Язык · Language", L.ALL.stream().map(L::name).toList(), L.ALL.indexOf(L.language()), i -> {
            ui.language = L.ALL.get(i);
            ctx.saveSettings();
            if (!ui.language.equals(L.language())) askRestart(ctx);
        });

        HBox themeRow = choice(tr("Тема"), List.of(tr("ТЁМНАЯ"), tr("БЕЛАЯ")), ui.lightTheme ? 1 : 0, i -> {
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
                        ? tr("Сейчас {0}: больше в это окно не помещается. Разверните окно, чтобы увидеть {1}.", UiScale.percent(UiScale.appliedProperty().get()), UiScale.percent(UiScale.get()))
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
        HBox zoomButtons = new HBox(10, new Label(tr("Масштаб интерфейса")), smaller, zoomValue, bigger, reset);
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
        HBox periodRow = new HBox(10, new Label(tr("Обновление строки статуса, с")), period);
        periodRow.setAlignment(Pos.CENTER_LEFT);

        Panel uiPanel = new Panel(tr("Интерфейс"), languageRow, themeRow, zoomRow,
                hint(tr("Также: Ctrl + колесо мыши, Ctrl и +/−, Ctrl+0 — сбросить. Пиксельный шрифт самый чёткий на 100% и 200%.")),
                boot, scan, pixel, periodRow,
                hint(tr("Эффекты статичные и не нагружают процессор в простое.")));

        Label mode = new Label(ctx.admin() ? tr("[ OK ]  Запущено от имени администратора") : tr("[ -- ]  Обычный режим (USER MODE)"));
        VBox rightsBox = new VBox(8, mode);
        if (!ctx.admin()) {
            Button elevate = new Button(tr("[ ПЕРЕЗАПУСТИТЬ ОТ ИМЕНИ АДМИНИСТРАТОРА ]"));
            elevate.setOnAction(e -> {
                if (Privileges.relaunchAsAdmin()) {
                    Platform.exit();
                } else {
                    WinxDialog.info(getScene().getWindow(), tr("Права администратора"),
                            tr("Перезапуск отменён или не удался. OptiCore продолжает работать в обычном режиме."));
                }
            });
            rightsBox.getChildren().addAll(elevate,
                    hint(tr("Нужно только для части функций очистки, помеченных [ADMIN].")));
        }
        Panel rights = new Panel(tr("Права"), rightsBox);

        Label dataPath = new Label(ctx.paths().dataDir().toString());
        dataPath.getStyleClass().add("secondary");
        Button openData = new Button(tr("[ ОТКРЫТЬ ПАПКУ ]"));
        openData.setOnAction(e -> Desktop.openFolder(ctx.paths().dataDir()));
        Panel data = new Panel(tr("Данные"), dataPath, openData,
                hint(tr("Настройки, история и журнал. OptiCore ничего не отправляет в интернет.")));

        Label aboutText = new Label(tr("OptiCore {0}\nУтилита обслуживания Windows.\nJava {1} · JavaFX {2}", News.versionLabel(), Runtime.version().feature(), System.getProperty("javafx.runtime.version", "?")));
        aboutText.getStyleClass().add("secondary");
        // The same live logo as on the Overview, with the version info under it.
        Panel aboutPanel = new Panel(tr("О программе"), Logo.mark(), aboutText);

        VBox content = new VBox(16,
                new ViewHeader(tr("Настройки"), tr("Внешний вид, права и данные приложения.")),
                uiPanel, rights, data, aboutPanel);
        if (com.winx.core.Os.LINUX) content.getChildren().remove(rights); // the system asks for the password where it is needed
        content.getStyleClass().add("content");
        content.setMaxWidth(760);
        setContent(content);
    }

    /** Texts are read once at the start, so a new language needs one more. */
    private void askRestart(AppContext ctx) {
        if (ctx.taskRunner().current().isPresent()) {
            WinxDialog.info(getScene().getWindow(), tr("Язык"), tr("Язык сменится, когда вы закроете и снова откроете OptiCore."));
            return;
        }
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Язык"), tr("Язык сменится после перезапуска OptiCore. Перезапустить сейчас?"),
                tr("Перезапустить"), false)) return;
        if (Privileges.relaunch()) Platform.exit();
        else WinxDialog.info(getScene().getWindow(), tr("Язык"), tr("Язык сменится, когда вы закроете и снова откроете OptiCore."));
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
