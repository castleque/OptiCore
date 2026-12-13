package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Debloat;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.winx.core.L.tr;

/** «Выпиливание»: preinstalled apps to remove, one by one, each returnable from the Store. */
final class DebloatPane extends VBox {

    private final TweaksContext tc;
    private final Label note = Ui.muted(tr("Ищу установленные приложения…"));
    private final Checklist<Debloat.App> list;
    private final Label status = Ui.status();
    private final VBox oneDrive = new VBox(6);
    private final VBox removedBox = new VBox(6);

    DebloatPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        // ticked = stays installed; unticking and applying removes
        list = new Checklist<>(tr("УДАЛИТЬ СНЯТЫЕ"), this::remove);
        HBox picks = new HBox(10, Ui.button(tr("СНЯТЬ РЕКОМЕНДУЕМЫЕ"), () -> list.untick(Debloat.App::recommended)));
        picks.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(new Panel(tr("Предустановленные приложения"), note, picks, list, status,
                Ui.muted(tr("Отметка — приложение остаётся. Снимите отметку с ненужных и нажмите «Удалить снятые». Удаляется только для вашей учётной записи; почти все можно вернуть из Microsoft Store."))),
                removedBox, new Panel("OneDrive", oneDrive));
        reload();
    }

    void reload() {
        tc.load(Debloat::installed, this::show);
    }

    /** Shows only the known extra programs that are really installed. */
    private void show(Set<String> installed) {
        if (installed == null) {
            note.setText(tr("Не удалось получить список приложений."));
            return;
        }
        List<Debloat.App> present = Debloat.present(installed);
        note.setText(present.isEmpty() ? tr("Ничего из списка не установлено — выпиливать нечего.")
                : tr("Найдено {0} из {1} известных лишних приложений.", present.size(), Debloat.KNOWN.size()));
        list.setItems(present, a -> true, Debloat.App::title, a -> {
            HBox tags = new HBox(6);
            if (a.recommended()) tags.getChildren().add(Ui.badge(tr("МОЖНО УДАЛИТЬ"), tr("Большинству не нужно.")));
            else tags.getChildren().add(Ui.badge(tr("НА ВАШ ВЫБОР"), tr("Кому-то нужно — решайте сами.")));
            return new VBox(4, tags, Ui.muted(a.about()));
        });
        showRemoved(Debloat.removed(tc.undo, installed));
        showOneDrive();
    }

    /** The removed programs, each with a link to the Microsoft Store to get it back. */
    private void showRemoved(List<Debloat.App> apps) {
        removedBox.getChildren().clear();
        if (apps.isEmpty()) return;
        VBox rows = new VBox(6);
        for (Debloat.App a : apps) {
            HBox row = new HBox(12, Ui.secondary(a.title()), Ui.button(tr("НАЙТИ В STORE"), () -> Ui.open("ms-windows-store://search/?query="
                    + java.net.URLEncoder.encode(a.title(), java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"), null)));
            row.setAlignment(Pos.CENTER_LEFT);
            rows.getChildren().add(row);
        }
        removedBox.getChildren().add(new Panel(tr("Удалено через OptiCore"), rows,
                Ui.muted(tr("Чтобы вернуть приложение, установите его из Microsoft Store."))));
    }

    /** Removes the programs whose mark was taken off. OptiCore cannot return them, so it asks first. */
    private void remove(Map<Debloat.App, Boolean> wanted) {
        List<Debloat.App> gone = wanted.entrySet().stream().filter(e -> !e.getValue()).map(Map.Entry::getKey).toList();
        if (gone.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Удалить приложения"),
                tr("Будут удалены:\n{0}\n\nАвтоматически OptiCore их не вернёт — только вручную из Microsoft Store.", gone.stream().map(a -> "− " + a.title()).collect(Collectors.joining("\n"))), tr("Удалить"), true)) return;
        list.setBusy(true);
        status.setText(tr("Удаляю…"));
        tc.change(this, tr("Выпиливание"), (l, t) -> Debloat.remove(gone), (left, err) -> {
            list.setBusy(false);
            if (left == null) {
                status.setText("[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
            } else {
                gone.stream().filter(a -> !left.contains(a)).forEach(a -> tc.undo.before("app:" + a.pkg(), "removed"));
                int done = gone.size() - left.size();
                status.setText(tr("{0} Удалено: {1}{2}", left.isEmpty() ? "[ OK ]" : "[ !! ]", done, left.isEmpty() ? "." : tr(". Не удалось: {0} — Windows их защищает.", left.stream().map(Debloat.App::title).collect(Collectors.joining(", ")))));
                if (done > 0) tc.log(tr("Удалены приложения: {0}", gone.stream().filter(a -> !left.contains(a))
                        .map(Debloat.App::title).collect(Collectors.joining(", "))));
            }
            reload();
        });
    }

    /** OneDrive is not a Store app, so it has its own button. Files in its folder stay on the disk. */
    private void showOneDrive() {
        oneDrive.getChildren().clear();
        File exe = Debloat.oneDrive();
        String uninstall = Debloat.oneDriveUninstall(tc.reg);
        if (exe == null && uninstall == null) {
            oneDrive.getChildren().add(Ui.secondary(tr("OneDrive не установлен.")));
            return;
        }
        oneDrive.getChildren().addAll(Ui.secondary(tr("OneDrive установлен.")),
                Ui.muted(tr("Файлы, которые уже лежат в папке OneDrive на компьютере, останутся, но перестанут синхронизироваться с облаком. Файлы «только в облаке» (значок облака) на компьютере не появятся — сначала скачайте нужные.")));
        if (uninstall != null) {
            oneDrive.getChildren().add(Ui.button(tr("УДАЛИТЬ ONEDRIVE"), () -> {
                if (!WinxDialog.confirm(getScene().getWindow(), tr("Удалить OneDrive"),
                        tr("OneDrive будет удалён его собственным установщиком. Файлы «только в облаке» останутся в облаке — скачайте нужные до удаления. Вернуть OneDrive можно с сайта Microsoft."), tr("Удалить"), true)) return;
                tc.change(this, "OneDrive", (l, t) -> com.winx.tools.tweaks.logic.Shell.run(
                        List.of("cmd.exe", "/c", uninstall), 300), (r, err) -> {
                    status.setText(Debloat.oneDrive() == null ? tr("[ OK ] OneDrive удалён.") : tr("[ ERR ] OneDrive не удалился."));
                    if (Debloat.oneDrive() == null) tc.log(tr("Удалён OneDrive"));
                    showOneDrive();
                });
            }));
        }
    }
}
