package com.winx.tools.cleaner;

import com.winx.core.Format;
import com.winx.tools.cleaner.logic.Cleaner;
import com.winx.ui.Desktop;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Path;

/** The biggest files of one category (SRS FR-C12) and where the category lives. */
final class CategoryFilesDialog {

    private CategoryFilesDialog() {}

    static void show(Window owner, Cleaner.CategoryScan s) {
        Stage stage = Dialogs.stage(owner, s.category().title());

        ListView<Cleaner.FileEntry> list = new ListView<>();
        list.getItems().setAll(s.biggest());
        list.setPrefHeight(360);
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Cleaner.FileEntry f, boolean empty) {
                super.updateItem(f, empty);
                setText(empty || f == null ? null : String.format("%10s   %s", Format.bytes(f.size()), shortPath(s, f.path())));
            }
        });
        list.setPlaceholder(Dialogs.hint("Файлов нет."));

        Button show = new Button("[ ПОКАЗАТЬ В ПРОВОДНИКЕ ]");
        show.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        show.setOnAction(e -> Desktop.showFile(list.getSelectionModel().getSelectedItem().path()));
        list.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && list.getSelectionModel().getSelectedItem() != null) show.fire();
        });
        Button folder = new Button("[ ОТКРЫТЬ ПАПКУ ]");
        folder.setDisable(s.roots().isEmpty());
        folder.setOnAction(e -> Desktop.openFolder(s.roots().get(0)));
        Button close = new Button("[ ЗАКРЫТЬ ]");
        close.setCancelButton(true);
        close.getStyleClass().add("primary");
        close.setOnAction(e -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, show, folder, spacer, close);
        actions.setAlignment(Pos.CENTER_LEFT);

        String where = s.roots().isEmpty() ? "" : "\nПапки: " + String.join(";  ", s.roots().stream().map(Path::toString).toList());
        String title = s.files() > s.biggest().size()
                ? "Самые большие " + s.biggest().size() + " из " + s.files() + " " + CleanerTool.files(s.files())
                : s.files() + " " + CleanerTool.files(s.files());
        VBox root = new VBox(Dialogs.title(s.category().title().toUpperCase()),
                Dialogs.hint(s.category().about() + where),
                Dialogs.hint(title + " · " + Format.bytes(s.bytes()) + ". Удалится только содержимое этих папок."),
                list, actions);
        Dialogs.showAndWait(stage, owner, root, 760);
    }

    /** Path inside its root, so long cache paths stay readable. */
    private static String shortPath(Cleaner.CategoryScan s, Path p) {
        for (Path r : s.roots()) {
            if (p.startsWith(r)) return r.getFileName() + "\\" + r.relativize(p);
        }
        return p.toString();
    }
}
