package com.winx.tools.network;

import com.winx.tools.network.logic.ConnectionMonitor;
import com.winx.tools.network.logic.NetHistory;
import com.winx.tools.network.logic.NetResult;
import com.winx.tools.network.logic.NetStats;
import com.winx.ui.components.LineGraph;
import com.winx.ui.components.Panel;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static com.winx.core.L.tr;

/** History tab: all tests with the change to the previous one, a graph, and what the history says. */
final class HistoryPane extends VBox {

    private static final int ROWS = 20;
    private static final int GRAPH_TESTS = 30;

    private final NetHistory history;
    private final VBox summaryBox = new VBox(6);
    private final LineGraph graph = new LineGraph();
    private final ToggleButton downTab = new ToggleButton(tr("[ ЗАГРУЗКА ]"));
    private final ToggleButton upTab = new ToggleButton(tr("[ ОТДАЧА ]"));
    private final ToggleButton pingTab = new ToggleButton(tr("[ ПИНГ ]"));
    private final VBox tableBox = new VBox();
    private final VBox monitorBox = new VBox();
    private List<NetResult> all = List.of();

    HistoryPane(NetHistory history) {
        super(14);
        this.history = history;
        ToggleGroup g = new ToggleGroup();
        for (ToggleButton b : List.of(downTab, upTab, pingTab)) {
            b.setToggleGroup(g);
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        downTab.setSelected(true);
        g.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) a.setSelected(true);
            else drawGraph();
        });
        HBox graphTabs = new HBox(8, downTab, upTab, pingTab);
        graphTabs.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(new Panel(tr("Сводка"), summaryBox),
                new Panel(tr("Последние {0} тестов", GRAPH_TESTS), graphTabs, graph),
                new Panel(tr("Тесты · последние {0}", ROWS), tableBox),
                new Panel(tr("Мониторинг · последние 5"), monitorBox));
    }

    void refresh() {
        all = history.all();
        summary();
        drawGraph();
        table();
        monitors();
    }

    /** Averages over all tests: by the kind of connection and by the time of the day. */
    private void summary() {
        summaryBox.getChildren().clear();
        if (all.isEmpty()) {
            summaryBox.getChildren().add(NetUi.label(tr("Тестов пока не было. Запустите проверку на вкладке «Скорость»."), "muted"));
            return;
        }
        NetStats.Summary s = NetStats.summarize(all, ZoneId.systemDefault());
        GridPane g = new GridPane();
        g.setHgap(18);
        g.setVgap(4);
        g.addRow(0, NetUi.label(tr("ТЕСТОВ"), "muted"), NetUi.label(String.valueOf(s.all().count()), "summary-total"),
                NetUi.label(tr("В СРЕДНЕМ"), "muted"), NetUi.label(group(s.all()), "summary-total"));
        g.addRow(1, NetUi.label(tr("ЛУЧШАЯ ↓"), "muted"), NetUi.label(tr("{0} Мбит/с", NetworkTool.mbps(s.bestDown())), "summary-total"),
                NetUi.label(tr("ХУДШАЯ ↓"), "muted"), NetUi.label(tr("{0} Мбит/с", NetworkTool.mbps(s.worstDown())), "summary-total"));
        summaryBox.getChildren().add(g);

        GridPane parts = NetUi.grid("", tr("ТЕСТОВ"), tr("↓ МБИТ/С"), tr("↑ МБИТ/С"), tr("ПИНГ"));
        int y = 1;
        for (var e : s.byDayPart().entrySet()) {
            if (e.getValue().count() == 0) continue;
            parts.addRow(y++, NetUi.label(e.getKey().label().toUpperCase() + " (" + e.getKey().hours() + ")", "secondary"),
                    NetUi.label(String.valueOf(e.getValue().count()), "muted"), NetUi.label(NetworkTool.mbps(e.getValue().downMbps()), "secondary"),
                    NetUi.label(NetworkTool.mbps(e.getValue().upMbps()), "secondary"), NetUi.label(NetUi.ms(e.getValue().pingMs()), "secondary"));
        }
        if (s.byConnection().size() > 1) {
            for (var e : s.byConnection().entrySet()) {
                parts.addRow(y++, NetUi.label(e.getKey().toUpperCase(), "secondary"), NetUi.label(String.valueOf(e.getValue().count()), "muted"),
                        NetUi.label(NetworkTool.mbps(e.getValue().downMbps()), "secondary"),
                        NetUi.label(NetworkTool.mbps(e.getValue().upMbps()), "secondary"), NetUi.label(NetUi.ms(e.getValue().pingMs()), "secondary"));
            }
        }
        summaryBox.getChildren().addAll(NetUi.divider(), parts);
        summaryBox.getChildren().add(NetUi.text(s.conclusion() != null ? s.conclusion()
                : tr("Сделайте несколько тестов в разное время суток — здесь появится, когда интернет быстрее."),
                s.conclusion() != null ? "summary-total" : "muted"));
    }

    private static String group(NetStats.Group g) {
        return tr("↓ {0} · ↑ {1} Мбит/с · пинг {2}", NetworkTool.mbps(g.downMbps()), NetworkTool.mbps(g.upMbps()), NetUi.ms(g.pingMs()));
    }

    /** Draws the latest tests as a line: download, upload or ping, whichever tab is chosen. */
    private void drawGraph() {
        List<NetResult> last = all.subList(Math.max(0, all.size() - GRAPH_TESTS), all.size());
        Function<NetResult, Double> f = pingTab.isSelected() ? r -> r.pingMs() : upTab.isSelected() ? NetResult::upMbps : NetResult::downMbps;
        List<double[]> pts = new ArrayList<>();
        for (int i = 0; i < last.size(); i++) {
            Double v = f.apply(last.get(i));
            if (v != null) pts.add(new double[]{i, v});
        }
        graph.show(pts, Math.max(1, last.size() - 1), pingTab.isSelected() ? "ms" : tr("Мбит/с"));
        graph.setXLabels(last.isEmpty() ? "" : NetworkTool.when(last.get(0)), last.isEmpty() ? "" : NetworkTool.when(last.get(last.size() - 1)));
    }

    /** Draws the latest tests, each with the difference from the one before. */
    private void table() {
        tableBox.getChildren().clear();
        if (all.isEmpty()) {
            tableBox.getChildren().add(NetUi.label(tr("Тестов пока не было."), "muted"));
            return;
        }
        GridPane g = NetUi.grid(tr("КОГДА"), tr("↓ МБИТ/С"), "Δ", tr("↑ МБИТ/С"), "Δ", tr("ПИНГ"), "Δ", tr("ПОТЕРИ"), tr("СЕТЬ"), tr("СЕРВЕР"));
        int y = 1;
        for (int i = all.size() - 1; i >= 0 && y <= ROWS; i--, y++) {
            NetResult r = all.get(i);
            NetResult prev = i > 0 ? all.get(i - 1) : null;
            String style = y == 1 ? "summary-total" : "secondary";
            g.addRow(y, NetUi.label(NetworkTool.when(r), style),
                    NetUi.label(NetworkTool.mbps(r.downMbps()), style), delta(prev == null ? null : NetStats.changePct(r.downMbps(), prev.downMbps())),
                    NetUi.label(NetworkTool.mbps(r.upMbps()), style), delta(prev == null ? null : NetStats.changePct(r.upMbps(), prev.upMbps())),
                    NetUi.label(NetworkTool.ms(r.pingMs()), style), pingDelta(prev == null ? null : r.pingMs() - prev.pingMs()),
                    NetUi.label(SpeedPane.fmtPct(r.lossPct()), style),
                    NetUi.label(r.connection().isEmpty() ? "—" : r.connection(), "muted"),
                    NetUi.label(r.place() == null ? "—" : r.place().city() != null ? r.place().city() : r.place().colo(), "muted"));
        }
        tableBox.getChildren().addAll(NetUi.text(tr("Δ — изменение к предыдущему тесту. Сравнивайте до и после смены роутера, тарифа или места в квартире."), "muted"), g);
    }

    /** Bigger is better for speed: a gain is bright, a loss of more than 10% is marked. */
    private static Label delta(Double pct) {
        if (pct == null) return NetUi.label("—", "muted");
        return NetUi.label(NetUi.signed(pct), pct <= -10 ? "rating-bad" : pct >= 10 ? "rating-good" : "muted");
    }

    private static Label pingDelta(Double ms) {
        if (ms == null) return NetUi.label("—", "muted");
        String text = (ms >= 0 ? "+" : "−") + Math.round(Math.abs(ms));
        return NetUi.label(text, ms >= 20 ? "rating-bad" : ms <= -20 ? "rating-good" : "muted");
    }

    /** Draws the latest monitoring sessions. */
    private void monitors() {
        monitorBox.getChildren().clear();
        List<ConnectionMonitor.Result> list = history.monitors();
        if (list.isEmpty()) {
            monitorBox.getChildren().add(NetUi.label(tr("Мониторинга ещё не было. Он на вкладке «Мониторинг»."), "muted"));
            return;
        }
        GridPane g = NetUi.grid(tr("КОГДА"), tr("ДЛИТ."), tr("ПИНГ"), tr("ПОТЕРИ"), tr("СКАЧКИ"), tr("ОБРЫВЫ"), tr("ИТОГ"));
        int y = 1;
        for (ConnectionMonitor.Result r : list.subList(0, Math.min(5, list.size()))) {
            g.addRow(y++, NetUi.label(NetworkTool.WHEN.format(Instant.parse(r.time()).atZone(ZoneId.systemDefault())), "secondary"),
                    NetUi.label(NetUi.duration(r.durationSec()), "secondary"), NetUi.label(NetUi.ms(r.medianMs()), "secondary"),
                    NetUi.label(SpeedPane.fmtPct(Math.round(r.lossPct() * 10) / 10.0), "secondary"),
                    NetUi.label(String.valueOf(r.spikes()), "secondary"),
                    NetUi.label(r.outages().isEmpty() ? "0" : tr("{0} (до {1} с)", r.outages().size(), Math.round(r.longestOutageSec())),
                            r.outages().isEmpty() ? "secondary" : "rating-bad"),
                    NetUi.label(MonitorPane.verdict(r), "muted"));
        }
        monitorBox.getChildren().add(g);
    }
}
