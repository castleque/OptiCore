package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.network.logic.CloudflareBackend;
import com.winx.tools.network.logic.ConnectionMonitor;
import com.winx.tools.network.logic.ConnectionType;
import com.winx.tools.network.logic.LocalNet;
import com.winx.tools.network.logic.NetHistory;
import com.winx.ui.components.LineGraph;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** Monitor tab: a ping a second for minutes, to catch drops and spikes a single test misses. */
final class MonitorPane extends VBox {

    private static final int[] MINUTES = {1, 5, 15, 30, 60, 0};
    private static final int MAX_EVENTS = 200;

    private final AppContext ctx;
    private final NetHistory history;
    private final Consumer<Boolean> busyChanged;
    private final Runnable saved;
    private final ComboBox<String> length = new ComboBox<>();
    private final Button start = new Button(tr("[ НАЧАТЬ МОНИТОРИНГ ]"));
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final Label elapsed = NetUi.label("—", "summary-total");
    private final Label now = NetUi.label("—", "summary-total");
    private final Label median = NetUi.label("—", "summary-total");
    private final Label loss = NetUi.label("—", "summary-total");
    private final Label spikes = NetUi.label("—", "summary-total");
    private final Label outages = NetUi.label("—", "summary-total");
    private final Label router = NetUi.label("—", "summary-total");
    private final LineGraph graph = new LineGraph();
    private final VBox events = new VBox(2);
    private final Label status = NetUi.text("", "result-line");
    private final VBox result = new VBox(10);

    // live state, on the FX thread
    private final List<double[]> points = new ArrayList<>();
    private ConnectionMonitor.Spikes tracker = new ConnectionMonitor.Spikes();
    private int sent;
    private int lostCount;
    private int spikeCount;
    private int outageCount;
    private int lostRun;
    private double lostSince;
    private boolean routerSilentInRun;
    private boolean routerAnswers;
    private int durationSec;

    MonitorPane(AppContext ctx, NetHistory history, Consumer<Boolean> busyChanged, Runnable saved) {
        super(14);
        this.ctx = ctx;
        this.history = history;
        this.busyChanged = busyChanged;
        this.saved = saved;
        for (int m : MINUTES) length.getItems().add(m == 0 ? tr("до остановки") : tr("{0} мин", m));
        int saved0 = ctx.settings().network.monitorMinutes;
        for (int i = 0; i < MINUTES.length; i++) if (MINUTES[i] == saved0) length.getSelectionModel().select(i);
        start.getStyleClass().add("primary");
        start.setOnAction(e -> run());
        stop.setOnAction(e -> ctx.taskRunner().cancelCurrent());
        stop.setManaged(false);
        stop.setVisible(false);
        for (Button b : new Button[]{start, stop}) b.setMinWidth(Region.USE_PREF_SIZE);
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());
        HBox row = new HBox(10, NetUi.label(tr("ДЛИТЕЛЬНОСТЬ"), "muted"), length, start, stop);
        row.setAlignment(Pos.CENTER_LEFT);

