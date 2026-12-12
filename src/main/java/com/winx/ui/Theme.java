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

    /** The white theme: the same tokens, light backgrounds and black text. */
    private static final java.util.Map<String, String> LIGHT = new java.util.HashMap<>(java.util.Map.of(
            "bg-root", "#FFFFFF", "bg-panel", "#F6F6F6", "bg-raised", "#EAEAEA", "bg-stripe", "#F0F0F0",
            "border", "#D6D6D6", "border-strong", "#9A9A9A",
            "text-muted", "#4F4F4F", "text-secondary", "#262626", "text-primary", "#0A0A0A", "text-bright", "#000000"));

    static {
        LIGHT.putAll(java.util.Map.of("code-word", "#0B4FB3", "code-string", "#2E7D32", "code-number", "#B25000",
                "code-comment", "#5F6670", "code-tag", "#B3123A"));
    }

    private static final javafx.beans.property.ReadOnlyBooleanWrapper light = new javafx.beans.property.ReadOnlyBooleanWrapper(false);
    private static final java.util.Set<Scene> scenes = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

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

    public static javafx.beans.property.ReadOnlyBooleanProperty lightProperty() {
        return light.getReadOnlyProperty();
    }

    public static boolean isLight() {
        return light.get();
    }

    /** Switches between the dark and the white theme; open windows change at once. UI thread only. */
    public static void setLight(boolean on) {
        if (light.get() == on) return;
        synchronized (Theme.class) {
            stylesheetUrl = null;
        }
        light.set(on);
        for (Scene s : scenes) s.getStylesheets().setAll(stylesheet());
    }

    /** For things drawn in code: the colour of the current theme. */
    public static javafx.scene.paint.Color color(String dark, String white) {
        return javafx.scene.paint.Color.web(light.get() ? white : dark);
    }

    /** Runs {@code redraw} on every theme change while {@code owner} is alive. */
    public static void onChange(javafx.scene.Node owner, Runnable redraw) {
        javafx.beans.InvalidationListener l = o -> redraw.run();
        owner.getProperties().put("winx-theme-listener", l); // keeps the weak listener alive with its node
        light.addListener(new javafx.beans.WeakInvalidationListener(l));
    }

    static String lighten(String css) {
        for (var e : LIGHT.entrySet()) {
            css = css.replaceFirst("-winx-" + e.getKey() + ": #[0-9A-Fa-f]{6};", "-winx-" + e.getKey() + ": " + e.getValue() + ";");
        }
        return css;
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
                if (isLight()) css = lighten(css);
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
        scenes.add(scene);
    }
}
