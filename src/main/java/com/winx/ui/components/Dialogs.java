package com.winx.ui.components;

import com.winx.ui.Logo;
import com.winx.ui.Theme;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/** Shared frame of the tools' own dialogs: borderless, graphite, closes on Esc. */
public final class Dialogs {

    private Dialogs() {}

    public static Stage stage(Window owner, String title) {
        Stage stage = new Stage(StageStyle.UNDECORATED);
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.getIcons().add(Logo.icon(32));
        stage.setTitle("OptiCore · " + title);
        return stage;
    }

    /** Title line in capitals, as in every OptiCore dialog. */
    public static Label title(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("dialog-title");
        return l;
    }

    public static Label hint(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.getStyleClass().addAll("muted", "small");
        return l;
    }

    /** Shows {@code root} in {@code stage}, centred on the owner, and waits until it closes. */
    public static void showAndWait(Stage stage, Window owner, VBox root, double width) {
        root.getStyleClass().add("dialog-root");
        root.setPrefWidth(width);
        root.setMinWidth(Region.USE_PREF_SIZE);
        Scene scene = new Scene(com.winx.ui.UiScale.wrapDialog(root));
        Theme.apply(scene);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) stage.close();
        });
        // a list or a table keeps Esc to itself even when there is nothing to edit in it
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE && (e.getTarget() instanceof ListView<?> l && !l.isEditable() || e.getTarget() instanceof TableView<?> t && !t.isEditable())) {
                e.consume();
                stage.close();
            }
        });
        stage.setScene(scene);
        stage.setOnShown(e -> {
            if (owner != null) {
                stage.setX(owner.getX() + (owner.getWidth() - stage.getWidth()) / 2);
                stage.setY(owner.getY() + (owner.getHeight() - stage.getHeight()) / 3);
            }
        });
        stage.showAndWait();
    }
}
