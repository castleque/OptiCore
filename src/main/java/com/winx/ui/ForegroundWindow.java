package com.winx.ui;

import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.winx.core.AppLog;
import javafx.stage.Stage;

/** Gives the keyboard to a window opened by a key while another program was in front. */
public final class ForegroundWindow {

    private ForegroundWindow() {}

    /** Windows does not let a background program do it unless it joins the window in front. Call after show(). */
    public static void take(Stage stage) {
        stage.toFront();
        if (com.winx.core.Os.LINUX) {
            stage.requestFocus();
            return;
        }
        try {
            User32 u = User32.INSTANCE;
            WinDef.HWND mine = u.FindWindow(null, stage.getTitle());
            WinDef.HWND front = u.GetForegroundWindow();
            if (mine != null && !mine.equals(front)) {
                WinDef.DWORD me = new WinDef.DWORD(Kernel32.INSTANCE.GetCurrentThreadId());
                WinDef.DWORD other = new WinDef.DWORD(front == null ? 0 : u.GetWindowThreadProcessId(front, null));
                boolean joined = front != null && u.AttachThreadInput(me, other, true);
                u.BringWindowToTop(mine);
                u.SetForegroundWindow(mine);
                if (joined) u.AttachThreadInput(me, other, false);
            }
        } catch (RuntimeException | Error e) {
            AppLog.warn("No keyboard for the window: " + e.getMessage());
        }
        stage.requestFocus();
    }
}
