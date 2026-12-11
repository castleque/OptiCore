package com.winx.tools.benchmark;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.tools.benchmark.logic.BenchHistory;
import com.winx.tools.benchmark.logic.BenchResult;
import com.winx.tools.benchmark.logic.HardwareReport;
import com.winx.tools.benchmark.logic.PowerInfo;
import com.winx.tools.benchmark.logic.UpgradeAdvisor;
import com.winx.ui.components.Panel;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** «Железо»: what is installed, as Windows reports it, and plain advice on what to upgrade. */
final class HardwarePane extends VBox {

    private final AppContext ctx;
    private final Button refresh = new Button("[ ОБНОВИТЬ ]");
    private final Label status = new Label();
    private final VBox content = new VBox(12);
    private boolean loaded;

    HardwarePane(AppContext ctx) {
        super(12);
        this.ctx = ctx;
        refresh.setMinWidth(Region.USE_PREF_SIZE);
        refresh.setOnAction(e -> load());
        status.getStyleClass().addAll("muted", "small");
        HBox row = new HBox(14, refresh, status);
        row.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(row, content);
    }

    /** Reads once, the first time the tab opens. */
    void opened() {
        if (!loaded) load();
    }

    private void load() {
        loaded = true;
        refresh.setDisable(true);
        status.setText("Читаю сведения о памяти, дисках и питании…");
        CompletableFuture.supplyAsync(() -> {
            HardwareReport hw = HardwareReport.read();
            PowerInfo power = PowerInfo.read();
            List<BenchResult> runs = new BenchHistory(ctx.paths().historyFile()).latestRuns(1);
            BenchResult last = runs.isEmpty() ? null : runs.get(0);
            return new Object[]{hw, power, UpgradeAdvisor.advise(hw, last, power)};
        }).whenComplete((r, err) -> Platform.runLater(() -> {
            refresh.setDisable(false);
            if (err != null) {
                AppLog.error("Hardware info failed", err);
                status.setText("[ ERR ] Не удалось прочитать сведения: " + err.getMessage());
                return;
            }
            status.setText("Сведения от Windows; права администратора не нужны.");
            @SuppressWarnings("unchecked")
            List<UpgradeAdvisor.Advice> advice = (List<UpgradeAdvisor.Advice>) r[2];
            show((HardwareReport) r[0], (PowerInfo) r[1], advice);
        }));
    }

    private void show(HardwareReport hw, PowerInfo power, List<UpgradeAdvisor.Advice> advice) {
        VBox adv = new VBox(10);
        for (UpgradeAdvisor.Advice a : advice) {
            Label t = new Label(a.level().mark() + "  " + a.title());
            t.getStyleClass().add(a.level() == UpgradeAdvisor.Level.OK || a.level() == UpgradeAdvisor.Level.TIP ? "secondary" : "summary-total");
            Label x = new Label(a.text());
            x.getStyleClass().add("muted");
            x.setWrapText(true);
            adv.getChildren().add(new VBox(2, t, x));
        }

        GridPane g = new GridPane();
        g.setHgap(18);
        g.setVgap(5);
        int row = 0;
        row = line(g, row, "ТИП", com.winx.core.DeviceType.describe(hw.device(), "", hw.model()));
        row = line(g, row, "ПРОЦЕССОР", hw.cpu() + " · " + hw.cores() + " ядер / " + hw.threads() + " потоков");
        row = line(g, row, "ПАМЯТЬ", UpgradeAdvisor.size(hw.ramTotalBytes()) + ", занято " + Math.round(hw.ramUsedPct()) + "%"
                + (hw.modules().isEmpty() ? "" : " · планок " + hw.modules().size()
                + (hw.slots() > 0 ? " из " + hw.slots() + " слотов (по данным BIOS)" : "")
                + (hw.singleChannel() ? " · одноканальный режим" : "")));
        for (HardwareReport.Module m : hw.modules()) {
            String speed = m.configuredMhz() > 0 && m.configuredMhz() != m.speedMhz()
                    ? m.configuredMhz() + " MHz (планка умеет " + m.speedMhz() + ")" : m.speedMhz() > 0 ? m.speedMhz() + " MHz" : "";
            row = line(g, row, "  " + m.slot(), String.join(" · ", List.of(UpgradeAdvisor.size(m.bytes()), m.type(), speed, m.maker())
                    .stream().filter(s -> !s.isBlank()).toList()));
        }
        for (HardwareReport.Disk d : hw.disks()) {
            row = line(g, row, d.system() ? "ДИСК (СИСТЕМНЫЙ)" : "ДИСК", d.name() + " · " + d.kind() + " · " + UpgradeAdvisor.size(d.bytes())
                    + (d.health().isEmpty() ? "" : " · состояние: " + health(d.health())));
        }
        if (hw.systemDiskFreePct() >= 0) row = line(g, row, "СВОБОДНО НА СИСТЕМНОМ", Math.round(hw.systemDiskFreePct()) + "%");
        for (String gpu : hw.gpus()) row = line(g, row, "ВИДЕОКАРТА", gpu);
        line(g, row, "ПИТАНИЕ", power.label());

        content.getChildren().setAll(new Panel("Что улучшить", adv), new Panel("Что установлено", g));
    }

    static String health(String h) {
        return switch (h) {
            case "Healthy" -> "исправен";
            case "Warning" -> "предупреждение";
            case "Unhealthy" -> "неисправен";
            default -> h;
        };
    }

    private static int line(GridPane g, int row, String name, String value) {
        Label n = new Label(name);
        n.getStyleClass().add("muted");
        n.setMinWidth(Region.USE_PREF_SIZE);
        Label v = new Label(value);
        v.getStyleClass().add("secondary");
        v.setWrapText(true);
        g.addRow(row, n, v);
        return row + 1;
    }
}
