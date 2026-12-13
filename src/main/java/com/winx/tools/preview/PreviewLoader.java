package com.winx.tools.preview;

import com.winx.AppContext;
import com.winx.core.Format;
import com.winx.tools.preview.logic.ArchiveList;
import com.winx.tools.preview.logic.FileKind;
import com.winx.tools.preview.logic.Highlighter;
import com.winx.tools.preview.logic.ImageFile;
import com.winx.tools.preview.logic.MediaPlayer;
import com.winx.tools.preview.logic.OfficeReader;
import com.winx.tools.preview.logic.ShellImage;
import com.winx.tools.preview.logic.TextFile;
import com.winx.tools.preview.PreviewWindow.Shown;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Dimension2D;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static com.winx.core.L.tr;

/** Turns a file into something to look at. Reading happens in the background, drawing on the UI thread. */
final class PreviewLoader {

    /** The second half of the work, done on the UI thread. */
    interface Ready {
        Shown show();
    }

    private static final int PICTURE = 2560;
    private static final int DOCUMENT_WIDTH = 760;
    private static final int MAX_ROWS = 3000;
    private static final Set<String> OLD_OFFICE = Set.of("doc", "xls", "ppt", "rtf", "odt", "ods", "odp");

    private final AppContext ctx;

    PreviewLoader(AppContext ctx) {
        this.ctx = ctx;
    }

    /** Chooses how to show the file by its kind. Runs in the background and may take time. */
    Ready load(Path p) throws Exception {
        return switch (FileKind.of(p)) {
            case FOLDER -> folder(p);
            case IMAGE -> image(p);
            case PDF -> PdfView.load(p);
            case DOCX -> document(OfficeReader.word(p), null);
            case PPTX -> {
                OfficeReader.Document d = OfficeReader.slides(p);
                long n = d.blocks().stream().filter(b -> b instanceof OfficeReader.Slide).count();
                yield document(d, tr("Слайдов: {0}", n));
            }
            case XLSX -> sheets(OfficeReader.excel(p));
            case MEDIA -> media(p);
            case ARCHIVE -> archive(ArchiveList.read(p));
            case HTML -> TextFile.looksBinary(p) ? unknown(p, null) : HtmlView.load(p, text(p), ctx.paths().dataDir().resolve("web"));
            case TEXT -> text(p);
            case OTHER -> other(p);
        };
    }

    // ------------------------------------------------------------------ pictures

    static Image toFx(ShellImage s) {
        WritableImage w = new WritableImage(s.width(), s.height());
        w.getPixelWriter().setPixels(0, 0, s.width(), s.height(), PixelFormat.getIntArgbPreInstance(), s.argb(), 0, s.width());
        return w;
    }

    private static Ready image(Path p) throws IOException {
        ImageFile.Facts f = ImageFile.facts(p);
        Image img = null;
        int turn = 0;
        if (f != null && FileKind.extension(p).matches("png|jpe?g|jpe|jfif|gif|bmp")) {
            boolean big = Math.max(f.width(), f.height()) > PICTURE;
            try (var in = Files.newInputStream(p)) {
                img = big ? new Image(in, PICTURE, PICTURE, true, true) : new Image(in);
            }
            turn = f.turn();
            if (img.isError()) img = null; // CMYK and other rare kinds
        }
        if (img == null) {
            turn = 0; // Windows turns it itself
            ShellImage s = ShellImage.of(p, PICTURE, false);
            if (s == null) return unknown(p, tr("Windows не умеет открывать такие изображения. Для HEIC и AVIF нужен бесплатный кодек из Microsoft Store."));
            img = toFx(s);
        }
        Image ready = img;
        int rotate = turn;
        return () -> {
            boolean side = rotate % 180 != 0;
            double w = side ? ready.getHeight() : ready.getWidth();
            double h = side ? ready.getWidth() : ready.getHeight();
            ImageView v = new ImageView(ready);
            v.setRotate(rotate);
            v.setPreserveRatio(true);
            v.setSmooth(true);
            StackPane box = new StackPane(v);
            box.setMinSize(0, 0);
            Rectangle clip = new Rectangle();
            clip.widthProperty().bind(box.widthProperty());
            clip.heightProperty().bind(box.heightProperty());
            box.setClip(clip);
            Runnable fit = () -> {
                double k = Math.min(1, Math.min(box.getWidth() / w, box.getHeight() / h));
                if (k > 0) v.setFitWidth(ready.getWidth() * k);
            };
            box.widthProperty().addListener(o -> fit.run());
            box.heightProperty().addListener(o -> fit.run());
            zoom(box, v);
            String size = f == null ? (int) w + " × " + (int) h : f.turn() % 180 == 0 ? f.width() + " × " + f.height() : f.height() + " × " + f.width();
            return new Shown(box, size, new Dimension2D(w, h), () -> { });
        };
    }

