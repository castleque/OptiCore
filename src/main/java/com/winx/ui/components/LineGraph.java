package com.winx.ui.components;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.winx.core.L.tr;

/** A value over time as a plain line on a Canvas: lighter than LineChart (SRS FR-N02). Used by the internet test and the benchmark. */
public final class LineGraph extends Region {

    private final Canvas canvas = new Canvas();
    private final List<double[]> points = new ArrayList<>();
    private double seconds = 10;
    private String unit = tr("Мбит/с");
    /** Captions under the ends of the horizontal axis; null = seconds. */
    private String xLeft;
    private String xRight;

    public LineGraph() {
        getChildren().add(canvas);
        setMinHeight(120);
        setPrefHeight(160);
        getStyleClass().add("speed-graph");
        com.winx.ui.Theme.onChange(this, this::draw);
    }

    /** @param durationSec width of the time axis; @param unit caption of the value axis */
    public void reset(double durationSec, String unit) {
        this.unit = unit;
        reset(durationSec);
    }

    /** @param durationSec width of the time axis */
    public void reset(double durationSec) {
        seconds = durationSec;
        points.clear();
        draw();
    }

    /** Captions for a horizontal axis that is not time, e.g. test numbers; nulls go back to seconds. */
    public void setXLabels(String left, String right) {
        xLeft = left;
        xRight = right;
        draw();
    }

    public void add(double sec, double mbps) {
        points.add(new double[]{sec, mbps});
        draw();
    }

    /** Several points at once, one redraw. */
    public void addAll(List<double[]> more) {
        points.addAll(more);
        draw();
    }

    public void show(List<double[]> samples, double durationSec, String unit) {
        this.unit = unit;
        show(samples, durationSec);
    }

    public void show(List<double[]> samples, double durationSec) {
        seconds = durationSec;
        points.clear();
        points.addAll(samples);
        draw();
    }

    /** The canvas does not grow by itself, so the size is passed to it here. */
    @Override
    protected void layoutChildren() {
        double w = Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset());
        double h = Math.max(0, getHeight() - snappedTopInset() - snappedBottomInset());
        canvas.relocate(snappedLeftInset(), snappedTopInset());
        if (canvas.getWidth() != w || canvas.getHeight() != h) {
            canvas.setWidth(w);
            canvas.setHeight(h);
            draw();
        }
    }

    /** Draws the grid, the labels and the line. The scale is chosen by the biggest value. */
    private void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        if (w < 40 || h < 30) return;
        Color grid = com.winx.ui.Theme.color("#262626", "#DDDDDD");
        Color axis = com.winx.ui.Theme.color("#6E6E6E", "#4F4F4F");
        Color line = com.winx.ui.Theme.color("#E8E8E8", "#0A0A0A");
        double left = 44;
        double bottom = h - 16;
        double top = 6;
        double max = niceMax(points.stream().mapToDouble(p -> p[1]).max().orElse(0));

        g.setFont(Font.font(com.winx.ui.Theme.fontFamily(), 13));
        g.setLineWidth(1);
        for (int i = 0; i <= 4; i++) {
            double y = Math.round(bottom - (bottom - top) * i / 4) + 0.5;
            g.setStroke(grid);
            g.strokeLine(left, y, w, y);
            g.setFill(axis);
            g.fillText(format(max * i / 4), 2, y + 3);
        }
        g.setFill(axis);
        String rightText = xRight != null ? xRight
                : seconds >= 120 ? tr("{0} мин", Math.round(seconds / 60)) : tr("{0} с", Math.round(seconds));
        g.fillText(xLeft != null ? xLeft : tr("0 с"), left, h - 3);
        g.fillText(rightText, w - 6 - rightText.length() * 6, h - 3);
        g.fillText(unit, left + 4, top + 10);
        if (points.isEmpty()) return;

        double[] xs = new double[points.size() + 2];
        double[] ys = new double[points.size() + 2];
        for (int i = 0; i < points.size(); i++) {
            double[] p = points.get(i);
            xs[i + 1] = left + (w - left) * Math.min(1, p[0] / seconds);
            ys[i + 1] = bottom - (bottom - top) * (max == 0 ? 0 : p[1] / max);
        }
        xs[0] = xs[1];
        ys[0] = bottom;
        xs[xs.length - 1] = xs[xs.length - 2];
        ys[ys.length - 1] = bottom;
        g.setFill(line.deriveColor(0, 1, 1, 0.07));
        g.fillPolygon(xs, ys, xs.length);
        g.setStroke(line);
        g.setLineWidth(1.5);
        g.strokePolyline(java.util.Arrays.copyOfRange(xs, 1, xs.length - 1),
                java.util.Arrays.copyOfRange(ys, 1, ys.length - 1), points.size());
    }

    /** 1, 2, 5 × 10^n above the value, so the scale has round numbers. */
    static double niceMax(double v) {
        if (v <= 0) return 10;
        double p = Math.pow(10, Math.floor(Math.log10(v)));
        for (double m : new double[]{1, 2, 5, 10}) if (m * p >= v * 1.1) return m * p;
        return 10 * p;
    }

    private static String format(double v) {
        return v >= 10 || v == 0 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }
}
