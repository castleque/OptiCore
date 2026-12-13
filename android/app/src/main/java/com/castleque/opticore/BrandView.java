package com.castleque.opticore;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import com.winx.ui.LogoShape;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * The live asterisk and the slanted name, as on the Overview of the computer: one spoke after another
 * falls apart into flickering squares and comes together again. Moves only while it is on the screen.
 */
final class BrandView extends View {

    private static final int ROWS = LogoShape.ASTERISK.length;
    private static final int COLS = LogoShape.ASTERISK[0].length();
    private static final int FRAME_MS = 100;
    private static final int GLITCH_TICKS = 46;

    // sizes in squares of the asterisk
    private static final float WORD_HEIGHT = ROWS * 0.55f;
    private static final float UNIT = WORD_HEIGHT * 0.86f / 7;
    private static final float SLANT = 0.24f;
    private static final float BETWEEN = 6;
    private static final float WIDTH = COLS + BETWEEN + wordUnits() * UNIT + SLANT * WORD_HEIGHT + 1;

    private record Cell(int row, int col, int spoke, double dist) {}

    private record Spark(int row, int col, int until) {}

    private final Random random = new Random();
    private final List<Cell> cells = new ArrayList<>();
    private final List<Spark> sparks = new ArrayList<>();
    private final double[] spokeLength = new double[8];
    private final boolean[][] big = new boolean[ROWS][COLS];
    private final Paint bright = new Paint();
    private final Paint soft = new Paint();
    private final Paint dim = new Paint();
    private final Paint ghost = new Paint();
    private final Paint back = new Paint();
    private final Runnable step = this::step;
    private float cell;
    private int tick;
    private int spoke = 1;
    private int start = -GLITCH_TICKS / 2;

