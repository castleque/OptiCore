package com.winx.core;

import java.awt.AWTException;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Set;
import java.util.TreeSet;

/**
 * Tools that work while the window is closed. As long as one of them is on, closing the window leaves
 * OptiCore next to the clock.
 */
public final class Background {

    private static final Set<String> ACTIVE = new TreeSet<>();
    private static Runnable onChange = () -> { };
    private static Runnable onOpen = () -> { };
    private static Runnable onMenu = () -> { };
    private static TrayIcon icon;

    private Background() {}

    /** Called once at the start. The actions run on the tray's thread. */
    public static synchronized void connect(Runnable change, Runnable open, Runnable menu) {
        onChange = change;
        onOpen = open;
        onMenu = menu;
        tray();
        onChange.run();
    }

    public static synchronized void set(String toolId, boolean on) {
        // many Linux desktops have no icons near the clock: a program without a window could not be found again
        if (Os.LINUX) return;
        if (on ? ACTIVE.add(toolId) : ACTIVE.remove(toolId)) {
            tray();
            onChange.run();
        }
    }

    public static synchronized boolean active() {
        return !ACTIVE.isEmpty();
    }

    private static void tray() {
        if (Os.LINUX) return;
        try {
            if (!SystemTray.isSupported()) return;
            if (ACTIVE.isEmpty()) {
                if (icon != null) SystemTray.getSystemTray().remove(icon);
                icon = null;
            } else if (icon == null && onOpen != null) {
                icon = new TrayIcon(TrayNotice.image(), "OptiCore");
                icon.setImageAutoSize(true);
                icon.addActionListener(e -> onOpen.run()); // double click
                icon.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseReleased(MouseEvent e) {
                        if (e.getButton() == MouseEvent.BUTTON3) onMenu.run();
                    }
                });
                SystemTray.getSystemTray().add(icon);
            }
        } catch (AWTException | RuntimeException | Error e) {
            icon = null;
            AppLog.error("No icon near the clock", e);
        }
    }

    /** A Windows notification from the icon; nothing when there is no icon. */
    public static synchronized void notice(String title, String text) {
        if (Os.LINUX) Os.start("notify-send", "-a", "OptiCore", title, text);
        else if (icon != null) icon.displayMessage(title, text, TrayIcon.MessageType.NONE);
    }

    public static synchronized void close() {
        ACTIVE.clear();
        tray();
    }
}
