package com.winx.tools.network;

import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.Locale;

/** Small building blocks shared by the tabs of the internet screen. */
final class NetUi {

    private NetUi() {}

    static Label label(String text, String... styles) {
        Label l = new Label(text);
        l.getStyleClass().addAll(styles);
        return l;
    }

    /** A label that wraps instead of being cut. */
    static Label text(String text, String... styles) {
        Label l = label(text, styles);
        l.setWrapText(true);
        l.setMinWidth(0);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }

    static HBox notice(String text) {
        HBox row = new HBox(text(text, "secondary"));
        row.getStyleClass().add("notice-row");
        return row;
    }

    static Region divider() {
        Region d = new Region();
        d.getStyleClass().add("divider");
        return d;
    }

    static GridPane grid(String... head) {
        GridPane g = new GridPane();
        g.setHgap(18);
        g.setVgap(4);
        for (int c = 0; c < head.length; c++) g.add(label(head[c], "muted", "small"), c, 0);
        return g;
    }

    /** "[ OK ]", "[ !! ]" or "[ XX ]" with the matching colour. */
    static Label mark(Boolean good) {
        Label l = label(good == null ? "[ XX ]" : good ? "[ OK ]" : "[ !! ]",
                good == null ? "rating-bad" : good ? "rating-good" : "rating-bad");
        l.setMinWidth(Region.USE_PREF_SIZE);
        return l;
    }

    static String ms(Double v) {
        return v == null ? "—" : Math.round(v) + " ms";
    }

    static String pct(double v) {
        return SpeedPane.fmtPct(v);
    }

    static String signed(Double pct) {
        if (pct == null) return "—";
        return (pct >= 0 ? "+" : "−") + String.format(Locale.ROOT, "%.0f", Math.abs(pct)) + "%";
    }

    static String duration(double sec) {
        long s = Math.round(sec);
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%02d:%02d", s / 60, s % 60);
    }
}
