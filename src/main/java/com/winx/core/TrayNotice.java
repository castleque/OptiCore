package com.winx.core;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A Windows notification from a run without a window (automatic sorting or cleaning).
 * Uses AWT's tray icon, so JavaFX is not needed. Clicking the message opens OptiCore on
 * the given screen.
 */
public final class TrayNotice {

    /** How long the icon stays, so the message can be read and clicked. */
    private static final long SECONDS = 12;

    /** 9×9 asterisk, the same as the window icon. */
    private static final String[] ASTERISK = {
            "....X....", ".X..X..X.", "..X.X.X..", "...XXX...", "XXXXXXXXX",
            "...XXX...", "..X.X.X..", ".X..X..X.", "....X....",
    };

    private TrayNotice() {}

    /**
     * Shows the message and waits up to {@value #SECONDS} s (less if clicked).
     *
     * @param openScreen tool id to open on click, e.g. "sorter"; null: clicking does nothing
     */
    public static void show(String title, String text, String openScreen) {
        if (Os.LINUX) {
            Os.start("notify-send", "-a", "OptiCore", title, text);
            return;
        }
        try {
            if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) return;
            SystemTray tray = SystemTray.getSystemTray();
            TrayIcon icon = new TrayIcon(image(), "OptiCore");
            icon.setImageAutoSize(true);
            CountDownLatch done = new CountDownLatch(1);
            icon.addActionListener(e -> {
                if (openScreen != null) open(openScreen);
                done.countDown();
            });
            tray.add(icon);
            icon.displayMessage(title, text, TrayIcon.MessageType.NONE);
            done.await(SECONDS, TimeUnit.SECONDS);
            tray.remove(icon);
        } catch (Exception e) {
            AppLog.warn("Notification not shown: " + e.getMessage());
        }
    }

    private static void open(String screen) {
        TaskScheduler.exePath().ifPresent(exe -> {
            try {
                new ProcessBuilder(exe, "--open=" + screen).start();
            } catch (java.io.IOException e) {
                AppLog.warn("Cannot open OptiCore: " + e.getMessage());
            }
        });
    }

    /** The pixel asterisk, white on transparent, 32×32. */
    static BufferedImage image() {
        int size = 32;
        int cell = size / (ASTERISK.length + 1);
        int pad = (size - cell * ASTERISK.length) / 2;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        for (int r = 0; r < ASTERISK.length; r++) {
            for (int c = 0; c < ASTERISK[r].length(); c++) {
                if (ASTERISK[r].charAt(c) == 'X') g.fillRect(pad + c * cell, pad + r * cell, cell, cell);
            }
        }
        g.dispose();
        return img;
    }
}
