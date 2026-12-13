package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.Elevated;
import com.winx.core.Os;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.network.logic.DnsBench;
import com.winx.tools.network.logic.LocalNet;
import com.winx.tools.network.logic.NetFixes;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** DNS tab: which server answers fastest, and switching the adapter to it (with the UAC prompt). */
final class DnsPane extends VBox {

    private final AppContext ctx;
    private final Consumer<Boolean> busyChanged;
    private final Button start = new Button(tr("[ ПРОВЕРИТЬ DNS ]"));
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final Button auto = new Button(tr("[ ВЕРНУТЬ АВТОМАТИЧЕСКИЙ DNS ]"));
    private final Button mine = new Button(tr("[ ВЕРНУТЬ ПРЕЖНИЙ DNS ]"));
    private final Label current = NetUi.text("", "secondary");
    private final Label status = NetUi.text("", "result-line");
    private final VBox result = new VBox(10);
    private String alias;
    /** The addresses the user has set by hand, read from Windows. */
    private List<String> manual = List.of();
    private boolean busy;

    DnsPane(AppContext ctx, Consumer<Boolean> busyChanged) {
        super(14);
        this.ctx = ctx;
        this.busyChanged = busyChanged;
        start.getStyleClass().add("primary");
        start.setOnAction(e -> run());
        stop.setOnAction(e -> ctx.taskRunner().cancelCurrent());
        stop.setManaged(false);
        stop.setVisible(false);
        auto.setOnAction(e -> apply(null));
        mine.setOnAction(e -> apply(before()));
        mine.managedProperty().bind(mine.visibleProperty());
        mine.setVisible(false);
        for (Button b : new Button[]{start, stop, auto, mine}) b.setMinWidth(Region.USE_PREF_SIZE);
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());
        FlowPane row = new FlowPane(10, 8, start, stop, auto, mine);
        if (Os.LINUX) row.getChildren().removeAll(auto, mine); // there DNS is changed in the settings of the desktop
        getChildren().addAll(NetUi.notice(tr("[ i ]  DNS превращает адрес сайта в IP. Быстрый DNS ускоряет открытие новых сайтов, на скорость загрузки и пинг в играх не влияет. Проверка занимает 10–20 секунд и ничего не меняет.")),
                current, row, status, result);
        refreshCurrent();
    }

    private void refreshCurrent() {
        record Now(List<String> servers, String alias, List<String> manual) {}
        CompletableFuture.supplyAsync(() -> {
            String a = LocalNet.adapterAlias();
            return new Now(LocalNet.dnsServers(), a, LocalNet.manualDns(a));
        }).thenAccept(now -> Platform.runLater(() -> {
                    List<String> servers = now.servers();
                    alias = now.alias();
                    manual = now.manual();
                    current.setText(tr("Сейчас: {0}{1}", servers.isEmpty() ? tr("не удалось узнать") : String.join(", ", servers), alias == null ? "" : tr("  ·  адаптер «{0}»", alias)));
                    auto.setDisable(busy || alias == null);
                    showMine();
                }));
    }

    /** The user's own servers as they were before OptiCore changed them, or null. */
    private DnsBench.Server before() {
        String s = alias == null ? null : ctx.settings().network.dnsBefore.get(alias);
        return s == null || s.isEmpty() ? null : mine(List.of(s.split(",")));
    }

    static DnsBench.Server mine(List<String> addresses) {
        return addresses.isEmpty() ? null : new DnsBench.Server(tr("прежний DNS"), addresses.get(0), addresses.size() > 1 ? addresses.get(1) : null, "");
    }

    private void showMine() {
        DnsBench.Server b = before();
        mine.setVisible(b != null);
        mine.setDisable(busy);
        if (b != null) mine.setTooltip(new Tooltip(addresses(b)));
    }

    private static String addresses(DnsBench.Server s) {
        return s.secondary() == null ? s.primary() : s.primary() + ", " + s.secondary();
    }

    private static String compact(DnsBench.Server s) {
        return addresses(s).replace(" ", "");
    }

    /** Own servers are remembered before the first change and forgotten when they are back. */
    private void remember(List<String> was, DnsBench.Server now) {
        var saved = ctx.settings().network.dnsBefore;
        DnsBench.Server own = mine(was);
        saved.putIfAbsent(alias, own == null ? "" : compact(own)); // "" = it was automatic
        if ((now == null ? "" : compact(now)).equals(saved.get(alias))) saved.remove(alias);
        ctx.saveSettings();
    }

    /** Asks several DNS servers the same names and compares how fast they answer. */
    private void run() {
        List<String> servers = LocalNet.dnsServers();
        CompletableFuture<DnsBench.Result> f;
        try {
            f = ctx.taskRunner().submit(tr("Проверка DNS"), false, (listener, token) -> DnsBench.run(servers, DnsBench.DOMAINS, 1500,
                    token, p -> Platform.runLater(() -> status.setText(tr("[ .. ] Спрашиваю серверы… {0}%", Math.round(p * 100))))),
                    ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            return;
        }
        setBusy(true);
        f.whenComplete((r, err) -> Platform.runLater(() -> {
            setBusy(false);
            if (err == null) {
                status.setText("");
                show(r);
                return;
            }
            Throwable cause = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
            if (cause instanceof CancellationException) status.setText(tr("[ -- ] Проверка остановлена."));
            else {
                AppLog.error("DNS test failed", cause);
                status.setText(tr("[ ERR ] Проверка не удалась: {0}", cause.getMessage()));
            }
        }));
    }

    private void setBusy(boolean b) {
        busy = b;
        start.setDisable(b);
        auto.setDisable(b || alias == null);
        mine.setDisable(b);
        stop.setManaged(b);
        stop.setVisible(b);
        busyChanged.accept(b);
        result.setDisable(b);
    }

    /** Draws the table of servers with the fastest one marked. */
    private void show(DnsBench.Result r) {
        GridPane g = NetUi.grid("", tr("СЕРВЕР"), tr("АДРЕС"), tr("ОТВЕТ"), tr("НОВОЕ ИМЯ"), tr("ИЗ КЭША"), tr("ОШИБКИ"), "", "");
        int y = 1;
        for (DnsBench.Row row : r.rows()) {
            boolean best = row == r.best();
            Label place = NetUi.label(best ? "[ 1 ]" : "", "rating-good");
            Label name = NetUi.label(row.server().name() + (row.current() ? tr("  (сейчас)") : ""), best ? "summary-total" : "secondary");
            Label ip = NetUi.label(row.server().primary(), "muted");
            Label median = NetUi.label(NetUi.ms(row.medianMs()), best ? "summary-total" : "secondary");
            Label cold = NetUi.label(NetUi.ms(row.coldMs()), "muted");
            Label warm = NetUi.label(NetUi.ms(row.cachedMs()), "muted");
            Label failed = NetUi.label(tr("{0} из {1}", row.failed(), row.asked()), row.failed() > 0 ? "rating-bad" : "muted");
            Label note = NetUi.label(row.server().note(), "muted");
            g.addRow(y++, place, name, ip, median, cold, warm, failed, note);
            if (!Os.LINUX && !row.current() && row.server().secondary() != null) {
                Button use = new Button(tr("[ ПОСТАВИТЬ ]"));
                use.setMinWidth(Region.USE_PREF_SIZE);
                use.setDisable(alias == null);
                use.setOnAction(e -> apply(row.server()));
                g.add(use, 8, y - 1);
            }
        }
        result.getChildren().setAll(new Panel(tr("Результат"), g, NetUi.divider(), NetUi.text(r.advice(), "summary-total"),
                NetUi.text(tr("«Новое имя» — первый запрос сайта (сервер может искать его сам), «из кэша» — повторный. Ответ — медиана всех {0} запросов.", r.rows().isEmpty() ? 0 : r.rows().get(0).asked()), "muted")));
    }

    /** Sets the adapter to {@code server}; null = back to automatic. */
    private void apply(DnsBench.Server server) {
        if (alias == null) return;
        String what = server == null ? tr("автоматический DNS (от роутера или провайдера)")
                : server.name() + " (" + addresses(server) + ")";
        List<String> was = manual;
        String back = before() != null || !was.isEmpty() && !ctx.settings().network.dnsBefore.containsKey(alias) ? tr("Вернуть прежний DNS") : tr("Вернуть автоматический DNS");
        if (!WinxDialog.confirm(window(), server == null ? tr("Вернуть автоматический DNS?") : server.equals(before()) ? tr("Вернуть прежний DNS?") : tr("Поставить DNS {0}?", server.name()),
                tr("Адаптер «{0}» получит {1}. Это действует для всех сетей этого адаптера.\n\nWindows попросит права администратора. Вернуть как было можно кнопкой «{2}».", alias, what, back),
                server == null ? tr("ВЕРНУТЬ") : tr("ПОСТАВИТЬ"), false)) {
            return;
        }
        String cmd = NetFixes.dnsCommand(alias, server);
        status.setText(tr("[ .. ] Меняю DNS… подтвердите запрос Windows."));
        setBusy(true);
        CompletableFuture.supplyAsync(() -> {
            try {
                return Elevated.run(cmd, 30_000);
            } catch (InterruptedException e) {
                return -1;
            }
        }).thenAccept(code -> Platform.runLater(() -> {
            setBusy(false);
            if (code == Elevated.DECLINED) {
                status.setText(tr("[ -- ] DNS не изменён: права администратора не получены."));
            } else if (code == 0) {
                status.setText(tr("[ OK ] Готово: {0}.", what));
                remember(was, server);
                ctx.actionLog().append("network", tr("DNS адаптера «{0}»: {1}", alias, what));
            } else {
                status.setText(tr("[ ERR ] Windows не смогла сменить DNS (код {0}).", code));
                AppLog.warn("DNS change failed with code " + code + ": " + cmd);
            }
            refreshCurrent();
        }));
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
