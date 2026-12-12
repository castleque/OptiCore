package com.winx.tools.tweaks;

import com.winx.tools.tweaks.logic.SelectionColor;
import com.winx.ui.components.Panel;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;

import java.util.Locale;
import java.util.concurrent.Callable;

import static com.winx.core.L.tr;

/** «Цвет выделения»: any colour, by square and strip, by code or from a few ready ones. */
final class SelectionPane extends VBox {

    private static final int W = 240;
    private static final int H = 130;
    private static final int STRIP = 16;
    private static final int[] READY = {SelectionColor.STANDARD, 0x5A5855, 0xFFFFFF, 0xE81123, 0xF7630C, 0xFFB900, 0x10893E, 0x00B7C3, 0x8764B8, 0xB400B4, 0xE3008C};

    private final TweaksContext tc;
    private final SelectionColor colors;
    private final Canvas square = new Canvas(W, H);
    private final Canvas strip = new Canvas(W, STRIP);
    private final TextField code = new TextField();
    private final Region sample = new Region();
    private final Label status = Ui.status();
    private final Button apply = Ui.button(tr("ПРИМЕНИТЬ"), this::apply);
    private final Button revert = Ui.button(tr("ВЕРНУТЬ КАК БЫЛО"), this::revert);
    private double hue;
    private double saturation;
    private double brightness;
    private boolean typing;

    SelectionPane(TweaksContext tc) {
        this(tc, new SelectionColor(tc.reg, tc.engine));
    }

    SelectionPane(TweaksContext tc, SelectionColor colors) {
        this.tc = tc;
        this.colors = colors;

        square.setOnMousePressed(e -> pickShade(e.getX(), e.getY()));
        square.setOnMouseDragged(e -> pickShade(e.getX(), e.getY()));
        strip.setOnMousePressed(e -> pickHue(e.getX()));
        strip.setOnMouseDragged(e -> pickHue(e.getX()));
        square.setCursor(javafx.scene.Cursor.CROSSHAIR);
        strip.setCursor(javafx.scene.Cursor.H_RESIZE);

        code.setPrefColumnCount(8);
        code.setMaxWidth(Region.USE_PREF_SIZE);
        code.textProperty().addListener((o, a, v) -> {
            if (typing) return;
            Integer rgb = parse(v);
            apply.setDisable(rgb == null);
            if (rgb != null) choose(rgb, false);
        });

        sample.setPrefSize(150, 78);
        sample.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane desk = new StackPane(sample);
        desk.setStyle("-fx-background-color: #0A0A0A; -fx-padding: 12;");
        desk.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        FlowPane ready = new FlowPane(6, 6);
        for (int rgb : READY) ready.getChildren().add(swatch(rgb));
        ready.setPrefWrapLength(11 * 30);

        Label codeLabel = new Label(tr("Код цвета"));
        codeLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox codeRow = new HBox(10, codeLabel, code);
        codeRow.setAlignment(Pos.CENTER_LEFT);
        HBox picker = new HBox(18, new VBox(8, square, strip), new VBox(10, desk, codeRow));
        apply.getStyleClass().add("primary");
        revert.setTooltip(new Tooltip(tr("Возвращает состояние, которое было до изменений в OptiCore.")));
        revert.managedProperty().bind(revert.visibleProperty());

        Panel panel = new Panel(tr("Цвет выделения"),
                Ui.muted(tr("Рамка, которой вы обводите файлы на рабочем столе и в Проводнике, и выделенный текст в старых программах. Меняется сразу. Если рамка осталась прежней, выйдите из Windows и войдите снова.")),
                ready, picker, new HBox(10, apply, revert), status);
        panel.setSpacing(12);
        getChildren().add(panel);
        refresh();
    }

    private void refresh() {
        choose(colors.current(), true);
        revert.setVisible(colors.canRevert());
    }

    private Button swatch(int rgb) {
        Button b = new Button();
        String tip = rgb == SelectionColor.STANDARD ? tr("Обычный синий Windows") : hex(rgb);
        b.setTooltip(new Tooltip(tip));
        b.setAccessibleText(tip);
        b.setStyle("-fx-background-color: " + hex(rgb) + "; -fx-background-radius: 3; -fx-border-color: -winx-border; -fx-border-radius: 3; -fx-padding: 0;");
        b.setMinSize(24, 24);
        b.setMaxSize(24, 24);
        b.setOnAction(e -> choose(rgb, true));
        return b;
    }

