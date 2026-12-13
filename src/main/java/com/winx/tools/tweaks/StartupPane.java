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

import static com.winx.core.L.tr;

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
        list = new Checklist<>(tr("ПРИМЕНИТЬ"), this::apply);
        restore = Ui.restoreButton(list, e -> tc.undo.original(e.undoKey()), this::apply);
        getChildren().add(new Panel(tr("Автозапуск программ"), note, list, restore, status));
        reload();
    }

    /** Reads what starts together with Windows. */
    void reload() {
        List<Startup.Entry> entries = Startup.list(tc.reg);
        long on = entries.stream().filter(Startup.Entry::enabled).count();
        note.setText(entries.isEmpty() ? tr("Ничего не запускается вместе с Windows.") : tr("Запускается с Windows: {0} из {1}. Отметка — программа запускается сама. Выключение — как в Диспетчере задач: программа остаётся, просто не стартует вместе с Windows.", on, entries.size()));
        list.setItems(entries, Startup.Entry::enabled, Startup.Entry::name, e -> {
            HBox tags = new HBox(6, Ui.badge(e.where().toUpperCase(java.util.Locale.ROOT), null));
            if (e.admin() && !tc.app.admin()) tags.getChildren().add(Ui.badge("ADMIN", tr("Windows спросит права администратора.")));
            Label cmd = Ui.muted(e.command());
            return new VBox(4, tags, cmd);
        });
        restore.setVisible(!list.originals(e -> tc.undo.original(e.undoKey())).isEmpty());
    }

    /** Switches programs off without deleting them, the same way as the Task Manager. */
    private void apply(Map<Startup.Entry, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Автозапуск"), wanted.entrySet().stream()
                .map(e -> (e.getValue() ? tr("+ запускать: ") : tr("− не запускать: ")) + e.getKey().name()).collect(Collectors.joining("\n")),
                tr("Применить"), false)) return;
        list.setBusy(true);
        tc.change(this, tr("Автозапуск"), (l, t) -> Startup.set(tc.reg, tc.undo, tc.admin, tc.app.admin(), wanted), (failed, err) -> {
            list.setBusy(false);
            if (failed == null) {
                status.setText("[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
            } else {
                status.setText(failed.isEmpty() ? tr("[ OK ] Готово. Изменения — при следующем входе в Windows.")
                        : tr("[ ERR ] Не изменено: {0}", failed.stream().map(Startup.Entry::name).collect(Collectors.joining(", "))));
                if (failed.size() < wanted.size()) tc.log(tr("Автозапуск: {0}", wanted.entrySet().stream().filter(e -> !failed.contains(e.getKey()))
                        .map(e -> (e.getValue() ? "+" : "−") + e.getKey().name()).collect(Collectors.joining(", "))));
            }
            reload();
        });
    }
}
