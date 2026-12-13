package com.winx.tools.tweaks;

import com.winx.core.Settings;
import com.winx.tools.tweaks.logic.Boot;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/** «Загрузка Windows»: the logo and the spinning dots of the boot screen. */
final class BootPane extends VBox {

    private final TweaksContext tc;
    private final Checklist<Boot.Item> list = new Checklist<>(tr("ПРИМЕНИТЬ"), this::apply);
    private final Button read = Ui.button(tr("УЗНАТЬ, КАК СЕЙЧАС"), () -> run(Map.of()));
    private final Label status = Ui.status();

    BootPane(TweaksContext tc) {
        this.tc = tc;
        read.setTooltip(new javafx.scene.control.Tooltip(tr("Настройки загрузчика Windows показывает только администратору, поэтому спросит права.")));
        read.managedProperty().bind(read.visibleProperty());
        if (tc.app.admin()) remember(Boot.read(tc.reg));
        getChildren().add(new Panel(tr("Загрузка Windows"), list, read, status));
        refresh();
    }

    private Boolean now(Boot.Item i) {
        Settings.Boot b = tc.app.settings().boot;
        return i == Boot.Item.LOGO ? b.logoOff : b.animationOff;
    }

    /** Without administrator rights the boot store cannot be read, so the last known state is kept. */
    private void remember(Map<Boot.Item, Boolean> states) {
        if (states.isEmpty()) return;
        Settings.Boot b = tc.app.settings().boot;
        if (states.containsKey(Boot.Item.LOGO)) b.logoOff = states.get(Boot.Item.LOGO);
        if (states.containsKey(Boot.Item.ANIMATION)) b.animationOff = states.get(Boot.Item.ANIMATION);
        tc.app.saveSettings();
    }

    /** Shows the switches with their present state, which may be unknown without administrator rights. */
    private void refresh() {
        list.setItems(List.of(Boot.Item.values()), i -> Boolean.TRUE.equals(now(i)), Boot.Item::title, i -> {
            Boolean now = now(i);
            FlowPane tags = new FlowPane(6, 4, Ui.badge(now == null ? tr("СЕЙЧАС: НЕИЗВЕСТНО") : now ? tr("СЕЙЧАС: ВКЛ") : tr("СЕЙЧАС: ВЫКЛ"), null));
            if (!tc.app.admin()) tags.getChildren().add(Ui.badge("ADMIN", tr("Windows спросит права администратора.")));
            tags.getChildren().add(Ui.badge(tr("ПЕРЕЗАГРУЗКА"), tr("Изменение заработает после перезагрузки.")));
            return new VBox(4, tags, Ui.muted(i.about()));
        });
        boolean unknown = false;
        for (Boot.Item i : Boot.Item.values()) unknown |= now(i) == null;
        read.setVisible(unknown);
    }

    private void apply(Map<Boot.Item, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        String what = wanted.entrySet().stream().map(e -> (e.getValue() ? "+ " : "− ") + e.getKey().title()).collect(Collectors.joining("\n"));
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Загрузка Windows"), tr("{0}\n\nМеняется только вид экрана загрузки. Снимите отметку и примените, чтобы вернуть обычный.{1}", what, tc.app.admin() ? "" : tr(" Windows спросит права администратора.")), tr("Применить"), false)) return;
        run(new EnumMap<>(wanted));
    }

    /** Changes the boot options, or only reads them when nothing is wanted. */
    private void run(Map<Boot.Item, Boolean> wanted) {
        list.setBusy(true);
        read.setDisable(true);
        status.setText(wanted.isEmpty() ? tr("Читаю…") : tr("Применяю…"));
        tc.change(this, tr("Загрузка Windows"), (l, t) -> Boot.apply(tc.admin, wanted), (r, err) -> {
            read.setDisable(false);
            list.setBusy(false);
            if (r == null) {
                status.setText(err == null ? "" : "[ ERR ] " + err.getMessage());
                return;
            }
            remember(r.states());
            refresh();
            boolean done = !r.states().isEmpty() && wanted.entrySet().stream().allMatch(e -> e.getValue().equals(r.states().get(e.getKey())));
            if (r.declined()) status.setText(tr("[ -- ] Права администратора не даны — ничего не изменено."));
            else if (!done) status.setText(wanted.isEmpty() ? tr("[ ERR ] Windows не показала настройки загрузчика.") : tr("[ ERR ] Windows не изменила настройки загрузчика."));
            else if (wanted.isEmpty()) status.setText("");
            else {
                status.setText(tr("[ OK ] Готово. Увидите при следующей перезагрузке."));
                tc.log(tr("Загрузка Windows: {0}", wanted.entrySet().stream().map(e -> (e.getValue() ? "+" : "−") + e.getKey().title()).collect(Collectors.joining(", "))));
            }
        });
    }
}
