package com.winx.tools.preview;

import com.winx.AppContext;
import com.winx.core.Autostart;
import com.winx.core.Background;
import com.winx.core.Hotkey;
import com.winx.core.Settings;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.HotkeyButton;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.List;

import static com.winx.core.L.tr;

/** Screen of the quick look: the switch, the key, what can be looked at. */
final class PreviewView extends ScrollPane {

    PreviewView(AppContext ctx, PreviewTool tool) {
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        Settings.Preview s = ctx.settings().preview;

        CheckBox on = new CheckBox(tr("Включить быстрый просмотр"));
        on.setSelected(s.enabled);
        on.selectedProperty().addListener((o, a, v) -> {
            s.enabled = v;
            ctx.saveSettings();
            tool.apply();
            ctx.actionLog().append("preview", v ? tr("Быстрый просмотр включён") : tr("Быстрый просмотр выключен"));
        });

        HotkeyButton key = new HotkeyButton(Hotkey.parse(s.key), k -> !k.typed() || k.equals(Hotkey.parse(Settings.Preview.KEY)),
                k -> WinxDialog.info(getScene().getWindow(), tr("Клавиша"),
                        tr("Эта клавиша не подходит: ею печатают или управляют Windows. Выберите пробел, F2–F12, Insert или сочетание с Ctrl, Alt или Win.")),
                k -> {
                    s.key = k.toString();
                    ctx.saveSettings();
                    if (s.enabled) tool.apply();
                });
        Button usual = new Button(tr("[ ВЕРНУТЬ ПРОБЕЛ ]"));
        usual.setOnAction(e -> {
            s.key = Settings.Preview.KEY;
            key.show(Hotkey.parse(s.key));
            ctx.saveSettings();
            if (s.enabled) tool.apply();
        });
        HBox keyRow = new HBox(10, new Label(tr("Клавиша просмотра")), key, usual);
        keyRow.setAlignment(Pos.CENTER_LEFT);

        Button test = new Button(tr("[ ПОСМОТРЕТЬ ФАЙЛ ]"));
        test.setOnAction(e -> {
            FileChooser c = new FileChooser();
            File f = c.showOpenDialog(getScene().getWindow());
            if (f != null) tool.window().open(f.toPath(), List.of(f.toPath()));
        });

        Panel main = new Panel(tr("Просмотр"), on, keyRow,
                Dialogs.hint(tr("Та же клавиша или Esc закрывает окно. Стрелки ← → — соседние файлы, Enter — открыть в программе. Пока вы печатаете имя файла, пробел остаётся пробелом.")),
                test);

        GridPane kinds = new GridPane();
        kinds.setHgap(24);
        kinds.setVgap(6);
        String[][] rows = {
                {tr("Изображения"), "JPG, PNG, GIF, WebP, BMP, TIFF, ICO, HEIC, RAW"},
                {tr("Документы"), tr("PDF, DOCX, XLSX, PPTX. Office для этого не нужен, оформление упрощено")},
                {tr("Музыка"), "MP3, FLAC, WAV, M4A, OGG, OPUS, WMA"},
                {tr("Видео"), "MP4, MKV, AVI, MOV, WebM, WMV"},
                {tr("Архивы"), tr("ZIP, RAR, 7z, TAR и другие: список файлов без распаковки")},
                {tr("Веб-страницы"), tr("HTML: как в браузере, а рядом код")},
                {tr("Код и текст"), tr("с подсветкой: Java, Python, JavaScript, C++, C#, HTML, SQL и ещё 20 языков")},
                {tr("Папки"), tr("что лежит внутри")},
        };
        for (int i = 0; i < rows.length; i++) {
            Label what = new Label(rows[i][0]);
            what.setMinWidth(USE_PREF_SIZE);
            Label how = new Label(rows[i][1]);
            how.getStyleClass().add("secondary");
            how.setWrapText(true);
            kinds.addRow(i, what, how);
        }
        Panel list = new Panel(tr("Что можно посмотреть"), kinds,
                Dialogs.hint(tr("Музыку, видео, HEIC и RAW открывает сама Windows: если у неё нет нужного кодека, OptiCore скажет об этом.")));

        VBox box = new VBox(16, main, list, BackgroundPanel.create(ctx));
        setContent(box);
    }

    /** The switches shared by the tools that work without the window. */
    static final class BackgroundPanel {
        private BackgroundPanel() {}

        /** The switch "start together with Windows". It matters only while some tool works in the background. */
        static Panel create(AppContext ctx) {
            CheckBox start = new CheckBox(tr("Запускать вместе с Windows, без окна"));
            start.setSelected(ctx.settings().autostart);
            start.selectedProperty().addListener((o, a, v) -> {
                ctx.settings().autostart = v;
                ctx.saveSettings();
                Autostart.set(v && Background.active());
            });
            return new Panel(tr("Работа в фоне"), start,
                    Dialogs.hint(tr("Пока инструмент включён, закрытое окно OptiCore остаётся значком рядом с часами. Выйти совсем: правая кнопка мыши на значке. Ничего не отправляется в интернет.")));
        }
    }
}
