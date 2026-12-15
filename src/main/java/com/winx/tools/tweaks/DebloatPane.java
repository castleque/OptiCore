package com.winx.tools.tweaks;

import com.winx.core.Format;
import com.winx.tools.tweaks.logic.Debloat;
import com.winx.tools.tweaks.logic.Edge;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.ui.Desktop;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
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
    private final HBox picks;
    private final Label status = Ui.status();
    private final VBox oneDrive = new VBox(6);
    private final VBox removedBox = new VBox(6);
    private final Label othersNote = Ui.muted(tr("Ищу установленные приложения…"));
    private final VBox others = new VBox(6);
    private final Label othersStatus = Ui.status();
    private final VBox edge = new VBox(6);
    private final Label edgeStatus = Ui.status();

    DebloatPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        // ticked = stays installed; unticking and applying removes
        list = new Checklist<>(tr("УДАЛИТЬ СНЯТЫЕ"), this::remove);
        picks = new HBox(10, Ui.button(tr("СНЯТЬ РЕКОМЕНДУЕМЫЕ"), () -> list.untick(Debloat.App::recommended)));
        picks.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(new Panel(tr("Предустановленные приложения"), note, picks, list, status,
                Ui.muted(tr("Отметка — приложение остаётся. Снимите отметку с ненужных и нажмите «Удалить снятые». Удаляется только для вашей учётной записи; почти все можно вернуть из Microsoft Store."))),
                new Panel(tr("Все установленные приложения"), othersNote, others, othersStatus,
                        Ui.muted(tr("Программы из Microsoft Store и установленные пакетами, по размеру. Системные части Windows, сам Store и то, что нужно играм, сюда не попадают."))),
                removedBox, new Panel("Microsoft Edge", edge, edgeStatus), new Panel("OneDrive", oneDrive));
        reload();
    }

    void reload() {
        tc.load(Debloat::installed, this::show);
        tc.load(Debloat::others, this::showOthers);
        showEdge();
    }

    /** Every removable app that is really installed, each with its own button. */
    private void showOthers(List<Debloat.Installed> apps) {
        others.getChildren().clear();
        if (apps == null) {
            othersNote.setText(tr("Не удалось получить список приложений."));
            return;
        }
        othersNote.setText(apps.isEmpty() ? tr("Других приложений нет.") : tr("Приложений: {0}.", apps.size()));
        for (Debloat.Installed a : apps) {
            Label name = Ui.secondary(a.title());
            name.setMinWidth(0);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            Label size = Ui.muted(Format.bytes(a.bytes()));
            size.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(12, name, spacer, size, Ui.button(tr("УДАЛИТЬ"), () -> removeOne(a)));
            row.setAlignment(Pos.CENTER_LEFT);
            others.getChildren().add(row);
        }
    }

    private void removeOne(Debloat.Installed a) {
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Удалить приложение"),
                tr("«{0}» будет удалено для вашей учётной записи. Вернуть его можно из Microsoft Store или с сайта программы.", a.title()), tr("Удалить"), true)) return;
        othersStatus.setText(tr("Удаляю «{0}»…", a.title()));
        tc.change(this, tr("Выпиливание"), (l, t) -> Debloat.removeOne(a.pkg()), (gone, err) -> {
            if (Boolean.TRUE.equals(gone)) {
                tc.undo.before("app:" + a.pkg(), a.title());
                othersStatus.setText(tr("[ OK ] «{0}» удалено.", a.title()));
                tc.log(tr("Удалены приложения: {0}", a.title()));
            } else {
                othersStatus.setText(tr("[ ERR ] «{0}» не удалилось — Windows его защищает.", a.title()));
            }
            reload();
        });
    }

    /** Edge goes by its own setup.exe; before that OptiCore offers another browser. */
    private void showEdge() {
        edge.getChildren().clear();
        if (!Edge.installed(tc.reg)) {
            edge.getChildren().add(Ui.secondary(tr("Microsoft Edge не установлен.")));
            return;
        }
        List<String> cmds = Edge.removeCommands(tc.reg);
        edge.getChildren().addAll(Ui.secondary(tr("Microsoft Edge установлен.")),
                Ui.muted(tr("Удаляется его собственным установщиком. WebView2, которым пользуются многие программы, остаётся. Закладки и пароли сохраните заранее: они удалятся вместе с Edge, если не включена синхронизация.")));
        if (cmds == null) {
            edge.getChildren().add(Ui.muted(tr("Установщик Edge не найден — удалить его отсюда нельзя.")));
            return;
        }
        edge.getChildren().add(Ui.button(tr("УДАЛИТЬ EDGE"), () -> removeEdge(cmds)));
    }

    private void removeEdge(List<String> cmds) {
        List<String> browsers = Edge.otherBrowsers();
        String offer = browsers.isEmpty()
                ? tr("Других браузеров не найдено: без Edge сайты будет нечем открыть. Сначала скачайте другой браузер, например Helium — бесплатный, на основе Chromium, со встроенной блокировкой рекламы.")
                : tr("Другие браузеры: {0}. Если нужен ещё один — например Helium: бесплатный, на основе Chromium, со встроенной блокировкой рекламы.", String.join(", ", browsers));
        int pick = WinxDialog.choose(getScene().getWindow(), tr("Удалить Microsoft Edge"),
                offer + "\n\n" + tr("Edge будет удалён, а Центру обновления запрещено ставить его снова. Вернуть Edge можно с сайта Microsoft. Windows спросит права администратора."),
                tr("Скачать Helium"), tr("Удалить Edge"));
        if (pick == 0) {
            Desktop.openLink(Edge.HELIUM);
            return;
        }
        if (pick != 1) return;
        edgeStatus.setText(tr("Удаляю Edge…"));
        tc.change(this, "Microsoft Edge", (l, t) -> tc.admin.run(cmds), (code, err) -> {
            if (code != null && code == TweakEngine.DECLINED) edgeStatus.setText(tr("[ -- ] Права администратора не даны."));
            else if (!Edge.installed(tc.reg)) {
                edgeStatus.setText(tr("[ OK ] Microsoft Edge удалён."));
                tc.log(tr("Удалён Microsoft Edge"));
            } else edgeStatus.setText(tr("[ ERR ] Edge не удалился."));
            showEdge();
        });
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
        for (javafx.scene.Node n : List.of(picks, list)) { // nothing to tick: no buttons either
            n.setManaged(!present.isEmpty());
            n.setVisible(!present.isEmpty());
        }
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
        edgeStatus.setText(tr("Удаляю…"));
        tc.change(this, tr("Выпиливание"), (l, t) -> Debloat.remove(gone), (left, err) -> {
            list.setBusy(false);
            if (left == null) {
                edgeStatus.setText("[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
            } else {
                gone.stream().filter(a -> !left.contains(a)).forEach(a -> tc.undo.before("app:" + a.pkg(), "removed"));
                int done = gone.size() - left.size();
                edgeStatus.setText(tr("{0} Удалено: {1}{2}", left.isEmpty() ? "[ OK ]" : "[ !! ]", done, left.isEmpty() ? "." : tr(". Не удалось: {0} — Windows их защищает.", left.stream().map(Debloat.App::title).collect(Collectors.joining(", ")))));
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
                    edgeStatus.setText(Debloat.oneDrive() == null ? tr("[ OK ] OneDrive удалён.") : tr("[ ERR ] OneDrive не удалился."));
                    if (Debloat.oneDrive() == null) tc.log(tr("Удалён OneDrive"));
                    showOneDrive();
                });
            }));
        }
    }
}
