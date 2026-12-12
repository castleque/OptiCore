package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Features;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** «Устаревшее»: Windows components — old and risky ones off, ones old games need on. */
final class LegacyPane extends VBox {

    private final TweaksContext tc;
    private final Label note = Ui.muted("Читаю компоненты Windows…");
    private final Checklist<Features.Feature> list;
    private final Label status = Ui.status();
    private final Button restore;
    private Map<String, Features.State> states = Map.of();

    LegacyPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        list = new Checklist<>("ПРИМЕНИТЬ", this::apply);
        restore = Ui.restoreButton(list, f -> tc.undo.original(f.undoKey()), this::apply);
        getChildren().add(new Panel("Компоненты Windows", note, list, restore, status,
                Ui.muted("Отметка — компонент включён. Изменения требуют прав администратора и обычно перезагрузки. "
                        + "То же самое — в «Включение или отключение компонентов Windows».")));
        reload();
    }

    void reload() {
        tc.load(Features::states, s -> {
            states = s == null ? Map.of() : s;
            List<Features.Feature> present = Features.KNOWN.stream()
                    .filter(f -> states.containsKey(f.name()) && states.get(f.name()) != Features.State.ABSENT).toList();
            note.setText(s == null ? "Не удалось прочитать компоненты Windows." : "Найдено " + present.size() + " компонентов.");
            list.setItems(present, f -> states.get(f.name()) == Features.State.ON, Features.Feature::title, f -> {
                boolean on = states.get(f.name()) == Features.State.ON;
                boolean good = (f.advice() == Features.Advice.TURN_OFF) != on;
                HBox tags = new HBox(6, Ui.badge("СЕЙЧАС: " + Ui.onOff(on), null),
                        Ui.badge(f.advice() == Features.Advice.TURN_OFF ? (good ? "ВЫКЛЮЧЕН, КАК И НАДО" : "ЛУЧШЕ ВЫКЛЮЧИТЬ")
                                : (good ? "ВКЛЮЧЁН" : "ВКЛЮЧИТЬ ДЛЯ СТАРЫХ ИГР"), null));
                return new VBox(4, tags, Ui.muted(f.about()));
            });
            restore.setVisible(!list.originals(f -> tc.undo.original(f.undoKey())).isEmpty());
        });
    }

    private void apply(Map<Features.Feature, Boolean> wanted) {
        if (wanted.isEmpty()) return;
        if (!WinxDialog.confirm(getScene().getWindow(), "Компоненты Windows", wanted.entrySet().stream()
                .map(e -> (e.getValue() ? "+ включить: " : "− выключить: ") + e.getKey().title()).collect(Collectors.joining("\n"))
                + "\n\nWindows спросит права администратора. Это может занять несколько минут, потом нужна перезагрузка.",
                "Применить", false)) return;
        list.setBusy(true);
        status.setText("Меняю компоненты Windows… Это может занять несколько минут.");
        tc.change(this, "Компоненты Windows", (l, t) -> Features.set(tc.undo, tc.admin, wanted), (r, err) -> {
            list.setBusy(false);
            if (r == null) status.setText("[ ERR ] Не удалось изменить компоненты.");
            else if (r.declined()) status.setText("[ -- ] Права администратора не даны — ничего не изменено.");
            else if (!r.failed().isEmpty()) status.setText("[ ERR ] Windows не изменила: "
                    + r.failed().stream().map(Features.Feature::title).collect(Collectors.joining(", ")) + ".");
            else status.setText("[ OK ] Готово." + (r.reboot() ? " Изменение закончится после перезагрузки." : ""));
            if (r != null && r.failed().size() < wanted.size()) tc.log("Компоненты Windows: " + wanted.entrySet().stream()
                    .filter(e -> !r.failed().contains(e.getKey()))
                    .map(e -> (e.getValue() ? "+" : "−") + e.getKey().title()).collect(Collectors.joining(", ")));
            reload();
        });
    }
}
