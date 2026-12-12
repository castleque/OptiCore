package com.winx.tools.tweaks;

import com.sun.jna.platform.win32.Shell32;
import com.sun.jna.platform.win32.WinUser;
import com.winx.core.AppLog;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Region;

import static com.winx.core.L.tr;

/** Small UI pieces shared by the panes of «Оптимизации». */
final class Ui {

    private Ui() {}

    static Label badge(String text, String tip) {
        Label b = new Label(text);
        b.getStyleClass().add("badge");
        b.setMinWidth(Region.USE_PREF_SIZE);
        if (tip != null) b.setTooltip(new Tooltip(tip));
        return b;
    }

    static Label muted(String text) {
        Label l = new Label(text);
        l.getStyleClass().addAll("muted", "small");
        l.setWrapText(true);
        return l;
    }

    static Label secondary(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("secondary");
        l.setWrapText(true);
        return l;
    }

    static Label status() {
        Label l = new Label();
        l.getStyleClass().add("result-line");
        l.setWrapText(true);
        l.managedProperty().bind(l.textProperty().isNotEmpty());
        l.visibleProperty().bind(l.managedProperty());
        return l;
    }

    static Button button(String text, Runnable action) {
        Button b = new Button("[ " + text + " ]");
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> action.run());
        return b;
    }

    /** Opens a program, a .msc/.cpl or a URI (ms-settings:, windowsdefender:) the way Explorer would. */
    static void open(String target, String args) {
        try {
            int code = Shell32.INSTANCE.ShellExecute(null, "open", target, args, null, WinUser.SW_SHOWNORMAL).intValue();
            if (code <= 32) AppLog.warn("Cannot open " + target + ": " + code);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            AppLog.error("Cannot open " + target, e);
        }
    }

    /** «Вернуть как было» for a list; shown only while OptiCore remembers a different earlier state. */
    static <T> Button restoreButton(Checklist<T> list, java.util.function.Function<T, String> original,
                                    java.util.function.Consumer<java.util.Map<T, Boolean>> apply) {
        Button b = button(tr("ВЕРНУТЬ КАК БЫЛО"), () -> apply.accept(list.originals(original)));
        b.setTooltip(new Tooltip(tr("Возвращает состояние, которое было до изменений в OptiCore.")));
        b.managedProperty().bind(b.visibleProperty());
        b.setVisible(false);
        return b;
    }

    static String onOff(boolean on) {
        return on ? tr("ВКЛ") : tr("ВЫКЛ");
    }
}
