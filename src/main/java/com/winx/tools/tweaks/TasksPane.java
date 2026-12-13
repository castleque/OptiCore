package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Tasks;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/** «Сбор данных Microsoft»: scheduled tasks that only collect usage data, on and off. */
final class TasksPane extends VBox {

    private final TweaksContext tc;
    private final Label note = Ui.muted(tr("Читаю планировщик заданий…"));
    private final Checklist<Tasks.Task> telemetry;
    private List<Tasks.Task> rest = List.of();
    private final Label status = Ui.status();
    private final Button restore = Ui.button(tr("ВЕРНУТЬ ЗАДАЧИ КАК БЫЛО"), this::restore);

    TasksPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        telemetry = new Checklist<>(tr("ПРИМЕНИТЬ"), this::apply);
        restore.managedProperty().bind(restore.visibleProperty());
        restore.setVisible(false);
        getChildren().add(new Panel(tr("Сбор данных Microsoft"), note, telemetry,
                Ui.muted(tr("Эти задачи только собирают и отправляют статистику. Windows работает без них так же.")), restore, status));
        reload();
    }

    void reload() {
        tc.load(() -> Tasks.shown(Tasks.list()), this::show);
    }

    /** Shows the known tasks that collect data; the rest are kept for the full list. */
    private void show(List<Tasks.Task> shown) {
        if (shown == null) {
            note.setText(tr("Не удалось прочитать планировщик заданий."));
            return;
        }
        List<Tasks.Task> ms = shown.stream().filter(t -> t.known() != null).toList();
        rest = shown.stream().filter(t -> t.known() == null).toList();
        note.setText(ms.isEmpty() ? tr("Задач сбора данных не найдено.") : tr("Отметка — задача включена. Включено: {0} из {1}.", ms.stream().filter(Tasks.Task::enabled).count(), ms.size()));
        telemetry.setItems(ms, Tasks.Task::enabled, t -> t.known().title(), t -> new VBox(2, Ui.muted(t.known().about()), Ui.muted(t.full())));
        restore.setVisible(!originals().isEmpty());
    }

    private Map<Tasks.Task, Boolean> originals() {
        Map<Tasks.Task, Boolean> m = new java.util.LinkedHashMap<>(telemetry.originals(t -> tc.undo.original(t.undoKey())));
        // other programs' tasks were offered before 7.8
        rest.forEach(t -> {
            String was = tc.undo.original(t.undoKey());
            if (was != null) m.put(t, Boolean.parseBoolean(was));
        });
        return m;
    }

    private void restore() {
        apply(originals());
    }

    /** "\GoogleUser\GoogleUpdater\GoogleUpdaterTaskUser…{…}" → "GoogleUpdaterTaskUser…". */
    static String shortName(Tasks.Task t) {
        return t.name().replaceAll("[_-]?\\{[0-9A-Fa-f-]{36}\\}$", "");
    }

    /** Switches the tasks on or off and checks the result afterwards. */
    private void apply(Map<Tasks.Task, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Сбор данных Microsoft"), tr("{0}\n\nWindows спросит права администратора.", wanted.entrySet().stream()
                .map(e -> (e.getValue() ? tr("+ включить: ") : tr("− выключить: ")) + (e.getKey().known() != null ? e.getKey().known().title() : shortName(e.getKey())))
                .collect(Collectors.joining("\n"))), tr("Применить"), false)) return;
        telemetry.setBusy(true);
        tc.change(this, tr("Сбор данных Microsoft"), (l, t) -> Tasks.set(tc.undo, tc.admin, Tasks::list, wanted), (r, err) -> {
            telemetry.setBusy(false);
            if (r == null) status.setText(tr("[ ERR ] Не удалось изменить задачи."));
            else if (r.declined()) status.setText(tr("[ -- ] Права администратора не даны — ничего не изменено."));
            else status.setText(r.failed().isEmpty() ? tr("[ OK ] Готово, проверено: {0}.", wanted.size())
                    : tr("[ ERR ] Windows не изменила: {0}.", r.failed().stream().map(TasksPane::shortName).collect(Collectors.joining(", "))));
            if (r != null && r.failed().size() < wanted.size()) tc.log(tr("Сбор данных Microsoft: {0}", wanted.entrySet().stream()
                    .filter(e -> !r.failed().contains(e.getKey()))
                    .map(e -> (e.getValue() ? "+" : "−") + shortName(e.getKey())).collect(Collectors.joining(", "))));
            reload();
        });
    }
}
