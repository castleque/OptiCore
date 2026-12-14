package com.winx.ui;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.core.Os;
import com.winx.core.Privileges;
import com.winx.core.TaskRunner;
import com.winx.ui.components.FxProgress;
import com.winx.ui.components.Panel;
import com.winx.ui.components.TaskProgressPanel;
import com.winx.ui.components.ViewHeader;
import com.winx.ui.components.WinxDialog;
import com.winx.update.Installer;
import com.winx.update.Release;
import com.winx.update.Updater;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;

import static com.winx.core.L.tr;

/** «Обновление»: the installed version, the newest one, and a button that puts it in and restarts OptiCore. */
public final class UpdateView extends ScrollPane {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final AppContext ctx;
    private final Updater updater;
    private final Installer installer;
    private final BooleanSupplier transferring;
    private final Runnable exit;

    private final Label status = new Label();
    private final Label note = hint("");
    private final Button install = new Button();
    private final Button check = new Button(tr("[ ПРОВЕРИТЬ СЕЙЧАС ]"));
    private final HBox buttons = new HBox(10);
    private final Button asAdmin = new Button(tr("[ ПЕРЕЗАПУСТИТЬ ОТ ИМЕНИ АДМИНИСТРАТОРА ]"));
    private final TaskProgressPanel progress;
    private final VBox newsList = new VBox(18);
    private final Panel newsPanel = new Panel(tr("Что нового"), newsList);
    private boolean working;
    /** The result of the last attempt; shown instead of the usual line until something changes. */
    private String message;

    /** @param transferring true while files go to or from the phone; @param exit closes the program */
    UpdateView(AppContext ctx, Updater updater, Installer installer, BooleanSupplier transferring, Runnable exit) {
        this.ctx = ctx;
        this.updater = updater;
        this.installer = installer;
        this.transferring = transferring;
        this.exit = exit;
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        Label installed = new Label(tr("Установлена версия {0}", News.version()));
        installed.getStyleClass().add("bright");
        status.setWrapText(true);
        install.getStyleClass().add("primary");
        install.setOnAction(e -> install());
        check.setOnAction(e -> {
            message = null;
            updater.check();
        });
        asAdmin.setOnAction(e -> {
            if (Privileges.relaunchAsAdmin()) exit.run();
        });
        for (Button b : new Button[]{install, check, asAdmin}) {
            b.setMinWidth(USE_PREF_SIZE);
            b.managedProperty().bind(b.visibleProperty());
        }
        asAdmin.setVisible(false);
        buttons.getChildren().addAll(install, check, asAdmin);
        buttons.managedProperty().bind(buttons.visibleProperty());
        buttons.setAlignment(Pos.CENTER_LEFT);

        CheckBox auto = new CheckBox(tr("Проверять новые версии самостоятельно"));
        auto.setSelected(ctx.settings().ui.checkUpdates);
        auto.selectedProperty().addListener((o, a, v) -> {
            ctx.settings().ui.checkUpdates = v;
            ctx.saveSettings();
        });
        CheckBox tests = new CheckBox(tr("Получать тестовые версии"));
        tests.setSelected(ctx.settings().ui.testVersions);
        tests.selectedProperty().addListener((o, a, v) -> {
            ctx.settings().ui.testVersions = v;
            ctx.saveSettings();
            message = null;
            updater.check();
        });
        Panel main = new Panel(tr("Версия"), installed, status, buttons, note, auto,
                hint(tr("При запуске и раз в несколько часов OptiCore спрашивает у GitHub номер последней версии. О вас и вашем компьютере ничего не передаётся.")),
                tests, hint(tr("Тестовые версии выходят раньше обычных, но в них могут быть ошибки.")));
        main.setSpacing(12);

        progress = new TaskProgressPanel(() -> ctx.taskRunner().cancelCurrent());
        progress.setStoppingText(tr("Останавливаю…"));
        progress.managedProperty().bind(progress.visibleProperty());
        newsPanel.managedProperty().bind(newsPanel.visibleProperty());
        note.managedProperty().bind(note.textProperty().isNotEmpty());

        VBox content = new VBox(16, new ViewHeader(tr("Обновление"), tr("Новые версии ставятся прямо отсюда. Настройки и история остаются на месте.")),
                main, progress, newsPanel);
        content.getStyleClass().add("content");
        content.setMaxWidth(760);
        setContent(content);

        updater.onChange(() -> Platform.runLater(this::refresh));
        refresh();
        if (updater.state() == Updater.State.UNKNOWN && ctx.settings().ui.checkUpdates && installer.kind() != Installer.Kind.SOURCE) updater.check();
    }

