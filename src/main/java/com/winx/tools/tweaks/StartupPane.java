package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Startup;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** «Фоновая активность»: programs that start with Windows. */
final class StartupPane extends VBox {

    private final TweaksContext tc;
    private final Label note = Ui.muted("");
    private final Checklist<Startup.Entry> list;
    private final Label status = Ui.status();
    private final Button restore;

    StartupPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        list = new Checklist<>("ПРИМЕНИТЬ", this::apply);
        restore = Ui.restoreButton(list, e -> tc.undo.original(e.undoKey()), this::apply);
        getChildren().add(new Panel("Автозапуск программ", note, list, restore, status));
        reload();
    }

    void reload() {
        List<Startup.Entry> entries = Startup.list(tc.reg);
        long on = entries.stream().filter(Startup.Entry::enabled).count();
        note.setText(entries.isEmpty() ? "Ничего не запускается вместе с Windows." : "Запускается с Windows: " + on + " из " + entries.size()
                + ". Отметка — программа запускается сама. Выключение — как в Диспетчере задач: программа остаётся, просто не стартует "
                + "вместе с Windows.");
        list.setItems(entries, Startup.Entry::enabled, Startup.Entry::name, e -> {
            HBox tags = new HBox(6, Ui.badge(e.where().toUpperCase(java.util.Locale.ROOT), null));
            if (e.admin() && !tc.app.admin()) tags.getChildren().add(Ui.badge("ADMIN", "Windows спросит права администратора."));
            Label cmd = Ui.muted(e.command());
            return new VBox(4, tags, cmd);
        });
        restore.setVisible(!list.originals(e -> tc.undo.original(e.undoKey())).isEmpty());
    }

    private void apply(Map<Startup.Entry, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), "Автозапуск", wanted.entrySet().stream()
                .map(e -> (e.getValue() ? "+ запускать: " : "− не запускать: ") + e.getKey().name()).collect(Collectors.joining("\n")),
                "Применить", false)) return;
        list.setBusy(true);
        tc.change(this, "Автозапуск", (l, t) -> Startup.set(tc.reg, tc.undo, tc.admin, tc.app.admin(), wanted), (failed, err) -> {
            list.setBusy(false);
            if (failed == null) {
                status.setText("[ ERR ] " + (err == null ? "не удалось" : err.getMessage()));
            } else {
                status.setText(failed.isEmpty() ? "[ OK ] Готово. Изменения — при следующем входе в Windows."
                        : "[ ERR ] Не изменено: " + failed.stream().map(Startup.Entry::name).collect(Collectors.joining(", ")));
                if (failed.size() < wanted.size()) tc.log("Автозапуск: " + wanted.entrySet().stream().filter(e -> !failed.contains(e.getKey()))
                        .map(e -> (e.getValue() ? "+" : "−") + e.getKey().name()).collect(Collectors.joining(", ")));
            }
            reload();
        });
    }
}
