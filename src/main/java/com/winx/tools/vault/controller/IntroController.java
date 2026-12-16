package com.winx.tools.vault.controller;

import com.winx.tools.vault.model.VaultCheck;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.Map;

import static com.winx.core.L.tr;

/** vault-intro.fxml: tells what «Сейф» is before it is used, then makes the account. */
public final class IntroController {

    @FXML private Label title, what, warning, nameLabel, passwordLabel, againLabel, nameError, passwordError, againError, status;
    @FXML private VBox points;
    @FXML private TextField name;
    @FXML private PasswordField password, again;
    @FXML private Button create;
    private VaultHost host;

    @FXML
    private void initialize() {
        title.setText(tr("СЕЙФ"));
        what.setText(tr("Место под паролем для того, что нельзя терять и нельзя показывать: пароли, данные карт, важные заметки."));
        for (String p : new String[]{
                tr("· Пароли и логины от сайтов и программ."),
                tr("· Карты: номер, срок, CVV, PIN и владелец."),
                tr("· Заметки: ответы на секретные вопросы, коды восстановления."),
                tr("· Всё, кроме названий, зашифровано. Скопированный пароль сам сотрётся из буфера обмена через 30 секунд и не попадёт в историю."),
                tr("· Сейф сам закрывается, когда вы им не пользуетесь.")}) {
            Label l = new Label(p);
            l.setWrapText(true);
            points.getChildren().add(l);
        }
        warning.setText(tr("[ !! ]  Пароль сейфа не восстановить. Если его забыть, записи будет не открыть никак — даже нам."));
        nameLabel.setText(tr("Имя"));
        passwordLabel.setText(tr("Пароль — не короче {0} знаков", VaultCheck.MIN_PASSWORD));
        againLabel.setText(tr("Пароль ещё раз"));
        create.setText(tr("[ СОЗДАТЬ СЕЙФ ]"));
        name.setText(System.getProperty("user.name", ""));
    }

    public void init(VaultHost host) {
        this.host = host;
    }

    @FXML
    private void create() {
        char[] p = password.getText().toCharArray();
        char[] a = again.getText().toCharArray();
        VaultCheck.Result r = VaultCheck.account(name.getText(), p, a);
        java.util.Arrays.fill(a, '\0');
        show(r.errors());
        if (!r.ok()) {
            java.util.Arrays.fill(p, '\0');
            return;
        }
        create.setDisable(true);
        status.setText(tr("Создаю сейф…"));
        String n = name.getText();
        password.clear();
        again.clear();
        host.session().run(() -> {
            host.session().vault().create(n, p);
            return null;
        }, x -> host.opened(), e -> {
            create.setDisable(false);
            status.setText(tr("Не получилось создать сейф: {0}", e.getMessage()));
        });
    }

    private void show(Map<String, String> errors) {
        set(nameError, errors.get("name"));
        set(passwordError, errors.get("password"));
        set(againError, errors.get("again"));
    }

    static void set(Label l, String text) {
        l.setText(text == null ? "" : text);
        l.setVisible(text != null);
        l.setManaged(text != null);
    }
}
