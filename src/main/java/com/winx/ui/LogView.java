package com.winx.ui;

import com.winx.AppContext;
import com.winx.ui.components.EmptyState;
import com.winx.ui.components.ViewHeader;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.List;

import static com.winx.core.L.tr;

/** Journal of everything WINX changed ({@code actions.log}). */
public final class LogView extends VBox {

    private static final int MAX_LINES = 500;

    private final AppContext ctx;
    private final ListView<String> list = new ListView<>();
    private final StackPane body = new StackPane();
    private final EmptyState empty = new EmptyState("log", tr("Журнал пуст. Здесь появится всё, что OptiCore изменит на компьютере."));

    /** The screen of the log: what OptiCore has done, for the user and not for the programmer. */
    public LogView(AppContext ctx) {
        super(16);
        this.ctx = ctx;
        getStyleClass().add("content");

        Button refresh = new Button(tr("[ ОБНОВИТЬ ]"));
        refresh.setOnAction(e -> refresh());
        Button open = new Button(tr("[ ОТКРЫТЬ ПАПКУ ДАННЫХ ]"));
        open.setOnAction(e -> Desktop.openFolder(ctx.paths().dataDir()));

        list.setFocusTraversable(false);
        VBox.setVgrow(body, javafx.scene.layout.Priority.ALWAYS);

        getChildren().addAll(new ViewHeader(tr("Журнал"), tr("Все действия OptiCore: что перемещено, удалено, измерено.")),
                new HBox(8, refresh, open), body);

        ctx.actionLog().addListener(line -> Platform.runLater(this::refresh));
        refresh();
    }

    /** Reads the latest lines again and scrolls to the newest one. */
    public void refresh() {
        List<String> lines = ctx.actionLog().readLast(MAX_LINES);
        if (lines.isEmpty()) {
            body.getChildren().setAll(empty);
        } else {
            list.getItems().setAll(lines);
            list.scrollTo(lines.size() - 1);
            body.getChildren().setAll(list);
        }
    }
}
