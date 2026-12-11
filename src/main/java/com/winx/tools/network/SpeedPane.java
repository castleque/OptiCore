package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.core.CancellationToken;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.network.logic.CloudflareBackend;
import com.winx.tools.network.logic.ConnectionType;
import com.winx.tools.network.logic.GameTest;
import com.winx.tools.network.logic.NetHistory;
import com.winx.tools.network.logic.NetResult;
import com.winx.tools.network.logic.QualityRules;
import com.winx.tools.network.logic.SpeedTest;
import com.winx.tools.network.logic.Diagnosis;
import com.winx.tools.network.logic.LocalLink;
import com.winx.tools.network.logic.LocalNet;
import com.winx.tools.network.logic.ServerPlace;
import com.winx.tools.network.logic.WifiInfo;
import com.winx.ui.components.LineGraph;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Speed tab of the internet screen (SRS FR-N01…FR-N11). */
final class SpeedPane extends VBox {

    private final AppContext ctx;
    private final NetHistory history;

    private final Button startButton = new Button("[ НАЧАТЬ ТЕСТ ]");
    private final Button stopButton = new Button("[ ОСТАНОВИТЬ ]");
    private final Button copyButton = new Button("[ СКОПИРОВАТЬ РЕЗУЛЬТАТ ]");
    private final Button advancedButton = new Button("[ РАСШИРЕННЫЙ ЗАПУСК ]");
    private final Label[] phaseLabels = new Label[SpeedTest.Phase.values().length];
    private final HBox phaseBox = new HBox(8);
    /** Game packets waiting to be drawn: at 64–128 Hz the screen is updated ten times a second. */
    private final java.util.concurrent.ConcurrentLinkedQueue<double[]> gamePackets = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.concurrent.atomic.AtomicLong lastGameFlush = new java.util.concurrent.atomic.AtomicLong();
    private SpeedTest.Config running = SpeedTest.Config.DEFAULT;
    private final Label liveCaption = new Label("ГОТОВ К ТЕСТУ");
    private final Label liveNumber = new Label("—");
    private final Label liveUnit = new Label("");
    private final LineGraph graph = new LineGraph();
    private final Label statusLine = new Label();
    private final VBox resultBox = new VBox(12);
    private final java.util.function.Consumer<Boolean> busyChanged;
    private final Runnable saved;

    private final List<Double> pings = new ArrayList<>();
    private SpeedTest.Phase phase;
    private boolean busy;
    private NetResult shown;

    SpeedPane(AppContext ctx, NetHistory history, java.util.function.Consumer<Boolean> busyChanged, Runnable saved) {
        super(14);
        this.ctx = ctx;
        this.history = history;
        this.busyChanged = busyChanged;
        this.saved = saved;

        statusLine.getStyleClass().add("result-line");
        statusLine.setWrapText(true);
        statusLine.managedProperty().bind(statusLine.textProperty().isNotEmpty());
        statusLine.visibleProperty().bind(statusLine.managedProperty());

        getChildren().addAll(notice(), controls(), livePanel(), statusLine, resultBox);
        refreshButtons();
        history.latest().ifPresentOrElse(this::showResult, () -> showResult(null));
    }

    // ================================================================== layout

    private HBox notice() {
        Label text = new Label("[ !! ]  Закройте загрузки, торренты и видео — они занижают результат. "
                + "Тест скачивает и отправляет около 10 секунд, на медленном интернете — несколько десятков МБ.");
        text.getStyleClass().add("secondary");
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMinHeight(Region.USE_PREF_SIZE);
        HBox row = new HBox(text);
        row.getStyleClass().add("notice-row");
        return row;
    }

    private HBox controls() {
        startButton.getStyleClass().add("primary");
        startButton.setOnAction(e -> start(SpeedTest.Config.DEFAULT));
        advancedButton.setOnAction(e -> {
            if (AdvancedDialog.show(window(), ctx.settings().network.advanced)) {
                ctx.saveSettings();
                start(NetworkTool.config(ctx.settings().network.advanced));
            }
        });
        advancedButton.setTooltip(new Tooltip("Свои настройки: игровой тест с частотой тиков и размером пакетов, "
                + "Bufferbloat, число замеров, потоков и длительность."));
        advancedButton.setMinWidth(Region.USE_PREF_SIZE);
        stopButton.setOnAction(e -> ctx.taskRunner().cancelCurrent());
        startButton.setMinWidth(Region.USE_PREF_SIZE);
        stopButton.setMinWidth(Region.USE_PREF_SIZE);

        phaseBox.setAlignment(Pos.CENTER_LEFT);
        for (SpeedTest.Phase p : SpeedTest.Phase.values()) {
            Label l = new Label(p.label());
            l.getStyleClass().add("phase");
            l.setMinWidth(Region.USE_PREF_SIZE);
            phaseLabels[p.ordinal()] = l;
        }
        layoutPhases(SpeedTest.Config.DEFAULT.phases());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(10, startButton, advancedButton, stopButton, gap, phaseBox);
        row.setAlignment(Pos.CENTER_LEFT);
        showPhase(null, false);
        return row;
    }

