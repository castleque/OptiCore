package com.castleque.opticore;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Progress made of squares, as on the computer. */
final class SquareBar extends View {

    private final Paint on = new Paint();
    private final Paint off = new Paint();
    private final float cell;
    private float part;

    SquareBar(Context c) {
        super(c);
        float dp = c.getResources().getDisplayMetrics().density;
        cell = Math.round(10 * dp);
        on.setColor(c.getColor(R.color.text));
        off.setColor(c.getColor(R.color.line));
        off.setStyle(Paint.Style.STROKE);
        off.setStrokeWidth(Math.max(1, Math.round(dp)));
    }

    /** @param fraction 0..1 */
    void progress(float fraction) {
        part = fraction;
        invalidate();
    }

    @Override
    protected void onMeasure(int width, int height) {
        setMeasuredDimension(getDefaultSize(0, width), (int) cell);
    }

    /** Draws the progress as a row of squares, as on the computer. */
    @Override
    protected void onDraw(Canvas canvas) {
        float step = Math.round(cell * 1.4f);
        int n = Math.max(1, (int) ((getWidth() + step - cell) / step));
        int full = Math.round(part * n);
        float edge = off.getStrokeWidth() / 2;
        for (int i = 0; i < n; i++) {
            float x = i * step;
            if (i < full) canvas.drawRect(x, 0, x + cell, cell, on);
            else canvas.drawRect(x + edge, edge, x + cell - edge, cell - edge, off);
        }
    }
}
