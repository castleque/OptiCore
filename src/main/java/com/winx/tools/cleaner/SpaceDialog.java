package com.winx.tools.cleaner;

import com.winx.core.Format;
import com.winx.tools.cleaner.logic.SpaceAnalyzer;
import com.winx.ui.Desktop;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.winx.core.L.tr;

/**
 * "Что занимает место": the biggest folders and files of the user's profile. Nothing is
 * deleted automatically; a chosen file may be sent to the Recycle Bin.
 *
 * @see SpaceAnalyzer
 */
final class SpaceDialog {

    private SpaceDialog() {}

    /** Returns files the user chose to send to the Recycle Bin (empty: nothing). */
    static List<SpaceAnalyzer.Item> show(Window owner, SpaceAnalyzer.Result r) {
        List<SpaceAnalyzer.Item> toTrash = new ArrayList<>();
        Stage stage = Dialogs.stage(owner, tr("Что занимает место"));

        ListView<SpaceAnalyzer.Item> folders = list(r, r.folders(), 220);
        ListView<SpaceAnalyzer.Item> files = list(r, r.files(), 220);
        folders.getSelectionModel().selectedItemProperty().addListener((o, a, v) -> {
            if (v != null) files.getSelectionModel().clearSelection();
        });
        files.getSelectionModel().selectedItemProperty().addListener((o, a, v) -> {
            if (v != null) folders.getSelectionModel().clearSelection();
        });

        Button show = new Button(tr("[ ПОКАЗАТЬ В ПРОВОДНИКЕ ]"));
        show.disableProperty().bind(folders.getSelectionModel().selectedItemProperty().isNull()
                .and(files.getSelectionModel().selectedItemProperty().isNull()));
        show.setOnAction(e -> {
            SpaceAnalyzer.Item f = folders.getSelectionModel().getSelectedItem();
            if (f != null) Desktop.openFolder(f.path());
            SpaceAnalyzer.Item file = files.getSelectionModel().getSelectedItem();
            if (file != null) Desktop.showFile(file.path());
        });
        Button trash = new Button(tr("[ ФАЙЛ В КОРЗИНУ ]"));
        trash.disableProperty().bind(files.getSelectionModel().selectedItemProperty().isNull());
        trash.setOnAction(e -> {
            SpaceAnalyzer.Item f = files.getSelectionModel().getSelectedItem();
            if (com.winx.ui.components.WinxDialog.confirm(stage, tr("В Корзину"),
                    tr("Отправить в Корзину «{0}» ({1})?\nЕго можно будет восстановить из Корзины.", f.path().getFileName(), Format.bytes(f.bytes())), tr("В Корзину"), false)) {
                toTrash.add(f);
                files.getItems().remove(f);
            }
        });
        Button close = new Button(tr("[ ЗАКРЫТЬ ]"));
        close.setCancelButton(true);
        close.getStyleClass().add("primary");
        close.setOnAction(e -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, show, trash, spacer, close);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(Dialogs.title(tr("ЧТО ЗАНИМАЕТ МЕСТО")),
                Dialogs.hint(tr("Папка пользователя {0} — всего {1}. Здесь ничего не удаляется само: решаете вы.", r.root(), Format.bytes(r.totalBytes()))),
                caption(tr("САМЫЕ БОЛЬШИЕ ПАПКИ")), folders,
                caption(tr("САМЫЕ БОЛЬШИЕ ФАЙЛЫ")), files, actions);
        Dialogs.showAndWait(stage, owner, root, 780);
        return toTrash;
    }

    /** A list of folders or files with their sizes. */
    private static ListView<SpaceAnalyzer.Item> list(SpaceAnalyzer.Result r, List<SpaceAnalyzer.Item> items, double height) {
        ListView<SpaceAnalyzer.Item> l = new ListView<>();
        l.getItems().setAll(items);
        l.setPrefHeight(height);
        l.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(SpaceAnalyzer.Item i, boolean empty) {
                super.updateItem(i, empty);
                setText(empty || i == null ? null
                        : String.format("%10s   %s", Format.bytes(i.bytes()), relative(r.root(), i.path())));
            }
        });
        l.setPlaceholder(Dialogs.hint(tr("Пусто.")));
        return l;
    }

    private static String relative(Path root, Path p) {
        return p.startsWith(root) ? root.relativize(p).toString() : p.toString();
    }

    private static Label caption(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("section-title");
        return l;
    }
}
