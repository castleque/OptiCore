package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.SecurityStatus;
import com.winx.ui.components.Panel;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;

/** «Безопасность»: how protection stands, with a way to its settings. Read only. */
final class SecurityPane extends VBox {

    private final TweaksContext tc;
    private final GridPane grid = new GridPane();
    private final Label note = Ui.muted("Читаю состояние защиты…");

    SecurityPane(TweaksContext tc) {
        super(10);
        this.tc = tc;
        grid.setHgap(14);
        grid.setVgap(8);
        getChildren().add(new Panel("Состояние защиты", note, grid,
                Ui.muted("OptiCore защиту не отключает и не советует отключать. Если что-то выключено, откройте настройку и включите её там.")));
        reload();
    }

    void reload() {
        tc.load(() -> SecurityStatus.read(tc.reg), this::show);
    }

    private void show(List<SecurityStatus.Check> checks) {
        grid.getChildren().clear();
        if (checks == null || checks.isEmpty()) {
            note.setText("Не удалось прочитать состояние защиты.");
            return;
        }
        long bad = checks.stream().filter(c -> !c.ok()).count();
        note.setText(bad == 0 ? "Всё включено." : "Требует внимания: " + bad + ".");
        int y = 0;
        for (SecurityStatus.Check c : checks) {
            Label mark = new Label(c.ok() ? "[ OK ]" : "[ !! ]");
            mark.getStyleClass().add(c.ok() ? "muted" : "summary-total");
            Label title = Ui.secondary(c.title());
            Label detail = Ui.muted(c.detail());
            GridPane.setHgrow(detail, Priority.ALWAYS);
            grid.addRow(y++, mark, title, detail, Ui.button("ОТКРЫТЬ", () -> Ui.open(c.uri(), null)));
        }
        grid.getChildren().forEach(n -> GridPane.setValignment(n, javafx.geometry.VPos.CENTER));
        grid.setAlignment(Pos.CENTER_LEFT);
    }
}
