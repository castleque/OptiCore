package com.winx.ui;

import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The place of the menu near the clock: always inside the screen. */
class TrayMenuTest {

    private static final Rectangle2D SCREEN = new Rectangle2D(0, 0, 1920, 1040); // the taskbar is below

    @Test
    void opensUpAndLeftInTheCornerNearTheClock() {
        assertEquals(new Point2D(1700, 960), TrayMenu.place(new Point2D(1850, 1065), 150, 80, SCREEN));
    }

    @Test
    void opensAtTheMouseWhenThereIsRoom() {
        assertEquals(new Point2D(300, 200), TrayMenu.place(new Point2D(300, 200), 150, 80, SCREEN));
    }

    @Test
    void staysInsideAScreenOnTheLeft() {
        Rectangle2D left = new Rectangle2D(-1280, 0, 1280, 984);
        assertEquals(new Point2D(-1280, 30), TrayMenu.place(new Point2D(-1290, 30), 150, 80, left));
    }
}
