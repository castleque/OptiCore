package com.winx.ui;

import com.winx.core.L;
import com.winx.ui.components.Dialogs;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.Locale;

/** Shown once, before anything else: the language of the program. Its own texts are in all three languages. */
public final class LanguageDialog {

    private LanguageDialog() {}

    /** The chosen language; closed without a choice, the one Windows uses. */
    public static String choose() {
        Stage stage = Dialogs.stage(null, "Тил · Язык · Language");
        String[] chosen = {suggested(Locale.getDefault().getLanguage())};
        Dialogs.showAndWait(stage, null, content(chosen[0], lang -> {
            chosen[0] = lang;
            stage.close();
        }), 460);
        return chosen[0];
    }

    static String suggested(String windows) {
        return L.ALL.contains(windows) ? windows : L.EN;
    }

    /** The buttons of the languages. The one that matches Windows is chosen by Enter. */
    static VBox content(String suggested, java.util.function.Consumer<String> onChoose) {
        HBox buttons = new HBox(10);
        for (String lang : L.ALL) {
            Button b = new Button("[ " + L.name(lang) + " ]");
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
            if (lang.equals(suggested)) {
                b.getStyleClass().add("primary");
                b.setDefaultButton(true);
            }
            b.setOnAction(e -> onChoose.accept(lang));
            buttons.getChildren().add(b);
        }
        Label where = Dialogs.hint("Кийин «Жөндөөлөрдөн» өзгөртсө болот.\nПотом его можно сменить в «Настройках».\nYou can change it later in Settings.");
        VBox root = new VBox(Dialogs.title("OPTICORE"), new Label("Тилди тандаңыз · Выберите язык · Choose a language"), buttons, where);
        root.setAlignment(Pos.TOP_LEFT);
        return root;
    }
}
