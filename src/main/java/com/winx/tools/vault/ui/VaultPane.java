package com.winx.tools.vault.ui;

import com.winx.AppContext;
import com.winx.core.Settings;
import com.winx.tools.vault.VaultSession;
import com.winx.tools.vault.controller.IntroController;
import com.winx.tools.vault.controller.LoginController;
import com.winx.tools.vault.controller.VaultHost;
import com.winx.tools.vault.model.VaultCheck;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.WinxDialog;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.input.InputEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/**
 * The tab «Сейф» of the clipboard tool. Shows the first look, the login or the records, whichever
 * fits, and goes back to the login when it locks.
 */
public final class VaultPane extends VBox implements VaultHost {

    private final AppContext ctx;
    private final VaultSession session;
    private final Consumer<String> copySecret;
    private final Timeline idle;
    private VaultScreen screen;
    /** Text from the history waiting for the password, to go into the form right after. */
    private String waiting;

    public VaultPane(AppContext ctx, VaultSession session, Consumer<String> copySecret) {
        super(14);
        this.ctx = ctx;
        this.session = session;
        this.copySecret = copySecret;
        addEventFilter(InputEvent.ANY, e -> session.touch());
        idle = new Timeline(new KeyFrame(Duration.seconds(10), e -> {
            if (session.lockIfIdle(ctx.settings().clipboard.vaultLockMinutes)) refresh();
        }));
        idle.setCycleCount(Timeline.INDEFINITE);
        sceneProperty().addListener((o, a, s) -> {
            if (s == null) idle.stop();
            else idle.play();
        });
        refresh();
    }

    @Override
    public VaultSession session() {
        return session;
    }

    @Override
    public void opened() {
        session.touch();
        refresh();
    }

    /** A text from the history: «В сейф». Opens the form now, or after the password. */
    public void offer(String text) {
        waiting = text;
        if (session.vault().isOpen() && screen != null) {
            String t = waiting;
            waiting = null;
            screen.add(t);
        }
    }

    /** Shows what fits the state of «Сейф» now. */
    public void refresh() {
        screen = null;
        getChildren().setAll(Dialogs.hint(tr("Открываю сейф…")));
        session.run(() -> session.vault().prepare() ? session.vault().username() : null, user -> {
            try {
                if (session.vault().isOpen()) showRecords();
                else if (user == null) showIntro();
                else showLogin(user);
            } catch (RuntimeException | LinkageError e) { // the screen itself did not load
                com.winx.core.AppLog.error("«Сейф»", e);
                getChildren().setAll(Dialogs.hint(tr("Сейф не открывается: {0}", e.toString())));
            }
        }, e -> getChildren().setAll(Dialogs.hint(tr("Сейф не открывается: {0}", e.getMessage()))));
    }

    private void showIntro() {
        FXMLLoader l = load("vault-intro.fxml");
        l.<IntroController>getController().init(this);
        Button restore = restoreButton();
        getChildren().setAll(l.<Parent>getRoot(), new Label(" "), new HBox(10, new Label(tr("Уже есть резервная копия сейфа?")), restore));
    }

    private void showLogin(String user) {
        FXMLLoader l = load("vault-login.fxml");
        l.<LoginController>getController().init(this, user);
        getChildren().setAll(l.<Parent>getRoot(), new Label(" "), restoreButton());
    }

