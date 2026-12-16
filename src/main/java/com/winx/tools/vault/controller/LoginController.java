package com.winx.tools.vault.controller;

import com.winx.tools.vault.Vault;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.util.Duration;

import static com.winx.core.L.tr;

/** vault-login.fxml: opens a locked «Сейф». One message for any mistake; a pause after five. */
public final class LoginController {

    @FXML private Label title, hint, nameLabel, passwordLabel, error, status;
    @FXML private TextField name;
    @FXML private PasswordField password;
    @FXML private Button open;
    private VaultHost host;
    private Timeline countdown;

    @FXML
    private void initialize() {
        title.setText(tr("СЕЙФ ЗАКРЫТ"));
        hint.setText(tr("Введите имя и пароль сейфа, чтобы увидеть записи."));
        nameLabel.setText(tr("Имя"));
        passwordLabel.setText(tr("Пароль"));
        open.setText(tr("[ ОТКРЫТЬ ]"));
        error.setText("");
    }

    public void init(VaultHost host, String username) {
        this.host = host;
        name.setText(username == null ? "" : username);
        (name.getText().isEmpty() ? name : password).requestFocus();
        if (host.session().vault().waitSeconds() > 0) pause();
    }

    @FXML
    private void open() {
        if (open.isDisabled()) return;
        char[] p = password.getText().toCharArray();
        password.clear();
        open.setDisable(true);
        status.setText(tr("Проверяю…"));
        String n = name.getText();
        host.session().run(() -> host.session().vault().unlock(n, p), answer -> {
            status.setText("");
            switch (answer) {
                case OPEN -> host.opened();
                case WRONG -> {
                    open.setDisable(false);
                    error.setText(tr("Неверное имя или пароль."));
                    password.requestFocus();
                }
                case WAIT -> pause();
            }
        }, e -> {
            open.setDisable(false);
            error.setText(tr("Сейф не открылся: {0}", e.getMessage()));
        });
    }

    /** Counts down the seconds of the lockout; the button stays off until then. */
    private void pause() {
        Vault v = host.session().vault();
        open.setDisable(true);
        if (countdown != null) countdown.stop();
        countdown = new Timeline(new KeyFrame(Duration.ZERO, e -> {
            long left = v.waitSeconds();
            if (left > 0) {
                error.setText(tr("Слишком много неверных попыток. Попробуйте через {0} с.", left));
            } else {
                countdown.stop();
                error.setText(tr("Неверное имя или пароль."));
                open.setDisable(false);
                password.requestFocus();
            }
        }), new KeyFrame(Duration.millis(250)));
        countdown.setCycleCount(Timeline.INDEFINITE);
        countdown.play();
    }
}
