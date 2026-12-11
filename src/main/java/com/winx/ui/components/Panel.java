package com.winx.ui.components;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Graphite box with a thin border and a {@code ─ TITLE ─} header. */
public class Panel extends VBox {

    public Panel(String title, Node... content) {
        getStyleClass().add("panel");
        if (title != null && !title.isBlank()) {
            Label header = new Label("─ " + title.toUpperCase() + " ─");
            header.getStyleClass().add("panel-title");
            getChildren().add(header);
        }
        getChildren().addAll(content);
    }
}
