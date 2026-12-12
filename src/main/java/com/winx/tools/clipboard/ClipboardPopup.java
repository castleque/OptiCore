package com.winx.tools.clipboard;

import com.sun.jna.platform.win32.WinDef;
import com.winx.tools.clipboard.logic.Clip;
import com.winx.ui.ForegroundWindow;
import com.winx.ui.Logo;
import com.winx.ui.Theme;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.robot.Robot;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import static com.winx.core.L.tr;

/** The history over the program in front: choose, and it is pasted there. */
final class ClipboardPopup {

    private static final double WIDTH = 660;
    private static final double HEIGHT = 520;

    private final ClipboardTool tool;
    private final ClipboardPane pane;
    private final Stage stage = new Stage(StageStyle.UNDECORATED);
    private WinDef.HWND target;

    ClipboardPopup(ClipboardTool tool) {
        this.tool = tool;
        pane = new ClipboardPane(tool, this::pick);
        VBox.setVgrow(pane, Priority.ALWAYS);
        VBox root = new VBox(8, pane, Dialogs.hint(tr("Enter или щелчок — вставить · Tab — вкладки · Ctrl+P — закрепить · Del — удалить · Esc — закрыть")));
        root.getStyleClass().add("dialog-root");
        root.setStyle("-fx-padding: 14;");
        Scene scene = new Scene(root, WIDTH, HEIGHT);
        Theme.apply(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) hide();
        });
        stage.setScene(scene);
        stage.setTitle("OptiCore · " + tr("История буфера обмена"));
        stage.getIcons().add(Logo.icon(32));
        stage.setAlwaysOnTop(true);
        stage.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) hide();
        });
    }

    /** @param front the window the user is in: gets what is chosen */
    void toggle(WinDef.HWND front) {
        if (stage.isShowing()) {
            hide();
            return;
        }
        target = front;
        pane.search.clear();
        pane.select(0);
        place();
        stage.show();
        ForegroundWindow.take(stage);
        pane.search.requestFocus();
    }

    /** Next to the mouse, inside its screen. */
    private void place() {
        Point2D m = new Robot().getMousePosition();
        Rectangle2D s = Screen.getScreensForRectangle(m.getX(), m.getY(), 1, 1).stream().findFirst().orElse(Screen.getPrimary()).getVisualBounds();
        stage.setX(Math.max(s.getMinX(), Math.min(s.getMaxX() - WIDTH, m.getX() - WIDTH / 2)));
        stage.setY(Math.max(s.getMinY(), Math.min(s.getMaxY() - HEIGHT, m.getY() + 12)));
    }

    private void pick(Clip c) {
        hide();
        tool.paste(c, target);
    }

    private void hide() {
        if (stage.isShowing()) stage.hide();
    }
}
