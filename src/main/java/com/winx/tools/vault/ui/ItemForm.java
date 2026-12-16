package com.winx.tools.vault.ui;

import com.winx.tools.vault.model.Kind;
import com.winx.tools.vault.model.VaultCheck;
import com.winx.tools.vault.model.VaultItem;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;

import static com.winx.core.L.tr;

/** Adding or changing one record. The kind chooses which fields show; nothing is saved until «Сохранить». */
final class ItemForm {

    private final Map<String, VBox> rows = new HashMap<>();
    private final Map<String, Label> problems = new HashMap<>();
    private final ComboBox<Kind> kind = new ComboBox<>();
    private final TextField title = new TextField();
    private final TextField login = new TextField();
    private final SecretField secret = new SecretField();
    private final TextField expiry = new TextField();
    private final SecretField cvv = new SecretField();
    private final TextField holder = new TextField();
    private final TextArea note = new TextArea();
    private final Label loginLabel = new Label();
    private final Label secretLabel = new Label();
    private final Label noteLabel = new Label();
    private VaultItem result;

    /** @return what to save, or null when cancelled */
    static VaultItem show(Window owner, VaultItem start) {
        return new ItemForm().open(owner, start);
    }

    private VaultItem open(Window owner, VaultItem start) {
        Stage stage = Dialogs.stage(owner, start.id() == 0 ? tr("Новая запись") : tr("Изменить запись"));
        VBox root = build(stage, start);
        title.requestFocus();
        Dialogs.showAndWait(stage, owner, root, 520);
        return result;
    }

    VBox build(Stage stage, VaultItem start) {
        kind.getItems().setAll(Kind.values());
        kind.setConverter(new StringConverter<>() {
            @Override public String toString(Kind k) { return k == null ? "" : k.label(); }
            @Override public Kind fromString(String s) { return null; }
        });
        kind.setValue(start.kind());
        kind.valueProperty().addListener((o, a, v) -> layout(v));

        title.setText(start.title());
        login.setText(start.login());
        secret.setText(start.secret());
        expiry.setText(start.expiry());
        expiry.setPromptText(tr("ММ/ГГ"));
        expiry.setPrefColumnCount(6);
        cvv.setText(start.cvv());
        cvv.setPromptText(tr("3 или 4 цифры, можно не вводить"));
        holder.setText(start.holder());
        holder.setPromptText(tr("как на карте, можно не вводить"));
        note.setText(start.note());
        note.setWrapText(true);
        note.setPrefRowCount(4);

        VBox root = new VBox(10, Dialogs.title(start.id() == 0 ? tr("НОВАЯ ЗАПИСЬ") : tr("ИЗМЕНИТЬ ЗАПИСЬ")),
                row("kind", new Label(tr("Вид")), kind),
                row("title", new Label(tr("Название")), title),
                row("login", loginLabel, login),
                row("expiry", new Label(tr("Срок действия")), expiry),
                row("cvv", new Label("CVV"), cvv),
                row("secret", secretLabel, secret),
                row("holder", new Label(tr("Владелец")), holder),
                row("note", noteLabel, note));

        Button cancel = new Button(tr("[ ОТМЕНА ]"));
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());
        Button save = new Button(tr("[ СОХРАНИТЬ ]"));
        save.getStyleClass().add("primary");
        save.setOnAction(e -> {
            VaultItem i = read(start);
            VaultCheck.Result r = VaultCheck.item(i, YearMonth.now());
            problems.forEach((f, l) -> {
                String text = r.errors().containsKey(f) ? r.errors().get(f) : r.warnings().get(f);
                l.setText(text == null ? "" : (r.errors().containsKey(f) ? "[ !! ]  " : "") + text);
                l.setVisible(text != null);
                l.setManaged(text != null);
            });
            if (!r.ok()) return;
            if (!r.warnings().isEmpty() && save.getUserData() == null) {
                save.setUserData(Boolean.TRUE); // the second press saves anyway
                save.setText(tr("[ ВСЁ РАВНО СОХРАНИТЬ ]"));
                return;
            }
            result = i;
            stage.close();
        });
        HBox actions = new HBox(8, cancel, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        root.getChildren().add(actions);
        layout(start.kind());
        return root;
    }

    private VBox row(String field, Label label, Node control) {
        Label problem = new Label();
        problem.getStyleClass().addAll("bright", "small");
        problem.setWrapText(true);
        problem.setVisible(false);
        problem.setManaged(false);
        problems.put(field, problem);
        VBox box = new VBox(4, label, control, problem);
        rows.put(field, box);
        return box;
    }

    /** Shows the fields of the kind and names them for it. */
    private void layout(Kind k) {
        boolean card = k == Kind.CARD;
        visible("login", k != Kind.NOTE);
        visible("secret", k != Kind.NOTE);
        visible("expiry", card);
        visible("cvv", card);
        visible("holder", card);
        loginLabel.setText(switch (k) {
            case CARD -> tr("Номер карты");
            case PASSWORD -> tr("Логин или почта");
            default -> tr("Поле");
        });
        login.setPromptText(card ? "0000 0000 0000 0000" : "");
        secretLabel.setText(switch (k) {
            case CARD -> tr("PIN, можно не вводить");
            case PASSWORD -> tr("Пароль");
            default -> tr("Секрет");
        });
        noteLabel.setText(k == Kind.NOTE ? tr("Текст заметки") : tr("Заметка, можно не вводить"));
        if (rows.get("kind").getScene() != null) rows.get("kind").getScene().getWindow().sizeToScene();
    }

    private void visible(String field, boolean on) {
        rows.get(field).setVisible(on);
        rows.get(field).setManaged(on);
    }

    /** Fields of other kinds are dropped, so a card turned into a note keeps no number. */
    private VaultItem read(VaultItem start) {
        Kind k = kind.getValue();
        boolean card = k == Kind.CARD;
        boolean note1 = k == Kind.NOTE;
        return new VaultItem(start.id(), k, title.getText().strip(),
                note1 ? "" : login.getText().strip(),
                note1 ? "" : secret.getText(),
                card ? expiry.getText().strip() : "",
                card ? holder.getText().strip() : "",
                card ? cvv.getText().strip() : "",
                note.getText(), start.updated());
    }
}
