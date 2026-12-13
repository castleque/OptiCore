package com.winx.ui.components;

import javafx.scene.Node;
import javafx.scene.layout.Region;

/**
 * Progress bar made of separate squares: {@code ■■■■■■□□□□□□}. As many squares as fit
 * the width are shown (up to {@value #MAX_CELLS}). The squares are plain Regions styled
 * from CSS and created once; layout only moves and hides them, so redraws are cheap.
 */
public final class SquareBar extends Region {

    private static final double CELL = 12;
    private static final double GAP = 4;
    private static final int MIN_CELLS = 10;
    private static final int MAX_CELLS = 60;

    private double fraction;
    private int visibleCells = MIN_CELLS;

    public SquareBar() {
        getStyleClass().add("square-bar");
        for (int i = 0; i < MAX_CELLS; i++) {
            Region cell = new Region();
            cell.getStyleClass().add("sq");
            getChildren().add(cell);
        }
        setMaxWidth(Double.MAX_VALUE);
    }

    /** @param fraction 0..1; negative means "unknown" and shows an empty bar */
    public void setProgress(double fraction) {
        this.fraction = fraction;
        paint();
    }

    @Override
    protected double computeMinWidth(double height) {
        return MIN_CELLS * (CELL + GAP) - GAP;
    }

    @Override
    protected double computePrefWidth(double height) {
        return 40 * (CELL + GAP) - GAP;
    }

    @Override
    protected double computeMinHeight(double width) {
        return CELL;
    }

    @Override
    protected double computePrefHeight(double width) {
        return CELL;
    }

    /** Shows as many squares as fit into the width. */
    @Override
    protected void layoutChildren() {
        int n = (int) Math.max(MIN_CELLS, Math.min(MAX_CELLS, Math.floor((getWidth() + GAP) / (CELL + GAP))));
        for (int i = 0; i < MAX_CELLS; i++) {
            Node cell = getChildren().get(i);
            cell.setVisible(i < n);
            if (i < n) ((Region) cell).resizeRelocate(i * (CELL + GAP), 0, CELL, CELL);
        }
        if (n != visibleCells) {
            visibleCells = n;
            paint();
        }
    }

    private void paint() {
        int on = fraction < 0 ? 0 : (int) Math.round(Math.min(1, fraction) * visibleCells);
        for (int i = 0; i < MAX_CELLS; i++) {
            var classes = getChildren().get(i).getStyleClass();
            boolean filled = i < on;
            if (filled && !classes.contains("on")) classes.add("on");
            if (!filled) classes.remove("on");
        }
    }
}
