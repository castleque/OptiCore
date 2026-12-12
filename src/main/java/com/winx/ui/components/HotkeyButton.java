package com.winx.ui.components;

import com.winx.core.Hotkey;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;

import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.winx.core.L.tr;

/** "[ CTRL+SHIFT+V ]": click it and press other keys to change the combination. Esc leaves it as it was. */
public final class HotkeyButton extends Button {

    private Hotkey key;
    private boolean waiting;

    /** @param allowed combinations that may be chosen; {@code refuse} hears about the others */
    public HotkeyButton(Hotkey key, Predicate<Hotkey> allowed, Consumer<Hotkey> refuse, Consumer<Hotkey> onChange) {
        this.key = key;
        label();
        setOnAction(e -> {
            waiting = !waiting;
            label();
        });
        focusedProperty().addListener((o, a, focused) -> {
            if (!focused && waiting) {
                waiting = false;
                label();
            }
        });
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (!waiting) return;
            e.consume();
            if (e.getCode().isModifierKey() || e.getCode() == KeyCode.WINDOWS) return;
            Hotkey k = e.getCode() == KeyCode.ESCAPE ? this.key
                    : Hotkey.of(e.getCode().name(), e.isControlDown(), e.isAltDown(), e.isShiftDown(), e.isMetaDown());
            if (k == null || !k.equals(this.key) && !allowed.test(k)) {
                refuse.accept(k);
                return;
            }
            waiting = false;
            boolean changed = !k.equals(this.key);
            this.key = k;
            label();
            if (changed) onChange.accept(k);
        });
        // releasing Space would press the button again
        addEventFilter(KeyEvent.KEY_RELEASED, KeyEvent::consume);
    }

    public Hotkey key() {
        return key;
    }

    /** Shows another combination without telling about it. */
    public void show(Hotkey k) {
        key = k;
        waiting = false;
        label();
    }

    private void label() {
        setText(waiting ? tr("[ НАЖМИТЕ КЛАВИШИ… ]") : "[ " + key.toString().toUpperCase() + " ]");
    }
}