        GridPane live = new GridPane();
        live.setHgap(14);
        live.setVgap(6);
        live.addRow(0, NetUi.label(tr("ПРОШЛО"), "muted"), elapsed, NetUi.label(tr("ПИНГ СЕЙЧАС"), "muted"), now,
                NetUi.label(tr("ОБЫЧНЫЙ ПИНГ"), "muted"), median, NetUi.label(tr("ДО РОУТЕРА"), "muted"), router);
        live.addRow(1, NetUi.label(tr("ПОТЕРИ"), "muted"), loss, NetUi.label(tr("СКАЧКИ"), "muted"), spikes,
                NetUi.label(tr("ОБРЫВЫ"), "muted"), outages);
        graph.reset(60, "ms");
        Label caption = NetUi.text(tr("Пинг до интернета раз в секунду. Потерянные ответы рисуются пиком до {0} ms. Обрыв — {1} и больше секунд подряд без ответа; скачок — пинг вдвое выше обычного и на 80+ ms.", ConnectionMonitor.TIMEOUT_MS, ConnectionMonitor.OUTAGE_SECONDS), "muted");
        getChildren().addAll(NetUi.notice(tr("[ i ]  Пингует интернет и роутер раз в секунду, чтобы поймать обрывы и скачки, которые разовый тест не видит. Трафика почти нет — можно работать и играть дальше.")),
                row, new Panel(tr("Сейчас"), live, graph, caption), status, result, new Panel(tr("События"), events));
        events.getChildren().add(NetUi.label(tr("Событий пока нет."), "muted"));
    }

    /** Watches the connection for the chosen time and draws every answer as it comes. */
    private void run() {
        int idx = Math.max(0, length.getSelectionModel().getSelectedIndex());
        ctx.settings().network.monitorMinutes = MINUTES[idx];
        ctx.saveSettings();
        durationSec = MINUTES[idx] * 60;
        String server = ctx.settings().network.server;
        CompletableFuture<ConnectionMonitor.Result> f;
        try {
            f = ctx.taskRunner().submit(tr("Мониторинг соединения"), false, (listener, token) -> {
                String gw = LocalNet.gateway();
                String conn = ConnectionType.detect();
                try (CloudflareBackend b = new CloudflareBackend(server)) {
                    return ConnectionMonitor.run(b, gw, durationSec, conn, token,
                            s -> Platform.runLater(() -> onSample(s)));
                }
            }, ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            return;
        }
        resetLive();
        setBusy(true);
        status.setText(tr("[ .. ] Мониторинг идёт. Можно переключиться на другую вкладку — он продолжится."));
        f.whenComplete((r, err) -> Platform.runLater(() -> finish(r, err)));
    }

    /** Clears the numbers of the previous session. */
    private void resetLive() {
        points.clear();
        tracker = new ConnectionMonitor.Spikes();
        sent = lostCount = spikeCount = outageCount = lostRun = 0;
        routerSilentInRun = true;
        routerAnswers = false;
        graph.reset(durationSec > 0 ? durationSec : 60, "ms");
        events.getChildren().clear();
        result.getChildren().clear();
        for (Label l : new Label[]{elapsed, now, median, loss, spikes, outages, router}) l.setText("—");
    }

    /** Updates the live numbers and notices breaks: several lost answers in a row, with or without the router. */
    private void onSample(ConnectionMonitor.Sample s) {
        sent++;
        if (s.routerMs() != null) routerAnswers = true;
        elapsed.setText(NetUi.duration(s.sec()));
        router.setText(s.routerMs() == null ? tr("нет ответа") : NetUi.ms(s.routerMs()));
        if (s.netMs() == null) {
            lostCount++;
            if (lostRun == 0) {
                lostSince = s.sec();
                routerSilentInRun = true;
            }
            lostRun++;
            if (s.routerMs() != null) routerSilentInRun = false;
            now.setText(tr("нет ответа"));
            points.add(new double[]{s.sec(), ConnectionMonitor.TIMEOUT_MS});
        } else {
            if (lostRun >= ConnectionMonitor.OUTAGE_SECONDS) {
                outageCount++;
                double len = s.sec() - lostSince;
                event("[ XX ]", tr("обрыв {0} с{1}", Math.round(len), !routerAnswers ? tr(" — где проблема, не видно: роутер не отвечает на проверку") : routerSilentInRun
                        ? tr(" — роутер тоже не отвечал: проблема дома (Wi-Fi или роутер)")
                        : tr(" — роутер отвечал: проблема у провайдера")), lostSince, "rating-bad");
            }
            lostRun = 0;
            double usual = tracker.median();
            if (tracker.offer(s.netMs())) {
                spikeCount++;
                event("[ !! ]", tr("скачок пинга до {0} (обычно {1})", NetUi.ms(s.netMs()), NetUi.ms(usual)), s.sec(), "secondary");
            }
            now.setText(NetUi.ms(s.netMs()));
            points.add(new double[]{s.sec(), s.netMs()});
        }
        if (tracker.median() > 0) median.setText(NetUi.ms(tracker.median()));
        loss.setText(NetUi.pct(Math.round(1000.0 * lostCount / sent) / 10.0) + " (" + lostCount + ")");
        spikes.setText(String.valueOf(spikeCount));
        outages.setText(String.valueOf(outageCount));
        double width = durationSec > 0 ? durationSec : Math.max(60, Math.ceil(s.sec() / 60) * 60);
        graph.show(points, width, "ms");
    }

    private void event(String mark, String text, double sec, String style) {
        if (events.getChildren().size() >= MAX_EVENTS) return;
        events.getChildren().add(NetUi.text(mark + "  " + NetUi.duration(sec) + "  " + text, style));
    }

    /** Saves the session and explains it. A session stopped before the first answer is not saved. */
    private void finish(ConnectionMonitor.Result r, Throwable err) {
        setBusy(false);
        if (err != null) {
            Throwable cause = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
            AppLog.error("Monitor failed", cause);
            status.setText(tr("[ ERR ] Мониторинг прервался: {0}", cause.getMessage()));
            return;
        }
        if (r.sent() == 0) {
            status.setText(tr("[ -- ] Мониторинг остановлен до первого замера."));
            return;
        }
        history.addMonitor(r);
        saved.run();
        String verdict = verdict(r);
        ctx.actionLog().append("network", tr("Мониторинг {0}: {1}", NetUi.duration(r.durationSec()), verdict));
        status.setText((r.stoppedByUser() ? tr("[ OK ] Мониторинг остановлен через ") : tr("[ OK ] Мониторинг завершён: "))
                + NetUi.duration(r.durationSec()) + ".");
        if (events.getChildren().isEmpty()) events.getChildren().add(NetUi.label(tr("Ни обрывов, ни скачков."), "muted"));
        GridPane g = new GridPane();
        g.setHgap(14);
        g.setVgap(6);
        int y = 0;
        g.addRow(y++, NetUi.label(tr("ДЛИТЕЛЬНОСТЬ"), "muted"), NetUi.label(tr("{0} · {1} замеров", NetUi.duration(r.durationSec()), r.sent()), "summary-total"));
        g.addRow(y++, NetUi.label(tr("ПИНГ"), "muted"), NetUi.label(tr("обычно {0} · 95% быстрее {1} · максимум {2}", NetUi.ms(r.medianMs()), NetUi.ms(r.p95Ms()), NetUi.ms(r.maxMs())), "summary-total"));
        g.addRow(y++, NetUi.label(tr("ПОТЕРИ"), "muted"), NetUi.label(tr("{0} ({1} из {2})", NetUi.pct(Math.round(r.lossPct() * 10) / 10.0), r.lost(), r.sent()), "summary-total"));
        g.addRow(y++, NetUi.label(tr("СКАЧКИ"), "muted"), NetUi.label(String.valueOf(r.spikes()), "summary-total"));
        g.addRow(y++, NetUi.label(tr("ОБРЫВЫ"), "muted"), NetUi.label(r.outages().isEmpty() ? tr("нет") : tr("{0}, самый долгий {1} с", r.outages().size(), Math.round(r.longestOutageSec())), "summary-total"));
        if (r.routerLossPct() != null) {
            g.addRow(y, NetUi.label(tr("ДО РОУТЕРА"), "muted"), NetUi.label(tr("потери {0}", NetUi.pct(Math.round(r.routerLossPct() * 10) / 10.0)),
                    "summary-total"));
        }
        result.getChildren().setAll(new Panel(tr("Итог"), NetUi.label(verdict.toUpperCase(java.util.Locale.ROOT), "metric-big"), g));
    }

    /** One line about the whole run. */
    static String verdict(ConnectionMonitor.Result r) {
        long home = r.outages().stream().filter(ConnectionMonitor.Outage::routerToo).count();
        if (!r.outages().isEmpty()) {
            return tr("Обрывов: {0}{1}", r.outages().size(), r.routerLossPct() == null ? tr(" — где проблема, не видно: роутер не отвечает на проверку") : home == r.outages().size() ? tr(" — дома (Wi-Fi или роутер)")
                    : home == 0 ? tr(" — у провайдера") : tr(", из них дома {0}", home));
        }
        if (r.lossPct() >= 2) return tr("Связь теряет пакеты");
        if (r.spikes() * 100.0 / Math.max(1, r.sent() - r.lost()) >= 5) return tr("Пинг часто скачет");
        return tr("Соединение стабильное");
    }

    private void setBusy(boolean b) {
        start.setDisable(b);
        length.setDisable(b);
        stop.setManaged(b);
        stop.setVisible(b);
        busyChanged.accept(b);
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
