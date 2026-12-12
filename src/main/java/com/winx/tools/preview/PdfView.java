package com.winx.tools.preview;

import com.winx.core.AppLog;
import com.winx.tools.preview.PreviewWindow.Shown;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.winx.core.L.tr;

/** Pages of a PDF one under another; a page is drawn when it comes into sight. */
final class PdfView {

    private static final double WIDTH = 820;
    private static final int KEEP = 10;

    private final PDDocument doc;
    private final PDFRenderer renderer;
    private final ExecutorService painter = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "preview-pdf");
        t.setDaemon(true);
        return t;
    });
    /** Drawn pages, the least used is dropped first. */
    private final Map<Integer, Image> drawn = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Image> e) {
            return size() > KEEP;
        }
    };
    private volatile boolean closed;

    private PdfView(PDDocument doc) {
        this.doc = doc;
        this.renderer = new PDFRenderer(doc);
        this.renderer.setSubsamplingAllowed(true);
    }

    static PreviewLoader.Ready load(Path p) throws IOException {
        PdfView v = new PdfView(Loader.loadPDF(p.toFile(), IOUtils.createMemoryOnlyStreamCache()));
        v.drawn.put(0, v.paint(0));
        return v::show;
    }

    private double height(int page) {
        PDRectangle r = doc.getPage(page).getCropBox();
        boolean side = doc.getPage(page).getRotation() % 180 != 0;
        return side ? WIDTH * r.getWidth() / r.getHeight() : WIDTH * r.getHeight() / r.getWidth();
    }

    private Image paint(int page) throws IOException {
        PDRectangle r = doc.getPage(page).getCropBox();
        float width = doc.getPage(page).getRotation() % 180 != 0 ? r.getHeight() : r.getWidth();
        // sharp on screens with Windows scaling too
        BufferedImage b = renderer.renderImage(page, (float) (WIDTH * 1.5 / width), ImageType.RGB);
        int w = b.getWidth();
        int h = b.getHeight();
        WritableImage out = new WritableImage(w, h);
        out.getPixelWriter().setPixels(0, 0, w, h, PixelFormat.getIntArgbInstance(), b.getRGB(0, 0, w, h, null, 0, w), 0, w);
        return out;
    }

    private Shown show() {
        int pages = doc.getNumberOfPages();
        double[] heights = new double[pages];
        for (int i = 0; i < pages; i++) heights[i] = height(i);
        ListView<Integer> list = new ListView<>();
        list.getStyleClass().add("pdf");
        for (int i = 0; i < pages; i++) list.getItems().add(i);
        list.setCellFactory(v -> new ListCell<>() {
            private final ImageView picture = new ImageView();
            private final StackPane paper = new StackPane(picture);

            {
                picture.setPreserveRatio(true);
                picture.setSmooth(true);
                paper.getStyleClass().add("paper");
                setAlignment(Pos.CENTER);
            }

            @Override
            protected void updateItem(Integer page, boolean empty) {
                super.updateItem(page, empty);
                if (empty || page == null) {
                    setGraphic(null);
                    return;
                }
                double w = Math.min(WIDTH, Math.max(200, list.getWidth() - 60));
                double h = heights[page] * w / WIDTH;
                picture.setFitWidth(w);
                paper.setMinSize(w, h);
                paper.setMaxSize(w, h);
                setGraphic(paper);
                Image ready = drawn.get(page);
                picture.setImage(ready);
                if (ready != null) return;
                painter.execute(() -> {
                    if (closed || !Integer.valueOf(page).equals(getItem())) return; // scrolled past
                    try {
                        Image i = paint(page);
                        Platform.runLater(() -> {
                            drawn.put(page, i);
                            if (Integer.valueOf(page).equals(getItem())) picture.setImage(i);
                        });
                    } catch (IOException | RuntimeException | Error e) {
                        if (!closed) AppLog.warn("PDF page " + (page + 1) + ": " + e);
                    }
                });
            }
        });
        double first = Math.min(heights[0], 1200);
        return new Shown(list, tr("Страниц: {0}", pages), new javafx.geometry.Dimension2D(WIDTH + 70, Math.max(600, first)), this::close);
    }

    private void close() {
        closed = true;
        painter.execute(() -> {
            try {
                doc.close();
            } catch (IOException e) {
                // only read
            }
        });
        painter.shutdown();
    }
}
