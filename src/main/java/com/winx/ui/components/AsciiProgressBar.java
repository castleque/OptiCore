package com.winx.ui.components;

import com.winx.core.Format;
import javafx.scene.control.Label;

import java.time.Duration;

/** Text progress bar: {@code [██████████░░░░░░░░░░]  52%  ETA 00:12}. */
public final class AsciiProgressBar extends Label {

    private static final int WIDTH = 30;

    public AsciiProgressBar() {
        getStyleClass().add("ascii-progress");
        setProgress(0, null);
    }

    /**
     * @param fraction 0..1, or negative for "unknown"
     * @param eta      remaining time, or null to hide it
     */
    public void setProgress(double fraction, Duration eta) {
        if (fraction < 0) {
            setText(Format.blockBar(0, WIDTH) + "   ..");
            return;
        }
        String text = Format.blockBar(fraction, WIDTH) + "  " + String.format("%4s", Format.percent(fraction));
        if (eta != null) {
            text += "  ETA " + Format.duration(eta);
        }
        setText(text);
    }
}
