package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.MenuDelay;
import com.winx.ui.components.Panel;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

import java.util.ArrayList;
import java.util.List;

import static com.winx.core.L.tr;

/** «Задержка контекстного меню»: a choice of milliseconds that works at once. */
final class MenuDelayPane extends VBox {

    private final Label status = Ui.status();

    MenuDelayPane(TweaksContext tc) {
        int now = MenuDelay.read(tc.reg);
        List<Integer> choices = new ArrayList<>(MenuDelay.CHOICES);
        if (!choices.contains(now)) {
            choices.add(now);
            choices.sort(Integer::compare);
        }
        ComboBox<Integer> box = new ComboBox<>();
        box.getItems().setAll(choices);
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer ms) {
                return ms == null ? "" : label(ms);
            }

            @Override
            public Integer fromString(String s) {
                return null;
            }
        });
        box.setValue(now);
        box.valueProperty().addListener((o, was, ms) -> {
            if (ms == null || ms.equals(was)) return;
            MenuDelay.set(tc.reg, ms);
            status.setText(tr("[ OK ] Теперь {0}. Уже работает: откройте любое меню правым кликом.", label(ms)));
            tc.log(tr("Задержка контекстного меню: {0}", label(ms)));
        });
        HBox row = new HBox(10, Ui.secondary(tr("Задержка:")), box);
        row.setAlignment(Pos.CENTER_LEFT);
        getChildren().add(new Panel(tr("Задержка контекстного меню"), row, status,
                Ui.muted(tr("Сколько меню по правому клику ждёт, прежде чем раскрыть вложенный список, например «Создать» или «Отправить». В Windows — 400 мс. Советуем 20 мс: быстро, и списки не мелькают, когда курсор проходит мимо. 0 мс — мгновенно, но список раскрывается, едва его коснёшься. На игры не влияет."))));
    }

    static String label(int ms) {
        if (ms == 20) return tr("{0} мс — советуем", ms);
        if (ms == MenuDelay.WINDOWS) return tr("{0} мс — как в Windows", ms);
        return tr("{0} мс", ms);
    }
}
