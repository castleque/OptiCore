package com.winx.ui;

import com.winx.core.AppLog;
import javafx.scene.Scene;
import javafx.scene.text.Font;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Loads the stylesheet and picks the monospace font.
 * <p>
 * JavaFX resets the font family to the default proportional one in any CSS rule that
 * sets only {@code -fx-font-size} or {@code -fx-font-weight}, and a single
 * family rule on the root is not enough. So {@code winx.css} repeats the family in every
 * such rule as the placeholder {@value #FONT_TOKEN}, which is replaced here with the
 * family actually available; the result is written once to a temp file.
 */
public final class Theme {

    private static final String CSS = "/com/winx/css/winx.css";
    private static final String FONT_TOKEN = "__WINX_FONT__";
    private static final String PIXEL_FONT = "/com/winx/fonts/WinxTerminal.ttf";
    private static final String PIXEL_FAMILY = "WINX Terminal";
    /** The pixel font is drawn on a 13 px grid: only multiples of it stay sharp. */
    private static final int PIXEL_GRID = 13;
    private static final java.util.regex.Pattern FONT_SIZE = java.util.regex.Pattern.compile("-fx-font-size:[ ]*([0-9]+(?:[.][0-9]+)?)px");

    private static boolean pixelFont = true;
    private static final String[] BUNDLED_FONTS = {
            "/com/winx/fonts/JetBrainsMono-Regular.ttf",
            "/com/winx/fonts/JetBrainsMono-Bold.ttf",
    };
    private static final String PREFERRED = "JetBrains Mono";
    private static final String FALLBACK = "Consolas";

    private static String family;
    private static String stylesheetUrl;

    private Theme() {}

    /** Chooses the pixel terminal font (default) or the plain monospace one. Call before the first window. */
    public static synchronized void configure(boolean usePixelFont) {
        if (pixelFont != usePixelFont) {
            pixelFont = usePixelFont;
            family = null;
            stylesheetUrl = null;
        }
    }

    /** True if the pixel font is in use (sizes snap to its grid). */
    public static synchronized boolean pixel() {
        fontFamily();
        return PIXEL_FAMILY.equals(family);
    }

    /** Nearest size at which the current font is sharp. */
    public static double snapSize(double size) {
        if (!pixel()) return size;
        return Math.max(1, Math.round(size / PIXEL_GRID)) * PIXEL_GRID;
    }

    /** Loads bundled fonts once and returns the family to use. */
    public static synchronized String fontFamily() {
        if (family == null) {
            if (pixelFont) {
                try (InputStream in = Theme.class.getResourceAsStream(PIXEL_FONT)) {
                    Font f = in == null ? null : Font.loadFont(in, PIXEL_GRID);
                    if (f != null) return family = f.getFamily();
                } catch (Exception e) {
                    AppLog.warn("Cannot load pixel font: " + e.getMessage());
                }
            }
            for (String path : BUNDLED_FONTS) {
                try (InputStream in = Theme.class.getResourceAsStream(path)) {
                    if (in != null) Font.loadFont(in, 13);
                } catch (Exception e) {
                    AppLog.warn("Cannot load font " + path + ": " + e.getMessage());
                }
            }
            family = Font.getFamilies().contains(PREFERRED) ? PREFERRED
                    : Font.getFamilies().contains(FALLBACK) ? FALLBACK
                    : "Monospaced";
        }
        return family;
    }

    /** URL of the theme with the font family filled in. */
    public static synchronized String stylesheet() {
        if (stylesheetUrl == null) {
            try (InputStream in = Objects.requireNonNull(Theme.class.getResourceAsStream(CSS), CSS)) {
                String css = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace(FONT_TOKEN, fontFamily());
                if (pixel()) css = pixelize(css);
                Path file = Files.createTempFile("winx-theme-", ".css");
                file.toFile().deleteOnExit();
                Files.writeString(file, css, StandardCharsets.UTF_8);
                stylesheetUrl = file.toUri().toString();
            } catch (IOException e) {
                AppLog.error("Cannot prepare theme, using it without font substitution", e);
                stylesheetUrl = Objects.requireNonNull(Theme.class.getResource(CSS)).toExternalForm();
            }
        }
        return stylesheetUrl;
    }

    /**
     * Pixel font: every size goes to the nearest multiple of 13 px (sizes under 20 px all
     * become 13), and synthetic bold is dropped because it smears the pixels; emphasis
     * stays in the colours.
     */
    static String pixelize(String css) {
        java.util.regex.Matcher m = FONT_SIZE.matcher(css);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            double size = Double.parseDouble(m.group(1));
            int snapped = size < 20 ? PIXEL_GRID : (int) (Math.round(size / PIXEL_GRID) * PIXEL_GRID);
            m.appendReplacement(sb, "-fx-font-size: " + snapped + "px");
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("-fx-font-weight:[ ]*bold;", "-fx-font-weight: normal;")
                // LCD (ClearType) smoothing paints coloured fringes on pixel glyphs
                + "\n.text { -fx-font-smoothing-type: gray; }\n";
    }

    /** Applies the theme to a scene (main window and dialogs). */
    public static void apply(Scene scene) {
        scene.getStylesheets().add(stylesheet());
    }
}