    /** After a restart: tells how the update went. */
    void finished(boolean ok) {
        message = ok ? tr("[ OK ]  OptiCore обновлён до версии {0}", News.version())
                : tr("[ !! ]  Обновить не получилось: файлы программы были заняты. Осталась прежняя версия, она работает как раньше. Попробуйте ещё раз.");
        refresh();
    }

    private void refresh() {
        Release r = updater.release();
        boolean checking = updater.state() == Updater.State.CHECKING;
        boolean source = installer.kind() == Installer.Kind.SOURCE;
        status.setText(message != null ? message : switch (updater.state()) {
            case UNKNOWN -> tr("[ -- ]  Новые версии ещё не искали");
            case CHECKING -> tr("[ .. ]  Спрашиваю у GitHub…");
            case LATEST -> tr("[ OK ]  Это последняя версия. Проверено в {0}", updater.checkedAt().format(TIME));
            case AVAILABLE -> r != null && r.test() ? tr("[ ↑ ]  Вышла тестовая версия {0}", r.version()) : tr("[ ↑ ]  Вышла версия {0}", r == null ? "" : r.version());
            case FAILED -> "[ !! ]  " + updater.problem();
        });
        Release.Asset file = r == null ? null : installer.fileOf(r);
        install.setVisible(file != null && !source && !working);
        buttons.setVisible(!working);
        check.setDisable(checking);
        if (file != null) install.setText(tr("[ ОБНОВИТЬ ДО {0} · {1} ]", r.version(), Format.bytes(file.size())));
        progress.setVisible(working);
        note.setText(source ? tr("OptiCore запущен из исходного кода, поэтому обновляется вместе с ним.")
                : file != null ? (installer.kind() == Installer.Kind.DEB
                        ? tr("OptiCore скачает новую версию, система попросит пароль для установки. Потом программа закроется и сама откроется снова.")
                        : tr("OptiCore скачает новую версию, закроется и через несколько секунд сам откроется снова.")) : "");
        newsList.getChildren().setAll(updater.news().stream().map(e -> NewsDialog.entry(e, Integer.MAX_VALUE)).toList());
        newsPanel.setVisible(!updater.news().isEmpty());
    }

    private void install() {
        Release r = updater.release();
        if (r == null || working) return;
        if (transferring.getAsBoolean()) {
            WinxDialog.info(getScene().getWindow(), tr("Обновление"), tr("Сейчас идёт передача файлов на телефон или с него. Дождитесь её конца и нажмите ещё раз."));
            return;
        }
        FxProgress fx = new FxProgress(progress::update, lines -> { });
        message = null;
        progress.start(tr("Обновление до {0}", r.version()), 0);
        try {
            ctx.taskRunner().submit(tr("Обновление"), false,
                    (listener, token) -> installer.prepare(r, ctx.paths().dataDir(), listener, token, () -> Platform.runLater(progress::cannotStop)), fx)
                    .whenComplete((next, error) -> Platform.runLater(() -> ready(next, error)));
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(getScene().getWindow(), tr("Обновление"), e.getMessage());
            return;
        }
        working = true;
        asAdmin.setVisible(false);
        refresh();
    }

    private void ready(Installer.NextStart next, Throwable error) {
        if (error == null && next.go()) {
            progress.cannotStop();
            exit.run();
            return;
        }
        working = false;
        Throwable e = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        if (e instanceof CancellationException) {
            message = null;
        } else if (e instanceof Installer.NoAccessException) {
            boolean canAsk = !Os.LINUX && !ctx.admin();
            message = tr("[ !! ]  В папку программы нельзя записывать без прав администратора: {0}", Installer.folder());
            asAdmin.setVisible(canAsk);
        } else if (e instanceof Installer.ProblemException) {
            message = "[ !! ]  " + e.getMessage();
        } else {
            message = tr("[ !! ]  Обновить не получилось. Прежняя версия работает как раньше. Подробности в журнале программы (Настройки → Данные).");
        }
        refresh();
    }

    private static Label hint(String text) {
        Label l = new Label(text);
        l.getStyleClass().addAll("muted", "small");
        l.setWrapText(true);
        return l;
    }
}
