package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.core.AppLog;
import com.winx.core.ProgressListener;
import com.winx.core.TaskRunner;
import com.winx.tools.network.logic.ServiceCheck;
import com.winx.ui.components.Panel;
import com.winx.ui.components.WinxDialog;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/** Sites tab: do popular sites open from here, and how fast. */
final class SitesPane extends VBox {

    private final AppContext ctx;
    private final Consumer<Boolean> busyChanged;
    private final TextField custom = new TextField();
    private final Button start = new Button(tr("[ ПРОВЕРИТЬ САЙТЫ ]"));
    private final Button stop = new Button(tr("[ ОСТАНОВИТЬ ]"));
    private final Label status = NetUi.text("", "result-line");
    private final GridPane grid = NetUi.grid("", tr("САЙТ"), tr("ОТКРЫЛСЯ ЗА"), tr("ИЗ НИХ DNS"), "");
    private final Label summary = NetUi.text("", "summary-total");
    private final Map<String, Label[]> cells = new HashMap<>();

    SitesPane(AppContext ctx, Consumer<Boolean> busyChanged) {
        super(14);
        this.ctx = ctx;
        this.busyChanged = busyChanged;
        custom.setPromptText(tr("свой сайт, например example.com"));
        custom.setPrefColumnCount(26);
        custom.setText(ctx.settings().network.customSite);
        start.getStyleClass().add("primary");
        start.setOnAction(e -> run());
        custom.setOnAction(e -> run());
        stop.setOnAction(e -> ctx.taskRunner().cancelCurrent());
        stop.setManaged(false);
        stop.setVisible(false);
        for (Button b : new Button[]{start, stop}) b.setMinWidth(Region.USE_PREF_SIZE);
        status.managedProperty().bind(status.textProperty().isNotEmpty());
        status.visibleProperty().bind(status.managedProperty());
        summary.managedProperty().bind(summary.textProperty().isNotEmpty());
        summary.visibleProperty().bind(summary.managedProperty());
        HBox row = new HBox(10, start, stop, custom);
        row.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(NetUi.notice(tr("[ i ]  Проверяет, открываются ли популярные сайты и сколько ждать ответа. Это проверка доступности, а не скорости видео: сайт может открываться, а видео — тормозить.")),
                row, status, new Panel(tr("Сайты"), grid, summary));
        fill(services());
    }

    private List<ServiceCheck.Service> services() {
        List<ServiceCheck.Service> list = new ArrayList<>();
        ServiceCheck.Service own = ServiceCheck.custom(custom.getText());
        if (own != null) list.add(own);
        list.addAll(ServiceCheck.LIST);
        return list;
    }

    /** Rows for every site with dashes, so the table does not jump while answers come. */
    private void fill(List<ServiceCheck.Service> list) {
        grid.getChildren().removeIf(n -> GridPane.getRowIndex(n) != null && GridPane.getRowIndex(n) > 0);
        cells.clear();
        int y = 1;
        for (ServiceCheck.Service s : list) {
            Label[] c = {NetUi.label("[ .. ]", "muted"), NetUi.label(s.name(), "secondary"), NetUi.label("—", "secondary"),
                    NetUi.label("—", "muted"), NetUi.label("", "muted")};
            c[0].setMinWidth(Region.USE_PREF_SIZE);
            grid.addRow(y++, c);
            cells.put(s.url(), c);
        }
    }

    /** Checks all the sites at once and shows each answer as soon as it is there. */
    private void run() {
        String text = custom.getText() == null ? "" : custom.getText().strip();
        if (!text.isEmpty() && ServiceCheck.custom(text) == null) {
            status.setText(tr("[ ERR ] «{0}» — не похоже на адрес сайта.", text));
            return;
        }
        ctx.settings().network.customSite = text;
        ctx.saveSettings();
        List<ServiceCheck.Service> list = services();
        CompletableFuture<List<ServiceCheck.Row>> f;
        try {
            f = ctx.taskRunner().submit(tr("Проверка сайтов"), false,
                    (listener, token) -> ServiceCheck.run(list, token, r -> Platform.runLater(() -> showRow(r))),
                    ProgressListener.NONE);
        } catch (TaskRunner.BusyException e) {
            WinxDialog.info(window(), tr("Подождите"), e.getMessage());
            return;
        }
        fill(list);
        summary.setText("");
        status.setText(tr("[ .. ] Проверяю {0} сайтов…", list.size()));
        setBusy(true);
        f.whenComplete((rows, err) -> Platform.runLater(() -> {
            setBusy(false);
            if (err == null) {
                status.setText("");
                summary.setText(summarize(rows));
                return;
            }
            Throwable cause = err instanceof CompletionException && err.getCause() != null ? err.getCause() : err;
            if (cause instanceof CancellationException) status.setText(tr("[ -- ] Проверка остановлена."));
            else {
                AppLog.error("Site check failed", cause);
                status.setText(tr("[ ERR ] Проверка не удалась: {0}", cause.getMessage()));
            }
        }));
    }

    /** Puts the answer of one site into its row. */
    private void showRow(ServiceCheck.Row r) {
        Label[] c = cells.get(r.service().url());
        if (c == null) return;
        c[0].setText(switch (r.state()) {
            case OK -> "[ OK ]";
            case SLOW -> "[ !! ]";
            case FAIL -> "[ XX ]";
        });
        c[0].getStyleClass().setAll("label", r.state() == ServiceCheck.State.OK ? "rating-good" : "rating-bad");
        c[1].getStyleClass().setAll("label", "summary-total");
        c[2].setText(r.totalMs() == null ? "—" : seconds(r.totalMs()));
        c[3].setText(r.dnsMs() == null ? "—" : NetUi.ms(r.dnsMs()));
        c[4].setText(r.detail());
    }

    /** One sentence about all the sites: what does not open, what is slow and what to try. */
    static String summarize(List<ServiceCheck.Row> rows) {
        List<String> failed = rows.stream().filter(r -> r.state() == ServiceCheck.State.FAIL).map(r -> r.service().name()).toList();
        long slow = rows.stream().filter(r -> r.state() == ServiceCheck.State.SLOW).count();
        int open = rows.size() - failed.size();
        if (open == 0) return tr("Не открылся ни один сайт — похоже, интернета нет. Запустите «Где проблема».");
        String s = tr("Открываются {0} из {1}.", open, rows.size());
        if (!failed.isEmpty()) {
            s += tr(" Не открываются: {0}. Если у других они работают — попробуйте другой DNS (вкладка «DNS») или очистите кэш DNS («Где проблема» → «Быстрые исправления»).", String.join(", ", failed));
        }
        if (slow > 0) s += tr(" Медленно (дольше {0} с): {1}.", ServiceCheck.SLOW_MS / 1000, slow);
        return s;
    }

    private static String seconds(double ms) {
        return ms < 1000 ? Math.round(ms) + " ms" : String.format(java.util.Locale.ROOT, tr("%.1f с"), ms / 1000).replace('.', com.winx.core.L.decimalPoint());
    }

    private void setBusy(boolean b) {
        start.setDisable(b);
        custom.setDisable(b);
        stop.setManaged(b);
        stop.setVisible(b);
        busyChanged.accept(b);
    }

    private Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }
}
