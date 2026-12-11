package com.winx.ui.components;

import com.winx.ui.Logo;
import com.winx.ui.Theme;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/** Modal dialogs in the WINX style (borderless, graphite, monospace). */
public final class WinxDialog {

    private static final double WIDTH = 440;

    private WinxDialog() {}

    /**
     * Asks a yes/no question.
     *
     * @param dangerous if true, Enter does not confirm: the user must click the button
     * @return true if the user confirmed
     */
    public static boolean confirm(Window owner, String title, String message, String confirmLabel, boolean dangerous) {
        boolean[] result = {false};
        Stage stage = newStage(owner);

        Button cancel = new Button("[ ОТМЕНА ]");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());

        Button ok = new Button("[ " + (dangerous ? "! " : "") + confirmLabel.toUpperCase() + " ]");
        ok.getStyleClass().add(dangerous ? "danger" : "primary");
        ok.setDefaultButton(!dangerous);
        ok.setOnAction(e -> {
            result[0] = true;
            stage.close();
        });

        show(stage, title, message, cancel, ok);
        (dangerous ? cancel : ok).requestFocus();
        stage.showAndWait();
        return result[0];
    }

    /** Shows a message with a single OK button. */
    public static void info(Window owner, String title, String message) {
        Stage stage = newStage(owner);
        Button ok = new Button("[ OK ]");
        ok.getStyleClass().add("primary");
        ok.setDefaultButton(true);
        ok.setOnAction(e -> stage.close());
        show(stage, title, message, ok);
        stage.showAndWait();
    }

    private static Stage newStage(Window owner) {
        Stage stage = new Stage(StageStyle.UNDECORATED);
        if (owner != null) {
            stage.initOwner(owner);
            stage.initModality(Modality.WINDOW_MODAL);
        } else {
            stage.initModality(Modality.APPLICATION_MODAL);
        }
        stage.getIcons().add(Logo.icon(32));
        return stage;
    }

    private static void show(Stage stage, String title, String message, Button... buttons) {
        Label t = new Label(title.toUpperCase());
        t.getStyleClass().add("dialog-title");
        Label m = new Label(message);
        m.setWrapText(true);
        m.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE); // otherwise long text is cut to "..."
        m.getStyleClass().add("secondary");
        HBox actions = new HBox(8, buttons);
        actions.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(t, m, actions);
        root.getStyleClass().add("dialog-root");
        root.setPrefWidth(message.length() > 360 ? WIDTH * 1.35 : WIDTH);

        Scene scene = new Scene(com.winx.ui.UiScale.wrapDialog(root));
        Theme.apply(scene);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) stage.close();
        });
        stage.setScene(scene);
        stage.setTitle("OptiCore · " + title);
        stage.setOnShown(e -> {
            Window owner = stage.getOwner();
            if (owner != null) {
                stage.setX(owner.getX() + (owner.getWidth() - stage.getWidth()) / 2);
                stage.setY(owner.getY() + (owner.getHeight() - stage.getHeight()) / 3);
            }
        });
    }
}
