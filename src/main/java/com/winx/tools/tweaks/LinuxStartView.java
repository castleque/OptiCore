package com.winx.tools.tweaks;

import com.winx.core.Os;
import com.winx.tools.tweaks.logic.BootTime;
import com.winx.tools.tweaks.logic.LinuxAutostart;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/** «Запуск» on Linux: programs that start after signing in, and what the start of the system was spent on. */
final class LinuxStartView extends ScrollPane {

    private final TweaksContext tc;
    private final LinuxAutostart autostart;

    private final Label note = Ui.muted("");
    private final Checklist<LinuxAutostart.Entry> list;
    private final Button restore;
    private final Label status = Ui.status();
    private final Label system = Ui.muted("");
    private final VBox boot = new VBox(8);

    LinuxStartView(TweaksContext tc, LinuxAutostart autostart) {
        this.tc = tc;
        this.autostart = autostart;
        list = new Checklist<>(tr("ПРИМЕНИТЬ"), this::apply);
        list.managedProperty().bind(list.visibleProperty());
        restore = Ui.restoreButton(list, e -> tc.undo.original(e.undoKey()), this::apply);
        system.managedProperty().bind(system.textProperty().isNotEmpty());
        boot.getChildren().setAll(Ui.muted(tr("Спрашиваю у системы…")));

        Panel programs = new Panel(tr("Автозапуск программ"), note, list, restore, status, system);
        programs.setSpacing(10);
        VBox body = new VBox(14, programs, new Panel(tr("Сколько длилось включение"), boot));
        body.setPadding(new Insets(0, 8, 16, 0));
        setContent(body);
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        VBox.setVgrow(this, Priority.ALWAYS);

        reload();
        tc.load(() -> BootTime.read(cmd -> Os.output(20, cmd)), this::showBoot);
    }

    private void reload() {
        LinuxAutostart.Found found = autostart.list();
        List<LinuxAutostart.Entry> entries = found.entries();
        long on = entries.stream().filter(LinuxAutostart.Entry::enabled).count();
        note.setText(entries.isEmpty() ? tr("Лишних программ в автозапуске нет.")
                : tr("Запускается после входа: {0} из {1}. Отметка — программа открывается сама. Снимите её, и программа останется на компьютере, просто перестанет открываться сама.", on, entries.size()));
        list.setItems(entries, LinuxAutostart.Entry::enabled, LinuxAutostart.Entry::name, e -> {
            VBox box = new VBox(4);
            if (!e.about().isEmpty() && !e.about().equals(e.name())) box.getChildren().add(Ui.secondary(e.about()));
            box.getChildren().add(Ui.muted(e.command()));
            return box;
        });
        list.setVisible(!entries.isEmpty());
        restore.setVisible(!list.originals(e -> tc.undo.original(e.undoKey())).isEmpty());
        system.setText(found.system().isEmpty() ? "" : tr("Части рабочего стола, без которых он может сломаться. Здесь их нельзя выключить: {0}.", String.join(", ", found.system())));
    }

    private void apply(Map<LinuxAutostart.Entry, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Автозапуск"), wanted.entrySet().stream()
                .map(e -> (e.getValue() ? tr("+ запускать: ") : tr("− не запускать: ")) + e.getKey().name()).collect(Collectors.joining("\n")),
                tr("Применить"), false)) return;
        list.setBusy(true);
        tc.change(this, tr("Автозапуск"), (l, t) -> autostart.set(tc.undo, wanted), (failed, err) -> {
            list.setBusy(false);
            if (failed == null) {
                status.setText("[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
            } else {
                status.setText(failed.isEmpty() ? tr("[ OK ] Готово. Изменения — при следующем входе в систему.")
                        : tr("[ ERR ] Не изменено: {0}", failed.stream().map(LinuxAutostart.Entry::name).collect(Collectors.joining(", "))));
                if (failed.size() < wanted.size()) tc.log(tr("Автозапуск: {0}", wanted.entrySet().stream().filter(e -> !failed.contains(e.getKey()))
                        .map(e -> (e.getValue() ? "+" : "−") + e.getKey().name()).collect(Collectors.joining(", "))));
            }
            reload();
        });
    }

    /** @param b null when systemd did not answer */
    void showBoot(BootTime b) {
        boot.getChildren().clear();
        if (b == null) {
            boot.getChildren().add(Ui.muted(tr("Эта система не считает время включения или ещё не закончила запускаться.")));
            return;
        }
        Label total = new Label(tr("Последнее включение: {0}", seconds(b.totalMs())));
        total.getStyleClass().add("summary-total");
        boot.getChildren().add(total);
        b.parts().forEach((title, ms) -> boot.getChildren().add(row(ms, Ui.secondary(title))));
        if (b.services().isEmpty()) return;
        Label caption = new Label(tr("Самые медленные службы"));
        caption.getStyleClass().add("panel-title");
        VBox.setMargin(caption, new Insets(12, 0, 0, 0));
        boot.getChildren().addAll(caption, Ui.muted(tr("Службы запускаются одновременно, поэтому их время не складывается. Важнее всего те, что с меткой «ДЕРЖИТ»: остальные их ждали. Здесь только просмотр, ничего не меняется.")));
        for (BootTime.Service s : b.services()) {
            HBox head = new HBox(8, new Label(s.name().replaceFirst("\\.service$", "")));
            head.setAlignment(Pos.CENTER_LEFT);
            if (s.holds()) head.getChildren().add(Ui.badge(tr("ДЕРЖИТ"), tr("Остальные службы ждали, пока она запустится.")));
            VBox text = new VBox(2, head);
            if (!s.about().isEmpty()) text.getChildren().add(Ui.muted(s.about()));
            boot.getChildren().add(row(s.ms(), text));
        }
    }

    private static HBox row(long ms, Node what) {
        Label time = new Label(seconds(ms));
        time.getStyleClass().add("bright");
        time.setMinWidth(90);
        HBox.setHgrow(what, Priority.ALWAYS);
        HBox row = new HBox(10, time, what);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    /** 12.3 s, or 1 min 5 s. */
    static String seconds(long ms) {
        if (ms >= 60_000) return tr("{0} мин {1} с", ms / 60_000, ms % 60_000 / 1000);
        return tr("{0} с", String.format(Locale.ROOT, "%.1f", ms / 1000.0).replace('.', com.winx.core.L.decimalPoint()));
    }
}
