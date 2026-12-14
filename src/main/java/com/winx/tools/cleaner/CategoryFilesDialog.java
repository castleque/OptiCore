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

import static com.winx.core.L.tr;

/** The biggest files of one category (SRS FR-C12) and where the category lives. */
final class CategoryFilesDialog {

    private CategoryFilesDialog() {}

    /** Shows the biggest files of one category before they are deleted. */
    static void show(Window owner, Cleaner.CategoryScan s) {
        Stage stage = Dialogs.stage(owner, s.category().title());
        boolean files = !s.category().kind().byCommand(); // packages are not files one could look at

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
        list.setPlaceholder(Dialogs.hint(tr("Файлов нет.")));

        Button show = new Button(tr("[ ПОКАЗАТЬ В ПРОВОДНИКЕ ]"));
        show.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        show.setOnAction(e -> Desktop.showFile(list.getSelectionModel().getSelectedItem().path()));
        list.setOnMouseClicked(e -> {
            if (files && e.getClickCount() == 2 && list.getSelectionModel().getSelectedItem() != null) show.fire();
        });
        Button folder = new Button(tr("[ ОТКРЫТЬ ПАПКУ ]"));
        folder.setDisable(s.roots().isEmpty());
        folder.setOnAction(e -> Desktop.openFolder(s.roots().get(0)));
        Button close = new Button(tr("[ ЗАКРЫТЬ ]"));
        close.setCancelButton(true);
        close.getStyleClass().add("primary");
        close.setOnAction(e -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = files ? new HBox(8, show, folder, spacer, close) : new HBox(8, spacer, close);
        actions.setAlignment(Pos.CENTER_LEFT);

        String where = !files || s.roots().isEmpty() ? "" : tr("\nПапки: {0}", String.join(";  ", s.roots().stream().map(Path::toString).toList()));
        String title = s.files() > s.biggest().size()
                ? tr("Самые большие {0} из {1} {2}", s.biggest().size(), s.files(), CleanerTool.files(s.files()))
                : s.files() + " " + CleanerTool.files(s.files());
        VBox root = new VBox(Dialogs.title(s.category().title().toUpperCase()),
                Dialogs.hint(s.category().about() + where),
                Dialogs.hint(files ? tr("{0} · {1}. Удалится только содержимое этих папок.", title, Format.bytes(s.bytes()))
                        : tr("Объектов: {0} · {1}. Удаляет их сама система.", s.files(), Format.bytes(s.bytes()))),
                list, actions);
        Dialogs.showAndWait(stage, owner, root, 760);
    }

    /** Path inside its root, so long cache paths stay readable. */
    private static String shortPath(Cleaner.CategoryScan s, Path p) {
        for (Path r : s.roots()) {
            if (p.startsWith(r)) return r.getFileName() + java.io.File.separator + r.relativize(p);
        }
        return p.toString();
    }
}
