package com.winx.ui;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;

/**
 * Short start-up text in the style of a retro terminal (SRS UI-11). Lines appear over
 * at most 0.8 s, any key or click skips it, and the overlay removes itself when done.
 */
public final class BootSequence extends StackPane {

    private static final Duration LINE_STEP = Duration.millis(110);
    private static final Duration HOLD = Duration.millis(220);
    private static final double BLOCK_WIDTH = 420;
    private static final double BLOCK_HEIGHT = 150;

    private final VBox lines = new VBox(4);
    private final Timeline timeline = new Timeline();
    private Runnable onDone;
    private boolean finished;

    public BootSequence(String modeLabel) {
        getStyleClass().add("boot-overlay");
        // fixed-size block centred in the window; lines fill it from the top, so nothing jumps
        lines.setAlignment(Pos.TOP_LEFT);
        lines.setMinSize(BLOCK_WIDTH, BLOCK_HEIGHT);
        lines.setMaxSize(BLOCK_WIDTH, BLOCK_HEIGHT);
        StackPane.setAlignment(lines, Pos.CENTER);

        Label title = new Label("OPTICORE SYSTEMS  ·  BOOT SEQUENCE");
        title.getStyleClass().add("boot-title");
        lines.getChildren().add(title);

        List<String> steps = List.of(
                "> LOADING MODULES .......... [ OK ]",
                "> APPLYING INTERFACE ....... [ OK ]",
                "> CHECKING PRIVILEGES ...... [ " + modeLabel + " ]",
                "> READING SYSTEM INFO ...... [ OK ]",
                "> READY_");
        for (int i = 0; i < steps.size(); i++) {
            String text = steps.get(i);
            timeline.getKeyFrames().add(new KeyFrame(LINE_STEP.multiply(i + 1), e -> lines.getChildren().add(new Label(text))));
        }
        timeline.getKeyFrames().add(new KeyFrame(LINE_STEP.multiply(steps.size()).add(HOLD), e -> finish()));

        getChildren().add(lines);
        setOnMouseClicked(e -> finish());
    }

    /** Plays the sequence; {@code onDone} runs once, after it ends or is skipped. */
    public void play(Runnable onDone) {
        this.onDone = onDone;
        timeline.play();
    }

    /** Skips to the end (key press or click). */
    public void finish() {
        if (finished) return;
        finished = true;
        timeline.stop();
        if (getParent() instanceof StackPane parent) {
            parent.getChildren().remove(this);
        }
        if (onDone != null) onDone.run();
    }
}
