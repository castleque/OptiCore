package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.tools.network.logic.NetHistory;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;

import static com.winx.core.L.tr;

/** Screen of the internet tool: speed test, diagnosis, DNS, monitor, sites and history in tabs. */
final class NetworkView extends VBox {

    private final List<ToggleButton> tabs;
    private final List<Node> panes;
    private final HistoryPane historyPane;

    NetworkView(AppContext ctx) {
        super(14);
        NetHistory history = new NetHistory(ctx.paths().historyFile());
        historyPane = new HistoryPane(history);
        SpeedPane speed = new SpeedPane(ctx, history, this::setBusy, historyPane::refresh);
        DiagnosePane diagnose = new DiagnosePane(ctx, this::setBusy);
        DnsPane dns = new DnsPane(ctx, this::setBusy);
        MonitorPane monitor = new MonitorPane(ctx, history, this::setBusy, historyPane::refresh);
        SitesPane sites = new SitesPane(ctx, this::setBusy);

        tabs = List.of(new ToggleButton(tr("[ СКОРОСТЬ ]")), new ToggleButton(tr("[ ГДЕ ПРОБЛЕМА ]")), new ToggleButton("[ DNS ]"),
                new ToggleButton(tr("[ МОНИТОРИНГ ]")), new ToggleButton(tr("[ САЙТЫ ]")), new ToggleButton(tr("[ ИСТОРИЯ ]")));
        panes = List.of(speed, diagnose, dns, monitor, sites, historyPane);
        ToggleGroup group = new ToggleGroup();
        for (ToggleButton b : tabs) {
            b.setToggleGroup(group);
            b.setMinWidth(Region.USE_PREF_SIZE);
        }
        tabs.get(0).setSelected(true);
        group.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) a.setSelected(true); // one tab is always open
            else show();
        });
        HBox tabRow = new HBox(8);
        tabRow.getChildren().addAll(tabs);
        tabRow.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(14, tabRow);
        body.getChildren().addAll(panes);
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
        show();
    }

    private void show() {
        for (int i = 0; i < panes.size(); i++) {
            boolean on = tabs.get(i).isSelected();
            panes.get(i).setManaged(on);
            panes.get(i).setVisible(on);
        }
        if (tabs.get(5).isSelected()) historyPane.refresh();
    }

    /** While something runs, the other tabs cannot start a second job. */
    private void setBusy(boolean busy) {
        for (ToggleButton b : tabs) if (!b.isSelected() && b != tabs.get(5)) b.setDisable(busy); // history only reads
    }
}