    /** The wheel makes it larger, the mouse moves it, a double click brings it back. */
    private static void zoom(StackPane box, ImageView v) {
        double[] from = new double[2];
        box.setOnScroll(e -> {
            if (e.getDeltaY() == 0) return;
            double old = v.getScaleX();
            double k = Math.max(1, Math.min(12, old * (e.getDeltaY() > 0 ? 1.2 : 1 / 1.2)));
            double x = e.getX() - box.getWidth() / 2 - v.getTranslateX();
            double y = e.getY() - box.getHeight() / 2 - v.getTranslateY();
            v.setScaleX(k);
            v.setScaleY(k);
            v.setTranslateX(k == 1 ? 0 : v.getTranslateX() - x * (k / old - 1));
            v.setTranslateY(k == 1 ? 0 : v.getTranslateY() - y * (k / old - 1));
            e.consume();
        });
        box.setOnMousePressed(e -> {
            from[0] = e.getX() - v.getTranslateX();
            from[1] = e.getY() - v.getTranslateY();
        });
        box.setOnMouseDragged(e -> {
            if (v.getScaleX() == 1) return;
            v.setTranslateX(e.getX() - from[0]);
            v.setTranslateY(e.getY() - from[1]);
        });
        box.setOnMouseClicked(e -> {
            if (e.getClickCount() != 2) return;
            v.setScaleX(1);
            v.setScaleY(1);
            v.setTranslateX(0);
            v.setTranslateY(0);
        });
    }

    // ------------------------------------------------------------------ text

    private static Ready text(Path p) throws IOException {
        if (TextFile.looksBinary(p)) return unknown(p, null);
        TextFile f = TextFile.read(p);
        Highlighter.Language lang = Highlighter.language(FileKind.extension(p));
        List<List<Highlighter.Piece>> lines = Highlighter.highlight(f.lines(), lang);
        int digits = String.valueOf(lines.size()).length();
        return () -> {
            ListView<List<Highlighter.Piece>> list = new ListView<>();
            list.getStyleClass().add("code");
            list.getItems().setAll(lines);
            list.setCellFactory(v -> new ListCell<>() {
                {
                    getStyleClass().add("code-line");
                }

                @Override
                protected void updateItem(List<Highlighter.Piece> line, boolean empty) {
                    super.updateItem(line, empty);
                    if (empty || line == null) {
                        setGraphic(null);
                        return;
                    }
                    TextFlow t = new TextFlow(piece(String.format("%" + digits + "d  ", getIndex() + 1), "code-line-no"));
                    for (Highlighter.Piece x : line) t.getChildren().add(piece(x.text(), "code-" + x.style().name().toLowerCase()));
                    t.setMinWidth(Region.USE_PREF_SIZE);
                    setGraphic(t);
                }
            });
            String info = (lang == null ? "" : lang.name() + "  ·  ") + (f.cut() ? tr("показано начало файла") : tr("Строк: {0}", lines.size())) + "  ·  " + f.charset();
            return new Shown(list, info);
        };
    }

    private static Text piece(String s, String style) {
        Text t = new Text(s);
        t.getStyleClass().add(style);
        return t;
    }

    // ------------------------------------------------------------------ Word, PowerPoint, Excel

