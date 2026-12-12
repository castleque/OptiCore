package com.winx.core;

import java.awt.AWTException;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.util.Set;
import java.util.TreeSet;

import static com.winx.core.L.tr;

/**
 * Tools that work while the window is closed. As long as one of them is on, closing the window leaves
 * OptiCore next to the clock.
 */
public final class Background {

    private static final Set<String> ACTIVE = new TreeSet<>();
    private static Runnable onChange = () -> { };
    private static Runnable onOpen = () -> { };
    private static Runnable onExit = () -> { };
    private static TrayIcon icon;

    private Background() {}

    /** Called once at the start. The actions run on the tray's thread. */
    public static synchronized void connect(Runnable change, Runnable open, Runnable exit) {
        onChange = change;
        onOpen = open;
        onExit = exit;
        tray();
        onChange.run();
    }

    public static synchronized void set(String toolId, boolean on) {
        if (on ? ACTIVE.add(toolId) : ACTIVE.remove(toolId)) {
            tray();
            onChange.run();
        }
    }

    public static synchronized boolean active() {
        return !ACTIVE.isEmpty();
    }

    private static void tray() {
        try {
            if (!SystemTray.isSupported()) return;
            if (ACTIVE.isEmpty()) {
                if (icon != null) SystemTray.getSystemTray().remove(icon);
                icon = null;
            } else if (icon == null && onOpen != null) {
                MenuItem open = new MenuItem(tr("Открыть OptiCore"));
                open.addActionListener(e -> onOpen.run());
                MenuItem exit = new MenuItem(tr("Выход"));
                exit.addActionListener(e -> onExit.run());
                PopupMenu menu = new PopupMenu();
                menu.add(open);
                menu.addSeparator();
                menu.add(exit);
                icon = new TrayIcon(TrayNotice.image(), "OptiCore", menu);
                icon.setImageAutoSize(true);
                icon.addActionListener(e -> onOpen.run()); // double click
                SystemTray.getSystemTray().add(icon);
            }
        } catch (AWTException | RuntimeException | Error e) {
            icon = null;
            AppLog.error("No icon near the clock", e);
        }
    }

    /** A Windows notification from the icon; nothing when there is no icon. */
    public static synchronized void notice(String title, String text) {
        if (icon != null) icon.displayMessage(title, text, TrayIcon.MessageType.NONE);
    }

    public static synchronized void close() {
        ACTIVE.clear();
        tray();
    }
}
