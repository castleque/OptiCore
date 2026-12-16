package com.winx.tools.clipboard;

import com.winx.AppContext;
import com.winx.core.Autostart;
import com.winx.core.Background;
import com.winx.core.Hotkey;
import com.winx.core.Settings;
import com.winx.tools.vault.ui.VaultPane;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.HotkeyButton;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import javafx.util.StringConverter;

import static com.winx.core.L.tr;

/** Screen of the clipboard history: settings on top, the history below. */
final class ClipboardView extends VBox {

    ClipboardView(AppContext ctx, ClipboardTool tool) {
        super(14);
        Settings.Clipboard s = ctx.settings().clipboard;

        CheckBox on = new CheckBox(tr("Запоминать то, что я копирую"));
        on.setSelected(s.enabled);
        on.selectedProperty().addListener((o, a, v) -> {
            s.enabled = v;
            ctx.saveSettings();
            tool.apply();
            ctx.actionLog().append("clipboard", v ? tr("История буфера обмена включена") : tr("История буфера обмена выключена"));
        });
        CheckBox start = new CheckBox(tr("Запускать вместе с Windows, без окна"));
        start.setSelected(ctx.settings().autostart);
        start.selectedProperty().addListener((o, a, v) -> {
            ctx.settings().autostart = v;
            ctx.saveSettings();
            Autostart.set(v && Background.active());
        });

        HotkeyButton key = new HotkeyButton(Hotkey.parse(s.key), k -> !k.typed(),
                k -> WinxDialog.info(getScene().getWindow(), tr("Клавиша"),
                        tr("Эта клавиша не подходит: ею печатают или управляют Windows. Выберите F2–F12, Insert или сочетание с Ctrl, Alt или Win.")),
                k -> {
                    s.key = k.toString();
                    ctx.saveSettings();
                    if (s.enabled) tool.apply();
                });

        ComboBox<Integer> keep = new ComboBox<>();
        keep.getItems().setAll(Settings.Clipboard.KEEP_DAYS);
        keep.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer d) {
                return d == null ? "" : d == 0 ? tr("всегда") : tr("{0} дн.", d);
            }

            @Override
            public Integer fromString(String t) {
                return null;
            }
        });
        keep.setValue(s.keepDays);
        keep.valueProperty().addListener((o, a, v) -> {
            s.keepDays = v;
            ctx.saveSettings();
        });

        Button clear = new Button(tr("[ ОЧИСТИТЬ ИСТОРИЮ ]"));
        clear.setOnAction(e -> {
            if (WinxDialog.confirm(getScene().getWindow(), tr("Очистить историю"),
                    tr("Всё, кроме закреплённого, будет удалено без возможности вернуть."), tr("Очистить"), true)) tool.change(h -> h.forget(0));
        });

        FlowPane row = new FlowPane(22, 8, pair(tr("Открыть историю"), key), pair(tr("Хранить"), keep), clear);
        row.setAlignment(Pos.CENTER_LEFT);
        FlowPane ticks = new FlowPane(22, 8, on, start);

        Label taken = new Label(tr("[ !! ]  Это сочетание занято другой программой. Выберите другое."));
        taken.getStyleClass().add("bright");
        taken.visibleProperty().bind(tool.keyTakenProperty());
        taken.managedProperty().bind(taken.visibleProperty());

        Panel settings = new Panel(tr("Настройки"), ticks, row, taken,
                Dialogs.hint(tr("История хранится только на этом компьютере и зашифрована: прочитать её может лишь ваша учётная запись Windows. Пароли из менеджеров паролей не сохраняются. Закреплённое не удаляется само.")));

        settings.setMinHeight(Region.USE_PREF_SIZE); // the list gives way, not the text

        Label done = new Label(" ");
        done.getStyleClass().addAll("muted", "small");
        PauseTransition fade = new PauseTransition(Duration.seconds(3));
        fade.setOnFinished(e -> done.setText(" "));
        VaultPane vault = new VaultPane(ctx, tool.vault(), tool::copySecret);
        VBox.setVgrow(vault, Priority.ALWAYS);
        Button historyTab = new Button(tr("ИСТОРИЯ"));
        Button vaultTab = new Button(tr("СЕЙФ"));
        ClipboardPane pane = new ClipboardPane(tool, c -> {
            done.setText(tool.copy(c) ? tr("[ OK ] Скопировано. Вставьте: Ctrl+V") : tr("Этого файла больше нет."));
            fade.playFromStart();
        }, c -> {
            vaultTab.fire();
            vault.offer(c.text());
        });
        VBox.setVgrow(pane, Priority.ALWAYS);
        VBox history = new VBox(14, settings, pane, done);
        VBox.setVgrow(history, Priority.ALWAYS);

        Label fresh = new Label(tr("Новое: «Сейф» — пароли, карты и важные заметки под паролем, зашифрованные. Откройте вкладку «Сейф», там написано, как он работает."));
        fresh.setWrapText(true);
        fresh.getStyleClass().add("bright");
        fresh.setVisible(!s.vaultSeen);
        fresh.setManaged(!s.vaultSeen);

        historyTab.setOnAction(e -> {
            tab(historyTab, vaultTab);
            getChildren().set(2, history);
        });
        vaultTab.setOnAction(e -> {
            tab(vaultTab, historyTab);
            getChildren().set(2, vault);
            if (!s.vaultSeen) {
                s.vaultSeen = true;
                ctx.saveSettings();
                fresh.setVisible(false);
                fresh.setManaged(false);
            }
        });
        tab(historyTab, vaultTab);
        getChildren().addAll(new HBox(6, historyTab, vaultTab), fresh, history);
    }

    private static void tab(Button on, Button off) {
        off.getStyleClass().remove("primary");
        if (!on.getStyleClass().contains("primary")) on.getStyleClass().add("primary");
    }

    private static HBox pair(String text, Region control) {
        HBox b = new HBox(10, new Label(text), control);
        b.setAlignment(Pos.CENTER_LEFT);
        return b;
    }
}