    private static Ready document(OfficeReader.Document d, String info) {
        List<Image> pictures = new ArrayList<>();
        for (OfficeReader.Block b : d.blocks()) {
            if (!(b instanceof OfficeReader.Picture x)) continue;
            Image i = new Image(new ByteArrayInputStream(x.data()), DOCUMENT_WIDTH, 0, true, true);
            pictures.add(i.isError() ? null : i);
        }
        return () -> {
            VBox page = new VBox(8);
            page.getStyleClass().add("page");
            page.setMaxWidth(DOCUMENT_WIDTH + 80);
            int pic = 0;
            boolean words = false;
            for (OfficeReader.Block b : d.blocks()) {
                switch (b) {
                    case OfficeReader.Paragraph x -> {
                        TextFlow t = new TextFlow();
                        if (x.bullet()) t.getChildren().add(piece("•  ", "page-text"));
                        for (OfficeReader.Run r : x.runs()) {
                            Text s = piece(r.text(), x.heading() > 0 ? "page-h" + x.heading() : "page-text");
                            if (r.bold()) s.getStyleClass().add("page-bold");
                            if (r.italic()) s.getStyleClass().add("page-italic");
                            t.getChildren().add(s);
                        }
                        words |= !x.runs().isEmpty();
                        if (x.runs().isEmpty()) t.setMinHeight(8);
                        if (x.bullet()) t.setPadding(new Insets(0, 0, 0, 18));
                        page.getChildren().add(t);
                    }
                    case OfficeReader.Table x -> {
                        page.getChildren().add(table(x));
                        words = true;
                    }
                    case OfficeReader.Picture x -> {
                        Image i = pictures.get(pic++);
                        if (i == null) continue;
                        ImageView v = new ImageView(i);
                        v.setPreserveRatio(true);
                        v.setFitWidth(Math.min(i.getWidth(), DOCUMENT_WIDTH));
                        page.getChildren().add(v);
                        words = true;
                    }
                    case OfficeReader.Slide x -> {
                        Label l = new Label(tr("Слайд {0}", x.number()));
                        l.getStyleClass().add("page-slide");
                        l.setMaxWidth(Double.MAX_VALUE);
                        page.getChildren().add(l);
                    }
                }
            }
            if (d.cut()) page.getChildren().add(piece(tr("Дальше не показано: документ длинный."), "page-text"));
            if (!words) return new Shown(PreviewWindow.message(tr("В этом документе нет текста.")), "");
            HBox middle = new HBox(page);
            middle.setAlignment(Pos.TOP_CENTER);
            middle.getStyleClass().add("page-back");
            HBox.setHgrow(page, Priority.ALWAYS);
            ScrollPane s = new ScrollPane(middle);
            s.setFitToWidth(true);
            s.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            return new Shown(s, (info == null ? "" : info + "  ·  ") + tr("оформление упрощено"));
        };
    }

    /** A table inside a document. All cells are visible: there is no scrolling inside a page. */
    private static GridPane table(OfficeReader.Table t) {
        GridPane g = new GridPane();
        g.getStyleClass().add("page-table");
        for (int r = 0; r < t.rows().size(); r++) {
            for (int c = 0; c < t.rows().get(r).size(); c++) {
                Label l = new Label(t.rows().get(r).get(c));
                l.getStyleClass().add("page-cell");
                l.setWrapText(true);
                l.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
                l.setMinHeight(Region.USE_PREF_SIZE);
                GridPane.setHgrow(l, Priority.SOMETIMES);
                g.add(l, c, r);
            }
        }
        return g;
    }

    /** A workbook: a button for each sheet. The table of a sheet is built when the sheet is opened. */
    private static Ready sheets(List<OfficeReader.Sheet> sheets) {
        return () -> {
            if (sheets.isEmpty()) return new Shown(PreviewWindow.message(tr("В этой книге нет таблиц.")), "");
            BorderPane box = new BorderPane();
            FlowPane tabs = new FlowPane(6, 6);
            tabs.setPadding(new Insets(8));
            List<Button> buttons = new ArrayList<>();
            for (OfficeReader.Sheet s : sheets) {
                Button b = new Button(s.name());
                b.getStyleClass().add("file-name");
                b.setFocusTraversable(false);
                b.setOnAction(e -> {
                    buttons.forEach(x -> x.getStyleClass().remove("primary"));
                    b.getStyleClass().add("primary");
                    box.setCenter(grid(s));
                });
                buttons.add(b);
            }
            tabs.getChildren().setAll(buttons);
            if (sheets.size() > 1) box.setTop(tabs);
            buttons.get(0).fire();
            return new Shown(box, sheets.stream().anyMatch(OfficeReader.Sheet::cut) ? tr("показано начало таблицы") : tr("Листов: {0}", sheets.size()));
        };
    }

