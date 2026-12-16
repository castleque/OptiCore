package com.winx.setup;

import com.winx.core.AppPaths;
import com.winx.core.Settings;
import com.winx.ui.LiveLogo;
import com.winx.ui.Logo;
import com.winx.ui.Theme;
import com.winx.ui.WindowChrome;
import com.winx.ui.components.Dialogs;
import com.winx.ui.components.SquareBar;
import com.winx.ui.components.ViewHeader;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The window of setup.exe: welcome, language, theme, folder, installing, done. Started with
 * {@link Setup#UNINSTALL_FLAG} it removes the program instead. Started from the source code it is a demo
 * that changes nothing: {@code .\mvnw.cmd javafx:run "-Dapp.main=com.winx.setup.SetupWizard"}
 */
public final class SetupWizard extends Application {

    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final List<String> LANGS = List.of("ky", "ru", "en");
    private static final Map<String, String> LANG_NAMES = Map.of("ky", "Кыргызча", "ru", "Русский", "en", "English");
    private static final int WELCOME = 0, LANGUAGE = 1, THEME = 2, FOLDER = 3, INSTALLING = 4, DONE = 5;
    private static final int CONFIRM = 10, REMOVING = 11, REMOVED = 12;

    private final BorderPane root = new BorderPane();
    private final VBox steps = new VBox(2);
    private final VBox page = new VBox(14);
    private final Button back = new Button();
    private final Button next = new Button();
    private final Label demoNote = new Label();

    private final Optional<Path> home = Setup.home();
    private final AppPaths data = AppPaths.fromEnvironment();
    private boolean uninstall;
    private int step;
    private String lang = LANGS.contains(Locale.getDefault().getLanguage()) ? Locale.getDefault().getLanguage() : "en";
    private boolean light;
    private String folder;
    private boolean desktop = true, startMenu = true, withWindows = true, runAfter = true;
    private boolean busy;
    private String problem;
    private Timeline demoTimer;
    private Stage stage;
    private double zoom = 1;

    /** The layout size; the window is this times {@link #zoom}. */
    private static final double WIDTH = 780, HEIGHT = 500;
    /** Text of 100 % looked small in the wizard: at least this, more if the program is set larger. */
    private static final double ZOOM = 1.25;

    /** As large as asked, but the window still fits the screen. */
    static double zoomFor(double chosen) {
        javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getPrimary().getVisualBounds();
        double fits = Math.min(screen.getWidth() * 0.95 / WIDTH, screen.getHeight() * 0.9 / HEIGHT);
        double z = Math.max(ZOOM, chosen);
        while (z > 1 && z > fits) z -= com.winx.ui.UiScale.STEP;
        return Math.max(1, z);
    }

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        List<String> args = getParameters().getRaw();
        build(stage, args.contains(Setup.UNINSTALL_FLAG));
        stage.show();
        WindowChrome.match(stage);
    }

    /** Without a window: {@code --setup --quiet --dir=… --lang=ru --theme=white} or {@code --uninstall --quiet}. */
    public static int quiet(List<String> args) {
        Optional<Path> home = Setup.home();
        AppPaths data = AppPaths.fromEnvironment();
        String lang = LANGS.contains(Locale.getDefault().getLanguage()) ? Locale.getDefault().getLanguage() : "en";
        try {
            if (args.contains(Setup.UNINSTALL_FLAG)) {
                if (home.isEmpty()) return 2;
                if (Setup.running(data)) return 3;
                Setup.uninstall();
                Setup.deleteAfterExit(home.get());
                return 0;
            }
            if (home.isEmpty()) return 2;
            String dir = value(args, Setup.DIR_FLAG, Setup.installedFolder().orElse(Setup.defaultFolder()).toString());
            String l = value(args, Setup.LANG_FLAG, lang);
            boolean white = value(args, Setup.THEME_FLAG, "dark").equals("white");
            Setup.install(home.get(), new Setup.Choice(LANGS.contains(l) ? l : "en", white, Path.of(dir), true, true, false), data, (s, f) -> {});
            return 0;
        } catch (Setup.Problem p) {
            report(p.toString());
            return p.kind == Setup.Problem.Kind.RUNNING ? 3 : 4;
        } catch (Exception | Error e) {
            java.io.StringWriter w = new java.io.StringWriter();
            e.printStackTrace(new java.io.PrintWriter(w));
            report(w.toString());
            return 1;
        }
    }

    /** A quiet run has no window: what went wrong goes to %TEMP%\\OptiCore-setup-error.txt. */
    private static void report(String what) {
        try {
            java.nio.file.Files.writeString(Path.of(System.getProperty("java.io.tmpdir"), "OptiCore-setup-error.txt"),
                    java.time.LocalDateTime.now() + " wizard: " + what + System.lineSeparator(), java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (java.io.IOException ignored) {
            // nowhere to tell it
        }
    }

    private static String value(List<String> args, String flag, String otherwise) {
        return args.stream().filter(a -> a.startsWith(flag)).map(a -> a.substring(flag.length())).findFirst().orElse(otherwise);
    }

    /** Puts the window together on its first page, without showing it. */
    Scene build(Stage stage, boolean removing) {
        this.stage = stage;
        this.uninstall = removing;
        Optional<Settings> earlier = Setup.earlierSettings(data.settingsFile());
        earlier.map(s -> s.ui.language).filter(LANGS::contains).ifPresent(l -> lang = l);
        light = earlier.map(s -> s.ui.lightTheme).orElse(false);
        withWindows = earlier.map(s -> s.autostart).orElse(true);
        folder = (removing && home.isPresent() ? home.get() : Setup.installedFolder().orElse(Setup.defaultFolder())).toString();
        Theme.configure(earlier.map(s -> s.ui.pixelFont).orElse(true));
        Theme.setLight(light);
        zoom = zoomFor(earlier.map(s -> s.ui.scale).orElse(1.0));

        VBox side = new VBox(18);
        side.getStyleClass().add("sidebar");
        side.setPrefWidth(210);
        Label name = new Label("OPTICORE");
        name.getStyleClass().add("brand-name");
        VBox brand = new VBox(10, new LiveLogo(4), name);
        brand.getStyleClass().add("sidebar-brand");
        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        demoNote.getStyleClass().addAll("muted", "small");
        demoNote.setWrapText(true);
        demoNote.setPadding(new Insets(0, 16, 0, 16));
        side.getChildren().addAll(brand, steps, grow, demoNote);

        page.setPadding(new Insets(24, 28, 12, 28));
        back.setOnAction(e -> onBack());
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

        com.winx.ui.UiScale.set(zoom);
        Scene scene = new Scene(com.winx.ui.UiScale.wrap(root, WIDTH, HEIGHT), WIDTH * zoom, HEIGHT * zoom);
        Theme.apply(scene);
        stage.setScene(scene);
        stage.getIcons().addAll(Logo.icon(16), Logo.icon(32), Logo.icon(48));
        stage.setResizable(false);
        stage.setOnCloseRequest(e -> {
            if (busy) e.consume(); // half-copied files help nobody
        });
        go(removing ? CONFIRM : WELCOME);
        return scene;
    }

    private boolean demo() {
        return home.isEmpty();
    }

    private void onBack() {
        problem = null;
        if (step == DONE) go(WELCOME);
        else if (step == INSTALLING) go(FOLDER);
        else if (step == CONFIRM || step == REMOVED) stage.close();
        else go(step - 1);
    }

    private void onNext() {
        switch (step) {
            case FOLDER -> {
                problem = checkFolder();
                if (problem == null) go(INSTALLING);
                else go(FOLDER);
            }
            case INSTALLING -> go(INSTALLING); // "Try again"
            case DONE -> {
                if (runAfter && !demo()) Setup.start(Path.of(folder));
                stage.close();
            }
            case CONFIRM -> go(REMOVING);
            case REMOVING -> go(REMOVING);
            case REMOVED -> stage.close();
            default -> go(step + 1);
        }
    }

    /** Null when the folder will do, else what is wrong with it. */
    private String checkFolder() {
        if (folder.isBlank()) return t("Укажите папку.", "Choose a folder.", "Папканы көрсөтүңүз.");
        if (demo()) return null;
        try {
            Setup.checkFolder(Path.of(folder.strip()));
            folder = Path.of(folder.strip()).toAbsolutePath().normalize().toString();
            return null;
        } catch (java.nio.file.InvalidPathException e) {
            return t("В пути есть запрещённые знаки.", "The path has characters Windows does not allow.", "Жолдо тыюу салынган белгилер бар.");
        } catch (Setup.Problem p) {
            return text(p);
        }
    }

    private String text(Setup.Problem p) {
        return switch (p.kind) {
            case EMPTY -> t("Укажите папку.", "Choose a folder.", "Папканы көрсөтүңүз.");
            case RELATIVE -> t("Нужен полный путь, например C:\\Programs\\OptiCore.", "A full path is needed, like C:\\Programs\\OptiCore.", "Толук жол керек, мисалы C:\\Programs\\OptiCore.");
            case LETTERS -> t("В пути есть буквы, с которыми программа на этой Windows не запустится. Выберите папку с латинскими буквами, например C:\\OptiCore.",
                    "The path has letters the program cannot start from on this Windows. Choose a folder in Latin letters, like C:\\OptiCore.",
                    "Жолдо бул Windowsто программа ачыла албаган тамгалар бар. Латын тамгалуу папканы тандаңыз, мисалы C:\\OptiCore.");
            case NOT_EMPTY -> t("В папке уже есть другие файлы. Выберите пустую папку: при удалении программы папка удаляется.",
                    "The folder already has other files. Choose an empty one: removing the program deletes its folder.",
                    "Папкада башка файлдар бар. Бош папканы тандаңыз: программаны өчүргөндө папка да өчөт.");
            case NO_ACCESS -> t("В эту папку нельзя писать без прав администратора. Выберите папку в своей папке пользователя.",
                    "This folder needs administrator rights. Choose one inside your user folder.",
                    "Бул папкага администратордун укугусуз жазууга болбойт. Өз колдонуучу папкаңыздан тандаңыз.");
            case RUNNING -> t("OptiCore сейчас открыта. Закройте её (значок у часов → «Выход») и нажмите «Повторить».",
                    "OptiCore is open. Close it (the icon near the clock → Exit) and press Try again.",
                    "OptiCore азыр ачык. Аны жабыңыз (саат жанындагы белги → «Чыгуу») жана «Кайталоо» басыңыз.");
            case COPY -> t("Не удалось скопировать файлы: " + p.getMessage(), "Files could not be copied: " + p.getMessage(), "Файлдарды көчүрүү мүмкүн болгон жок: " + p.getMessage());
        };
    }

    private void go(int to) {
        if (demoTimer != null) demoTimer.stop();
        step = to;
        stage.setTitle(uninstall ? t("OptiCore — удаление", "OptiCore uninstall", "OptiCore — өчүрүү") : t("OptiCore — установка", "OptiCore Setup", "OptiCore — орнотуу"));
        demoNote.setText(demo() ? t("ДЕМО: НИЧЕГО НЕ УСТАНАВЛИВАЕТСЯ", "DEMO: NOTHING IS INSTALLED", "ДЕМО: ЭЧ НЕРСЕ ОРНОТУЛБАЙТ") : "");
        drawSteps();
        String backText = t("[ НАЗАД ]", "[ BACK ]", "[ АРТКА ]");
        String nextText = t("[ ДАЛЕЕ → ]", "[ NEXT → ]", "[ КИЙИНКИ → ]");
        String again = t("[ ПОВТОРИТЬ ]", "[ TRY AGAIN ]", "[ КАЙТАЛОО ]");
        back.setVisible(true);
        next.setVisible(true);
        switch (step) {
            case WELCOME -> {
                back.setVisible(false);
                page.getChildren().setAll(welcome());
            }
            case LANGUAGE -> page.getChildren().setAll(language());
            case THEME -> page.getChildren().setAll(theme());
            case FOLDER -> {
                nextText = t("[ УСТАНОВИТЬ ]", "[ INSTALL ]", "[ ОРНОТУУ ]");
                page.getChildren().setAll(folder());
            }
            case INSTALLING -> {
                nextText = again;
                page.getChildren().setAll(working(false));
            }
            case DONE -> {
                backText = t("[ С НАЧАЛА ]", "[ START OVER ]", "[ БАШЫНАН ]");
                back.setVisible(demo());
                nextText = t("[ ГОТОВО ]", "[ FINISH ]", "[ ДАЯР ]");
                page.getChildren().setAll(done());
            }
            case CONFIRM -> {
                backText = t("[ ОТМЕНА ]", "[ CANCEL ]", "[ ЖОККО ЧЫГАРУУ ]");
                nextText = t("[ УДАЛИТЬ ]", "[ UNINSTALL ]", "[ ӨЧҮРҮҮ ]");
                page.getChildren().setAll(confirm());
            }
            case REMOVING -> {
                nextText = again;
                page.getChildren().setAll(working(true));
            }
            default -> {
                back.setVisible(false);
                nextText = t("[ ЗАКРЫТЬ ]", "[ CLOSE ]", "[ ЖАБУУ ]");
                page.getChildren().setAll(removed());
            }
        }
        back.setText(backText);
        next.setText(nextText);
    }

    private void drawSteps() {
        String[][] names = uninstall
                ? new String[][]{{"ПОДТВЕРЖДЕНИЕ", "CONFIRM", "ЫРАСТОО"}, {"УДАЛЕНИЕ", "REMOVING", "ӨЧҮРҮҮ"}}
                : new String[][]{{"ПРИВЕТСТВИЕ", "WELCOME", "КОШ КЕЛИҢИЗ"}, {"ЯЗЫК", "LANGUAGE", "ТИЛ"}, {"ТЕМА", "THEME", "ТЕМА"},
                {"ПАПКА", "FOLDER", "ПАПКА"}, {"УСТАНОВКА", "INSTALLING", "ОРНОТУУ"}};
        int at = uninstall ? step - CONFIRM : step;
        boolean finished = step == DONE || step == REMOVED;
        steps.getChildren().clear();
        for (int i = 0; i < names.length; i++) {
            String mark = i < at || finished ? "[ OK ] " : "[ " + (i + 1) + " ]  ";
            Label l = new Label(mark + t(names[i][0], names[i][1], names[i][2]));
            l.getStyleClass().add("sidebar-item");
            l.setMaxWidth(Double.MAX_VALUE);
            l.pseudoClassStateChanged(SELECTED, i == at && !finished);
            steps.getChildren().add(l);
        }
    }

    // ---- pages of setup ----

    private Node[] welcome() {
        List<Node> n = new ArrayList<>(List.of(
                new ViewHeader(t("Добро пожаловать", "Welcome", "Кош келиңиз"),
                        t("Мастер установки OptiCore " + com.winx.ui.News.version(), "OptiCore " + com.winx.ui.News.version() + " setup", "OptiCore " + com.winx.ui.News.version() + " орнотуу чебери")),
                plain(t("OptiCore чистит и настраивает Windows, раскладывает загрузки, помнит буфер обмена и хранит пароли в «Сейфе».",
                        "OptiCore cleans and tunes Windows, sorts downloads, remembers the clipboard and keeps passwords in the Vault.",
                        "OptiCore Windowsту тазалап жөндөйт, жүктөөлөрдү иреттейт, алмашуу буферин эстейт жана сырсөздөрдү «Сейфте» сактайт.")),
                plain(t("Установка займёт меньше минуты. Права администратора и Java не нужны.",
                        "Setup takes less than a minute. It needs neither administrator rights nor Java.",
                        "Орнотуу бир мүнөттөн аз убакыт алат. Администратордун укугу да, Java да керек эмес."))));
        if (!demo() && (Setup.installedFolder().isPresent() || Setup.oldInstallerPresent())) {
            n.add(Dialogs.hint(t("OptiCore уже установлена: новая версия встанет на её место. Настройки, история и «Сейф» останутся.",
                    "OptiCore is already installed: the new version takes its place. Settings, history and the Vault stay.",
                    "OptiCore мурунтан орнотулган: жаңы версия анын ордуна турат. Жөндөөлөр, тарых жана «Сейф» калат.")));
        }
        return n.toArray(Node[]::new);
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
                go(LANGUAGE);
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
        (light ? white : dark).getStyleClass().add("primary");
        dark.setOnAction(e -> setTheme(false));
        white.setOnAction(e -> setTheme(true));
        return new Node[]{
                new ViewHeader(t("Тема", "Theme", "Тема"), t("Как будет выглядеть окно", "How the window looks", "Терезе кандай көрүнөт")),
                new HBox(10, dark, white),
                Dialogs.hint(t("Окно мастера уже показывает выбранную тему. Её тоже можно сменить в «Настройках».",
                        "This window already shows the chosen theme. It can be changed later in Settings too.",
                        "Бул терезе тандалган теманы көрсөтүп турат. Аны да «Жөндөөлөрдөн» өзгөртсө болот."))};
    }

    private void setTheme(boolean white) {
        light = white;
        Theme.setLight(white);
        WindowChrome.match(stage);
        go(THEME);
    }

    private Node[] folder() {
        TextField path = new TextField(folder);
        HBox.setHgrow(path, Priority.ALWAYS);
        Label wrong = new Label(problem == null ? "" : "[ !! ] " + problem);
        wrong.setWrapText(true);
        path.textProperty().addListener((o, a, v) -> {
            folder = v;
            wrong.setText("");
        });
        Button browse = new Button(t("[ ОБЗОР ]", "[ BROWSE ]", "[ ТАНДОО ]"));
        browse.setOnAction(e -> {
            DirectoryChooser c = new DirectoryChooser();
            File start = new File(folder).getParentFile();
            if (start != null && start.isDirectory()) c.setInitialDirectory(start);
            File chosen = c.showDialog(stage);
            if (chosen == null) return;
            // a folder of its own: removal deletes it
            path.setText(chosen.getName().equalsIgnoreCase("OptiCore") ? chosen.getPath() : new File(chosen, "OptiCore").getPath());
        });
        long need = home.map(Setup::size).filter(s -> s > 0).orElse(160L * 1024 * 1024);
        long free = Setup.freeSpace(Path.of(folder.isBlank() ? "C:\\" : folder));
        String needMb = String.valueOf(Math.round(need / 1048576.0));
        String freeGb = free < 0 ? "?" : String.valueOf(free / (1024L * 1024 * 1024));
        return new Node[]{
                new ViewHeader(t("Папка", "Folder", "Папка"), t("Куда установить программу", "Where to install the program", "Программаны кайда орнотуу")),
                new HBox(10, path, browse),
                wrong,
                Dialogs.hint(t("Нужно " + needMb + " МБ. Свободно на диске: " + freeGb + " ГБ.", "Needs " + needMb + " MB. Free on the disk: " + freeGb + " GB.",
                        needMb + " МБ керек. Дискте бош: " + freeGb + " ГБ.")),
                check(t("Ярлык на рабочем столе", "Shortcut on the desktop", "Иш тактасында белги"), desktop, v -> desktop = v),
                check(t("Папка в меню «Пуск»", "Folder in the Start menu", "«Баштоо» менюсунда папка"), startMenu, v -> startMenu = v),
                check(t("Запускать вместе с Windows (для инструментов, которые работают без окна)", "Start with Windows (for the tools that work without the window)",
                        "Windows менен бирге ачылсын (терезесиз иштеген куралдар үчүн)"), withWindows, v -> withWindows = v)};
    }

    /** The progress page of both setup and removal; the work starts as soon as the page is shown. */
    private Node[] working(boolean removing) {
        SquareBar bar = new SquareBar();
        Label percent = new Label("0%");
        VBox log = new VBox(4);
        Label wrong = new Label();
        wrong.setWrapText(true);
        next.setVisible(false);
        back.setVisible(false);
        Map<Setup.Step, String> lines = new EnumMap<>(Setup.Step.class);
        lines.put(Setup.Step.OLD, t("Проверяю прежнюю версию", "Checking for an earlier version", "Мурунку версияны текшерип жатам"));
        lines.put(Setup.Step.COPY, t("Копирую программу и Java 25", "Copying the program and Java 25", "Программаны жана Java 25 көчүрүп жатам"));
        lines.put(Setup.Step.SHORTCUTS, t("Создаю ярлыки", "Creating shortcuts", "Белгилерди түзүп жатам"));
        lines.put(Setup.Step.APPS, t("Записываю в «Приложения»", "Adding to Installed apps", "«Колдонмолорго» жазып жатам"));
        lines.put(Setup.Step.SETTINGS, t("Сохраняю язык и тему", "Saving the language and theme", "Тилди жана теманы сактап жатам"));
        Setup.Progress show = (s, f) -> Platform.runLater(() -> {
            double total = switch (s) {
                case OLD -> 0.02;
                case COPY -> 0.05 + 0.85 * f;
                case SHORTCUTS -> 0.92;
                case APPS -> 0.96;
                case SETTINGS -> 0.98 + 0.02 * f;
            };
            bar.setProgress(total);
            percent.setText(Math.round(total * 100) + "%");
            String line = "> " + lines.get(s);
            if (log.getChildren().stream().noneMatch(n -> ((Label) n).getText().equals(line))) {
                Label l = new Label(line);
                l.getStyleClass().add("muted");
                log.getChildren().add(l);
            }
        });
        String title = removing ? t("Удаление", "Removing", "Өчүрүү") : t("Установка", "Installing", "Орнотуу");
        String sub = removing ? t("Убираю ярлыки, автозапуск и запись в «Приложениях»", "Removing shortcuts, autostart and the Installed apps entry", "Белгилерди, автоиштетүүнү жана «Колдонмолордогу» жазууну алып жатам")
                : t("Копирую файлы в " + folder, "Copying files to " + folder, folder + " папкасына көчүрүп жатам");
        busy = true;
        Runnable work = removing ? () -> remove(bar, percent) : () -> {
            Setup.Choice c = new Setup.Choice(lang, light, Path.of(folder), desktop, startMenu, withWindows);
            try {
                Setup.install(home.orElseThrow(), c, data, show);
                Platform.runLater(() -> finished(DONE));
            } catch (Setup.Problem p) {
                Platform.runLater(() -> failed(wrong, text(p)));
            } catch (Exception e) {
                com.winx.core.AppLog.error("Setup", e);
                Platform.runLater(() -> failed(wrong, e.toString()));
            }
        };
        if (demo()) fakeProgress(show, removing);
        else {
            Thread t = new Thread(work, "setup");
            t.setDaemon(true);
            t.start();
        }
        return new Node[]{new ViewHeader(title, sub), bar, percent, log, wrong};
    }

    private void remove(SquareBar bar, Label percent) {
        if (Setup.running(data)) {
            Platform.runLater(() -> {
                busy = false;
                next.setVisible(true);
                back.setVisible(false);
                ((Label) page.getChildren().get(4)).setText("[ !! ] " + text(new Setup.Problem(Setup.Problem.Kind.RUNNING, null)));
            });
            return;
        }
        Platform.runLater(() -> {
            bar.setProgress(0.5);
            percent.setText("50%");
        });
        Setup.uninstall();
        Platform.runLater(() -> finished(REMOVED));
    }

    private void finished(int page) {
        busy = false;
        go(page);
    }

    private void failed(Label wrong, String why) {
        busy = false;
        wrong.setText("[ !! ] " + why);
        back.setVisible(true);
        next.setVisible(true);
    }

    /** The demo: the bar moves, nothing is copied. */
    private void fakeProgress(Setup.Progress show, boolean removing) {
        double[] f = {0};
        demoTimer = new Timeline(new KeyFrame(Duration.millis(200), e -> {
            f[0] = Math.min(1, f[0] + 0.03 + Math.random() * 0.03);
            Setup.Step s = f[0] < 0.08 ? Setup.Step.OLD : f[0] < 0.85 ? Setup.Step.COPY : f[0] < 0.92 ? Setup.Step.SHORTCUTS : f[0] < 0.97 ? Setup.Step.APPS : Setup.Step.SETTINGS;
            show.at(s, s == Setup.Step.COPY ? (f[0] - 0.08) / 0.77 : f[0] >= 1 ? 1 : 0);
            if (f[0] >= 1) {
                demoTimer.stop();
                new Timeline(new KeyFrame(Duration.millis(500), x -> finished(removing ? REMOVED : DONE))).play();
            }
        }));
        demoTimer.setCycleCount(Timeline.INDEFINITE);
        demoTimer.play();
    }

    private Node[] done() {
        return new Node[]{
                new ViewHeader(t("Готово", "Done", "Даяр"), t("OptiCore установлена в " + folder, "OptiCore is installed in " + folder, "OptiCore " + folder + " папкасына орнотулду")),
                plain(t("Удалить программу можно в «Параметры» → «Приложения» или ярлыком «Удалить OptiCore» в меню «Пуск». Настройки, история и «Сейф» хранятся отдельно.",
                        "To remove it, use Settings → Apps or the Uninstall OptiCore shortcut in the Start menu. Settings, history and the Vault are kept apart.",
                        "Программаны «Параметрлер» → «Колдонмолор» же «Баштоо» менюсундагы «OptiCore өчүрүү» белгиси аркылуу өчүрсө болот. Жөндөөлөр, тарых жана «Сейф» өзүнчө сакталат.")),
                check(t("Запустить OptiCore", "Start OptiCore", "OptiCore ачуу"), runAfter, v -> runAfter = v)};
    }

    // ---- pages of removal ----

    private Node[] confirm() {
        return new Node[]{
                new ViewHeader(t("Удалить OptiCore?", "Uninstall OptiCore?", "OptiCore өчүрүлсүнбү?"), t("Из папки " + folder, "From " + folder, folder + " папкасынан")),
                plain(t("Удалятся программа, её ярлыки, автозапуск, расписания автосортировки и автоочистки и запись в «Приложениях».",
                        "The program goes, with its shortcuts, autostart, the schedules of automatic sorting and cleaning and the Installed apps entry.",
                        "Программа, анын белгилери, автоиштетүү, автоиреттөө жана автотазалоо графиктери жана «Колдонмолордогу» жазуу өчөт.")),
                Dialogs.hint(t("Настройки, история и «Сейф» останутся в " + data.dataDir() + ": при новой установке всё будет на месте. Удалить их можно вручную.",
                        "Settings, history and the Vault stay in " + data.dataDir() + ": a new installation finds them. You can delete them by hand.",
                        "Жөндөөлөр, тарых жана «Сейф» " + data.dataDir() + " ичинде калат: жаңы орнотууда баары ордунда болот. Аларды кол менен өчүрсө болот."))};
    }

    private Node[] removed() {
        return new Node[]{
                new ViewHeader(t("OptiCore удалена", "OptiCore is removed", "OptiCore өчүрүлдү"), t("Файлы программы исчезнут, как только закроется это окно", "The program files go as soon as this window closes", "Бул терезе жабылганда программанын файлдары өчөт")),
                plain(t("Спасибо, что пользовались OptiCore.", "Thank you for using OptiCore.", "OptiCore колдонгонуңуз үчүн рахмат."))};
    }

    @Override
    public void stop() {
        if (uninstall && step == REMOVED && !demo()) Setup.deleteAfterExit(home.get());
    }

    // ---- small things ----

    private static Label plain(String s) {
        Label l = new Label(s);
        l.setWrapText(true);
        return l;
    }

    private static CheckBox check(String label, boolean on, java.util.function.Consumer<Boolean> changed) {
        CheckBox c = new CheckBox(label);
        c.setSelected(on);
        c.setWrapText(true);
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
