package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.Elevated;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.network.logic.Diagnosis;
import com.winx.tools.network.logic.LatencyTest;
import com.winx.tools.network.logic.NetDiagnose;
import com.winx.tools.network.logic.NetFixes;
import com.winx.tools.network.logic.WifiInfo;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** "Where is the problem" tab: the chain computer → Wi-Fi → router → internet → DNS, a verdict and quick fixes. */
final class DiagnosePane extends VBox {

    private final AppContext ctx;
    private final Consumer<Boolean> busyChanged;
    private final Button start = new Button(tr("[ НАЙТИ ПРОБЛЕМУ ]"));
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final Label status = NetUi.text("", "result-line");
    private final VBox result = new VBox(14);
    private final Button flush = new Button(tr("[ ОЧИСТИТЬ КЭШ DNS ]"));
    private final Button reset = new Button(tr("[ СБРОСИТЬ СЕТЬ WINDOWS ]"));
    private final Label fixStatus = NetUi.text("", "result-line");

    DiagnosePane(AppContext ctx, Consumer<Boolean> busyChanged) {
        super(14);
        this.ctx = ctx;
        this.busyChanged = busyChanged;
        start.getStyleClass().add("primary");
        start.setOnAction(e -> run());
        stop.setOnAction(e -> ctx.taskRunner().cancelCurrent());
        stop.setManaged(false);
        stop.setVisible(false);
        for (Button b : new Button[]{start, stop, flush, reset}) b.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(10, start, stop);
        row.setAlignment(Pos.CENTER_LEFT);
        for (Label l : new Label[]{status, fixStatus}) {
            l.managedProperty().bind(l.textProperty().isNotEmpty());
            l.visibleProperty().bind(l.managedProperty());
        }
        getChildren().addAll(NetUi.notice(tr("[ i ]  Проверяет по очереди Wi-Fi, роутер, интернет и DNS и говорит, где тормозит. Занимает 5–10 секунд и почти не тратит трафик.")), row, status, result, fixesPanel());
    }

    /** Buttons for the two fixes that help most often, each with the case it is for. */
    private Panel fixesPanel() {
        flush.setOnAction(e -> flushDns());
        reset.setOnAction(e -> resetNetwork());
        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(8);
        g.addRow(0, flush, NetUi.text(tr("Если какой-то сайт перестал открываться или открывается старая версия. Безопасно, права администратора не нужны."), "muted"));
        if (!com.winx.core.Os.LINUX) g.addRow(1, reset, NetUi.text(tr("Если интернета нет, хотя роутер работает, или после VPN и «ускорителей». Возвращает настройки Winsock и TCP/IP к стандартным. Нужны права администратора и перезагрузка."), "muted"));
        return new Panel(tr("Быстрые исправления"), g, fixStatus);
    }