    /** One sheet as a table with numbers of rows, like in Excel. */
    private static TableView<List<String>> grid(OfficeReader.Sheet s) {
        TableView<List<String>> t = new TableView<>();
        TableColumn<List<String>, String> number = new TableColumn<>("");
        number.setCellFactory(c -> {
            TableCell<List<String>, String> cell = new TableCell<>() {
                @Override
                protected void updateItem(String v, boolean empty) {
                    super.updateItem(v, empty);
                    setText(empty ? "" : String.valueOf(getIndex() + 1));
                }
            };
            cell.getStyleClass().addAll("sheet-cell", "muted");
            return cell;
        });
        number.setPrefWidth(56);
        number.setSortable(false);
        t.getColumns().add(number);
        for (int c = 0; c < s.columns(); c++) {
            int n = c;
            TableColumn<List<String>, String> col = new TableColumn<>(letters(c));
            col.setCellValueFactory(r -> new ReadOnlyStringWrapper(r.getValue().get(n)));
            col.setCellFactory(x -> {
                TableCell<List<String>, String> cell = new TableCell<>() {
                    @Override
                    protected void updateItem(String v, boolean empty) {
                        super.updateItem(v, empty);
                        setText(empty ? null : v);
                    }
                };
                cell.getStyleClass().add("sheet-cell");
                return cell;
            });
            col.setSortable(false);
            int longest = s.rows().stream().limit(200).mapToInt(r -> r.get(n).length()).max().orElse(0);
            col.setPrefWidth(Math.max(60, Math.min(320, 24 + longest * 8)));
            t.getColumns().add(col);
        }
        t.getItems().setAll(s.rows());
        t.setPlaceholder(new Label(tr("Пустой лист")));
        return t;
    }

    /** 0 → A, 27 → AB. */
    static String letters(int c) {
        return c < 26 ? String.valueOf((char) ('A' + c)) : letters(c / 26 - 1) + (char) ('A' + c % 26);
    }

    // ------------------------------------------------------------------ music and video

    private Ready media(Path p) {
        MediaView view = new MediaView(ctx);
        MediaPlayer player;
        try {
            player = new MediaPlayer(p, view::frame);
        } catch (RuntimeException e) {
            return unknown(p, tr("Windows не может проиграть этот файл: для него нет кодека."));
        }
        ShellImage cover = player.hasVideo() ? null : ShellImage.of(p, 480, false);
        return () -> view.show(p, player, cover == null ? null : toFx(cover));
    }

    // ------------------------------------------------------------------ archives and folders

    private record Row(int depth, String name, boolean folder, long size) {}

    private static Ready archive(ArchiveList a) {
        // path → size; folders that are only a part of a path are added too
        TreeMap<String, Long> all = new TreeMap<>(PreviewLoader::foldersFirst);
        long total = 0;
        int files = 0;
        for (ArchiveList.Entry e : a.entries()) {
            String n = e.name();
            for (int i = n.indexOf('/'); i >= 0; i = n.indexOf('/', i + 1)) all.putIfAbsent(n.substring(0, i + 1), 0L);
            if (e.folder()) continue;
            all.put(n, e.size());
            total += e.size();
            files++;
        }
        List<Row> rows = new ArrayList<>();
        all.forEach((n, size) -> {
            boolean dir = n.endsWith("/");
            String bare = dir ? n.substring(0, n.length() - 1) : n;
            rows.add(new Row((int) bare.chars().filter(c -> c == '/').count(), bare.substring(bare.lastIndexOf('/') + 1), dir, size));
        });
        String info = tr("Файлов: {0}", files) + "  ·  " + tr("после распаковки {0}", Format.bytes(total)) + (a.cut() ? "  ·  " + tr("показано начало списка") : "");
        return () -> new Shown(rows.isEmpty() ? PreviewWindow.message(tr("Архив пуст.")) : rows(rows), info);
    }

