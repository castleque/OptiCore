package com.winx.ui;

import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import static com.winx.core.L.tr;

/** The menu of the icon near the clock. The one of Windows cannot be drawn in the style of the program. */
public final class TrayMenu {

    /** Keeps the menu off the taskbar: a window owned by a utility window has no button there. */
    private final Stage owner = new Stage(StageStyle.UTILITY);
    private final Stage stage = new Stage(StageStyle.UNDECORATED);
    private final VBox root = new VBox();
    private boolean hiding;

    /** The menu near the clock. An invisible owner keeps it out of the taskbar. */
    public TrayMenu(Runnable open, Runnable exit) {
        owner.setOpacity(0);
        owner.setWidth(1);
        owner.setHeight(1);
        owner.setX(-10_000);
        owner.setY(-10_000);
        stage.initOwner(owner);
        stage.setTitle("OptiCore · " + tr("Меню"));
        stage.setAlwaysOnTop(true);

        Region line = new Region();
        line.getStyleClass().add("tray-line");
        root.getStyleClass().add("tray-menu");
        root.getChildren().addAll(item(tr("Открыть OptiCore"), open), line, item(tr("Выход"), exit));
        Scene scene = new Scene(root);
        Theme.apply(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            KeyCode k = e.getCode();
            if (k == KeyCode.ESCAPE) hide();
            else if (k == KeyCode.ENTER && scene.getFocusOwner() instanceof Button b) b.fire();
            else if (k == KeyCode.UP || k == KeyCode.DOWN) root.getChildren().get(first().isFocused() ? 2 : 0).requestFocus();
            else return;
            e.consume();
        });
        stage.setScene(scene);
        stage.focusedProperty().addListener((o, was, focused) -> {
            if (!focused) hide();
        });
    }

    /** At the mouse: above it when there is no room below, as with the taskbar at the bottom. */
    public void show() {
        hide();
        Point2D m = new Robot().getMousePosition();
        Rectangle2D s = Screen.getScreensForRectangle(m.getX(), m.getY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        root.applyCss();
        Point2D at = place(m, root.prefWidth(-1), root.prefHeight(-1), s);
        stage.setX(at.getX());
        stage.setY(at.getY());
        owner.show();
        stage.show();
        ForegroundWindow.take(stage);
        first().requestFocus();
    }

    static Point2D place(Point2D mouse, double w, double h, Rectangle2D screen) {
        double x = mouse.getX() + w > screen.getMaxX() ? mouse.getX() - w : mouse.getX();
        double y = mouse.getY() + h > screen.getMaxY() ? mouse.getY() - h : mouse.getY();
        return new Point2D(Math.max(screen.getMinX(), Math.min(screen.getMaxX() - w, x)),
                Math.max(screen.getMinY(), Math.min(screen.getMaxY() - h, y)));
    }

    private Node first() {
        return root.getChildren().get(0);
    }

    private Button item(String text, Runnable action) {
        Button b = new Button(text);
        b.getStyleClass().setAll("tray-item");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setOnMouseEntered(e -> b.requestFocus()); // one highlight for the mouse and the keys
        b.setOnAction(e -> {
            hide();
            action.run();
        });
        return b;
    }

    /** Closing takes the focus away, and that calls this method again: the second call must not close the owner too early. */
    private void hide() {
        if (hiding) return;
        hiding = true;
        try {
            if (stage.isShowing()) stage.hide();
            if (owner.isShowing()) owner.hide();
        } finally {
            hiding = false;
        }
    }
}
