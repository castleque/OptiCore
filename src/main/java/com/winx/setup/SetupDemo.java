package com.winx.setup;

import com.winx.ui.LiveLogo;
import com.winx.ui.Logo;
import com.winx.ui.Theme;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.SquareBar;
import com.winx.ui.components.ViewHeader;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How the setup wizard of OptiCore will look: welcome, language, theme, folder, installing, done.
 * A demo: it copies and changes nothing, the progress is made up.
 * Start: {@code .\mvnw.cmd javafx:run "-Dapp.main=com.winx.setup.SetupDemo"}
 */
public final class SetupDemo extends Application {

    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final List<String> LANGS = List.of("ky", "ru", "en");
    private static final Map<String, String> LANG_NAMES = Map.of("ky", "Кыргызча", "ru", "Русский", "en", "English");

    private final BorderPane root = new BorderPane();
    private final VBox steps = new VBox(2);
    private final VBox page = new VBox(14);
    private final Button back = new Button();
    private final Button next = new Button();
    private final Label demo = new Label();

    private int step;
    private String lang = LANGS.contains(Locale.getDefault().getLanguage()) ? Locale.getDefault().getLanguage() : "en";
    private String folder = System.getenv().getOrDefault("LOCALAPPDATA", "C:\\Users\\Public") + "\\OptiCore";
    private boolean desktop = true, startMenu = true, withWindows, runAfter = true;
    private Timeline install;
    private Stage stage;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        build(stage);
        stage.show();
    }

    /** Puts the window together on the first page, without showing it. */
    Scene build(Stage stage) {
        this.stage = stage;
        Theme.configure(true);

        VBox side = new VBox(18);
        side.getStyleClass().add("sidebar");
        side.setPrefWidth(210);
        LiveLogo logo = new LiveLogo(4);
        Label name = new Label("OPTICORE");
        name.getStyleClass().add("brand-name");
        VBox brand = new VBox(10, logo, name);
        brand.getStyleClass().add("sidebar-brand");
        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        demo.getStyleClass().addAll("muted", "small");
        demo.setWrapText(true);
        demo.setPadding(new Insets(0, 16, 0, 16));
        side.getChildren().addAll(brand, steps, grow, demo);

        page.setPadding(new Insets(24, 28, 12, 28));
        back.setOnAction(e -> go(step == 5 ? 0 : step - 1));
        next.getStyleClass().add("primary");
        next.setDefaultButton(true);
        next.setOnAction(e -> onNext());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox buttons = new HBox(10, gap, back, next);
        buttons.setPadding(new Insets(12, 28, 20, 28));
        buttons.setAlignment(Pos.CENTER_RIGHT);

        BorderPane right = new BorderPane(page);
        right.setBottom(buttons);
        root.setLeft(side);
        root.setCenter(right);
        root.getStyleClass().add("dialog-root");

        Scene scene = new Scene(root, 780, 500);
        Theme.apply(scene);
        stage.setScene(scene);
        stage.getIcons().addAll(Logo.icon(16), Logo.icon(32), Logo.icon(48));
        stage.setResizable(false);
        go(0);
        return scene;
    }

    private void onNext() {
        if (step == 3 && folder.isBlank()) return;
        if (step == 5) {
            stage.close();
            return;
        }
        go(step + 1);
    }

    private void go(int to) {
        if (install != null) install.stop();
        step = to;
        stage.setTitle(t("OptiCore — установка", "OptiCore Setup", "OptiCore — орнотуу"));
        demo.setText(t("ДЕМО: НИЧЕГО НЕ УСТАНАВЛИВАЕТСЯ", "DEMO: NOTHING IS INSTALLED", "ДЕМО: ЭЧ НЕРСЕ ОРНОТУЛБАЙТ"));
        drawSteps();
        back.setText(step == 5 ? t("[ С НАЧАЛА ]", "[ START OVER ]", "[ БАШЫНАН ]") : t("[ НАЗАД ]", "[ BACK ]", "[ АРТКА ]"));
        back.setVisible(step > 0 && step != 4);
        next.setVisible(step != 4);
        next.setText(switch (step) {
            case 3 -> t("[ УСТАНОВИТЬ ]", "[ INSTALL ]", "[ ОРНОТУУ ]");
            case 5 -> t("[ ГОТОВО ]", "[ FINISH ]", "[ ДАЯР ]");
            default -> t("[ ДАЛЕЕ → ]", "[ NEXT → ]", "[ КИЙИНКИ → ]");
        });
        page.getChildren().setAll(switch (step) {
            case 0 -> welcome();
            case 1 -> language();
            case 2 -> theme();
            case 3 -> folder();
            case 4 -> installing();
            default -> done();
        });
    }

    private void drawSteps() {
        String[][] names = {
                {"ПРИВЕТСТВИЕ", "WELCOME", "КОШ КЕЛИҢИЗ"}, {"ЯЗЫК", "LANGUAGE", "ТИЛ"}, {"ТЕМА", "THEME", "ТЕМА"},
                {"ПАПКА", "FOLDER", "ПАПКА"}, {"УСТАНОВКА", "INSTALLING", "ОРНОТУУ"}};
        steps.getChildren().clear();
        for (int i = 0; i < names.length; i++) {
            String mark = i < step || step == 5 ? "[ OK ] " : "[ " + (i + 1) + " ]  ";
            Label l = new Label(mark + t(names[i][0], names[i][1], names[i][2]));
            l.getStyleClass().add("sidebar-item");
            l.setMaxWidth(Double.MAX_VALUE);
            l.pseudoClassStateChanged(SELECTED, i == Math.min(step, 4) && step != 5);
            steps.getChildren().add(l);
        }
    }

    private Node[] welcome() {
        return new Node[]{
                new ViewHeader(t("Добро пожаловать", "Welcome", "Кош келиңиз"),
                        t("Мастер установки OptiCore 13.5", "OptiCore 13.5 setup", "OptiCore 13.5 орнотуу чебери")),
                text(t("OptiCore чистит и настраивает Windows, раскладывает загрузки, помнит буфер обмена и хранит пароли в «Сейфе».",
                        "OptiCore cleans and tunes Windows, sorts downloads, remembers the clipboard and keeps passwords in the Vault.",
                        "OptiCore Windowsту тазалап жөндөйт, жүктөөлөрдү иреттейт, алмашуу буферин эстейт жана сырсөздөрдү «Сейфте» сактайт.")),
                text(t("Установка займёт меньше минуты. Права администратора и Java не нужны.",
                        "Setup takes less than a minute. It needs neither administrator rights nor Java.",
                        "Орнотуу бир мүнөттөн аз убакыт алат. Администратордун укугу да, Java да керек эмес."))};
    }

    private Node[] language() {
        HBox row = new HBox(10);
        for (String l : LANGS) {
            Button b = new Button("[ " + LANG_NAMES.get(l) + " ]");
            if (l.equals(lang)) b.getStyleClass().add("primary");
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
            b.setOnAction(e -> {
                lang = l;
                go(1);
            });
            row.getChildren().add(b);
        }
        return new Node[]{
                new ViewHeader(t("Язык", "Language", "Тил"), t("На каком языке будет OptiCore", "The language of OptiCore", "OptiCore кайсы тилде болот")),
                row,
                Dialogs.hint(t("Потом его можно сменить в «Настройках».", "You can change it later in Settings.", "Кийин «Жөндөөлөрдөн» өзгөртсө болот."))};
    }

    private Node[] theme() {
        Button dark = new Button(t("[ ТЁМНАЯ ]", "[ DARK ]", "[ КАРАҢГЫ ]"));
        Button white = new Button(t("[ БЕЛАЯ ]", "[ WHITE ]", "[ АК ]"));
        (Theme.isLight() ? white : dark).getStyleClass().add("primary");
        dark.setOnAction(e -> {
            Theme.setLight(false);
            go(2);
        });
        white.setOnAction(e -> {
            Theme.setLight(true);
            go(2);
        });
        return new Node[]{
                new ViewHeader(t("Тема", "Theme", "Тема"), t("Как будет выглядеть окно", "How the window looks", "Терезе кандай көрүнөт")),
                new HBox(10, dark, white),
                Dialogs.hint(t("Окно мастера уже показывает выбранную тему. Её тоже можно сменить в «Настройках».",
                        "This window already shows the chosen theme. It can be changed later in Settings too.",
                        "Бул терезе тандалган теманы көрсөтүп турат. Аны да «Жөндөөлөрдөн» өзгөртсө болот."))};
    }

    private Node[] folder() {
        TextField path = new TextField(folder);
        HBox.setHgrow(path, Priority.ALWAYS);
        Label problem = new Label();
        problem.getStyleClass().add("small");
        path.textProperty().addListener((o, a, v) -> {
            folder = v;
            problem.setText(v.isBlank() ? t("[ !! ] Укажите папку.", "[ !! ] Choose a folder.", "[ !! ] Папканы көрсөтүңүз.") : "");
        });
        Button browse = new Button(t("[ ОБЗОР ]", "[ BROWSE ]", "[ ТАНДОО ]"));
        browse.setOnAction(e -> {
            DirectoryChooser c = new DirectoryChooser();
            File start = new File(folder).getParentFile();
            if (start != null && start.isDirectory()) c.setInitialDirectory(start);
            File chosen = c.showDialog(stage);
            if (chosen != null) path.setText(new File(chosen, "OptiCore").getPath());
        });
        File drive = new File(folder.length() >= 3 ? folder.substring(0, 3) : "C:\\");
        long freeGb = drive.getUsableSpace() / (1024L * 1024 * 1024);
        return new Node[]{
                new ViewHeader(t("Папка", "Folder", "Папка"), t("Куда установить программу", "Where to install the program", "Программаны кайда орнотуу")),
                new HBox(10, path, browse),
                problem,
                Dialogs.hint(t("Нужно около 160 МБ. Свободно: " + freeGb + " ГБ.", "About 160 MB needed. Free: " + freeGb + " GB.",
                        "Болжол менен 160 МБ керек. Бош: " + freeGb + " ГБ.")),
                check(t("Ярлык на рабочем столе", "Shortcut on the desktop", "Иш тактасында белги"), desktop, v -> desktop = v),
                check(t("Папка в меню «Пуск»", "Folder in the Start menu", "«Баштоо» менюсунда папка"), startMenu, v -> startMenu = v),
                check(t("Запускать вместе с Windows", "Start with Windows", "Windows менен бирге ачылсын"), withWindows, v -> withWindows = v)};
    }

    private Node[] installing() {
        SquareBar bar = new SquareBar();
        Label percent = new Label("0%");
        VBox log = new VBox(4);
        List<String> lines = List.of(
                t("Распаковываю программу", "Unpacking the program", "Программаны чыгарып жатам"),
                t("Копирую Java 25", "Copying Java 25", "Java 25 көчүрүп жатам"),
                t("Копирую шрифты и языки", "Copying fonts and languages", "Шрифттерди жана тилдерди көчүрүп жатам"),
                t("Создаю ярлыки", "Creating shortcuts", "Белгилерди түзүп жатам"),
                t("Записываю в «Приложения»", "Adding to Apps", "«Колдонмолорго» жазып жатам"),
                t("Сохраняю язык и тему", "Saving the language and theme", "Тилди жана теманы сактап жатам"));
        double[] done = {0};
        install = new Timeline(new KeyFrame(Duration.millis(220), e -> {
            done[0] = Math.min(1, done[0] + 0.02 + Math.random() * 0.03);
            bar.setProgress(done[0]);
            percent.setText(Math.round(done[0] * 100) + "%");
            int shown = Math.min(lines.size(), 1 + (int) (done[0] * lines.size()));
            while (log.getChildren().size() < shown) {
                Label l = new Label("> " + lines.get(log.getChildren().size()));
                l.getStyleClass().add("muted");
                log.getChildren().add(l);
            }
            if (done[0] >= 1) {
                install.stop();
                Timeline pause = new Timeline(new KeyFrame(Duration.millis(600), x -> go(5)));
                pause.play();
            }
        }));
        install.setCycleCount(Timeline.INDEFINITE);
        install.play();
        return new Node[]{
                new ViewHeader(t("Установка", "Installing", "Орнотуу"), t("Копирую файлы в " + folder, "Copying files to " + folder, folder + " папкасына көчүрүп жатам")),
                bar, percent, log};
    }

    private Node[] done() {
        return new Node[]{
                new ViewHeader(t("Готово", "Done", "Даяр"), t("OptiCore установлена", "OptiCore is installed", "OptiCore орнотулду")),
                text(t("Удалить программу можно в «Параметры» → «Приложения». Ваши настройки и «Сейф» хранятся отдельно и при удалении остаются.",
                        "You can remove it in Settings → Apps. Your settings and the Vault are kept apart and stay after removal.",
                        "Программаны «Параметрлер» → «Колдонмолор» аркылуу өчүрсө болот. Жөндөөлөр жана «Сейф» өзүнчө сакталат жана калат.")),
                check(t("Запустить OptiCore", "Start OptiCore", "OptiCore ачуу"), runAfter, v -> runAfter = v)};
    }

    private static Label text(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        return l;
    }

    private static CheckBox check(String label, boolean on, java.util.function.Consumer<Boolean> changed) {
        CheckBox c = new CheckBox(label);
        c.setSelected(on);
        c.selectedProperty().addListener((o, a, v) -> changed.accept(v));
        return c;
    }

    /** The text in the chosen language: Russian, English, Kyrgyz. */
    private String t(String ru, String en, String ky) {
        return switch (lang) {
            case "ru" -> ru;
            case "ky" -> ky;
            default -> en;
        };
    }
}
