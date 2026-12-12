package com.winx.tools.tweaks;

import com.winx.core.DeviceType;
import com.winx.core.Format;
import com.winx.tools.tweaks.logic.Battery;
import com.winx.tools.tweaks.logic.Power;
import com.winx.tools.tweaks.logic.PowerControl;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/** «Электропитание»: plans, the Windows 11 power mode, hibernation and USB sleep. */
final class PowerPane extends VBox {

    private record State(List<Power.Scheme> schemes, Power.Mode mode, boolean hiber, long hiberBytes, boolean[] usb,
                         Map<Power.Timeout, long[]> timeouts, Battery battery) {}

    private final TweaksContext tc;
    private final PowerControl power;
    private final Button restore = Ui.button("ВЕРНУТЬ ПИТАНИЕ КАК БЫЛО", this::restore);
    private final GridPane plans = new GridPane();
    private final VBox planBox = new VBox(8, Ui.muted("Читаю схемы питания…"), plans);
    private final HBox modeRow = new HBox(8);
    private final VBox modeBox = new VBox(8);
    private final VBox extra = new VBox(10);
    private final TimeoutsBox times;
    private final VBox batteryBox = new VBox(6);
    private final Panel timesPanel;
    private final Panel batteryPanel = new Panel("Батарея", batteryBox);
    private final Label status = Ui.status();
    private final boolean laptop = DeviceType.detectFast().portable();

    PowerPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        this.power = new PowerControl(PowerControl.windows(tc.reg, tc.admin), tc.undo);
        restore.managedProperty().bind(restore.visibleProperty());
        restore.setVisible(power.canRestore());
        plans.setHgap(12);
        plans.setVgap(6);
        modeRow.setAlignment(Pos.CENTER_LEFT);
        modeBox.getChildren().addAll(modeRow, Ui.muted("То же, что «Режим питания» в Параметры → Система → Питание. "
                + "В режиме экономии процессор заметно медленнее."));
        modeBox.managedProperty().bind(modeBox.visibleProperty());
        times = new TimeoutsBox(laptop, this::setTimes);
        timesPanel = new Panel("Экран и сон", times);
        for (Panel p : List.of(timesPanel, batteryPanel)) {
            p.managedProperty().bind(p.visibleProperty());
            p.setVisible(false);
        }
        getChildren().addAll(new Panel("Схема питания", planBox), new Panel("Режим питания Windows", modeBox), timesPanel, batteryPanel,
                new Panel("Гибернация и USB", extra), restore, status);
        reload();
    }

    void reload() {
        tc.load(() -> {
            Map<Power.Timeout, long[]> t = new EnumMap<>(Power.Timeout.class);
            for (Power.Timeout x : Power.Timeout.values()) {
                long[] v = Power.timeout("SCHEME_CURRENT", x);
                if (v != null) t.put(x, v);
            }
            return new State(Power.schemes(), Power.mode(), Power.hibernation(tc.reg), Power.hiberfileBytes(),
                    Power.usbSuspend("SCHEME_CURRENT"), t, laptop ? Battery.read() : null);
        }, this::show);
    }

    private void show(State s) {
        if (s == null) return;
        showPlans(s.schemes());
        showMode(s.mode());
        timesPanel.setVisible(!s.timeouts().isEmpty());
        times.show(s.timeouts());
        showBattery(s.battery());
        showExtra(s.hiber(), s.hiberBytes(), s.usb());
        restore.setVisible(power.canRestore());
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
                change("Схема питания: " + sc.name(), () -> power.activate(sc.guid()));
            }));
        }
        if (!schemes.isEmpty() && !Power.hasUltimate(schemes)) {
            plans.add(Ui.button("ДОБАВИТЬ «МАКСИМАЛЬНУЮ ПРОИЗВОДИТЕЛЬНОСТЬ»", () -> {
                change("Добавлена схема «Максимальная производительность»", power::addUltimate);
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
                change("Режим питания: " + m.label, () -> power.setMode(m));
            });
            modeRow.getChildren().add(b);
        }
    }

    private void setTimes(Map<Power.Timeout, long[]> want) {
        change("Экран и сон — " + TimeoutsBox.describe(want, laptop), () -> {
            boolean ok = true;
            for (Map.Entry<Power.Timeout, long[]> e : want.entrySet()) ok &= power.setTimeout(e.getKey(), e.getValue()[0], e.getValue()[1]);
            return ok;
        });
    }

    private void showBattery(Battery b) {
        batteryPanel.setVisible(b != null);
        batteryBox.getChildren().clear();
        if (b == null) return;
        Label main = new Label("Осталось " + b.percent() + "% ёмкости" + (b.capacity().isEmpty() ? "" : ": " + b.capacity())
                + (b.cycles() > 0 ? " · циклов заряда: " + b.cycles() : ""));
        main.getStyleClass().add("summary-total");
        main.setWrapText(true);
        batteryBox.getChildren().addAll(main, Ui.muted(b.worn()
                ? "Батарея заметно износилась, ноутбук работает от неё меньше, чем новый. Время работы вернёт только замена батареи."
                : "Батареи теряют ёмкость со временем, это нормально. О замене стоит думать, когда остаётся меньше " + Battery.WORN_PCT + "%."));
    }

    private void showExtra(boolean on, long bytes, boolean[] usb) {
        extra.getChildren().clear();
        HBox h = new HBox(12, Ui.secondary("Гибернация: " + Ui.onOff(on) + (on && bytes > 0 ? " — файл hiberfil.sys занимает " + Format.bytes(bytes) : "")),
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
        tc.change(this, "Гибернация", (l, t) -> power.setHibernation(on), (code, err) -> {
            boolean ok = code != null && code == 0;
            status.setText(ok ? "[ OK ] Гибернация: " + Ui.onOff(on) + "."
                    : code != null && code == TweakEngine.DECLINED ? "[ -- ] Права администратора не даны — ничего не изменено."
                    : "[ ERR ] Windows не поменяла гибернацию.");
            if (ok) tc.log("Гибернация: " + Ui.onOff(on));
            reload();
        });
    }

    private void usb(boolean allowed) {
        change("Отключение USB-портов: " + Ui.onOff(allowed), () -> power.setUsb(allowed));
    }

    /** Runs one change off the UI thread; {@code what} goes to the status line and the log only when it worked. */
    private void change(String what, Callable<Boolean> job) {
        tc.change(this, "Электропитание", (l, t) -> job.call(), (ok, err) -> {
            boolean done = Boolean.TRUE.equals(ok);
            status.setText(done ? "[ OK ] " + what + "." : "[ ERR ] Windows не приняла изменение: " + what + ".");
            if (done) tc.log(what);
            reload();
        });
    }

    private void restore() {
        if (!WinxDialog.confirm(getScene().getWindow(), "Вернуть питание как было",
                "Схема и режим питания, экран и сон, USB и гибернация станут такими, какими были до изменений в OptiCore. "
                        + "Для гибернации Windows может спросить права администратора.", "Вернуть", false)) return;
        tc.change(this, "Электропитание", (l, t) -> power.restore(), (failed, err) -> {
            boolean ok = failed != null && failed.isEmpty();
            status.setText(ok ? "[ OK ] Питание настроено как до OptiCore."
                    : "[ ERR ] Не удалось вернуть: " + (failed == null ? "ошибка" : String.join(", ", failed)) + ".");
            if (ok) tc.log("Питание возвращено как было");
            reload();
        });
    }
}
