package com.winx.ui.components;

import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Screen title in capitals, one-line description and a divider. */
public final class ViewHeader extends VBox {

    /** The title of a screen with a short explanation under it. */
    public ViewHeader(String title, String description) {
        super(4);
        Label t = new Label(title.toUpperCase());
        t.getStyleClass().add("screen-title");
        Label d = new Label(description);
        d.getStyleClass().add("screen-subtitle");
        d.setWrapText(true);
        Region divider = new Region();
        divider.getStyleClass().add("divider");
        VBox.setMargin(divider, new javafx.geometry.Insets(12, 0, 0, 0));
        getChildren().addAll(t, d, divider);
    }
}
