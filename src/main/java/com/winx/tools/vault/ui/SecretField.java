package com.winx.tools.vault.ui;

import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import static com.winx.core.L.tr;

/** A field shown as dots; «ПОКАЗАТЬ» turns it into plain text and back. */
final class SecretField extends HBox {

    private final PasswordField hidden = new PasswordField();
    private final TextField shown = new TextField();

    SecretField() {
        super(6);
        shown.textProperty().bindBidirectional(hidden.textProperty());
        shown.setVisible(false);
        StackPane both = new StackPane(hidden, shown);
        HBox.setHgrow(both, Priority.ALWAYS);
        Button eye = new Button(tr("ПОКАЗАТЬ"));
        eye.setFocusTraversable(false);
        eye.setMinWidth(Region.USE_PREF_SIZE);
        eye.setOnAction(e -> {
            boolean show = !shown.isVisible();
            shown.setVisible(show);
            hidden.setVisible(!show);
            eye.setText(show ? tr("СКРЫТЬ") : tr("ПОКАЗАТЬ"));
        });
        getChildren().addAll(both, eye);
    }

    String getText() {
        return hidden.getText();
    }

    void setText(String s) {
        hidden.setText(s);
    }

    void setPromptText(String s) {
        hidden.setPromptText(s);
        shown.setPromptText(s);
    }
}