    /** By folders, a folder before the files next to it. */
    private static int foldersFirst(String a, String b) {
        int i = 0;
        while (true) {
            int x = a.indexOf('/', i);
            int y = b.indexOf('/', i);
            if (x < 0 || y < 0) {
                if (x >= 0 || y >= 0) return x >= 0 && i < a.length() ? (i >= b.length() ? 1 : -1) : i >= a.length() ? -1 : 1;
                int c = a.substring(i).compareToIgnoreCase(b.substring(i));
                return c != 0 ? c : a.compareTo(b);
            }
            int c = a.substring(i, x).compareToIgnoreCase(b.substring(i, y));
            if (c == 0) c = a.substring(i, x).compareTo(b.substring(i, y));
            if (c != 0) return c;
            i = x + 1;
        }
    }

    private static Ready folder(Path p) throws IOException {
        TreeSet<Path> sorted = new TreeSet<>((a, b) -> {
            boolean x = Files.isDirectory(a);
            boolean y = Files.isDirectory(b);
            return x != y ? (x ? -1 : 1) : a.compareTo(b);
        });
        boolean cut = false;
        try (DirectoryStream<Path> d = Files.newDirectoryStream(p)) {
            for (Path x : d) {
                if (sorted.size() >= MAX_ROWS) {
                    cut = true;
                    break;
                }
                sorted.add(x);
            }
        }
        List<Row> rows = new ArrayList<>();
        for (Path x : sorted) {
            boolean dir = Files.isDirectory(x);
            long size = 0;
            try {
                size = dir ? 0 : Files.size(x);
            } catch (IOException e) {
                // gone meanwhile
            }
            rows.add(new Row(0, x.getFileName().toString(), dir, size));
        }
        String info = tr("Объектов: {0}", (cut ? "> " : "") + rows.size());
        return () -> new Shown(rows.isEmpty() ? PreviewWindow.message(tr("Папка пуста.")) : rows(rows), info);
    }

    /** A list of files in an archive or a folder, with an indent for each level. */
    private static Node rows(List<Row> rows) {
        ListView<Row> list = new ListView<>();
        list.getItems().setAll(rows);
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Row r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null) {
                    setGraphic(null);
                    return;
                }
                Label n = new Label("   ".repeat(r.depth()) + (r.folder() ? "▸ " + r.name() + "\\" : "  " + r.name()));
                n.getStyleClass().addAll(r.folder() ? "bright" : "secondary", "file-name");
                n.setMinWidth(0);
                Label size = new Label(r.folder() ? "" : Format.bytes(r.size()));
                size.getStyleClass().add("muted");
                size.setMinWidth(Region.USE_PREF_SIZE);
                Region gap = new Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                HBox line = new HBox(10, n, gap, size);
                line.setMinWidth(0);
                line.prefWidthProperty().bind(list.widthProperty().subtract(40));
                setGraphic(line);
            }
        });
        return list;
    }

    // ------------------------------------------------------------------ the rest

    private static Ready other(Path p) throws IOException {
        if (OLD_OFFICE.contains(FileKind.extension(p))) {
            return unknown(p, tr("Старые форматы Office (DOC, XLS, PPT) здесь не открываются. Просматриваются DOCX, XLSX и PPTX."));
        }
        long size = Files.size(p);
        if (size > 0 && size < 20L * 1024 * 1024 && !TextFile.looksBinary(p)) return text(p);
        return unknown(p, null);
    }

    /** The icon Windows shows for the file, and why there is nothing more. */
    private static Ready unknown(Path p, String why) {
        ShellImage s = ShellImage.of(p, 256, true);
        return () -> {
            VBox box = new VBox(18);
            box.setAlignment(Pos.CENTER);
            if (s != null) {
                ImageView v = new ImageView(toFx(s));
                v.setPreserveRatio(true);
                v.setFitHeight(Math.min(s.height(), 160));
                box.getChildren().add(v);
            }
            box.getChildren().add(PreviewWindow.message(why == null ? tr("Этот вид файлов не просматривается.") : why));
            return new Shown(box, "");
        };
    }
}
