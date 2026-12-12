package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Devices;
import com.winx.ui.components.Panel;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** Read-only lists: devices with problems («Устройства») and sound devices («Аудио»). */
final class InfoPanes {

    private InfoPanes() {}

    static VBox devices(TweaksContext tc) {
        Label note = Ui.muted("Проверяю устройства…");
        GridPane grid = grid();
        HBox buttons = new HBox(10, Ui.button("ДИСПЕТЧЕР УСТРОЙСТВ", () -> Ui.open("devmgmt.msc", null)),
                Ui.button("ОБНОВЛЕНИЯ ДРАЙВЕРОВ", () -> Ui.open("ms-settings:windowsupdate-optionalupdates", null)));
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, new Panel("Устройства с ошибками", note, grid, buttons));
        tc.load(Devices::problems, (List<Devices.Problem> list) -> {
            if (list == null) {
                note.setText("Не удалось проверить устройства.");
                return;
            }
            note.setText(list.isEmpty() ? "Все устройства работают." : "Windows сообщает о проблеме с " + list.size()
                    + " устр. Чаще всего помогает драйвер с сайта производителя ноутбука или материнской платы — "
                    + "или «Необязательные обновления» Windows.");
            int y = 0;
            for (Devices.Problem p : list) {
                Label t = Ui.muted(p.text() + " (код " + p.code() + ")");
                GridPane.setHgrow(t, Priority.ALWAYS);
                grid.addRow(y++, new Label("[ !! ]"), Ui.secondary(p.name()), t);
            }
        });
        return box;
    }

    static VBox audio(TweaksContext tc) {
        Label note = Ui.muted("Ищу звуковые устройства…");
        GridPane grid = grid();
        HBox buttons = new HBox(10, Ui.button("НАСТРОЙКИ ЗВУКА", () -> Ui.open("mmsys.cpl", null)),
                Ui.button("ГРОМКОСТЬ ПРИЛОЖЕНИЙ", () -> Ui.open("ms-settings:apps-volume", null)));
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, new Panel("Звуковые устройства", note, grid, buttons,
                Ui.muted("Устройство по умолчанию, «Эффекты» и монопольный режим настраиваются для каждого устройства в «Настройках звука».")));
        tc.load(Devices::sound, (List<Devices.Sound> list) -> {
            if (list == null) {
                note.setText("Не удалось прочитать звуковые устройства.");
                return;
            }
            note.setText(list.isEmpty() ? "Звуковые устройства не найдены." : "Найдено: " + list.size() + ".");
            int y = 0;
            for (Devices.Sound s : list) {
                boolean ok = s.status().equalsIgnoreCase("OK");
                Label maker = Ui.muted(s.maker());
                GridPane.setHgrow(maker, Priority.ALWAYS);
                grid.addRow(y++, new Label(ok ? "[ OK ]" : "[ !! ]"), Ui.secondary(s.name()), maker);
            }
        });
        return box;
    }

    private static GridPane grid() {
        GridPane g = new GridPane();
        g.setHgap(12);
        g.setVgap(6);
        return g;
    }
}
