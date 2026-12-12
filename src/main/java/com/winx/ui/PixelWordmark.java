package com.winx.ui;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * The "OPTICORE" wordmark in the style of a corporate logo on an old CRT: wide blocky
 * letters slanted forward, cut by thin horizontal scan lines, with a faint grey copy
 * shifted to the left like colour fringing on a tube. Drawn on a Canvas, again when the theme changes.
 */
public final class PixelWordmark extends Canvas {

    /** Letters on a unit grid, 7 rows high, '#' = filled. */
    private static final String[] O = {"######", "##..##", "##..##", "##..##", "##..##", "##..##", "######"};
    private static final String[][] LETTERS = {
            O,
            {"######", "##..##", "##..##", "######", "##....", "##....", "##...."},             // P
            {"######", "..##..", "..##..", "..##..", "..##..", "..##..", "..##.."},             // T
            {"##", "##", "##", "##", "##", "##", "##"},                                       // I
            {"######", "##....", "##....", "##....", "##....", "##....", "######"},             // C
            O,
            {"######", "##..##", "##..##", "#####.", "##.##.", "##..##", "##..##"},             // R
            {"######", "##....", "##....", "#####.", "##....", "##....", "######"},             // E
    };
    private static final double LETTER_GAP = 1.0;  // in units
    private static final double SLANT = 0.24;       // horizontal shift per pixel of height
    private static final double LETTER_HEIGHT = 0.86; // of the canvas height

    private final double unit;
    private final double top;
    private final double ghostShift;

    public PixelWordmark(double height) {
        unit = height * LETTER_HEIGHT / 7;
        top = (height - unit * 7) / 2;
        double width = 0;
        for (int i = 0; i < LETTERS.length; i++) width += LETTERS[i][0].length() + (i > 0 ? LETTER_GAP : 0);
        ghostShift = Math.max(3, Math.round(unit * 0.3));
        double slantRoom = SLANT * height;
        setWidth(Math.ceil(width * unit + slantRoom + ghostShift));
        setHeight(height);
        draw();
        Theme.onChange(this, this::draw);
    }

    private void draw() {
        GraphicsContext g = getGraphicsContext2D();
        double height = getHeight();
        g.setTransform(1, 0, 0, 1, 0, 0);
        g.clearRect(0, 0, getWidth(), height);
        // x' = x + SLANT * (height - y): the top leans to the right
        g.setTransform(1, 0, -SLANT, 1, SLANT * height, 0);
        draw(g, unit, top, 0, Theme.color("#5C5C5C", "#B4B4B4"));
        draw(g, unit, top, ghostShift, Theme.color("#F2F2F2", "#000000"));

        // scan lines across the letters: one see-through pixel row every few rows
        g.setTransform(1, 0, 0, 1, 0, 0);
        double step = Math.max(4, Math.round(unit * 0.62));
        for (double y = top + step - 1; y < top + unit * 7; y += step) {
            g.clearRect(0, Math.round(y), getWidth(), 1);
        }
    }

    private static void draw(GraphicsContext g, double unit, double top, double dx, Color color) {
        g.setFill(color);
        double x = dx;
        for (String[] letter : LETTERS) {
            for (int r = 0; r < letter.length; r++) {
                String row = letter[r];
                int c = 0;
                while (c < row.length()) {
                    if (row.charAt(c) != '#') { c++; continue; }
                    int end = c;
                    while (end < row.length() && row.charAt(end) == '#') end++;
                    // a hair of overlap so neighbouring runs don't leave seams
                    g.fillRect(x + c * unit, top + r * unit, (end - c) * unit + 0.5, unit + 0.5);
                    c = end;
                }
            }
            x += (letter[0].length() + LETTER_GAP) * unit;
        }
    }
}
