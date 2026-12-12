package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.Section;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.tools.tweaks.logic.Windows;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** One section of «Оптимизация» as its own screen: the restore point button, then the section's panels. */
final class SectionView extends VBox {

    private final TweaksContext tc;
    private final Label restoreStatus = Ui.status();

    SectionView(TweaksContext tc, Section s) {
        super(12);
        this.tc = tc;
        HBox top = new HBox(12, Ui.button("СОЗДАТЬ ТОЧКУ ВОССТАНОВЛЕНИЯ", this::restorePoint), restoreStatus);
        top.setAlignment(Pos.CENTER_LEFT);
        Label hint = Ui.muted("Ничего не меняется без вашего подтверждения.");
        VBox body = new VBox(14, top, hint, build(s));
        body.setPadding(new Insets(0, 8, 16, 0));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
    }

    private Node build(Section s) {
        TweakListPane tweaks = new TweakListPane(tc, s, "Настройки");
        VBox box = new VBox(14);
        switch (s) {
            case SECURITY -> box.getChildren().add(new SecurityPane(tc));
            case NVIDIA -> {
                // the switches only make sense when there is an NVIDIA card
                box.getChildren().add(new NvidiaPane(tc, () -> box.getChildren().add(tweaks)));
                return box;
            }
            case POWER -> box.getChildren().add(new PowerPane(tc));
            case DEBLOAT -> box.getChildren().add(new DebloatPane(tc));
            case BACKGROUND -> box.getChildren().add(new StartupPane(tc));
            case DEVICES -> box.getChildren().add(InfoPanes.devices(tc));
            case AUDIO -> box.getChildren().add(InfoPanes.audio(tc));
            case TASKS -> box.getChildren().add(new TasksPane(tc));
            case LEGACY -> box.getChildren().add(new LegacyPane(tc));
            case MAINTENANCE -> box.getChildren().add(new MaintenancePane(tc));
            default -> { }
        }
        if (!tweaks.empty()) box.getChildren().add(tweaks);
        if (s == Section.CUSTOM) box.getChildren().add(new BootPane(tc));
        return box;
    }

    private void restorePoint() {
        if (!WinxDialog.confirm(getScene().getWindow(), "Точка восстановления",
                "Windows сохранит текущее состояние системы. Если после изменений что-то пойдёт не так, его можно вернуть: "
                        + "Панель управления → Восстановление → Запуск восстановления системы.\n\n"
                        + "Нужны права администратора. Windows создаёт точку, только если для диска C: включена «Защита системы», "
                        + "и обычно не чаще раза в сутки.", "Создать", false)) return;
        restoreStatus.setText("Создаю точку восстановления…");
        tc.change(this, "Точка восстановления", (l, t) -> tc.admin.run(List.of(Windows.restorePointCommand())), (code, err) -> {
            if (code != null && code == TweakEngine.DECLINED) restoreStatus.setText("[ -- ] Права администратора не даны.");
            else if (code != null && code == 0) {
                restoreStatus.setText("[ OK ] Точка восстановления создана.");
                tc.log("Создана точка восстановления");
            } else if (code != null && code == Windows.RESTORE_POINT_SKIPPED) {
                restoreStatus.setText("[ -- ] Новую точку Windows не создала: обычно она делает не больше одной в сутки. Прежние точки на месте.");
            } else restoreStatus.setText("[ ERR ] Точка НЕ создана. Включите «Защиту системы» для диска C: и попробуйте снова.");
        });
    }
}
