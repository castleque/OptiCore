package com.winx.ui;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The big "live" WINX asterisk from the author's reference picture: a pixel grid where,
 * one spoke at a time, the squares dissolve into flickering 0/1 digits from the tip
 * inwards and then assemble back. A row of stars runs under the horizontal bar, a cursor
 * square blinks at the edge of the dissolving part, and stray digits spark at the edges.
 * <p>
 * Drawn on one small Canvas at {@value #FPS} frames per second, and only while it is on
 * screen and the window is not minimised.
 */
public final class LiveLogo extends Canvas {

    /** Traced from the reference: X = square. Centre of the asterisk is row 18, column 19. */
    private static final String[] GRID = {
            ".................XXXX..................",
            ".................XXXXX....XX...........",
            ".................XXXXX....XXXX.........",
            ".................XXXXX...XXXXXX........",
            ".................XXXXX...XXXXXX........",
            ".................XXXXX..XXXXXX.........",
            ".................XXXXX..XXXXXX.........",
            "....X............XXXXX.XXXXXX..........",
            "...XXXX..........XXXXXXXXXXXX..........",
            "...XXXXXX........XXXXXXXXXXX...........",
            "..XXXXXXXX.......XXXXXXXXXX............",
            "..XXXXXXXXXX.....XXXXXXXXXX............",
            "...XXXXXXXXXXX...XXXXXXXXX.............",
            ".....XXXXXXXXXXX.XXXXXXXXX.............",
            ".......XXXXXXXXXXXXXXXXXX..............",
            ".........XXXXXXXXXXXXXXX...............",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "...............XXXXXXXXXXXXXX..........",
            "..............XXXXXXXXXXXXXXXXX........",
            "..............XXXXXXXXXXXXXXXXXXX......",
            ".............XXXXXXXXX..XXXXXXXXXXX....",
            ".............XXXXXXXXX....XXXXXXXXXX...",
            "............XXXXXXXXXX.....XXXXXXXXXX..",
            "............XXXXXXXXXX.......XXXXXXXX..",
            "...........XXXXXXXXXXX.........XXXXX...",
            "..........XXXXXX.XXXXX...........XXX...",
            "..........XXXXXX.XXXXX............X....",
            ".........XXXXXX..XXXXX.................",
            ".........XXXXXX..XXXXX.................",
            "........XXXXXX...XXXXX.................",
            "........XXXXXX...XXXXX.................",
            "..........XXX....XXXXX.................",
            ".................XXXXX.................",
            ".................XXXXX.................",
    };
    private static final int ROWS = GRID.length;
    private static final int COLS = GRID[0].length();
    private static final int CENTER_ROW = 18;
    private static final int CENTER_COL = 19;
    private static final int STAR_ROW = 21;

    private static final int FPS = 10;
    private static final int GLITCH_TICKS = 46;


    private record Cell(int row, int col, int spoke, double dist) {}

    private record Spark(int row, int col, char ch, int until) {}

    private final double cell;
    /** Below this size digits can't be read, so dissolved cells flicker as grey specks. */
    private final boolean tiny;
    private final Random random = new Random();
    private final List<Cell> cells = new ArrayList<>();
    private final double[] spokeLength = new double[8];
    private final char[][] digits = new char[ROWS][COLS];
    private final List<Spark> sparks = new ArrayList<>();
    private final Timeline timer;
    private boolean watchingWindow;

    private int tick;
    private int glitchSpoke = 1; // starts on the upper-right spoke, like the picture
    private int glitchStart;

    /** @param cellSize size of one grid square in pixels (the gap is included) */
    public LiveLogo(double cellSize) {
        super(COLS * cellSize, ROWS * cellSize);
        this.cell = cellSize;
        this.tiny = cellSize < 5;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                digits[r][c] = random.nextBoolean() ? '1' : '0';
                if (GRID[r].charAt(c) != 'X') continue;
                double dy = CENTER_ROW - r, dx = c - CENTER_COL;
                double angle = Math.toDegrees(Math.atan2(dy, dx));
                int spoke = Math.floorMod((int) Math.round(angle / 45.0), 8);
                double dist = Math.hypot(dx, dy);
                cells.add(new Cell(r, c, spoke, dist));
                spokeLength[spoke] = Math.max(spokeLength[spoke], dist);
            }
        }
        timer = new Timeline(new KeyFrame(Duration.millis(1000.0 / FPS), e -> step()));
        timer.setCycleCount(Timeline.INDEFINITE);
        sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) {
                timer.stop();
                return;
            }
            timer.play();
            if (!watchingWindow && scene.getWindow() instanceof Stage stage) {
                watchingWindow = true;
                stage.iconifiedProperty().addListener((oo, aa, min) -> {
                    if (min) timer.pause();
                    else if (getScene() != null) timer.play();
                });
            }
        });
        glitchStart = -GLITCH_TICKS / 2; // first frame: already half dissolved, as in the reference
        draw();
        Theme.onChange(this, this::draw);
    }

    private void step() {
        tick++;
        if (tick - glitchStart >= GLITCH_TICKS) {
            int next;
            do next = random.nextInt(8); while (next == glitchSpoke);
            glitchSpoke = next;
            glitchStart = tick;
        }
        // flicker some digits
        for (int i = 0; i < 40; i++) {
            int r = random.nextInt(ROWS), c = random.nextInt(COLS);
            digits[r][c] = digits[r][c] == '0' ? '1' : '0';
        }
        sparks.removeIf(s -> s.until() <= tick);
        if (random.nextInt(3) == 0) addSpark();
        draw();
    }

    /** How far from the spoke tip the dissolve reaches now, 0..1 of the spoke length. */
    private double dissolveDepth() {
        double t = (double) (tick - glitchStart) / GLITCH_TICKS;
        double tri = t < 0.5 ? t * 2 : (1 - t) * 2; // grows, then shrinks back
        return Math.max(0, Math.min(1, tri)) * 0.6;
    }

    private void addSpark() {
        Cell c = cells.get(random.nextInt(cells.size()));
        int r = c.row() + random.nextInt(3) - 1, col = c.col() + random.nextInt(5) - 2;
        if (r < 0 || r >= ROWS || col < 0 || col >= COLS || GRID[r].charAt(col) == 'X') return;
        char ch = "0011*".charAt(random.nextInt(5));
        sparks.add(new Spark(r, col, ch, tick + 3 + random.nextInt(6)));
    }

    private void draw() {
        GraphicsContext g = getGraphicsContext2D();
        Color square = Theme.color("#F2F2F2", "#000000");
        Color digit = Theme.color("#B8B8B8", "#3A3A3A");
        Color dim = Theme.color("#767676", "#8A8A8A");
        // transparent, so the logo sits on any background (page or panel)
        g.clearRect(0, 0, getWidth(), getHeight());
        Font digitFont = Font.font(Theme.fontFamily(), FontWeight.BOLD, cell * 1.45);
        Font starFont = Font.font(Theme.fontFamily(), FontWeight.BOLD, cell * 2.1);
        g.setFont(digitFont);
        g.setTextAlign(TextAlignment.CENTER);
        double gap = Math.max(1, cell / 7);
        double depth = dissolveDepth();
        double cutoff = spokeLength[glitchSpoke] * (1 - depth);
        Cell front = null;

        for (Cell c : cells) {
            double x = c.col() * cell, y = c.row() * cell;
            boolean dissolved = c.spoke() == glitchSpoke && c.dist() > 2.5 && c.dist() >= cutoff && depth > 0;
            if (dissolved) {
                // the edge of the dissolve is denser: right at the front all digits show
                boolean edge = c.dist() < cutoff + 2;
                if (tiny) {
                    if (digits[c.row()][c.col()] == '1' || edge) {
                        g.setFill(edge ? digit : dim);
                        double s = digits[c.row()][c.col()] == '1' ? cell - gap : (cell - gap) * 0.5;
                        g.fillRect(x + (cell - gap - s) / 2, y + (cell - gap - s) / 2, s, s);
                    }
                } else if (edge || (c.row() + c.col() + tick / 3) % 3 != 0) {
                    g.setFill(edge ? digit : dim);
                    g.fillText(String.valueOf(digits[c.row()][c.col()]), x + cell / 2, y + cell * 0.95);
                }
                if (front == null || c.dist() < front.dist()) front = c;
            } else {
                g.setFill(square);
                g.fillRect(x, y, cell - gap, cell - gap);
            }
        }

        // stars under the bar, with one bright star running along
        g.setFont(starFont);
        int run = tick % COLS;
        for (int col = 0; col < COLS; col++) {
            if (GRID[STAR_ROW].charAt(col) == 'X') continue;
            g.setFill(Math.abs(col - run) < 2 ? square : digit);
            if (tiny) {
                if (col % 2 == 0) g.fillRect(col * cell + cell * 0.25, STAR_ROW * cell + cell * 0.25, cell * 0.5, cell * 0.5);
                continue;
            }
            g.fillText("*", col * cell + cell / 2, STAR_ROW * cell + cell * 1.35);
        }
        g.setFont(digitFont);

        for (Spark s : sparks) {
            g.setFill(digit);
            if (tiny) {
                g.fillRect(s.col() * cell + cell * 0.2, s.row() * cell + cell * 0.2, cell * 0.6, cell * 0.6);
                continue;
            }
            g.fillText(String.valueOf(s.ch()), s.col() * cell + cell / 2, s.row() * cell + cell * 0.95);
        }

        // blinking cursor next to the dissolve front
        if (front != null && (tick / 4) % 2 == 0) {
            g.setFill(digit);
            g.fillRect(front.col() * cell + cell * 0.2, (front.row() - 1) * cell + cell * 0.2, cell * 0.6, cell * 0.6);
        }
    }
}
