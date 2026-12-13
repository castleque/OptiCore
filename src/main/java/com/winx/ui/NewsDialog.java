package com.winx.ui;

import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;

import static com.winx.core.L.tr;

/** The whole changelog. */
final class NewsDialog {

    private NewsDialog() {}

    /** Shows all the news in a window with scrolling. */
    static void show(Window owner, List<News.Entry> entries) {
        Stage stage = Dialogs.stage(owner, tr("Новости"));
        VBox list = new VBox(18);
        for (News.Entry e : entries) list.getChildren().add(entry(e, Integer.MAX_VALUE));
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefHeight(440);

        Button close = new Button(tr("[ ЗАКРЫТЬ ]"));
        close.getStyleClass().add("primary");
        close.setCancelButton(true);
        close.setDefaultButton(true);
        close.setOnAction(ev -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(spacer, close);
        actions.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(Dialogs.title(tr("НОВОСТИ OPTICORE")),
                Dialogs.hint(tr("Все изменения программы, новые сверху.")), scroll, actions);
        Dialogs.showAndWait(stage, owner, root, 640);
    }

    /** Version, date and title, then up to {@code maxItems} lines with a dash. */
    static VBox entry(News.Entry e, int maxItems) {
        Label date = new Label((e.version().isEmpty() ? "" : "v" + e.version() + "  ·  ") + e.date());
        date.getStyleClass().add("muted");
        date.setMinWidth(Region.USE_PREF_SIZE);
        Label title = new Label(e.title());
        title.getStyleClass().add("bright");
        title.setWrapText(true);
        HBox head = new HBox(10, date, title);
        head.setAlignment(Pos.BASELINE_LEFT);
        VBox box = new VBox(4, head);
        int n = 0;
        for (String item : e.items()) {
            if (n++ == maxItems) {
                Label more = new Label(tr("… и ещё {0}", e.items().size() - maxItems));
                more.getStyleClass().addAll("muted", "small");
                box.getChildren().add(more);
                break;
            }
            Label dash = new Label("—");
            dash.getStyleClass().add("muted");
            dash.setMinWidth(Region.USE_PREF_SIZE);
            Label text = new Label(item);
            text.getStyleClass().add("secondary");
            text.setWrapText(true);
            text.setMinHeight(Region.USE_PREF_SIZE);
            HBox line = new HBox(8, dash, text);
            HBox.setHgrow(text, Priority.ALWAYS);
            box.getChildren().add(line);
        }
        return box;
    }
}
