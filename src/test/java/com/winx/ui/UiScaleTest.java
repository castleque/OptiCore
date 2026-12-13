package com.winx.ui;

import javafx.geometry.Orientation;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The scale and the white theme. */
class UiScaleTest {

    @AfterEach
    void reset() {
        UiScale.appliedProperty().set(1);
    }

    /** A token added to the stylesheet but forgotten in the white theme would stay dark. */
    @Test
    void whiteThemeChangesEveryColour() throws Exception {
        String css = new String(getClass().getResourceAsStream("/com/winx/css/winx.css").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        var dark = java.util.regex.Pattern.compile("-winx-[a-z-]+: #[0-9A-Fa-f]{6};").matcher(css).results().map(r -> r.group()).toList();
        assertEquals(15, dark.size());
        String white = Theme.lighten(css);
        dark.forEach(d -> assertFalse(white.contains(d), d));
    }

    /** Like a wrapping text: the narrower, the higher. Sized for an endless line, a dialog lost its buttons (7.4). */
    @Test
    void dialogHeightFollowsItsWidth() {
        Region text = new Region() {
            @Override public Orientation getContentBias() { return Orientation.HORIZONTAL; }
            @Override protected double computePrefWidth(double h) { return 400; }
            @Override protected double computePrefHeight(double w) { return w < 0 ? 10 : 40_000 / w; }
        };
        Region dialog = UiScale.wrapDialog(text);
        assertEquals(Orientation.HORIZONTAL, dialog.getContentBias(), "otherwise the window asks for the height without a width");
        assertEquals(100, dialog.prefHeight(400), 0.5);
        UiScale.appliedProperty().set(2);
        assertEquals(800, dialog.prefWidth(-1), 0.5);
        assertEquals(200, dialog.prefHeight(800), 0.5);
    }
}
