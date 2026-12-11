package com.winx.ui.components;

import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Small ASCII picture and one line of text, for screens with nothing to show yet. */
public final class EmptyState extends VBox {

    public EmptyState(String asciiName, String message) {
        super(16);
        setAlignment(Pos.CENTER);
        Label art = new Label(loadAscii(asciiName));
        art.getStyleClass().add("ascii-muted");
        Label text = new Label(message);
        text.getStyleClass().add("secondary");
        getChildren().addAll(art, text);
    }

    /** Reads {@code /com/winx/ascii/<name>.txt}; empty string if missing. */
    public static String loadAscii(String name) {
        try (InputStream in = EmptyState.class.getResourceAsStream("/com/winx/ascii/" + name + ".txt")) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8).stripTrailing();
        } catch (IOException e) {
            return "";
        }
    }
}
