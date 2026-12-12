package com.winx.ui;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Orientation;
import javafx.scene.Parent;
import javafx.scene.layout.Region;
import javafx.scene.transform.Scale;

/**
 * Interface zoom on top of the Windows display scaling: 100 … 200 %.
 * <p>
 * A window's content is laid out at {@code window size / zoom} and drawn enlarged by a
 * Scale transform, so everything grows together (text, logo, canvases, borders) and
 * still fills the window; mouse input follows the transform. If the window is too small
 * for the chosen zoom, the largest zoom that still fits is used (see {@link #appliedProperty()}),
 * so nothing is cut off or squeezed. At 100 % and 200 % the pixel font stays perfectly sharp.
 */
public final class UiScale {

    public static final double MIN = 1.0;
    public static final double MAX = 2.0;
    public static final double STEP = 0.25;

    private static final DoubleProperty ZOOM = new SimpleDoubleProperty(1.0);

    private UiScale() {}

    public static DoubleProperty zoomProperty() {
        return ZOOM;
    }

    public static double get() {
        return ZOOM.get();
    }

    /** Sets the zoom, rounded to a step and kept within 100 … 200 %. */
    public static void set(double zoom) {
        ZOOM.set(clamp(zoom));
    }

    public static double clamp(double zoom) {
        double z = Math.round(zoom / STEP) * STEP;
        return Math.max(MIN, Math.min(MAX, z));
    }

    public static String percent(double zoom) {
        return Math.round(zoom * 100) + "%";
    }

    /**
     * Main window content: fills the window at the current zoom.
     *
     * @param minWidth  narrowest layout width (unzoomed) the screens work at
     * @param minHeight lowest layout height (unzoomed)
     */
    public static Region wrap(Region content, double minWidth, double minHeight) {
        return new WindowRoot(content, minWidth, minHeight);
    }

    /** Dialog content, zoomed like the main window currently is ({@link #appliedProperty()}). */
    public static Region wrapDialog(Parent content) {
        return new DialogRoot(content);
    }

    // ------------------------------------------------------------------ main window

    /** The zoom actually used by the main window: the chosen one, or less if the window is too small for it. */
    private static final DoubleProperty APPLIED = new SimpleDoubleProperty(1.0);

    public static DoubleProperty appliedProperty() {
        return APPLIED;
    }

    private static final class WindowRoot extends Region {
        private final Region content;
        private final double minWidth, minHeight;
        private final Scale scale = new Scale(1, 1, 0, 0);

        WindowRoot(Region content, double minWidth, double minHeight) {
            this.content = content;
            this.minWidth = minWidth;
            this.minHeight = minHeight;
            content.getTransforms().add(scale);
            getChildren().add(content);
            getStyleClass().add("zoom-root");
            ZOOM.addListener((o, a, z) -> requestLayout());
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth(), h = getHeight();
            // the chosen zoom, unless the screens would no longer fit the window
            double fit = Math.min(w / minWidth, h / minHeight);
            double z = Math.max(1.0, Math.min(ZOOM.get(), Math.floor(fit * 100) / 100));
            APPLIED.set(z);
            scale.setX(z);
            scale.setY(z);
            content.resizeRelocate(0, 0, Math.floor(w / z), Math.floor(h / z));
        }

        @Override
        protected double computePrefWidth(double height) {
            return content.prefWidth(-1);
        }

        @Override
        protected double computePrefHeight(double width) {
            return content.prefHeight(-1);
        }
    }

    // ------------------------------------------------------------------ dialogs

    private static final class DialogRoot extends Region {
        private final Parent content;
        private final Scale scale = new Scale(1, 1, 0, 0);

        DialogRoot(Parent content) {
            this.content = content;
            content.getTransforms().add(scale);
            getChildren().add(content);
            // the zoom the main window really shows, not the chosen one: when the window is too
            // small for the chosen zoom, dialogs would otherwise come out larger than the window
            APPLIED.addListener((o, a, z) -> requestLayout());
        }

        /** Text wraps, so the height depends on the width: without this the window is sized for unwrapped lines. */
        @Override
        public Orientation getContentBias() {
            return Orientation.HORIZONTAL;
        }

        @Override
        protected void layoutChildren() {
            double z = APPLIED.get();
            scale.setX(z);
            scale.setY(z);
            content.resizeRelocate(0, 0, getWidth() / z, getHeight() / z);
        }

        @Override
        protected double computePrefWidth(double height) {
            return content.prefWidth(-1) * APPLIED.get();
        }

        @Override
        protected double computePrefHeight(double width) {
            double z = APPLIED.get();
            return content.prefHeight(width < 0 ? -1 : width / z) * z;
        }

        @Override
        protected double computeMinWidth(double height) {
            return content.minWidth(-1) * APPLIED.get();
        }

        @Override
        protected double computeMinHeight(double width) {
            double z = APPLIED.get();
            return content.minHeight(width < 0 ? -1 : width / z) * z;
        }
    }
}
