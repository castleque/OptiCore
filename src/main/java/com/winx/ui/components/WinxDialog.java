package com.winx.ui.components;

import com.winx.ui.Logo;
import com.winx.ui.Theme;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import static com.winx.core.L.tr;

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

        Button cancel = new Button(tr("[ ОТМЕНА ]"));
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

    /**
     * Offers several actions besides «Отмена». The last one is the dangerous one: it is red and Enter does not press it.
     *
     * @return the index of the pressed action, -1 when cancelled
     */
    public static int choose(Window owner, String title, String message, String... labels) {
        int[] result = {-1};
        Stage stage = newStage(owner);
        Button cancel = new Button(tr("[ ОТМЕНА ]"));
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());
        Button[] buttons = new Button[labels.length + 1];
        buttons[0] = cancel;
        for (int i = 0; i < labels.length; i++) {
            boolean last = i == labels.length - 1;
            Button b = new Button("[ " + (last ? "! " : "") + labels[i].toUpperCase() + " ]");
            b.getStyleClass().add(last ? "danger" : "primary");
            int index = i;
            b.setOnAction(e -> {
                result[0] = index;
                stage.close();
            });
            buttons[i + 1] = b;
        }
        show(stage, title, message, buttons);
        cancel.requestFocus();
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

    /** A window without the frame of Windows. It belongs to its owner, so it never hides behind it. */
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
        fitToScreen(stage, root, m);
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

    /** A text too long for the screen scrolls, so the buttons stay in sight. */
    private static void fitToScreen(Stage stage, VBox root, Label message) {
        root.applyCss();
        double width = root.getPrefWidth();
        Window owner = stage.getOwner();
        Screen screen = owner == null ? Screen.getPrimary() : Screen.getScreensForRectangle(owner.getX(), owner.getY(),
                Math.max(1, owner.getWidth()), Math.max(1, owner.getHeight())).stream().findFirst().orElse(Screen.getPrimary());
        double max = screen.getVisualBounds().getHeight() * 0.9 / com.winx.ui.UiScale.appliedProperty().get();
        double extra = root.prefHeight(width) - max;
        if (extra <= 0) return;
        double text = message.prefHeight(width - root.snappedLeftInset() - root.snappedRightInset());
        ScrollPane scroll = new ScrollPane();
        root.getChildren().set(root.getChildren().indexOf(message), scroll);
        scroll.setContent(message);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setPrefViewportHeight(Math.max(60, text - extra));
    }
}
