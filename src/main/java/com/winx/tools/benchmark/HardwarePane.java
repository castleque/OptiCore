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

import static com.winx.core.L.tr;

/** «Железо»: what is installed, as Windows reports it, and plain advice on what to upgrade. */
final class HardwarePane extends VBox {

    private final AppContext ctx;
    private final Button refresh = new Button(tr("[ ОБНОВИТЬ ]"));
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

    /** Reads the hardware in the background: PowerShell takes a few seconds to answer. */
    private void load() {
        loaded = true;
        refresh.setDisable(true);
        status.setText(tr("Читаю сведения о памяти, дисках и питании…"));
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
                status.setText(tr("[ ERR ] Не удалось прочитать сведения: {0}", err.getMessage()));
                return;
            }
            status.setText(tr("Сведения от Windows; права администратора не нужны."));
            @SuppressWarnings("unchecked")
            List<UpgradeAdvisor.Advice> advice = (List<UpgradeAdvisor.Advice>) r[2];
            show((HardwareReport) r[0], (PowerInfo) r[1], advice);
        }));
    }

    /** Draws the advice first, then the tables with memory, disks and power. */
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
        row = line(g, row, tr("ТИП"), com.winx.core.DeviceType.describe(hw.device(), "", hw.model()));
        row = line(g, row, tr("ПРОЦЕССОР"), tr("{0} · {1} ядер / {2} потоков", hw.cpu(), hw.cores(), hw.threads()));
        row = line(g, row, tr("ПАМЯТЬ"), tr("{0}, занято {1}%{2}", UpgradeAdvisor.size(hw.ramTotalBytes()), Math.round(hw.ramUsedPct()), hw.modules().isEmpty() ? "" : tr(" · планок {0}{1}{2}", hw.modules().size(), hw.slots() > 0 ? tr(" из {0} слотов (по данным BIOS)", hw.slots()) : "", hw.singleChannel() ? tr(" · одноканальный режим") : "")));
        for (HardwareReport.Module m : hw.modules()) {
            String speed = m.configuredMhz() > 0 && m.configuredMhz() != m.speedMhz()
                    ? tr("{0} MHz (планка умеет {1})", m.configuredMhz(), m.speedMhz()) : m.speedMhz() > 0 ? m.speedMhz() + " MHz" : "";
            row = line(g, row, "  " + m.slot(), String.join(" · ", List.of(UpgradeAdvisor.size(m.bytes()), m.type(), speed, m.maker())
                    .stream().filter(s -> !s.isBlank()).toList()));
        }
        for (HardwareReport.Disk d : hw.disks()) {
            row = line(g, row, d.system() ? tr("ДИСК (СИСТЕМНЫЙ)") : tr("ДИСК"), d.name() + " · " + d.kind() + " · " + UpgradeAdvisor.size(d.bytes())
                    + (d.health().isEmpty() ? "" : tr(" · состояние: {0}", health(d.health()))));
        }
        if (hw.systemDiskFreePct() >= 0) row = line(g, row, tr("СВОБОДНО НА СИСТЕМНОМ"), Math.round(hw.systemDiskFreePct()) + "%");
        for (String gpu : hw.gpus()) row = line(g, row, tr("ВИДЕОКАРТА"), gpu);
        line(g, row, tr("ПИТАНИЕ"), power.label());

        content.getChildren().setAll(new Panel(tr("Что улучшить"), adv), new Panel(tr("Что установлено"), g));
    }

    static String health(String h) {
        return switch (h) {
            case "Healthy" -> tr("исправен");
            case "Warning" -> tr("предупреждение");
            case "Unhealthy" -> tr("неисправен");
            default -> h;
        };
    }

    /** Adds a "name: value" row and returns the number of the next one. */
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