    BrandView(Context c) {
        super(c);
        setContentDescription("OptiCore");
        bright.setColor(c.getColor(R.color.text));
        soft.setColor(c.getColor(R.color.logo_soft));
        dim.setColor(c.getColor(R.color.logo_dim));
        ghost.setColor(c.getColor(R.color.logo_ghost));
        back.setColor(c.getColor(R.color.back));
        for (int r = 0; r < ROWS; r++) {
            for (int col = 0; col < COLS; col++) {
                big[r][col] = random.nextBoolean();
                if (!filled(r, col)) continue;
                int dy = LogoShape.CENTER_ROW - r;
                int dx = col - LogoShape.CENTER_COL;
                int s = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(dy, dx)) / 45), 8);
                double dist = Math.hypot(dx, dy);
                cells.add(new Cell(r, col, s, dist));
                spokeLength[s] = Math.max(spokeLength[s], dist);
            }
        }
    }

    private static int wordUnits() {
        int n = LogoShape.LETTERS.length - 1;
        for (String[] letter : LogoShape.LETTERS) n += letter[0].length();
        return n;
    }

    private static boolean filled(int row, int col) {
        return LogoShape.ASTERISK[row].charAt(col) == 'X';
    }

    @Override
    protected void onMeasure(int width, int height) {
        float dp = getResources().getDisplayMetrics().density;
        float fits = Math.min(MeasureSpec.getSize(width), 420 * dp) / WIDTH;
        cell = fits >= 3 ? (float) Math.floor(fits) : fits; // whole pixels: every square is sharp
        setMeasuredDimension(MeasureSpec.getSize(width), (int) Math.ceil(ROWS * cell));
    }

    // ---------- movement ----------

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        removeCallbacks(step);
        // people who turned animations off in the settings get a picture
        if (visible && ValueAnimator.areAnimatorsEnabled()) postDelayed(step, FRAME_MS);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(step);
    }

    /** One step of the animation: a glitch moves to another ray, sparks appear and go out. */
    private void step() {
        tick++;
        if (tick - start >= GLITCH_TICKS) {
            spoke = (spoke + 1 + random.nextInt(7)) % 8;
            start = tick;
        }
        for (int i = 0; i < 40; i++) {
            int r = random.nextInt(ROWS);
            int c = random.nextInt(COLS);
            big[r][c] = !big[r][c];
        }
        for (Iterator<Spark> i = sparks.iterator(); i.hasNext(); ) if (i.next().until() <= tick) i.remove();
        if (random.nextInt(3) == 0) {
            Cell c = cells.get(random.nextInt(cells.size()));
            int r = c.row() + random.nextInt(3) - 1;
            int col = c.col() + random.nextInt(5) - 2;
            if (r >= 0 && r < ROWS && col >= 0 && col < COLS && !filled(r, col)) sparks.add(new Spark(r, col, tick + 3 + random.nextInt(6)));
        }
        invalidate();
        postDelayed(step, FRAME_MS);
    }

    // ---------- picture ----------

    @Override
    protected void onDraw(Canvas g) {
        asterisk(g);
        word(g);
    }

    /** A square in the middle of its place in the grid. @param part of the full size */
    private void square(Canvas g, int row, int col, float part, Paint p) {
        float full = cell - (cell >= 3 ? Math.max(1, Math.round(cell / 7)) : cell / 4);
        float s = part == 1 ? full : Math.max(1, full * part);
        float x = col * cell + (full - s) / 2;
        float y = row * cell + (full - s) / 2;
        g.drawRect(x, y, x + s, y + s, p);
    }

    /** Draws the logo. The current ray crumbles towards the middle and grows back. */
    private void asterisk(Canvas g) {
        double t = (double) (tick - start) / GLITCH_TICKS;
        double depth = Math.max(0, Math.min(1, t < 0.5 ? t * 2 : (1 - t) * 2)) * 0.6;
        double cutoff = spokeLength[spoke] * (1 - depth);
        Cell front = null;
        for (Cell c : cells) {
            if (c.spoke() != spoke || c.dist() <= 2.5 || c.dist() < cutoff || depth == 0) {
                square(g, c.row(), c.col(), 1, bright);
                continue;
            }
            boolean edge = c.dist() < cutoff + 2;
            boolean whole = big[c.row()][c.col()];
            if (whole || edge) square(g, c.row(), c.col(), whole ? 1 : 0.5f, edge ? soft : dim);
            if (front == null || c.dist() < front.dist()) front = c;
        }
        int run = tick % COLS;
        for (int col = 0; col < COLS; col += 2) {
            if (!filled(LogoShape.STAR_ROW, col)) square(g, LogoShape.STAR_ROW, col, 0.6f, Math.abs(col - run) < 2 ? bright : soft);
        }
        for (Spark s : sparks) square(g, s.row(), s.col(), 0.7f, soft);
        if (front != null && front.row() > 0 && tick / 4 % 2 == 0) square(g, front.row() - 1, front.col(), 0.7f, soft);
    }

    private void word(Canvas g) {
        float height = WORD_HEIGHT * cell;
        float unit = UNIT * cell;
        float left = (COLS + BETWEEN) * cell;
        float top = (getHeight() - unit * 7) / 2;
        float shift = Math.max(2, Math.round(unit * 0.3f));
        g.save();
        g.translate(left + SLANT * height, top);
        g.skew(-SLANT, 0); // the top leans to the right
        letters(g, unit, 0, ghost);
        letters(g, unit, shift, bright);
        g.restore();
        float every = Math.max(4, Math.round(unit * 0.62f));
        for (float y = Math.round(top) + every - 1; y < top + unit * 7; y += every) g.drawRect(left, y, getWidth(), y + 1, back);
    }

    /** Draws the name with rectangles: neighbouring squares of a row are joined, so there are no seams. */
    private static void letters(Canvas g, float unit, float x, Paint p) {
        for (String[] letter : LogoShape.LETTERS) {
            for (int r = 0; r < letter.length; r++) {
                String row = letter[r];
                for (int c = 0; c < row.length(); c++) {
                    if (row.charAt(c) != '#') continue;
                    int end = c;
                    while (end < row.length() && row.charAt(end) == '#') end++;
                    g.drawRect(x + c * unit, r * unit, x + end * unit, (r + 1) * unit, p);
                    c = end;
                }
            }
            x += (letter[0].length() + 1) * unit;
        }
    }
}
