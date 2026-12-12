package com.winx.tools.tweaks;

import com.winx.AppContext;
import com.winx.tools.tweaks.logic.Section;
import com.winx.tools.tweaks.logic.TweakCatalog;
import com.winx.tools.tweaks.logic.TweakEngine;
import com.winx.tools.tweaks.logic.Windows;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** «Оптимизации»: a list of sections on the left, the chosen one on the right. Each section is built when first opened. */
final class TweaksView extends HBox {

    private final TweaksContext tc;
    private final Map<Section, Node> built = new EnumMap<>(Section.class);
    private final Map<Section, ToggleButton> buttons = new EnumMap<>(Section.class);
    private final VBox content = new VBox(14);
    private final Label heading = new Label();
    private final Label about = Ui.muted("");
    private final Label restoreStatus = Ui.status();

    TweaksView(AppContext app) {
        this(new TweaksContext(app));
    }

    TweaksView(TweaksContext tc) {
        super(18);
        this.tc = tc;
        VBox nav = new VBox(2);
        nav.setMinWidth(210);
        nav.setPrefWidth(210);
        ToggleGroup g = new ToggleGroup();
        for (Section s : Section.values()) {
            ToggleButton b = new ToggleButton(s.label().toUpperCase(Locale.ROOT));
            b.getStyleClass().add("sidebar-item");
            b.setToggleGroup(g);
            b.setMaxWidth(Double.MAX_VALUE);
            b.setOnAction(e -> {
                if (!b.isSelected()) b.setSelected(true);
                open(s);
            });
            buttons.put(s, b);
            nav.getChildren().add(b);
        }
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        nav.getChildren().addAll(spacer, Ui.muted("Ничего не меняется, пока вы не нажмёте «Применить». Всё, что меняет OptiCore, "
                + "можно вернуть."));

        heading.getStyleClass().add("summary-total");
        HBox top = new HBox(12, Ui.button("СОЗДАТЬ ТОЧКУ ВОССТАНОВЛЕНИЯ", this::restorePoint), restoreStatus);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox right = new VBox(12, top, heading, about, content);
        right.setPadding(new Insets(0, 8, 16, 0));
        ScrollPane scroll = new ScrollPane(right);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        HBox.setHgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(nav, scroll);
        buttons.get(Section.BASIC).setSelected(true);
        open(Section.BASIC);
    }

    void open(Section s) {
        buttons.get(s).setSelected(true);
        heading.setText(s.label().toUpperCase(Locale.ROOT));
        about.setText(s.about());
        content.getChildren().setAll(built.computeIfAbsent(s, this::build));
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
            default -> { }
        }
        if (!tweaks.empty()) box.getChildren().add(tweaks);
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
                restoreStatus.setText("[ OK ] Готово. Если «Защита системы» выключена, Windows точку не создаст — "
                        + "проверьте в окне «Защита системы».");
                tc.log("Создана точка восстановления");
            } else restoreStatus.setText("[ ERR ] Windows не создала точку. Проверьте «Защиту системы» для диска C:.");
        });
    }

    /** How many tweaks OptiCore changed and can put back, for the Overview card. */
    static long changed(TweaksContext tc) {
        return TweakCatalog.all().stream().filter(tc.engine::canRevert).count();
    }
}