    private static FXMLLoader load(String name) {
        FXMLLoader l = new FXMLLoader(VaultPane.class.getResource("/com/winx/tools/vault/" + name));
        try {
            l.load();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return l;
    }

    private void showRecords() {
        Settings.Clipboard s = ctx.settings().clipboard;
        screen = new VaultScreen(session, copySecret);
        VBox.setVgrow(screen, Priority.ALWAYS);

        Label who = new Label(tr("Сейф открыт · {0}", session.vault().user()));
        who.getStyleClass().add("bright");
        ComboBox<Integer> lock = new ComboBox<>();
        lock.getItems().setAll(Settings.Clipboard.VAULT_LOCK);
        lock.setConverter(new StringConverter<>() {
            @Override public String toString(Integer m) { return m == null ? "" : m == 0 ? tr("только вручную") : tr("через {0} мин без действий", m); }
            @Override public Integer fromString(String t) { return null; }
        });
        lock.setValue(s.vaultLockMinutes);
        lock.valueProperty().addListener((o, a, v) -> {
            s.vaultLockMinutes = v;
            ctx.saveSettings();
        });
        Button close = new Button(tr("[ ЗАКРЫТЬ СЕЙФ ]"));
        close.getStyleClass().add("primary");
        close.setOnAction(e -> {
            session.vault().lock();
            refresh();
        });
        HBox top = VaultScreen.spread(who, new Label(tr("Закрывать")), lock, close);

        Button report = new Button(tr("[ СВОДКА ]"));
        report.setOnAction(e -> screen.report());
        Button password = new Button(tr("[ СМЕНИТЬ ПАРОЛЬ ]"));
        password.setOnAction(e -> changePassword());
        Button backup = new Button(tr("[ РЕЗЕРВНАЯ КОПИЯ ]"));
        backup.setOnAction(e -> backup());
        FlowPane more = new FlowPane(8, 8, report, password, backup, restoreButton());
        more.setAlignment(Pos.CENTER_LEFT);

        getChildren().setAll(top, screen, more);
        if (waiting != null) {
            String t = waiting;
            waiting = null;
            screen.add(t);
        }
    }

    private Button restoreButton() {
        Button b = new Button(tr("[ ВОССТАНОВИТЬ ИЗ КОПИИ ]"));
        b.setOnAction(e -> restore());
        return b;
    }

    private void backup() {
        FileChooser fc = new FileChooser();
        fc.setTitle(tr("Резервная копия сейфа"));
        fc.setInitialFileName("opticore-vault-" + LocalDate.now() + ".db");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(tr("Копия сейфа"), "*.db"));
        File f = fc.showSaveDialog(getScene().getWindow());
        if (f == null) return;
        session.run(() -> {
            java.nio.file.Files.deleteIfExists(f.toPath()); // SQLite writes the copy over nothing
            session.vault().db().backupTo(f.toPath());
            return null;
        }, x -> WinxDialog.info(getScene().getWindow(), tr("Резервная копия"),
                tr("Копия сохранена: {0}\nЗаписи в ней зашифрованы — открыть их можно только паролем сейфа, который был в момент копии.", f)),
                e -> WinxDialog.info(getScene().getWindow(), tr("Резервная копия"), tr("Копия не сохранилась: {0}", e.getMessage())));
    }

    private void restore() {
        FileChooser fc = new FileChooser();
        fc.setTitle(tr("Восстановить сейф из копии"));
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(tr("Копия сейфа"), "*.db"));
        File f = fc.showOpenDialog(getScene().getWindow());
        if (f == null) return;
        if (!WinxDialog.confirm(getScene().getWindow(), tr("Восстановить сейф"),
                tr("Все записи сейфа заменятся записями из копии «{0}». То, что добавлено после копии, пропадёт. Потом сейф попросит пароль, который был в момент копии.", f.getName()),
                tr("Восстановить"), true)) return;
        session.run(() -> {
            session.vault().restore(f.toPath());
            return null;
        }, x -> refresh(), e -> WinxDialog.info(getScene().getWindow(), tr("Восстановить сейф"),
                tr("Это не копия сейфа OptiCore, или файл повреждён. Ничего не изменилось.")));
    }

    private void changePassword() {
        Stage stage = Dialogs.stage(getScene().getWindow(), tr("Сменить пароль"));
        PasswordField old = new PasswordField();
        PasswordField fresh = new PasswordField();
        PasswordField again = new PasswordField();
        Label problem = new Label();
        problem.getStyleClass().add("bright");
        problem.setWrapText(true);
        Button cancel = new Button(tr("[ ОТМЕНА ]"));
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> stage.close());
        Button save = new Button(tr("[ СМЕНИТЬ ]"));
        save.getStyleClass().add("primary");
        save.setDefaultButton(true);
        save.setOnAction(e -> {
            Map<String, String> errors = new HashMap<>();
            char[] f = fresh.getText().toCharArray();
            char[] a = again.getText().toCharArray();
            VaultCheck.password(f, a, errors);
            java.util.Arrays.fill(a, '\0');
            if (!errors.isEmpty()) {
                problem.setText(errors.values().iterator().next());
                java.util.Arrays.fill(f, '\0');
                return;
            }
            char[] o = old.getText().toCharArray();
            save.setDisable(true);
            problem.setText(tr("Перешифровываю записи…"));
            session.run(() -> session.vault().changePassword(o, f), ok -> {
                if (ok) {
                    stage.close();
                    WinxDialog.info(getScene().getWindow(), tr("Сменить пароль"), tr("Пароль сменён, все записи зашифрованы заново."));
                } else {
                    save.setDisable(false);
                    problem.setText(tr("Старый пароль неверный."));
                }
            }, ex -> {
                save.setDisable(false);
                problem.setText(tr("Не получилось: {0}", ex.getMessage()));
            });
        });
        HBox actions = new HBox(8, cancel, save);
        actions.setAlignment(Pos.CENTER_RIGHT);
        VBox root = new VBox(10, Dialogs.title(tr("СМЕНИТЬ ПАРОЛЬ")),
                field(tr("Старый пароль"), old), field(tr("Новый пароль — не короче {0} знаков", VaultCheck.MIN_PASSWORD), fresh),
                field(tr("Новый пароль ещё раз"), again), problem,
                Dialogs.hint(tr("Старые резервные копии останутся под старым паролем.")), actions);
        Dialogs.showAndWait(stage, getScene().getWindow(), root, 440);
    }

    private static Node field(String label, Node control) {
        return new VBox(4, new Label(label), control);
    }
}
