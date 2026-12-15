package com.winx.core;

import javafx.animation.PauseTransition;
import javafx.stage.Stage;
import javafx.util.Duration;

/**
 * Gives the memory back to Windows while nobody looks at the window: it is minimized, hidden near the clock or
 * stays behind other programs for a while. Java keeps what it once took, and the Task Manager counts all of it.
 * What is needed again comes back by itself in a moment, as with any minimized program.
 */
public final class MemoryTrim {

    /** After minimizing or hiding: the window may come back at once. */
    static final Duration HIDDEN = Duration.seconds(3);
    /** Behind other windows: only when the user has gone somewhere else for a while. */
    static final Duration AWAY = Duration.seconds(90);

    private MemoryTrim() {}

    /** Watches the main window; a window that is never shown (started with Windows, near the clock) counts as hidden. */
    public static void watch(Stage stage) {
        if (Os.LINUX) return;
        PauseTransition later = new PauseTransition();
        later.setOnFinished(e -> {
            if (!stage.isShowing() || stage.isIconified() || !stage.isFocused()) Thread.startVirtualThread(MemoryTrim::now);
        });
        Runnable plan = () -> {
            later.stop();
            if (!stage.isShowing() || stage.isIconified()) later.setDuration(HIDDEN);
            else if (!stage.isFocused()) later.setDuration(AWAY);
            else return;
            later.playFromStart();
        };
        stage.showingProperty().addListener((o, a, v) -> plan.run());
        stage.iconifiedProperty().addListener((o, a, v) -> plan.run());
        stage.focusedProperty().addListener((o, a, v) -> plan.run());
        plan.run();
    }

    /** Frees what Java does not use and lets Windows take back the rest of the pages; nothing is lost. */
    public static void now() {
        if (Os.LINUX) return;
        System.gc(); // also makes the heap smaller: -XX:MaxHeapFreeRatio
        try {
            Win32.Kernel32Ext k = Win32.Kernel32Ext.INSTANCE;
            k.SetProcessWorkingSetSize(com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentProcess(), -1L, -1L);
        } catch (Throwable t) {
            AppLog.warn("Memory not given back: " + t);
        }
    }
}
