import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates packaging/winx.ico: the WINX pixel asterisk, white on black, in 16, 24, 32,
 * 48 and 256 px. Run once with {@code java packaging/IconGen.java packaging/winx.ico}.
 * The grid is the same as in com.winx.ui.Logo (kept separate so this needs no JavaFX).
 */
public class IconGen {

    private static final String[] ASTERISK = {
            "....X....",
            ".X..X..X.",
            "..X.X.X..",
            "...XXX...",
            "XXXXXXXXX",
            "...XXX...",
            "..X.X.X..",
            ".X..X..X.",
            "....X....",
    };
    private static final int BG = 0xFF0A0A0A;
    private static final int FG = 0xFFFFFFFF;
    private static final int[] SIZES = {16, 24, 32, 48, 256};

    public static void main(String[] args) throws IOException {
        List<byte[]> images = new ArrayList<>();
        for (int s : SIZES) {
            BufferedImage img = render(s);
            images.add(s == 256 ? png(img) : dib(img));
        }
        Files.write(Path.of(args[0]), ico(images));
        ImageIO.write(render(256), "png", Path.of(args[0]).resolveSibling("winx-256.png").toFile());
    }

    /** Pixel grid scaled to {@code size}, on a black square with slightly rounded corners. */
    static BufferedImage render(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int grid = ASTERISK.length;
        int pad = Math.max(1, Math.round(size * 0.12f));
        int cell = Math.max(1, (size - 2 * pad) / grid);
        int offset = (size - cell * grid) / 2;
        double radius = size * 0.14;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (outsideRoundedSquare(x, y, size, radius)) continue;
                int gx = (x - offset) / cell, gy = (y - offset) / cell;
                boolean on = x >= offset && y >= offset && gx < grid && gy < grid && ASTERISK[gy].charAt(gx) == 'X';
                img.setRGB(x, y, on ? FG : BG);
            }
        }
        return img;
    }

    private static boolean outsideRoundedSquare(int x, int y, int size, double r) {
        double cx = Math.min(Math.max(x + 0.5, r), size - r);
        double cy = Math.min(Math.max(y + 0.5, r), size - r);
        double dx = x + 0.5 - cx, dy = y + 0.5 - cy;
        return dx * dx + dy * dy > r * r;
    }

    private static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** Classic ICO bitmap entry: BITMAPINFOHEADER + 32-bit BGRA rows bottom-up + AND mask. */
    private static byte[] dib(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int maskRow = ((w + 31) / 32) * 4;
        ByteBuffer b = ByteBuffer.allocate(40 + w * h * 4 + maskRow * h).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(w).putInt(h * 2).putShort((short) 1).putShort((short) 32)
                .putInt(0).putInt(w * h * 4).putInt(0).putInt(0).putInt(0).putInt(0);
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                b.put((byte) argb).put((byte) (argb >> 8)).put((byte) (argb >> 16)).put((byte) (argb >>> 24));
            }
        }
        for (int y = h - 1; y >= 0; y--) {
            byte[] row = new byte[maskRow];
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) == 0) row[x / 8] |= (byte) (0x80 >> (x % 8));
            }
            b.put(row);
        }
        return b.array();
    }

    private static byte[] ico(List<byte[]> images) {
        int header = 6 + 16 * images.size();
        int total = header + images.stream().mapToInt(a -> a.length).sum();
        ByteBuffer b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0).putShort((short) 1).putShort((short) images.size());
        int offset = header;
        for (int i = 0; i < images.size(); i++) {
            int s = SIZES[i];
            b.put((byte) (s >= 256 ? 0 : s)).put((byte) (s >= 256 ? 0 : s)).put((byte) 0).put((byte) 0)
                    .putShort((short) 1).putShort((short) 32).putInt(images.get(i).length).putInt(offset);
            offset += images.get(i).length;
        }
        images.forEach(b::put);
        return b.array();
    }
}
