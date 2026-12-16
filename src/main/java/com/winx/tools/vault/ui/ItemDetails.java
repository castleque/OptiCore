package com.winx.tools.vault.ui;

import com.winx.tools.vault.model.Kind;
import com.winx.tools.vault.model.VaultItem;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** One record field by field. Secrets show as dots until «ПОКАЗАТЬ»; each field can be copied. */
final class ItemDetails {

    private ItemDetails() {}

    static void show(Window owner, VaultItem i, Consumer<String> copy) {
        Stage stage = Dialogs.stage(owner, i.title());
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        int[] row = {0};
        boolean card = i.kind() == Kind.CARD;
        add(grid, row, tr("Вид"), i.kind().label(), false, copy);
        add(grid, row, card ? tr("Номер карты") : i.kind() == Kind.PASSWORD ? tr("Логин или почта") : tr("Поле"), i.login(), card, copy);
        add(grid, row, tr("Срок действия"), i.expiry(), false, copy);
        add(grid, row, "CVV", i.cvv(), true, copy);
        add(grid, row, card ? "PIN" : i.kind() == Kind.PASSWORD ? tr("Пароль") : tr("Секрет"), i.secret(), true, copy);
        add(grid, row, tr("Владелец"), i.holder(), false, copy);
        add(grid, row, tr("Заметка"), i.note(), false, copy);
        add(grid, row, tr("Изменено"), i.updated(), false, null);

        Button close = new Button(tr("[ ЗАКРЫТЬ ]"));
        close.setCancelButton(true);
        close.setDefaultButton(true);
        close.setOnAction(e -> stage.close());
        HBox actions = new HBox(close);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox root = new VBox(12, Dialogs.title(i.title().toUpperCase()), grid,
                Dialogs.hint(tr("Скопированное сотрётся из буфера обмена через 30 секунд и не попадёт в историю.")), actions);
        Dialogs.showAndWait(stage, owner, root, 560);
    }

    private static void add(GridPane grid, int[] row, String name, String value, boolean secret, Consumer<String> copy) {
        if (value == null || value.isEmpty()) return;
        Label n = new Label(name);
        n.getStyleClass().add("muted");
        Label v = new Label(secret ? dots(value) : value);
        v.setWrapText(true);
        v.getStyleClass().add("file-name");
        GridPane.setHgrow(v, Priority.ALWAYS);
        HBox tools = new HBox(6);
        if (secret) {
            Button eye = new Button(tr("ПОКАЗАТЬ"));
            eye.getStyleClass().add("clip-button");
            eye.setOnAction(e -> {
                boolean show = v.getText().equals(dots(value));
                v.setText(show ? value : dots(value));
                eye.setText(show ? tr("СКРЫТЬ") : tr("ПОКАЗАТЬ"));
            });
            tools.getChildren().add(eye);
        }
        if (copy != null) {
            Button c = new Button(tr("КОПИРОВАТЬ"));
            c.getStyleClass().add("clip-button");
            c.setOnAction(e -> {
                copy.accept(value);
                c.setText(tr("СКОПИРОВАНО"));
            });
            tools.getChildren().add(c);
        }
        grid.addRow(row[0]++, n, v, tools);
    }

    static String dots(String s) {
        return "•".repeat(Math.min(Math.max(s.length(), 3), 12));
    }
}
