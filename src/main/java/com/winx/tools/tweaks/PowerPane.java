package com.winx.tools.tweaks;

import com.winx.core.DeviceType;
import com.winx.core.Format;
import com.winx.tools.tweaks.logic.Power;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** «Электропитание»: plans, the Windows 11 power mode, hibernation and USB sleep. */
final class PowerPane extends VBox {

    private record State(List<Power.Scheme> schemes, Power.Mode mode, long hiber, boolean[] usb) {}

    private final TweaksContext tc;
    private final GridPane plans = new GridPane();
    private final VBox planBox = new VBox(8, Ui.muted("Читаю схемы питания…"), plans);
    private final HBox modeRow = new HBox(8);
    private final VBox modeBox = new VBox(8);
    private final VBox extra = new VBox(10);
    private final Label status = Ui.status();
    private final boolean laptop = DeviceType.detectFast().portable();

    PowerPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        plans.setHgap(12);
        plans.setVgap(6);
        modeRow.setAlignment(Pos.CENTER_LEFT);
        modeBox.getChildren().addAll(modeRow, Ui.muted("То же, что «Режим питания» в Параметры → Система → Питание. "
                + "В режиме экономии процессор заметно медленнее."));
        modeBox.managedProperty().bind(modeBox.visibleProperty());
        getChildren().addAll(new Panel("Схема питания", planBox), new Panel("Режим питания Windows", modeBox),
                new Panel("Гибернация и USB", extra), status);
        reload();
    }

    void reload() {
        tc.load(() -> new State(Power.schemes(), Power.mode(), Power.hiberfileBytes(), Power.usbSuspend()), this::show);
    }

    private void show(State s) {
        if (s == null) return;
        showPlans(s.schemes());
        showMode(s.mode());
        showExtra(s.hiber(), s.usb());
    }

    private void showPlans(List<Power.Scheme> schemes) {
        plans.getChildren().clear();
        ((Label) planBox.getChildren().get(0)).setText(schemes.isEmpty() ? "Не удалось прочитать схемы питания."
                : "Активная схема отмечена. «Высокая» и «Максимальная производительность» не дают процессору сбавлять частоту — "
                + (laptop ? "на ноутбуке от батареи это заметно сокращает время работы." : "компьютер потребляет больше в простое."));
        int y = 0;
        for (Power.Scheme sc : schemes) {
            Label mark = new Label(sc.active() ? "[ ● ]" : "[   ]");
            mark.getStyleClass().add(sc.active() ? "summary-total" : "muted");
            Label name = Ui.secondary(sc.name());
            GridPane.setHgrow(name, Priority.ALWAYS);
            plans.addRow(y++, mark, name, sc.active() ? Ui.muted("активна") : Ui.button("ВКЛЮЧИТЬ", () -> {
                boolean ok = Power.activate(sc.guid());
                status.setText(ok ? "[ OK ] Включена схема «" + sc.name() + "»." : "[ ERR ] Windows не переключила схему.");
                if (ok) tc.log("Схема питания: " + sc.name());
                reload();
            }));
        }
        if (!schemes.isEmpty() && !Power.hasUltimate(schemes)) {
            plans.add(Ui.button("ДОБАВИТЬ «МАКСИМАЛЬНУЮ ПРОИЗВОДИТЕЛЬНОСТЬ»", () -> {
                String g = Power.addUltimate();
                status.setText(g == null ? "[ ERR ] Windows не добавила схему (на некоторых ноутбуках её нет)."
                        : "[ OK ] Схема добавлена — включите её, если нужна.");
                if (g != null) tc.log("Добавлена схема «Максимальная производительность»");
                reload();
            }), 0, y, 3, 1);
        }
    }

    private void showMode(Power.Mode mode) {
        modeBox.setVisible(mode != null);
        modeRow.getChildren().clear();
        ToggleGroup g = new ToggleGroup();
        for (Power.Mode m : Power.Mode.values()) {
            ToggleButton b = new ToggleButton("[ " + m.label.toUpperCase(java.util.Locale.ROOT) + " ]");
            b.setToggleGroup(g);
            b.setSelected(m == mode);
            b.setOnAction(e -> {
                if (m == mode) {
                    b.setSelected(true);
                    return;
                }
                boolean ok = Power.setMode(m);
                status.setText(ok ? "[ OK ] Режим питания: " + m.label + "." : "[ ERR ] Windows не сменила режим питания.");
                if (ok) tc.log("Режим питания: " + m.label);
                reload();
            });
            modeRow.getChildren().add(b);
        }
    }

    private void showExtra(long hiber, boolean[] usb) {
        extra.getChildren().clear();
        boolean on = hiber >= 0;
        HBox h = new HBox(12, Ui.secondary("Гибернация: " + Ui.onOff(on) + (on ? " — файл hiberfil.sys занимает " + Format.bytes(hiber) : "")),
                Ui.button(on ? "ВЫКЛЮЧИТЬ ГИБЕРНАЦИЮ" : "ВКЛЮЧИТЬ ГИБЕРНАЦИЮ", () -> hibernate(!on)));
        h.setAlignment(Pos.CENTER_LEFT);
        extra.getChildren().addAll(h, Ui.muted("Гибернация сохраняет память на диск, чтобы ноутбук не разрядился во сне. Без неё "
                + "освобождается место на диске C:, но пропадают «Гибернация» и «Быстрый запуск»."));
        if (usb != null) {
            boolean allowed = usb[0] || usb[1];
            HBox u = new HBox(12, Ui.secondary("Временное отключение USB-портов: " + Ui.onOff(allowed)),
                    Ui.button(allowed ? "НЕ ОТКЛЮЧАТЬ USB" : "РАЗРЕШИТЬ ОТКЛЮЧАТЬ", () -> usb(!allowed)));
            u.setAlignment(Pos.CENTER_LEFT);
            extra.getChildren().addAll(u, Ui.muted("Windows усыпляет простаивающие USB-устройства. Если мышь, звуковая карта или "
                    + "Wi-Fi-адаптер на USB иногда «отваливаются» — выключите. Для текущей схемы питания."));
        }
    }

    private void hibernate(boolean on) {
        if (!WinxDialog.confirm(getScene().getWindow(), on ? "Включить гибернацию" : "Выключить гибернацию",
                on ? "Windows снова создаст файл гибернации на диске C:."
                        : "Файл hiberfil.sys будет удалён, место освободится. «Гибернация» и «Быстрый запуск» перестанут работать. "
                        + "Windows спросит права администратора.", on ? "Включить" : "Выключить", false)) return;
        tc.change(this, "Гибернация", (l, t) -> tc.admin.run(List.of(Power.hibernateCommand(on))), (code, err) -> {
            status.setText(code != null && code == TweakEngine.DECLINED ? "[ -- ] Права администратора не даны." : "");
            reload();
            tc.log("Гибернация: " + Ui.onOff(on));
        });
    }

    private void usb(boolean allowed) {
        tc.change(this, "USB", (l, t) -> Power.setUsbSuspend(allowed) || tc.admin.run(Power.usbSuspendCommands(allowed)) == 0,
                (ok, err) -> {
                    status.setText(Boolean.TRUE.equals(ok) ? "[ OK ] Готово." : "[ ERR ] Не удалось поменять настройку.");
                    if (Boolean.TRUE.equals(ok)) tc.log("Отключение USB-портов: " + Ui.onOff(allowed));
                    reload();
                });
    }
}
