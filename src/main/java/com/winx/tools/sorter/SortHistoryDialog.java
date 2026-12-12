package com.winx.tools.sorter;

import com.winx.ui.components.Dialogs;
import com.winx.tools.sorter.logic.SortJournal;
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
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static com.winx.core.L.tr;

/** Past sorts that can still be undone; the user picks one to put its files back. */
final class SortHistoryDialog {

    static final int MAX_ENTRIES = 30;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy  HH:mm");

    private SortHistoryDialog() {}

    /** Returns the chosen sort, or null if the dialog was closed. */
    static SortJournal.Entry show(Window owner, List<SortJournal.Entry> entries) {
        SortJournal.Entry[] chosen = {null};
        Stage stage = Dialogs.stage(owner, tr("История сортировок"));

        ListView<SortJournal.Entry> list = new ListView<>();
        list.getItems().setAll(entries);
        list.setPrefHeight(Math.min(10, Math.max(3, entries.size())) * 30 + 4);
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(SortJournal.Entry e, boolean empty) {
                super.updateItem(e, empty);
                setText(empty || e == null ? null : describe(e.journal()));
            }
        });
        list.getSelectionModel().selectFirst();

        Button close = new Button(tr("[ ЗАКРЫТЬ ]"));
        close.setCancelButton(true);
        close.setOnAction(e -> stage.close());
        Button undo = new Button(tr("[ ВЕРНУТЬ ФАЙЛЫ ]"));
        undo.getStyleClass().add("primary");
        undo.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        undo.setOnAction(e -> {
            chosen[0] = list.getSelectionModel().getSelectedItem();
            stage.close();
        });
        list.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2 && list.getSelectionModel().getSelectedItem() != null) undo.fire();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, spacer, close, undo);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(Dialogs.title(tr("ИСТОРИЯ СОРТИРОВОК")),
                Dialogs.hint(tr("Выберите сортировку: её файлы вернутся туда, где лежали до неё.")),
                list, actions);
        Dialogs.showAndWait(stage, owner, root, 560);
        return chosen[0];
    }

    /** "11.12.2026  18:00  ·  авто  ·  12 файлов  ·  Downloads". */
    static String describe(SortJournal j) {
        int n = j.moves().size();
        return WHEN.format(j.createdAtInstant().atZone(ZoneId.systemDefault()))
                + "  ·  " + (j.auto() ? tr("авто") : tr("вручную"))
                + "  ·  " + n + " " + SorterTool.files(n)
                + "  ·  " + Path.of(j.folder()).getFileName();
    }
}
