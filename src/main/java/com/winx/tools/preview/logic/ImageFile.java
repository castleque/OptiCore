package com.winx.tools.preview.logic;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Size of a picture and how the phone was held, without reading the whole file. */
public final class ImageFile {

    /** @param turn degrees clockwise the picture has to be turned */
    public record Facts(int width, int height, int turn) {}

    private ImageFile() {}

    /** null when Java does not know the format. */
    public static Facts facts(Path p) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(p.toFile())) {
            var readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) return null;
            ImageReader r = readers.next();
            try {
                r.setInput(in, true, true);
                return new Facts(r.getWidth(0), r.getHeight(0), turn(p));
            } finally {
                r.dispose();
            }
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A phone saves the photo as the sensor saw it and writes the turn into EXIF. Returns that turn in degrees. */
    private static int turn(Path p) throws IOException {
        byte[] b;
        try (InputStream in = Files.newInputStream(p)) {
            b = in.readNBytes(128 * 1024);
        }
        return switch (orientation(b)) {
            case 3 -> 180;
            case 6 -> 90;
            case 8 -> 270;
            default -> 0;
        };
    }

    /** The EXIF mark of a JPEG: 1 = upright, 3, 6, 8 = turned. */
    static int orientation(byte[] b) {
        if (b.length < 4 || (b[0] & 255) != 0xFF || (b[1] & 255) != 0xD8) return 1;
        int i = 2;
        while (i + 4 < b.length && (b[i] & 255) == 0xFF) {
            int marker = b[i + 1] & 255;
            int size = (b[i + 2] & 255) << 8 | b[i + 3] & 255;
            if (marker == 0xDA) break; // the picture begins
            if (marker == 0xE1 && i + 18 < b.length && b[i + 4] == 'E' && b[i + 5] == 'x') {
                int t = i + 10;
                boolean little = b[t] == 'I';
                int dir = t + num(b, t + 4, 4, little);
                int n = num(b, dir, 2, little);
                for (int k = 0; k < n; k++) {
                    int e = dir + 2 + 12 * k;
                    if (num(b, e, 2, little) == 0x0112) return num(b, e + 8, 2, little);
                }
                return 1;
            }
            i += 2 + size;
        }
        return 1;
    }

    private static int num(byte[] b, int at, int bytes, boolean little) {
        if (at < 0 || at + bytes > b.length) return 0;
        int v = 0;
        for (int i = 0; i < bytes; i++) v = v << 8 | b[little ? at + bytes - 1 - i : at + i] & 255;
        return v;
    }
}