    private void pickShade(double x, double y) {
        saturation = clamp(x / W);
        brightness = 1 - clamp(y / H);
        show(true);
    }

    private void pickHue(double x) {
        hue = clamp(x / W) * 359.9;
        if (saturation == 0 || brightness == 0) saturation = brightness = 1; // from grey the strip would change nothing
        show(true);
    }

    private void choose(int rgb, boolean writeCode) {
        Color c = Color.rgb(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255);
        if (c.getSaturation() > 0) hue = c.getHue(); // grey has no hue: keep the strip where it is
        saturation = c.getSaturation();
        brightness = c.getBrightness();
        show(writeCode);
    }

    private int rgb() {
        Color c = Color.hsb(hue, saturation, brightness);
        return (int) Math.round(c.getRed() * 255) << 16 | (int) Math.round(c.getGreen() * 255) << 8 | (int) Math.round(c.getBlue() * 255);
    }

    private void show(boolean writeCode) {
        String hex = hex(rgb());
        GraphicsContext g = square.getGraphicsContext2D();
        g.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE, new Stop(0, Color.WHITE), new Stop(1, Color.hsb(hue, 1, 1))));
        g.fillRect(0, 0, W, H);
        g.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, Color.TRANSPARENT), new Stop(1, Color.BLACK)));
        g.fillRect(0, 0, W, H);
        double x = Math.min(W - 5, Math.max(5, saturation * W));
        double y = Math.min(H - 5, Math.max(5, (1 - brightness) * H));
        g.setStroke(Color.BLACK);
        g.strokeRect(x - 4.5, y - 4.5, 9, 9);
        g.setStroke(Color.WHITE);
        g.strokeRect(x - 3.5, y - 3.5, 7, 7);

        GraphicsContext s = strip.getGraphicsContext2D();
        Stop[] stops = new Stop[7];
        for (int i = 0; i < 7; i++) stops[i] = new Stop(i / 6.0, Color.hsb(i == 6 ? 359.9 : i * 60, 1, 1));
        s.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE, stops));
        s.fillRect(0, 0, W, STRIP);
        double h = Math.min(W - 3, Math.max(3, hue / 360 * W));
        s.setFill(Color.BLACK);
        s.fillRect(h - 3, 0, 6, STRIP);
        s.setFill(Color.WHITE);
        s.fillRect(h - 1.5, 0, 3, STRIP);

        sample.setStyle("-fx-background-color: " + hex + "55; -fx-border-color: " + hex + ";");
        if (writeCode) {
            typing = true;
            code.setText(hex);
            typing = false;
            apply.setDisable(false);
        }
    }

    private void apply() {
        Integer rgb = parse(code.getText());
        if (rgb != null) run(() -> colors.apply(rgb), tr("Цвет выделения: {0}", hex(rgb)));
    }

    private void revert() {
        run(colors::revert, tr("Цвет выделения: возвращён прежний"));
    }

    private void run(Callable<Boolean> change, String log) {
        apply.setDisable(true);
        revert.setDisable(true);
        tc.change(this, tr("Цвет выделения"), (l, t) -> change.call(), (ok, err) -> {
            apply.setDisable(false);
            revert.setDisable(false);
            if (Boolean.TRUE.equals(ok)) {
                refresh();
                status.setText("[ OK ] " + log);
                tc.log(log);
            } else {
                status.setText("[ ERR ] " + (err == null ? tr("не удалось") : err.getMessage()));
            }
        });
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb);
    }

    /** "#5A5855", "5a5855" or "90 88 85"; null when it is not a colour. */
    static Integer parse(String text) {
        String s = text == null ? "" : text.trim();
        if (s.matches("#?[0-9a-fA-F]{6}")) return Integer.parseInt(s.replace("#", ""), 16);
        if (!s.matches("\\d{1,3}[ ,]+\\d{1,3}[ ,]+\\d{1,3}")) return null;
        int rgb = 0;
        for (String p : s.split("[ ,]+")) {
            if (Integer.parseInt(p) > 255) return null;
            rgb = rgb << 8 | Integer.parseInt(p);
        }
        return rgb;
    }
}
