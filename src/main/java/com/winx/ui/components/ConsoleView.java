package com.winx.ui.components;

import com.winx.core.ProgressListener.Level;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;

/**
 * Task console: {@code 20:14:03  [ OK ]  report.pdf → Документы}. Virtualised list
 * capped at {@value #MAX_LINES} lines, so a long task never eats memory.
 */
public final class ConsoleView extends ListView<ConsoleView.Line> {

    public record Line(String text, Level level) {}

    private static final int MAX_LINES = 2000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** A list that looks like a console: the colour of a line depends on its level. */
    public ConsoleView() {
        setFocusTraversable(false);
        setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Line item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("level-ok", "level-warn", "level-error", "level-skip");
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.text());
                    getStyleClass().add("level-" + item.level().name().toLowerCase().replace("info", "ok"));
                }
            }
        });
    }

    public static String tag(Level level) {
        return switch (level) {
            case OK -> "[ OK ]";
            case WARN -> "[ !! ]";
            case ERROR -> "[ ERR ]";
            case SKIP -> "[ -- ]";
            case INFO -> "[ .. ]";
        };
    }

    /** Adds lines in one batch and scrolls to the end. Call on the FX thread. */
    public void appendAll(Collection<Line> lines) {
        getItems().addAll(lines);
        int overflow = getItems().size() - MAX_LINES;
        if (overflow > 0) {
            getItems().remove(0, overflow);
        }
        scrollTo(getItems().size() - 1);
    }

    public static Line line(Level level, String message) {
        return new Line(LocalTime.now().format(TIME) + "  " + String.format("%-7s", tag(level)) + " " + message, level);
    }
}
