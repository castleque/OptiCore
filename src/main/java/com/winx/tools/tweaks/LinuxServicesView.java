package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.LinuxPower;
import com.winx.tools.tweaks.logic.LinuxServices;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/** «Службы и питание» on Linux: the power mode, and background services that can be switched off and back. */
final class LinuxServicesView extends ScrollPane {

    private final TweaksContext tc;
    private final LinuxServices services;
    private final LinuxPower power;

    private final FlowPane modes = new FlowPane(8, 8);
    private final Label modeAbout = Ui.muted(tr("Спрашиваю у системы…"));
    private final Label powerStatus = Ui.status();

    private final Label note = Ui.muted(tr("Спрашиваю у системы…"));
    private final Checklist<LinuxServices.Entry> list;
    private final Button restore;
    private final Label status = Ui.status();

    LinuxServicesView(TweaksContext tc, LinuxServices services, LinuxPower power) {
        this.tc = tc;
        this.services = services;
        this.power = power;
        list = new Checklist<>(tr("ПРИМЕНИТЬ"), this::apply);
        list.managedProperty().bind(list.visibleProperty());
        list.setVisible(false);
        restore = Ui.restoreButton(list, e -> tc.undo.original(e.undoKey()), this::apply);
        modes.managedProperty().bind(modes.visibleProperty());
        modes.setVisible(false);

        Panel powerPanel = new Panel(tr("Режим питания"), modes, modeAbout, powerStatus);
        powerPanel.setSpacing(10);
        Panel servicesPanel = new Panel(tr("Фоновые службы"), note, list, restore, status);
        servicesPanel.setSpacing(10);
        VBox body = new VBox(14, powerPanel, servicesPanel);
        body.setPadding(new Insets(0, 8, 16, 0));
        setContent(body);
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        VBox.setVgrow(this, Priority.ALWAYS);

        tc.load(power::read, this::showPower);
        tc.load(services::list, this::showServices);
    }

    // ------------------------------------------------------------------ power

    /** @param s null when this system has no power modes */
    void showPower(LinuxPower.State s) {
        modes.getChildren().clear();
        modes.setVisible(s != null);
        if (s == null) {
            modeAbout.setText(tr("В этой системе нет переключателя питания. Он появится, если установить программу power-profiles-daemon."));
            return;
        }
        for (LinuxPower.Mode m : s.modes()) {
            ToggleButton b = new ToggleButton("[ " + m.label.toUpperCase(Locale.ROOT) + " ]");
            b.setMinWidth(Region.USE_PREF_SIZE);
            b.setSelected(m == s.active());
            b.setOnAction(e -> {
                b.setSelected(m == s.active()); // it lights up when the system has really changed
                if (m != s.active()) setPower(m);
            });
            modes.getChildren().add(b);
        }
        modeAbout.setText(s.active().about + (s.modes().contains(LinuxPower.Mode.PERFORMANCE) ? ""
                : " " + tr("Режима «Производительность» у этого компьютера нет.")));
    }

    private void setPower(LinuxPower.Mode m) {
        modes.setDisable(true);
        tc.change(this, tr("Режим питания"), (l, t) -> power.set(m), (now, err) -> {
            modes.setDisable(false);
            if (now == null) {
                powerStatus.setText("[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
                return;
            }
            boolean ok = now.active() == m;
            powerStatus.setText(ok ? tr("[ OK ] Включено: {0}", m.label) : tr("[ ERR ] Система не переключила режим."));
            if (ok) tc.log(tr("Режим питания: {0}", m.label));
            showPower(now);
        });
    }

    // ------------------------------------------------------------------ services

    void showServices(List<LinuxServices.Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            note.setText(tr("Служб, без которых можно обойтись, здесь не нашлось."));
            list.setVisible(false);
            restore.setVisible(false);
            return;
        }
        note.setText(tr("Отметка — служба работает и включается вместе с компьютером. Снимите её у того, чем не пользуетесь. Служба останется на компьютере, и её всегда можно включить снова."));
        list.setItems(entries, LinuxServices.Entry::enabled, LinuxServices.Entry::title, e -> {
            VBox box = new VBox(4);
            if (e.spare()) box.getChildren().add(new javafx.scene.layout.HBox(Ui.badge(tr("ПОХОЖЕ, НЕ НУЖНА"), tr("OptiCore не нашёл на этом компьютере устройства, для которого она работает."))));
            box.getChildren().add(Ui.muted(e.about()));
            return box;
        });
        list.setVisible(true);
        restore.setVisible(!list.originals(e -> tc.undo.original(e.undoKey())).isEmpty());
    }

    private void apply(Map<LinuxServices.Entry, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        String text = wanted.entrySet().stream().map(e -> (e.getValue() ? tr("+ включить: ") : tr("− выключить: ")) + e.getKey().title()).collect(Collectors.joining("\n"));
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Фоновые службы"), text + "\n\n" + tr("Система попросит пароль."), tr("Применить"), false)) return;
        list.setBusy(true);
        status.setText(tr("Меняю…"));
        boolean[] declined = {false};
        tc.change(this, tr("Фоновые службы"), (l, t) -> {
            List<LinuxServices.Entry> failed = services.set(tc.undo, wanted);
            declined[0] = failed == null;
            return failed;
        }, (failed, err) -> {
            list.setBusy(false);
            if (err instanceof java.io.IOException) {
                status.setText(tr("[ ERR ] В системе нет программы pkexec, без неё пароль не спросить."));
            } else if (failed == null) {
                status.setText(declined[0] ? tr("[ -- ] Пароль не введён, ничего не изменено.") : "[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
            } else {
                status.setText(failed.isEmpty() ? tr("[ OK ] Готово. Изменения уже действуют.")
                        : tr("[ ERR ] Не изменено: {0}", failed.stream().map(LinuxServices.Entry::title).collect(Collectors.joining(", "))));
                if (failed.size() < wanted.size()) tc.log(tr("Службы: {0}", wanted.entrySet().stream().filter(e -> !failed.contains(e.getKey()))
                        .map(e -> (e.getValue() ? "+" : "−") + e.getKey().title()).collect(Collectors.joining(", "))));
            }
            tc.load(services::list, this::showServices);
        });
    }
}
