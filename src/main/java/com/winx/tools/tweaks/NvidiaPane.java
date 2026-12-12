package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Nvidia;
import com.winx.ui.components.Panel;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.List;

/** «Панель NVIDIA»: the driver, NVIDIA's own programs, and which card each program runs on. */
final class NvidiaPane extends VBox {

    private final TweaksContext tc;
    private final VBox driverBox = new VBox(6, Ui.muted("Ищу видеокарту NVIDIA…"));
    private final GridPane prefs = new GridPane();
    private final Label prefsNote = Ui.muted("");
    private boolean present;

    NvidiaPane(TweaksContext tc, Runnable onFound) {
        super(10);
        this.tc = tc;
        prefs.setHgap(12);
        prefs.setVgap(6);
        getChildren().add(new Panel("Видеокарта NVIDIA", driverBox));
        tc.load(Nvidia::cards, cards -> {
            present = cards != null && !cards.isEmpty();
            showDriver(cards);
            if (present) {
                getChildren().add(new Panel("Какая видеокарта для какой программы", prefsNote, prefs,
                        Ui.button("ДОБАВИТЬ ПРОГРАММУ…", this::addProgram)));
                showPrefs();
                onFound.run();
            }
        });
    }

    boolean present() {
        return present;
    }

    private void showDriver(List<Nvidia.Card> cards) {
        driverBox.getChildren().clear();
        if (cards == null || cards.isEmpty()) {
            driverBox.getChildren().add(Ui.secondary("Видеокарта NVIDIA не найдена — этот раздел для компьютеров с ней."));
            return;
        }
        for (Nvidia.Card c : cards) driverBox.getChildren().add(Ui.secondary(c.name() + "  ·  драйвер " + c.driver()));
        HBox buttons = new HBox(10);
        buttons.setAlignment(Pos.CENTER_LEFT);
        File cpl = Nvidia.controlPanel();
        buttons.getChildren().add(Ui.button("ПАНЕЛЬ УПРАВЛЕНИЯ NVIDIA", () -> {
            if (cpl != null) Ui.open(cpl.getPath(), null);
            else Ui.open("explorer.exe", Nvidia.CONTROL_PANEL_APP);
        }));
        File app = Nvidia.nvidiaApp();
        if (app != null) buttons.getChildren().add(Ui.button("NVIDIA APP", () -> Ui.open(app.getPath(), null)));
        driverBox.getChildren().addAll(buttons, Ui.muted("Режим управления электропитанием, «Низкая задержка», вертикальная синхронизация "
                + "и другие настройки самой панели NVIDIA хранятся в её закрытой базе — программы со стороны менять их не могут. "
                + "Их меняют в «Панели управления NVIDIA» → «Управление параметрами 3D». Свежий драйвер — в NVIDIA App."));
    }

    private void showPrefs() {
        prefs.getChildren().clear();
        List<Nvidia.AppPref> list = Nvidia.prefs(tc.reg);
        prefsNote.setText(list.isEmpty()
                ? "Пока ни для одной программы видеокарта не выбрана вручную — Windows решает сама. В ноутбуке игра может "
                + "запуститься на встроенной видеокарте и тормозить: добавьте её exe и выберите «Высокая производительность»."
                : "Это та же настройка, что в Параметры → Система → Дисплей → Графика. Изменения — при следующем запуске программы.");
        int y = 0;
        for (Nvidia.AppPref p : list) {
            File f = new File(p.exe());
            Label name = new Label(f.getName());
            name.getStyleClass().add("secondary");
            name.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            name.setTooltip(new javafx.scene.control.Tooltip(p.exe()));
            Label path = Ui.muted(f.getParent() == null ? "" : f.getParent());
            GridPane.setHgrow(path, Priority.ALWAYS);
            ComboBox<Nvidia.Pref> box = new ComboBox<>(FXCollections.observableArrayList(Nvidia.Pref.values()));
            box.setConverter(new javafx.util.StringConverter<>() {
                @Override public String toString(Nvidia.Pref x) { return x == null ? "" : x.label; }
                @Override public Nvidia.Pref fromString(String s) { return null; }
            });
            box.setValue(p.pref());
            box.setMinWidth(330);
            box.valueProperty().addListener((o, a, b) -> {
                if (b != null) {
                    Nvidia.setPref(tc.reg, p.exe(), b);
                    tc.log("Видеокарта для " + f.getName() + ": " + b.label);
                }
            });
            prefs.addRow(y++, name, path, box, Ui.button("УБРАТЬ", () -> {
                Nvidia.removePref(tc.reg, p.exe());
                tc.log("Видеокарта для " + f.getName() + ": снова решает Windows");
                showPrefs();
            }));
        }
    }

    private void addProgram() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Программа или игра (.exe)");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Программы", "*.exe"));
        File f = fc.showOpenDialog(getScene().getWindow());
        if (f == null) return;
        Nvidia.setPref(tc.reg, f.getAbsolutePath(), Nvidia.Pref.HIGH);
        tc.log("Видеокарта для " + f.getName() + ": " + Nvidia.Pref.HIGH.label);
        showPrefs();
    }
}
