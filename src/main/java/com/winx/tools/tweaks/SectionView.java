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

import static com.winx.core.L.tr;

/** One section of «Оптимизация» as its own screen: the restore point button, then the section's panels. */
final class SectionView extends VBox {

    private final TweaksContext tc;
    private final Label restoreStatus = Ui.status();

    SectionView(TweaksContext tc, Section s) {
        super(12);
        this.tc = tc;
        HBox top = new HBox(12, Ui.button(tr("СОЗДАТЬ ТОЧКУ ВОССТАНОВЛЕНИЯ"), this::restorePoint), restoreStatus);
        top.setAlignment(Pos.CENTER_LEFT);
        Label hint = Ui.muted(tr("Ничего не меняется без вашего подтверждения."));
        VBox body = new VBox(14, top, hint, build(s));
        body.setPadding(new Insets(0, 8, 16, 0));
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
    }

    /** Puts the screen of a section together: its own tool and the list of switches. */
    private Node build(Section s) {
        TweakListPane tweaks = new TweakListPane(tc, s, tr("Настройки"));
        VBox box = new VBox(14);
        switch (s) {
            case DEBLOAT -> box.getChildren().add(new DebloatPane(tc));
            case BACKGROUND -> box.getChildren().add(new StartupPane(tc));
            case LEGACY -> box.getChildren().add(new LegacyPane(tc));
            case MAINTENANCE -> box.getChildren().add(new MaintenancePane(tc));
            default -> { }
        }
        if (!tweaks.empty()) box.getChildren().add(tweaks);
        if (s == Section.BASIC) box.getChildren().add(new MenuDelayPane(tc));
        if (s == Section.CUSTOM) box.getChildren().add(new BootPane(tc));
        if (s == Section.PRIVACY) box.getChildren().add(new TasksPane(tc));
        if (s == Section.MAINTENANCE) box.getChildren().add(new RetiredPane(tc));
        return box;
    }

    /** Asks Windows to save its state before big changes. Windows makes only about one point a day. */
    private void restorePoint() {
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Точка восстановления"),
                tr("Windows сохранит текущее состояние системы. Если после изменений что-то пойдёт не так, его можно вернуть: Панель управления → Восстановление → Запуск восстановления системы.\n\nНужны права администратора. Windows создаёт точку, только если для диска C: включена «Защита системы», и обычно не чаще раза в сутки."), tr("Создать"), false)) return;
        restoreStatus.setText(tr("Создаю точку восстановления…"));
        tc.change(this, tr("Точка восстановления"), (l, t) -> tc.admin.run(List.of(Windows.restorePointCommand())), (code, err) -> {
            if (code != null && code == TweakEngine.DECLINED) restoreStatus.setText(tr("[ -- ] Права администратора не даны."));
            else if (code != null && code == 0) {
                restoreStatus.setText(tr("[ OK ] Точка восстановления создана."));
                tc.log(tr("Создана точка восстановления"));
            } else if (code != null && code == Windows.RESTORE_POINT_SKIPPED) {
                restoreStatus.setText(tr("[ -- ] Новую точку Windows не создала: обычно она делает не больше одной в сутки. Прежние точки на месте."));
            } else restoreStatus.setText(tr("[ ERR ] Точка НЕ создана. Включите «Защиту системы» для диска C: и попробуйте снова."));
        });
    }
}
