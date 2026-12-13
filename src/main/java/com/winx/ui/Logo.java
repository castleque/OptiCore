package com.winx.ui;

import javafx.scene.image.Image;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

/**
 * The OptiCore mark: the pixel asterisk (from the author's reference) as the window
 * icon, and the full live mark (asterisk + wordmark) for the Overview and "About".
 * Everything is drawn in code, with no image files to load.
 */
public final class Logo {

    /** 9×9 pixel asterisk. */
    private static final String[] ASTERISK = {
            "....X....",
            ".X..X..X.",
            "..X.X.X..",
            "...XXX...",
            "XXXXXXXXX",
            "...XXX...",
            "..X.X.X..",
            ".X..X..X.",
            "....X....",
    };

    private Logo() {}

    /** Cell size of the big live asterisk on the Overview and in "About". */
    public static final double MARK_CELL = 3.5;

    /**
     * The full brand mark: the live asterisk and the slanted OPTICORE wordmark beside it,
     * centred on the asterisk. Never shrinks, so the name is never cut.
     */
    public static javafx.scene.layout.HBox mark() {
        LiveLogo asterisk = new LiveLogo(MARK_CELL);
        PixelWordmark wordmark = new PixelWordmark(asterisk.getHeight() * 0.55);
        javafx.scene.layout.HBox box = new javafx.scene.layout.HBox(22, asterisk, wordmark);
        box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        box.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        return box;
    }

    /** The asterisk alone, for use on the theme's own background: white or, in the white theme, black. */
    public static javafx.scene.image.ImageView small(int size) {
        javafx.scene.image.ImageView v = new javafx.scene.image.ImageView();
        Runnable draw = () -> v.setImage(draw(size, Theme.color("#FFFFFF", "#000000"), Color.TRANSPARENT));
        draw.run();
        Theme.onChange(v, draw);
        return v;
    }

    /** Window icon: white asterisk on black, {@code size}×{@code size} pixels. */
    public static Image icon(int size) {
        return draw(size, Color.WHITE, Color.web("#0A0A0A"));
    }

    /** Draws the asterisk by pixels, so that it stays sharp at any size. */
    private static Image draw(int size, Color ink, Color paper) {
        WritableImage img = new WritableImage(size, size);
        PixelWriter pw = img.getPixelWriter();
        int grid = ASTERISK.length;
        int pad = Math.max(1, size / 10);
        double cell = (size - 2.0 * pad) / grid;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int gx = (int) Math.floor((x - pad) / cell);
                int gy = (int) Math.floor((y - pad) / cell);
                boolean on = gx >= 0 && gy >= 0 && gx < grid && gy < grid && ASTERISK[gy].charAt(gx) == 'X';
                pw.setColor(x, y, on ? ink : paper);
            }
        }
        return img;
    }
}
