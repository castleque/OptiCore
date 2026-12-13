package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.PowerControl;
import com.winx.tools.tweaks.logic.Tweak;
import com.winx.tools.tweaks.logic.TweakCatalog;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.winx.core.L.tr;

/**
 * Settings whose sections were removed in 7.8 (power, NVIDIA, devices, sound). Shown only to someone who
 * changed them in an older version, with one button that puts everything back.
 */
final class RetiredPane extends VBox {

    private final TweaksContext tc;
    private final PowerControl power;
    private final Label list = Ui.secondary("");
    private final Label status = Ui.status();

    RetiredPane(TweaksContext tc) {
        this.tc = tc;
        power = new PowerControl(PowerControl.windows(tc.reg, tc.admin), tc.undo);
        list.setWrapText(true);
        getChildren().add(new Panel(tr("Изменено в прежних версиях"),
                Ui.muted(tr("Эти настройки вы меняли в разделах, которых в OptiCore больше нет. Они продолжают действовать.")),
                list, Ui.button(tr("ВЕРНУТЬ КАК БЫЛО"), this::restore), status));
        managedProperty().bind(visibleProperty());
        refresh();
        setVisible(!list.getText().isEmpty());
    }

    private List<Tweak> changed() {
        return TweakCatalog.retired().stream().filter(tc.engine::canRevert).toList();
    }

    private void refresh() {
        List<String> lines = new ArrayList<>(changed().stream().map(t -> "— " + t.title()).toList());
        if (power.canRestore()) lines.add("— " + tr("Питание: схема, режим, экран и сон, USB, гибернация"));
        list.setText(String.join("\n", lines));
    }

    /** Puts back everything that OptiCore has changed, with the values that were there before. */
    private void restore() {
        if (list.getText().isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Вернуть как было"),
                tr("{0}\n\nВернутся значения, которые были до изменений в OptiCore. Windows может спросить права администратора.", list.getText()),
                tr("Вернуть"), false)) return;
        status.setText(tr("Применяю…"));
        Map<Tweak, Boolean> off = new LinkedHashMap<>();
        changed().forEach(t -> off.put(t, false));
        tc.change(this, tr("Вернуть как было"), (l, t) -> {
            List<String> failed = new ArrayList<>();
            if (!off.isEmpty()) {
                TweakEngine.Outcome r = tc.engine.apply(off);
                r.failed().forEach(x -> failed.add(x.title()));
            }
            if (power.canRestore()) failed.addAll(power.restore());
            return failed;
        }, (failed, err) -> {
            refresh();
            if (failed != null && failed.isEmpty()) {
                status.setText(tr("[ OK ] Всё возвращено."));
                tc.log(tr("Возвращены настройки убранных разделов"));
            } else {
                status.setText(tr("[ ERR ] Не удалось вернуть: {0}.", failed == null ? tr("ошибка") : String.join(", ", failed)));
            }
        });
    }
}
