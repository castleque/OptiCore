package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Section;
import com.winx.tools.tweaks.logic.Tweak;
import com.winx.tools.tweaks.logic.TweakCatalog;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.tools.tweaks.logic.Windows;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** The registry switches of one section: ticks, what each does, and what it takes to show. */
final class TweakListPane extends VBox {

    private final TweaksContext tc;
    private final List<Tweak> tweaks;
    private final Checklist<Tweak> list;
    private final Label status = Ui.status();
    private final HBox after = new HBox(10);
    private final Button revertAll;

    TweakListPane(TweaksContext tc, Section section, String title) {
        super(10);
        this.tc = tc;
        this.tweaks = TweakCatalog.of(section).stream().filter(t -> t.supported(tc.build)).toList();
        list = new Checklist<>("ПРИМЕНИТЬ", this::apply);
        revertAll = Ui.button("ВЕРНУТЬ ВСЁ КАК БЫЛО", this::revertAll);
        revertAll.setTooltip(new javafx.scene.control.Tooltip("Возвращает значения, которые были до того, как OptiCore их поменял."));
        after.setAlignment(Pos.CENTER_LEFT);
        after.managedProperty().bind(after.visibleProperty());
        after.setVisible(false);
        if (!tweaks.isEmpty()) getChildren().add(new Panel(title, list, revertAll, status, after));
        refresh();
    }

    boolean empty() {
        return tweaks.isEmpty();
    }

    void refresh() {
        list.setItems(tweaks, t -> tc.engine.state(t) == Tweak.State.ON, Tweak::title, this::details, Tweak::group);
        revertAll.setVisible(tweaks.stream().anyMatch(tc.engine::canRevert));
        revertAll.setManaged(revertAll.isVisible());
    }

    private Node details(Tweak t) {
        FlowPane tags = new FlowPane(6, 4);
        Tweak.State s = tc.engine.state(t);
        tags.getChildren().add(Ui.badge("СЕЙЧАС: " + switch (s) {
            case ON -> "ВКЛ";
            case OFF -> "ВЫКЛ";
            case PARTIAL -> "ЧАСТИЧНО";
        }, s == Tweak.State.PARTIAL ? "Часть значений уже такая, часть — нет. Отметьте и примените, чтобы довести до конца." : null));
        if (t.admin() && !tc.app.admin()) tags.getChildren().add(Ui.badge("ADMIN", "Windows спросит права администратора."));
        for (Tweak.Effect e : t.effects()) {
            tags.getChildren().add(Ui.badge(switch (e) {
                case REBOOT -> "ПЕРЕЗАГРУЗКА";
                case RELOGIN -> "ПЕРЕЗАХОД";
                case EXPLORER -> "ПРОВОДНИК";
            }, "Изменение заработает " + e.label() + "."));
        }
        if (tc.engine.canRevert(t)) tags.getChildren().add(Ui.badge("ИЗМЕНЕНО OPTICORE", "Прежние значения сохранены: их вернёт кнопка «Вернуть всё как было»."));
        Label about = Ui.muted(t.about());
        String where = t.values().stream().map(v -> v.path()).collect(Collectors.joining("\n"));
        about.setTooltip(new javafx.scene.control.Tooltip(where));
        return new VBox(4, tags, about);
    }

    private void apply(Map<Tweak, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        StringBuilder msg = new StringBuilder();
        wanted.forEach((t, on) -> msg.append(on ? "+ " : "− ").append(t.title())
                .append(on ? "" : tc.engine.canRevert(t) ? " (вернуть как было)" : " (выключить)").append('\n'));
        boolean admin = !tc.app.admin() && wanted.keySet().stream().anyMatch(Tweak::admin);
        if (admin) msg.append("\nЧасть изменений — для всего компьютера: Windows один раз спросит права администратора.");
        msg.append("\nOptiCore запомнит прежние значения, их можно будет вернуть. Перед большими изменениями "
                + "лучше создать точку восстановления (кнопка вверху).");
        if (!WinxDialog.confirm(getScene().getWindow(), "Применить изменения", msg.toString(), "Применить", false)) return;
        list.setBusy(true);
        status.setText("Применяю…");
        tc.change(this, "Оптимизации", (l, token) -> tc.engine.apply(wanted), (r, err) -> {
            list.setBusy(false);
            refresh();
            if (err != null || r == null) {
                status.setText("[ ERR ] " + (err == null ? "не удалось" : err.getMessage()));
                return;
            }
            report(r);
        });
    }

    private void revertAll() {
        List<Tweak> changed = tweaks.stream().filter(tc.engine::canRevert).toList();
        if (changed.isEmpty()) return;
        Map<Tweak, Boolean> m = new java.util.LinkedHashMap<>();
        changed.forEach(t -> m.put(t, false));
        apply(m);
    }

    private void report(TweakEngine.Outcome r) {
        List<String> parts = new ArrayList<>();
        if (!r.done().isEmpty()) parts.add("[ OK ] Готово: " + r.done().size());
        if (!r.failed().isEmpty()) {
            parts.add((r.declined() ? "[ -- ] Без прав администратора не изменено: " : "[ ERR ] Не удалось: ")
                    + r.failed().stream().map(Tweak::title).collect(Collectors.joining(", ")));
        }
        status.setText(String.join(".  ", parts) + ".");
        if (!r.done().isEmpty()) {
            tc.log("Оптимизации: " + r.done().stream().map(t -> (tc.engine.state(t) == Tweak.State.ON ? "+" : "−") + t.title())
                    .collect(Collectors.joining(", ")));
        }
        Set<Tweak.Effect> effects = EnumSet.noneOf(Tweak.Effect.class);
        r.done().forEach(t -> effects.addAll(t.effects()));
        after.getChildren().clear();
        if (effects.contains(Tweak.Effect.EXPLORER)) {
            after.getChildren().add(Ui.button("ПЕРЕЗАПУСТИТЬ ПРОВОДНИК", this::restartExplorer));
        }
        List<String> notes = new ArrayList<>();
        if (effects.contains(Tweak.Effect.RELOGIN)) notes.add("часть изменений заработает после выхода из Windows и входа");
        if (effects.contains(Tweak.Effect.REBOOT)) notes.add("часть — после перезагрузки");
        if (!notes.isEmpty()) after.getChildren().add(Ui.muted(String.join("; ", notes) + "."));
        after.setVisible(!after.getChildren().isEmpty());
    }

    private void restartExplorer() {
        if (!WinxDialog.confirm(getScene().getWindow(), "Перезапустить Проводник",
                "Панель задач и окна Проводника исчезнут на пару секунд и откроются снова. Открытые папки закроются.",
                "Перезапустить", false)) return;
        com.winx.tools.tweaks.logic.Shell.run(List.of("cmd.exe", "/c", Windows.restartExplorerCommand()), 30);
        after.setVisible(false);
    }
}