    /** Checks the way to the internet step by step and shows which step is being checked. */
    private void run() {
        String server = ctx.settings().network.server;
        CompletableFuture<NetDiagnose.Check> f;
        try {
            f = ctx.taskRunner().submit(tr("Поиск проблемы"), false,
                    (listener, token) -> NetDiagnose.run(server, token,
                            step -> Platform.runLater(() -> status.setText(tr("[ .. ] Проверяю: {0}…", step)))),
                    ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            return;
        }
        setBusy(true);
        result.getChildren().clear();
        f.whenComplete((c, err) -> Platform.runLater(() -> {
            setBusy(false);
            if (err == null) {
                status.setText("");
                show(c);
                ctx.actionLog().append("network", tr("Поиск проблемы: {0}", c.verdict().where().title()));
                return;
            }
            Throwable cause = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
            if (cause instanceof CancellationException) {
                status.setText(tr("[ -- ] Проверка остановлена."));
            } else {
                AppLog.error("Diagnosis failed", cause);
                status.setText(tr("[ ERR ] Проверка не удалась: {0}", cause.getMessage()));
            }
        }));
    }

    private void setBusy(boolean busy) {
        start.setDisable(busy);
        flush.setDisable(busy);
        reset.setDisable(busy);
        stop.setManaged(busy);
        stop.setVisible(busy);
        busyChanged.accept(busy);
    }

    /** Draws the chain "Wi-Fi → router → internet" with a mark for each link, then the conclusion. */
    private void show(NetDiagnose.Check c) {
        Diagnosis.Verdict v = c.verdict();
        GridPane chain = new GridPane();
        chain.setHgap(14);
        chain.setVgap(6);
        int row = 0;
        WifiInfo w = c.wifi();
        if (w != null) {
            chain.addRow(row++, NetUi.mark(!w.weak()), NetUi.label("WI-FI", "secondary"), NetUi.text(tr("«{0}» · сигнал {1}%{2}{3}{4}{5}{6}", w.ssid(), w.signalPct(), w.rssi() == null ? "" : " (" + w.rssi() + " dBm)", w.bandLabel() == null ? "" : " · " + w.bandLabel(), w.channel() == null ? "" : tr(" · канал {0}", w.channel()), w.radio() == null ? "" : " · " + w.radio(), w.rxMbps() == null ? "" : tr(" · связь с роутером {0} Мбит/с", Math.round(w.rxMbps()))), "summary-total"));
        } else {
            chain.addRow(row++, NetUi.label("[ -- ]", "muted"), NetUi.label(tr("СЕТЬ"), "secondary"),
                    NetUi.text(tr("кабель или Windows не сообщает данные Wi-Fi"), "muted"));
        }
        LatencyTest.Result r = c.router();
        Boolean routerOk = c.gateway() == null ? null : r == null || r.failed() ? Boolean.FALSE
                : r.medianMs() <= 15 && r.lossPct() < 2 && r.jitterMs() <= 10;
        chain.addRow(row++, c.gateway() != null && (r == null || r.failed()) ? NetUi.label("[ ?? ]", "muted") : NetUi.mark(routerOk),
                NetUi.label(tr("РОУТЕР"), "secondary"), NetUi.text(c.gateway() == null ? tr("не найден — компьютер не подключён к сети")
                        : r == null || r.failed() ? tr("{0} · не отвечает на пинг (многие роутеры так настроены)", c.gateway())
                        : tr("{0} · {1} · разброс {2} · потери {3}", c.gateway(), NetUi.ms(r.medianMs()), NetUi.ms(r.jitterMs()), NetUi.pct(r.lossPct())), "summary-total"));
        LatencyTest.Result n = c.net();
        Boolean netOk = n.failed() ? null : n.medianMs() <= 100 && n.lossPct() < 2 && n.jitterMs() <= 30;
        chain.addRow(row++, NetUi.mark(netOk), NetUi.label(tr("ИНТЕРНЕТ"), "secondary"), NetUi.text(n.failed() ? tr("сервер теста не отвечает")
                : tr("{0} · разброс {1} · потери {2}{3}", NetUi.ms(n.medianMs()), NetUi.ms(n.jitterMs()), NetUi.pct(n.lossPct()), c.place() == null ? "" : tr(" · через {0}", c.place().fullLabel())), "summary-total"));
        Boolean dnsOk = c.dnsServer() == null || c.dnsMs() == null ? null : c.dnsMs() <= 300;
        chain.addRow(row, NetUi.mark(dnsOk), NetUi.label("DNS", "secondary"), NetUi.text(c.dnsServer() == null ? tr("не найден")
                : c.dnsServer() + " · " + (c.dnsMs() == null ? tr("не отвечает") : tr("ответ за {0}", NetUi.ms(c.dnsMs()))), "summary-total"));

        Label title = NetUi.label(v.where().title().toUpperCase(Locale.ROOT), "metric-big");
        VBox verdict = new VBox(6, title);
        for (String note : v.notes()) verdict.getChildren().add(NetUi.text(note, "secondary"));
        if (!v.advice().isEmpty()) {
            verdict.getChildren().addAll(NetUi.divider(), NetUi.label(tr("ЧТО СДЕЛАТЬ"), "muted", "small"));
            int i = 1;
            for (String a : v.advice()) verdict.getChildren().add(NetUi.text(i++ + ".  " + a, "summary-total"));
        }
        result.getChildren().setAll(new Panel(tr("Цепочка"), chain), new Panel(tr("Итог"), verdict));
    }

    // ================================================================== fixes

    private void flushDns() {
        flush.setDisable(true);
        CompletableFuture.supplyAsync(() -> {
            try {
                return NetFixes.flushDns();
            } catch (InterruptedException e) {
                return false;
            }
        }).thenAccept(ok -> Platform.runLater(() -> {
            flush.setDisable(false);
            fixStatus.setText(ok ? tr("[ OK ] Кэш DNS очищен.") : tr("[ ERR ] Не удалось очистить кэш DNS."));
            if (ok) ctx.actionLog().append("network", tr("Очищен кэш DNS"));
        }));
    }

    /** Puts Winsock and TCP/IP back to the standard state. Needs administrator rights and a restart. */
    private void resetNetwork() {
        if (!WinxDialog.confirm(window(), tr("Сбросить сеть Windows?"),
                tr("Настройки Winsock и TCP/IP вернутся к стандартным, кэш DNS очистится. Это помогает, когда интернета нет из-за испорченных настроек (VPN, «ускорители», вирусы).\n\nСтатические IP-адреса, если вы их задавали вручную, придётся ввести снова. Windows попросит права администратора. После сброса нужно перезагрузить компьютер."),
                tr("СБРОСИТЬ"), true)) {
            return;
        }
        reset.setDisable(true);
        fixStatus.setText(tr("[ .. ] Сбрасываю… подтвердите запрос Windows."));
        CompletableFuture.supplyAsync(() -> {
            try {
                return Elevated.run(NetFixes.resetCommand(), 60_000);
            } catch (InterruptedException e) {
                return -1;
            }
        }).thenAccept(code -> Platform.runLater(() -> {
            reset.setDisable(false);
            if (code == Elevated.DECLINED) {
                fixStatus.setText(tr("[ -- ] Сброс отменён: права администратора не получены."));
            } else {
                fixStatus.setText(tr("[ OK ] Сеть сброшена. Перезагрузите компьютер, чтобы изменения вступили в силу."));
                ctx.actionLog().append("network", tr("Сброс сети Windows (Winsock, TCP/IP), код {0}", code));
            }
        }));
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
