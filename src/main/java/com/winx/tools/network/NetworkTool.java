package com.winx.tools.network;

import com.winx.AppContext;
import com.winx.tools.OverviewCard;
import com.winx.tools.Tool;
import com.winx.tools.network.logic.NetHistory;
import com.winx.tools.network.logic.NetResult;
import com.winx.tools.network.logic.QualityRules;
import javafx.scene.Node;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.winx.core.L.tr;

/** Tool 3: internet speed and quality, in plain words (SRS part 6). */
public final class NetworkTool implements Tool {

    static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM HH:mm");

    private final AppContext ctx;

    public NetworkTool(AppContext ctx) {
        this.ctx = ctx;
    }

    @Override public String id() { return "network"; }
    @Override public String title() { return tr("ИНТЕРНЕТ"); }
    @Override public String screenTitle() { return tr("Проверка интернета"); }
    @Override public String description() { return tr("Скорость, пинг и стабильность подключения — и подойдёт ли он для игр, звонков и 4K."); }
    @Override public boolean requiresAdmin() { return false; }

    @Override
    public Node createView() {
        return new NetworkView(ctx);
    }

    /** The card on the overview: the latest speed, the ping and what the connection is good for. */
    @Override
    public OverviewCard overviewCard() {
        List<String> lines = new ArrayList<>();
        new NetHistory(ctx.paths().historyFile()).latest().ifPresentOrElse(r -> {
            lines.add(tr("↓ {0} · ↑ {1} Мбит/с · пинг {2}", mbps(r.downMbps()), mbps(r.upMbps()), ms(r.pingMs())));
            QualityRules.Rating k4 = r.rate(QualityRules.Use.STREAMING_4K);
            lines.add(tr("{0} · игры {1}{2}", when(r), r.rate(QualityRules.Use.GAMES).label().toLowerCase(Locale.ROOT), k4 == null ? "" : ", 4K " + k4.label().toLowerCase(Locale.ROOT)));
        }, () -> {
            lines.add(tr("Скорость, пинг и стабильность подключения."));
            lines.add(tr("Ещё не проверялся"));
        });
        return new OverviewCard(lines, tr("НАЧАТЬ ТЕСТ"));
    }

    static String when(NetResult r) {
        return WHEN.format(Instant.parse(r.time()).atZone(ZoneId.systemDefault()));
    }

    /** Config of the advanced launch from its saved values. */
    static com.winx.tools.network.logic.SpeedTest.Config config(com.winx.core.Settings.NetworkAdvanced a) {
        var speed = new com.winx.tools.network.logic.ThroughputTest.Settings(a.streams, a.speedSeconds * 1000L, 2000, 250,
                256 * 1024, 64L * 1024 * 1024);
        var game = a.game ? new com.winx.tools.network.logic.GameTest.Config(a.tickRate, a.packetBytes, a.randomSize, a.gameSeconds) : null;
        return new com.winx.tools.network.logic.SpeedTest.Config(a.pings, speed, 400, a.download, a.upload,
                a.download && a.bufferbloat, game);
    }

    /** "—" when that part was not measured. */
    static String mbps(Double v) {
        if (v == null) return "—";
        return v >= 100 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    static String ms(double v) {
        return Math.round(v) + " ms";
    }
}
