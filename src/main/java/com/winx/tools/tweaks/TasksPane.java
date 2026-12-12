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

/** «Задачи»: Microsoft's data-collection tasks and other programs' tasks, on and off. */
final class TasksPane extends VBox {

    private final TweaksContext tc;
    private final Label note = Ui.muted("Читаю планировщик заданий…");
    private final Checklist<Tasks.Task> telemetry;
    private final Checklist<Tasks.Task> others;
    private final Label status = Ui.status();
    private final Button restore = Ui.button("ВЕРНУТЬ ЗАДАЧИ КАК БЫЛО", this::restore);

    TasksPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        telemetry = new Checklist<>("ПРИМЕНИТЬ", this::apply);
        others = new Checklist<>("ПРИМЕНИТЬ", this::apply);
        restore.managedProperty().bind(restore.visibleProperty());
        restore.setVisible(false);
        getChildren().addAll(new Panel("Сбор данных Microsoft", note, telemetry,
                        Ui.muted("Эти задачи только собирают и отправляют статистику. Windows работает без них так же.")),
                new Panel("Задачи других программ", others, Ui.muted("Обычно это проверка обновлений. Выключенная задача не удаляется; "
                        + "программа может включить её снова при обновлении.")),
                restore, status, Ui.button("ОТКРЫТЬ ПЛАНИРОВЩИК ЗАДАНИЙ", () -> Ui.open("taskschd.msc", null)));
        reload();
    }

    void reload() {
        tc.load(() -> Tasks.shown(Tasks.list()), this::show);
    }

    private void show(List<Tasks.Task> shown) {
        if (shown == null) {
            note.setText("Не удалось прочитать планировщик заданий.");
            return;
        }
        List<Tasks.Task> ms = shown.stream().filter(t -> t.known() != null).toList();
        List<Tasks.Task> rest = shown.stream().filter(t -> t.known() == null).toList();
        note.setText(ms.isEmpty() ? "Задач сбора данных не найдено." : "Отметка — задача включена. Включено: "
                + ms.stream().filter(Tasks.Task::enabled).count() + " из " + ms.size() + ".");
        telemetry.setItems(ms, Tasks.Task::enabled, t -> t.known().title(), t -> new VBox(2, Ui.muted(t.known().about()), Ui.muted(t.full())));
        others.setItems(rest, Tasks.Task::enabled, TasksPane::shortName, t -> Ui.muted(t.full()
                + (t.author().isBlank() ? "" : "  ·  " + t.author())));
        restore.setVisible(!originals().isEmpty());
    }

    private Map<Tasks.Task, Boolean> originals() {
        Map<Tasks.Task, Boolean> m = new java.util.LinkedHashMap<>(telemetry.originals(t -> tc.undo.original(t.undoKey())));
        m.putAll(others.originals(t -> tc.undo.original(t.undoKey())));
        return m;
    }

    private void restore() {
        apply(originals());
    }

    /** "\GoogleUser\GoogleUpdater\GoogleUpdaterTaskUser…{…}" → "GoogleUpdaterTaskUser…". */
    static String shortName(Tasks.Task t) {
        return t.name().replaceAll("[_-]?\\{[0-9A-Fa-f-]{36}\\}$", "");
    }

    private void apply(Map<Tasks.Task, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), "Задачи", wanted.entrySet().stream()
                .map(e -> (e.getValue() ? "+ включить: " : "− выключить: ") + (e.getKey().known() != null ? e.getKey().known().title() : shortName(e.getKey())))
                .collect(Collectors.joining("\n")) + "\n\nWindows спросит права администратора.", "Применить", false)) return;
        telemetry.setBusy(true);
        others.setBusy(true);
        tc.change(this, "Задачи", (l, t) -> Tasks.set(tc.undo, tc.admin, Tasks::list, wanted), (r, err) -> {
            telemetry.setBusy(false);
            others.setBusy(false);
            if (r == null) status.setText("[ ERR ] Не удалось изменить задачи.");
            else if (r.declined()) status.setText("[ -- ] Права администратора не даны — ничего не изменено.");
            else status.setText(r.failed().isEmpty() ? "[ OK ] Готово, проверено: " + wanted.size() + "."
                    : "[ ERR ] Windows не изменила: " + r.failed().stream().map(TasksPane::shortName).collect(Collectors.joining(", ")) + ".");
            if (r != null && r.failed().size() < wanted.size()) tc.log("Задачи: " + wanted.entrySet().stream()
                    .filter(e -> !r.failed().contains(e.getKey()))
                    .map(e -> (e.getValue() ? "+" : "−") + shortName(e.getKey())).collect(Collectors.joining(", ")));
            reload();
        });
    }
}