    private Panel livePanel() {
        liveCaption.getStyleClass().add("muted");
        liveNumber.getStyleClass().add("big-number");
        liveUnit.getStyleClass().add("secondary");
        HBox number = new HBox(8, liveNumber, liveUnit);
        number.setAlignment(Pos.BASELINE_LEFT);
        VBox left = new VBox(4, liveCaption, number);
        left.setMinWidth(200);
        left.setPrefWidth(220);
        HBox.setHgrow(graph, Priority.ALWAYS);
        HBox row = new HBox(16, left, graph);
        row.setAlignment(Pos.CENTER_LEFT);
        return new Panel("Сейчас", row);
    }

    // ================================================================== running

    /** Shows only the phases this run has, with arrows between them. */
    private void layoutPhases(List<SpeedTest.Phase> phases) {
        phaseBox.getChildren().clear();
        for (SpeedTest.Phase p : phases) {
            if (!phaseBox.getChildren().isEmpty()) {
                Label arrow = new Label("→");
                arrow.getStyleClass().add("muted");
                phaseBox.getChildren().add(arrow);
            }
            phaseBox.getChildren().add(phaseLabels[p.ordinal()]);
        }
    }

    private void start(SpeedTest.Config cfg) {
        running = cfg;
        layoutPhases(cfg.phases());
        String server = ctx.settings().network.server;
        CancellationToken[] tokenRef = new CancellationToken[1];
        SpeedTest.Listener live = new SpeedTest.Listener() {
            @Override public void phase(SpeedTest.Phase p) {
                Platform.runLater(() -> onPhase(p));
            }

            @Override public void ping(double ms) {
                Platform.runLater(() -> onPing(ms));
            }

            @Override public void speed(SpeedTest.Phase p, double sec, double mbps) {
                if (p != SpeedTest.Phase.GAME) {
                    Platform.runLater(() -> onSpeed(sec, mbps));
                    return;
                }
                gamePackets.add(new double[]{sec, mbps});
                long now = System.nanoTime();
                long last = lastGameFlush.get();
                if (now - last > 100_000_000L && lastGameFlush.compareAndSet(last, now)) {
                    Platform.runLater(SpeedPane.this::flushGame);
                }
            }
        };
        TaskRunner.Job<SpeedTest.Outcome> job = (listener, token) -> {
            tokenRef[0] = token;
            String connection = ConnectionType.detect();
            // along with the test: where the server is, the Wi-Fi and the router ping (for "where is the problem")
            CompletableFuture<ServerPlace> place = CompletableFuture.supplyAsync(
                    () -> ServerPlace.fetch(server, java.time.Duration.ofSeconds(8)));
            CompletableFuture<LocalLink> local = CompletableFuture.supplyAsync(() -> {
                WifiInfo wifi = WifiInfo.read();
                String gw = LocalNet.gateway();
                try {
                    return LocalLink.of(wifi, gw, LocalNet.pingRouter(gw, 20, 100, token));
                } catch (InterruptedException | CancellationException e) {
                    return null;
                }
            });
            SpeedTest.Outcome o;
            try (CloudflareBackend backend = new CloudflareBackend(server)) {
                o = SpeedTest.run(backend, cfg, connection, server, token, live);
            }
            NetResult r = o.result().with(place.completeOnTimeout(null, 2, java.util.concurrent.TimeUnit.SECONDS).get(),
                    local.completeOnTimeout(null, 3, java.util.concurrent.TimeUnit.SECONDS).get());
            return new SpeedTest.Outcome(r, o.downSamples(), o.upSamples());
        };
        CompletableFuture<SpeedTest.Outcome> future;
        try {
            future = ctx.taskRunner().submit("Проверка интернета", false, job, ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), "Подождите", e.getMessage());
            return;
        }
        busy = true;
        busyChanged.accept(true);
        pings.clear();
        gamePackets.clear();
        statusLine.setText("");
        refreshButtons();
        future.whenComplete((outcome, error) -> Platform.runLater(() -> finish(outcome, error)));
    }

    private void onPhase(SpeedTest.Phase p) {
        flushGame();
        phase = p;
        showPhase(p, true);
        if (p == SpeedTest.Phase.PING) {
            liveCaption.setText("ПИНГ");
            liveNumber.setText("…");
            liveUnit.setText("ms");
            graph.reset(10, "ms");
        } else if (p == SpeedTest.Phase.GAME) {
            GameTest.Config g = running.game();
            liveCaption.setText("ИГРА · " + g.tickRate() + " ГЦ · ЗАДЕРЖКА");
            liveNumber.setText("…");
            liveUnit.setText("ms");
            graph.reset(g.durationSec(), "ms");
        } else {
            liveCaption.setText(p == SpeedTest.Phase.DOWNLOAD ? "ЗАГРУЗКА" : "ОТДАЧА");
            liveNumber.setText("0.0");
            liveUnit.setText("Мбит/с");
            graph.reset(running.throughput().durationMs() / 1000.0, "Мбит/с");
        }
    }

    private void onPing(double ms) {
        pings.add(ms);
        liveNumber.setText(String.valueOf(Math.round(ms)));
        graph.show(pingPoints(), Math.max(10, pings.size()));
    }

    /** Draws the game packets that came since the last time; lost ones are counted, not drawn. */
    private void flushGame() {
        List<double[]> batch = new ArrayList<>();
        double[] p;
        int lost = 0;
        while ((p = gamePackets.poll()) != null) {
            if (p[1] < 0) lost++;
            else batch.add(p);
        }
        if (phase != SpeedTest.Phase.GAME || (batch.isEmpty() && lost == 0)) return;
        batch.sort(java.util.Comparator.comparingDouble(a -> a[0]));
        if (!batch.isEmpty()) {
            liveNumber.setText(String.valueOf(Math.round(batch.get(batch.size() - 1)[1])));
            graph.addAll(batch);
        }
    }

    private void onSpeed(double sec, double mbps) {
        liveNumber.setText(NetworkTool.mbps(mbps));
        graph.add(sec, mbps);
    }

    private void finish(SpeedTest.Outcome outcome, Throwable error) {
        busy = false;
        busyChanged.accept(false);
        refreshButtons();
        phase = null;
        if (error == null) {
            NetResult r = outcome.result();
            history.add(r);
            ctx.actionLog().append("network", summary(r).replace('\n', ' '));
            showPhase(null, false);
            showResult(r);
            saved.run();
            if (r.downMbps() != null || r.upMbps() != null) {
                boolean d = r.downMbps() != null;
                liveCaption.setText((d ? "ЗАГРУЗКА" : "ОТДАЧА") + " · ГОТОВО");
                liveNumber.setText(NetworkTool.mbps(d ? r.downMbps() : r.upMbps()));
                liveUnit.setText("Мбит/с");
                graph.show(outcome.lastSamples(), running.throughput().durationMs() / 1000.0, "Мбит/с");
            } else if (r.game() != null) {
                liveCaption.setText("ИГРА · ГОТОВО · МЕДИАНА");
                liveNumber.setText(String.valueOf(Math.round(r.game().medianMs())));
                liveUnit.setText("ms");
            } else {
                liveCaption.setText("ПИНГ · ГОТОВО");
                liveNumber.setText(String.valueOf(Math.round(r.pingMs())));
                liveUnit.setText("ms");
            }
            statusLine.setText("[ OK ] Тест завершён: ↓ " + NetworkTool.mbps(r.downMbps()) + " · ↑ "
                    + NetworkTool.mbps(r.upMbps()) + " Мбит/с · пинг " + NetworkTool.ms(r.pingMs())
                    + (r.game() == null ? "" : " · игра: потери " + fmtPct(r.game().lossPct())));
            return;
        }
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        showPhase(null, false);
        liveCaption.setText("ГОТОВ К ТЕСТУ");
        liveNumber.setText("—");
        liveUnit.setText("");
        graph.reset(10);
        if (cause instanceof CancellationException) {
            statusLine.setText("[ -- ] Тест остановлен. Результат не сохранён.");
        } else {
            com.winx.core.AppLog.error("Internet test failed", cause);
            statusLine.setText("[ ERR ] " + (cause instanceof IllegalStateException ? cause.getMessage()
                    : "Сервер теста недоступен. Проверьте подключение."));
        }
    }

    private void refreshButtons() {
        startButton.setDisable(busy);
        advancedButton.setDisable(busy);
        startButton.setText(busy ? "[ ИДЁТ ТЕСТ… ]" : shown == null ? "[ НАЧАТЬ ТЕСТ ]" : "[ ПРОВЕРИТЬ СНОВА ]");
        stopButton.setManaged(busy);
        stopButton.setVisible(busy);
        copyButton.setDisable(busy || shown == null);
    }

    /** Current phase in brackets, finished ones plain, the rest dim. */
    private void showPhase(SpeedTest.Phase current, boolean running) {
        for (SpeedTest.Phase p : SpeedTest.Phase.values()) {
            Label l = phaseLabels[p.ordinal()];
            l.getStyleClass().removeAll("phase-current", "phase-done");
            boolean done = running && current != null && p.ordinal() < current.ordinal();
            boolean now = running && p == current;
            l.setText(now ? "[ " + p.label() + " ]" : p.label());
            if (now) l.getStyleClass().add("phase-current");
            else if (done) l.getStyleClass().add("phase-done");
        }
    }

    private List<double[]> pingPoints() {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < pings.size(); i++) out.add(new double[]{i + 1, pings.get(i)});
        return out;
    }

    // ================================================================== result

    private void showResult(NetResult r) {
        shown = r;
        refreshButtons();
        resultBox.getChildren().clear();
        if (r == null) return;

        GridPane metrics = new GridPane();
        metrics.setHgap(14);
        metrics.setVgap(6);
        metric(metrics, 0, 0, "ЗАГРУЗКА", NetworkTool.mbps(r.downMbps()) + " Мбит/с", true);
        metric(metrics, 1, 0, "ОТДАЧА", NetworkTool.mbps(r.upMbps()) + " Мбит/с", true);
        metric(metrics, 0, 1, "ПИНГ", NetworkTool.ms(r.pingMs()), false);
        metric(metrics, 1, 1, "ДЖИТТЕР", NetworkTool.ms(r.jitterMs()), false);
        metric(metrics, 2, 1, "ПОТЕРИ", fmtPct(r.lossPct()), false);
        if (r.loadedPingMs() != null) {
            metric(metrics, 2, 0, "ПИНГ ПОД НАГРУЗКОЙ", NetworkTool.ms(r.loadedPingMs()), false);
        }
        for (int i = 0; i < 3; i++) {
            ColumnConstraints label = new ColumnConstraints();
            label.setMinWidth(Region.USE_PREF_SIZE);
            ColumnConstraints value = new ColumnConstraints();
            value.setMinWidth(Region.USE_PREF_SIZE);
            value.setHgrow(Priority.SOMETIMES);
            metrics.getColumnConstraints().addAll(label, value);
        }

        VBox gameBox = new VBox(6);
        if (r.game() != null) {
            GameTest.Result g = r.game();
            Label head = new Label("ИГРОВОЙ ТЕСТ · " + g.tickRate() + " ГЦ · "
                    + (g.randomSize() ? "≈" : "") + g.packetBytes() + " Б · " + g.sent() + " ПАКЕТОВ");
            head.getStyleClass().add("section-title");
            GridPane gm = new GridPane();
            gm.setHgap(14);
            gm.setVgap(6);
            metric(gm, 0, 0, "ЗАДЕРЖКА", NetworkTool.ms(g.medianMs()), false);
            metric(gm, 1, 0, "ДЖИТТЕР", NetworkTool.ms(g.jitterMs()), false);
            metric(gm, 2, 0, "95% БЫСТРЕЕ", NetworkTool.ms(g.p95Ms()), false);
            metric(gm, 0, 1, "ПОТЕРЯНО", fmtPct(g.lossPct()) + " (" + g.lost() + ")", false);
            metric(gm, 1, 1, "ОПОЗДАЛИ", fmtPct(g.latePct()) + " (" + g.late() + ")", false);
            gm.getColumnConstraints().addAll(metrics.getColumnConstraints().stream().map(c -> {
                ColumnConstraints n = new ColumnConstraints();
                n.setMinWidth(c.getMinWidth());
                n.setHgrow(c.getHgrow());
                return n;
            }).toList());
            gameBox.getChildren().addAll(divider(), head, gm);
        }

        GridPane ratings = new GridPane();
        ratings.setHgap(18);
        ratings.setVgap(6);
        int row = 0;
        for (QualityRules.Use use : QualityRules.Use.values()) {
            Label name = new Label(use.label().toUpperCase(Locale.ROOT));
            name.getStyleClass().add("secondary");
            ratings.addRow(row++, name, rating(r.rate(use)), hint(use, r));
        }
        String bloat = r.bufferbloat();
        if (bloat != null) {
            Label name = new Label("ЗАДЕРЖКА ПРИ ЗАГРУЗКАХ");
            name.getStyleClass().add("secondary");
            Label grade = new Label("[ " + bloat + " ]");
            grade.getStyleClass().add(bloat.compareTo("C") < 0 ? "rating-good" : "rating-bad");
            Label text = new Label(QualityRules.bufferbloatText(bloat));
            text.getStyleClass().add("muted");
            ratings.addRow(row, name, grade, text);
        }

        Label meta = new Label(NetworkTool.when(r)
                + (r.connection().isEmpty() ? "" : "  ·  " + r.connection())
                + "  ·  " + (r.place() != null ? r.place().fullLabel() : "сервер " + r.server().replaceFirst("^https?://", "")));
        meta.setWrapText(true);
        meta.setMinWidth(0);
        meta.getStyleClass().addAll("muted", "small");
        copyButton.setOnAction(e -> copy());
        copyButton.setMinWidth(Region.USE_PREF_SIZE);
        copyButton.setTooltip(new Tooltip("Текстовая сводка в буфер обмена — например, чтобы отправить провайдеру."));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox foot = new HBox(10, meta, gap, copyButton);
        foot.setAlignment(Pos.CENTER_LEFT);

        resultBox.getChildren().add(new Panel("Результат", metrics, gameBox, divider(), ratings, whereBox(r), foot));
    }

    /** One line "where is the problem" from what was measured along with the test. */
    private static VBox whereBox(NetResult r) {
        VBox box = new VBox(4);
        if (r.local() == null && r.place() == null) return box;
        Diagnosis.Verdict v = r.diagnosis();
        Label head = new Label("ГДЕ ПРОБЛЕМА:  " + v.where().title().toUpperCase(Locale.ROOT));
        head.getStyleClass().add(v.where() == Diagnosis.Where.OK ? "rating-good" : "summary-total");
        box.getChildren().addAll(divider(), head);
        LocalLink l = r.local();
        if (l != null) {
            String line = (l.wifi() != null ? "Wi-Fi " + l.wifi().signalPct() + "%" + (l.wifi().bandLabel() == null ? "" : ", " + l.wifi().bandLabel()) + "  ·  " : "")
                    + "роутер " + (l.routerMs() == null ? "не отвечает на пинг" : NetworkTool.ms(l.routerMs()))
                    + "  ·  интернет " + NetworkTool.ms(r.pingMs());
            Label chain = new Label(line);
            chain.getStyleClass().add("secondary");
            box.getChildren().add(chain);
        }
        if (!v.advice().isEmpty()) {
            Label a = new Label("→ " + v.advice().get(0) + "  Подробнее — на вкладке «Где проблема».");
            a.getStyleClass().add("muted");
            a.setWrapText(true);
            a.setMinHeight(Region.USE_PREF_SIZE);
            box.getChildren().add(a);
        }
        return box;
    }

    private static void metric(GridPane g, int col, int row, String name, String value, boolean big) {
        Label n = new Label(name);
        n.getStyleClass().add("muted");
        Label v = new Label(value);
        v.getStyleClass().add(big ? "metric-big" : "summary-total");
        g.add(n, col * 2, row);
        g.add(v, col * 2 + 1, row);
    }

    private static Label rating(QualityRules.Rating r) {
        if (r == null) {
            Label l = new Label("[ —       ]");
            l.getStyleClass().add("muted");
            l.setMinWidth(Region.USE_PREF_SIZE);
            return l;
        }
        String text = switch (r) {
            case EXCELLENT -> "[ ОТЛИЧНО ]";
            case GOOD -> "[ ХОРОШО  ]";
            case BAD -> "[ ПЛОХО   ]";
        };
        Label l = new Label(text);
        l.getStyleClass().add(switch (r) {
            case EXCELLENT -> "rating-excellent";
            case GOOD -> "rating-good";
            case BAD -> "rating-bad";
        });
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    /** Why, in a few words, when it is not excellent. */
    private static Label hint(QualityRules.Use use, NetResult r) {
        String text = "";
        QualityRules.Rating rating = r.rate(use);
        GameTest.Result g = r.game();
        double loss = g != null ? g.lossPct() : r.lossPct();
        double jitter = g != null ? g.jitterMs() : r.jitterMs();
        if (rating == null) {
            text = "не измерялось в этом запуске";
        } else if (rating != QualityRules.Rating.EXCELLENT) {
            text = switch (use) {
                case GAMES -> (loss > 0 ? "есть потери пакетов"
                        : r.pingMs() >= 30 ? "пинг " + NetworkTool.ms(r.pingMs()) + ", лучше до 30"
                        : "пинг скачет на " + NetworkTool.ms(jitter)) + (g != null ? " (по игровому тесту)" : "");
                case CALLS -> r.upMbps() < 5 ? "мало отдачи для камеры" : r.downMbps() < 10 ? "мало скорости" : "пинг нестабилен";
                case STREAMING_4K -> "для 4K нужно от 25 Мбит/с, лучше 50";
                case STREAM_UPLOAD -> "для трансляций нужно от 8 Мбит/с отдачи, лучше 20";
            };
        }
        Label l = new Label(text);
        l.getStyleClass().add("muted");
        return l;
    }

    private static Region divider() {
        Region d = new Region();
        d.getStyleClass().add("divider");
        return d;
    }

    private void copy() {
        if (shown == null) return;
        ClipboardContent c = new ClipboardContent();
        c.putString(summary(shown));
        Clipboard.getSystemClipboard().setContent(c);
        statusLine.setText("[ OK ] Результат скопирован в буфер обмена.");
    }

    /** Plain-text summary (FR-N11). */
    static String summary(NetResult r) {
        StringBuilder s = new StringBuilder("OptiCore · проверка интернета · " + NetworkTool.when(r)
                + (r.connection().isEmpty() ? "" : " · " + r.connection()) + "\n");
        s.append("Загрузка ").append(NetworkTool.mbps(r.downMbps())).append(" Мбит/с, отдача ")
                .append(NetworkTool.mbps(r.upMbps())).append(" Мбит/с\n");
        s.append("Пинг ").append(NetworkTool.ms(r.pingMs())).append(", джиттер ").append(NetworkTool.ms(r.jitterMs()))
                .append(", потери ").append(fmtPct(r.lossPct()));
        if (r.loadedPingMs() != null) s.append(", пинг под нагрузкой ").append(NetworkTool.ms(r.loadedPingMs()));
        s.append('\n');
        if (r.game() != null) {
            GameTest.Result g = r.game();
            s.append("Игровой тест ").append(g.tickRate()).append(" Гц, ").append(g.packetBytes()).append(" Б: задержка ")
                    .append(NetworkTool.ms(g.medianMs())).append(", джиттер ").append(NetworkTool.ms(g.jitterMs()))
                    .append(", потеряно ").append(fmtPct(g.lossPct())).append(", опоздали ").append(fmtPct(g.latePct())).append('\n');
        }
        for (QualityRules.Use use : QualityRules.Use.values()) {
            QualityRules.Rating rt = r.rate(use);
            if (rt != null) s.append(use.label()).append(": ").append(rt.label().toLowerCase(Locale.ROOT)).append('\n');
        }
        if (r.place() != null) s.append("Сервер теста: ").append(r.place().fullLabel()).append('\n');
        if (r.local() != null) {
            LocalLink l = r.local();
            if (l.wifi() != null) s.append("Wi-Fi: сигнал ").append(l.wifi().signalPct()).append('%')
                    .append(l.wifi().bandLabel() == null ? "" : ", " + l.wifi().bandLabel()).append('\n');
            s.append("Пинг до роутера: ").append(l.routerMs() == null ? "не отвечает" : NetworkTool.ms(l.routerMs())).append('\n');
            s.append("Где проблема: ").append(r.diagnosis().where().title()).append('\n');
        }
        return s.toString().strip();
    }

    static String fmtPct(double v) {
        return (v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v)) + " %";
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
