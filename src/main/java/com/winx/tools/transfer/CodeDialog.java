package com.winx.tools.transfer;

import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.concurrent.CompletableFuture;

import static com.winx.core.L.tr;

/** "Is the same code on the phone?" Closes by itself when the phone answers "no". */
final class CodeDialog {

    private final Window owner = Window.getWindows().stream().filter(Window::isFocused).findFirst()
            .orElse(Window.getWindows().stream().findFirst().orElse(null));
    private final Stage stage = Dialogs.stage(owner, tr("Новый телефон"));
    private final VBox root;
    private final CompletableFuture<Boolean> answer;

    CodeDialog(String name, String code, CompletableFuture<Boolean> answer) {
        this.answer = answer;
        Label phone = new Label(name);
        phone.getStyleClass().add("file-name");
        Label digits = new Label(code);
        digits.getStyleClass().add("pair-code");
        Label wait = new Label(" ");
        wait.getStyleClass().addAll("muted", "small");
        Button no = new Button(tr("[ НЕТ ]"));
        Button yes = new Button(tr("[ КОД СОВПАДАЕТ ]"));
        yes.getStyleClass().add("primary");
        no.setOnAction(e -> stage.close());
        yes.setOnAction(e -> {
            yes.setDisable(true);
            wait.setText(tr("Теперь подтвердите на телефоне."));
            answer.complete(true);
        });
        HBox buttons = new HBox(10, no, yes);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        root = new VBox(14, Dialogs.title(tr("Новый телефон")), phone, digits,
                Dialogs.hint(tr("Такой же код должен быть на экране телефона. Если цифры другие, нажмите «Нет»: кто-то пытается подключиться вместо него.")), wait, buttons);
        stage.setOnHidden(e -> answer.complete(false)); // closed without an answer is "no"
    }

    void show() {
        if (!answer.isDone()) Dialogs.showAndWait(stage, owner, root, 440);
    }

    void close() {
        stage.close();
    }
}
