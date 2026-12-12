import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Generates WinxTerminal.ttf: the WINX pixel font, all capitals, in the spirit of the
 * terminals in Alien: Isolation (drawn from scratch, no glyphs copied from any font).
 * <p>
 * Every glyph is a grid of 6 columns (5 for ink, 1 for spacing) by 13 rows: 2 rows for
 * accents, 9 rows of capitals, 2 rows below the baseline. One grid pixel is 128 font
 * units and the em is 13 pixels, so at 13 px (and 26, 39 …) every pixel lands exactly on
 * a screen pixel. Lower-case letters map to the capitals, as on the terminals.
 * <p>
 * Run: {@code java packaging/FontGen.java src/main/resources/com/winx/fonts/WinxTerminal.ttf}
 */
public class FontGen {

    static final int PX = 128;
    static final int ROWS = 13;           // 2 accent + 9 cap + 2 descender
    static final int BASELINE_ROW = 11;   // first row below the baseline
    static final int ADVANCE = 6 * PX;
    static final int EM = ROWS * PX;
    static final String FAMILY = "WINX Terminal";

    /**
     * Glyphs. A block starts with the character on its own line, then rows of '#'/'.'.
     * 9 rows = capitals only; 13 rows = full cell (accents and descenders). Rows may be
     * 6 wide to reach into the spacing column (box-drawing lines).
     */
    static final String GLYPHS = """
            A
            .###.
            #...#
            #...#
            #...#
            #####
            #...#
            #...#
            #...#
            #...#
            B
            ####.
            #...#
            #...#
            #...#
            ####.
            #...#
            #...#
            #...#
            ####.
            C
            .###.
            #...#
            #....
            #....
            #....
            #....
            #....
            #...#
            .###.
            D
            ####.
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            ####.
            E
            #####
            #....
            #....
            #....
            ####.
            #....
            #....
            #....
            #####
            F
            #####
            #....
            #....
            #....
            ####.
            #....
            #....
            #....
            #....
            G
            .###.
            #...#
            #....
            #....
            #.###
            #...#
            #...#
            #...#
            .###.
            H
            #...#
            #...#
            #...#
            #...#
            #####
            #...#
            #...#
            #...#
            #...#
            I
            .###.
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            .###.
            J
            ..###
            ...#.
            ...#.
            ...#.
            ...#.
            ...#.
            #..#.
            #..#.
            .##..
            K
            #...#
            #...#
            #..#.
            #.#..
            ##...
            #.#..
            #..#.
            #...#
            #...#
            L
            #....
            #....
            #....
            #....
            #....
            #....
            #....
            #....
            #####
            M
            #...#
            ##.##
            #.#.#
            #.#.#
            #...#
            #...#
            #...#
            #...#
            #...#
            N
            #...#
            ##..#
            ##..#
            #.#.#
            #.#.#
            #..##
            #..##
            #...#
            #...#
            O
            .###.
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            .###.
            P
            ####.
            #...#
            #...#
            #...#
            ####.
            #....
            #....
            #....
            #....
            Q
            .###.
            #...#
            #...#
            #...#
            #...#
            #...#
            #.#.#
            #..#.
            .##.#
            R
            ####.
            #...#
            #...#
            #...#
            ####.
            #.#..
            #..#.
            #...#
            #...#
            S
            .###.
            #...#
            #....
            #....
            .###.
            ....#
            ....#
            #...#
            .###.
            T
            #####
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            U
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            .###.
            V
            #...#
            #...#
            #...#
            #...#
            #...#
            .#.#.
            .#.#.
            .#.#.
            ..#..
            W
            #...#
            #...#
            #...#
            #...#
            #...#
            #.#.#
            #.#.#
            ##.##
            #...#
            X
            #...#
            #...#
            .#.#.
            .#.#.
            ..#..
            .#.#.
            .#.#.
            #...#
            #...#
            Y
            #...#
            #...#
            .#.#.
            .#.#.
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            Z
            #####
            ....#
            ...#.
            ...#.
            ..#..
            .#...
            .#...
            #....
            #####
            0
            .###.
            #...#
            #..##
            #.#.#
            #.#.#
            #.#.#
            ##..#
            #...#
            .###.
            1
            ..#..
            .##..
            #.#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            #####
            2
            .###.
            #...#
            ....#
            ....#
            ...#.
            ..#..
            .#...
            #....
            #####
            3
            .###.
            #...#
            ....#
            ....#
            ..##.
            ....#
            ....#
            #...#
            .###.
            4
            ...#.
            ..##.
            .#.#.
            #..#.
            #..#.
            #####
            ...#.
            ...#.
            ...#.
            5
            #####
            #....
            #....
            ####.
            ....#
            ....#
            ....#
            #...#
            .###.
            6
            .###.
            #....
            #....
            ####.
            #...#
            #...#
            #...#
            #...#
            .###.
            7
            #####
            ....#
            ....#
            ...#.
            ...#.
            ..#..
            ..#..
            ..#..
            ..#..
            8
            .###.
            #...#
            #...#
            #...#
            .###.
            #...#
            #...#
            #...#
            .###.
            9
            .###.
            #...#
            #...#
            #...#
            .####
            ....#
            ....#
            ....#
            .###.
            Б
            #####
            #....
            #....
            ####.
            #...#
            #...#
            #...#
            #...#
            ####.
            Г
            #####
            #....
            #....
            #....
            #....
            #....
            #....
            #....
            #....
            Д
            .....
            .....
            ..###
            ..#.#
            .#..#
            .#..#
            .#..#
            .#..#
            #...#
            #####
            #...#
            #...#
            .....
            Ё
            .....
            .#.#.
            #####
            #....
            #....
            #....
            ####.
            #....
            #....
            #....
            #####
            .....
            .....
            Ж
            #.#.#
            #.#.#
            #.#.#
            .###.
            ..#..
            .###.
            #.#.#
            #.#.#
            #.#.#
            З
            .###.
            #...#
            ....#
            ....#
            ..##.
            ....#
            ....#
            #...#
            .###.
            И
            #...#
            #...#
            #..##
            #..##
            #.#.#
            #.#.#
            ##..#
            ##..#
            #...#
            Й
            #...#
            .###.
            #...#
            #...#
            #..##
            #..##
            #.#.#
            #.#.#
            ##..#
            ##..#
            #...#
            .....
            .....
            Л
            ..###
            .#..#
            .#..#
            .#..#
            .#..#
            .#..#
            .#..#
            .#..#
            #...#
            П
            #####
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            #...#
            У
            #...#
            #...#
            #...#
            #...#
            .####
            ....#
            ....#
            #...#
            .###.
            Ф
            ..#..
            .###.
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            .###.
            ..#..
            ..#..
            Ц
            .....
            .....
            #..#.
            #..#.
            #..#.
            #..#.
            #..#.
            #..#.
            #..#.
            #..#.
            #####
            ....#
            .....
            Ч
            #...#
            #...#
            #...#
            #...#
            .####
            ....#
            ....#
            ....#
            ....#
            Ш
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #####
            Щ
            .....
            .....
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            #####
            ....#
            .....
            Ъ
            ##...
            .#...
            .#...
            .###.
            .#..#
            .#..#
            .#..#
            .#..#
            .###.
            Ы
            #...#
            #...#
            #...#
            ###.#
            #.#.#
            #.#.#
            #.#.#
            #.#.#
            ###.#
            Ь
            #....
            #....
            #....
            ####.
            #...#
            #...#
            #...#
            #...#
            ####.
            Э
            .###.
            #...#
            ....#
            ....#
            .####
            ....#
            ....#
            #...#
            .###.
            Ю
            #..#.
            #.#.#
            #.#.#
            #.#.#
            ###.#
            #.#.#
            #.#.#
            #.#.#
            #..#.
            Я
            .####
            #...#
            #...#
            #...#
            .####
            ..#.#
            .#..#
            #...#
            #...#
            .
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .##..
            .##..
            ,
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .##..
            ..#..
            .#...
            .....
            :
            .....
            .....
            .##..
            .##..
            .....
            .....
            .....
            .##..
            .##..
            ;
            .....
            .....
            .....
            .....
            .##..
            .##..
            .....
            .....
            .....
            .##..
            ..#..
            .#...
            .....
            !
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            .....
            .....
            ..#..
            ?
            .###.
            #...#
            ....#
            ...#.
            ..#..
            ..#..
            .....
            .....
            ..#..
            -
            .....
            .....
            .....
            .....
            .###.
            .....
            .....
            .....
            .....
            _
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            ######
            .....
            +
            .....
            .....
            ..#..
            ..#..
            #####
            ..#..
            ..#..
            .....
            .....
            =
            .....
            .....
            .....
            #####
            .....
            #####
            .....
            .....
            .....
            /
            ....#
            ....#
            ...#.
            ...#.
            ..#..
            .#...
            .#...
            #....
            #....
            \\
            #....
            #....
            .#...
            .#...
            ..#..
            ...#.
            ...#.
            ....#
            ....#
            (
            ...#.
            ..#..
            .#...
            .#...
            .#...
            .#...
            .#...
            ..#..
            ...#.
            )
            .#...
            ..#..
            ...#.
            ...#.
            ...#.
            ...#.
            ...#.
            ..#..
            .#...
            [
            .###.
            .#...
            .#...
            .#...
            .#...
            .#...
            .#...
            .#...
            .###.
            ]
            .###.
            ...#.
            ...#.
            ...#.
            ...#.
            ...#.
            ...#.
            ...#.
            .###.
            {
            ...##
            ..#..
            ..#..
            ..#..
            .#...
            ..#..
            ..#..
            ..#..
            ...##
            }
            ##...
            ..#..
            ..#..
            ..#..
            ...#.
            ..#..
            ..#..
            ..#..
            ##...
            '
            ..#..
            ..#..
            ..#..
            .....
            .....
            .....
            .....
            .....
            .....
            "
            .#.#.
            .#.#.
            .#.#.
            .....
            .....
            .....
            .....
            .....
            .....
            `
            .#...
            ..#..
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            <
            .....
            ....#
            ...#.
            ..#..
            .#...
            ..#..
            ...#.
            ....#
            .....
            >
            .....
            #....
            .#...
            ..#..
            ...#.
            ..#..
            .#...
            #....
            .....
            *
            .....
            .....
            ..#..
            #.#.#
            .###.
            #.#.#
            ..#..
            .....
            .....
            #
            .....
            .#.#.
            .#.#.
            #####
            .#.#.
            #####
            .#.#.
            .#.#.
            .....
            %
            ##..#
            ##..#
            ...#.
            ...#.
            ..#..
            .#...
            .#...
            #..##
            #..##
            &
            .##..
            #..#.
            #..#.
            .##..
            .#...
            #.#.#
            #..#.
            #..#.
            .##.#
            @
            .###.
            #...#
            #.###
            #.#.#
            #.#.#
            #.###
            #....
            #...#
            .###.
            $
            ..#..
            .####
            #.#..
            #.#..
            .###.
            ..#.#
            ..#.#
            ####.
            ..#..
            ^
            ..#..
            .#.#.
            #...#
            .....
            .....
            .....
            .....
            .....
            .....
            |
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ~
            .....
            .....
            .....
            .#..#
            #.##.
            .....
            .....
            .....
            .....
            «
            .....
            .....
            ..#.#
            .#.#.
            #.#..
            .#.#.
            ..#.#
            .....
            .....
            »
            .....
            .....
            #.#..
            .#.#.
            ..#.#
            .#.#.
            #.#..
            .....
            .....
            –
            .....
            .....
            .....
            .....
            ####.
            .....
            .....
            .....
            .....
            —
            .....
            .....
            .....
            .....
            ######
            .....
            .....
            .....
            .....
            …
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            .....
            #.#.#
            ·
            .....
            .....
            .....
            .....
            ..#..
            .....
            .....
            .....
            .....
            →
            .....
            .....
            ..#..
            ...#.
            #####
            ...#.
            ..#..
            .....
            .....
            ←
            .....
            .....
            ..#..
            .#...
            #####
            .#...
            ..#..
            .....
            .....
            ↑
            ..#..
            .###.
            #.#.#
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            .....
            ↓
            .....
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            #.#.#
            .###.
            ..#..
            ─
            .....
            .....
            .....
            .....
            ######
            .....
            .....
            .....
            .....
            │
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ..#..
            ■
            .....
            .....
            #####
            #####
            #####
            #####
            #####
            .....
            .....
            □
            .....
            .....
            #####
            #...#
            #...#
            #...#
            #####
            .....
            .....
            █
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ######
            ●
            .....
            .....
            .###.
            #####
            #####
            #####
            .###.
            .....
            .....
            •
            .....
            .....
            .....
            .###.
            .###.
            .###.
            .....
            .....
            .....
            №
            #..#.
            ##.#.
            ##.#.
            #.##.
            #.##.
            #..#.
            #..#.
            ....#
            ....#
            ✓
            .....
            ....#
            ....#
            ...#.
            #..#.
            .#.#.
            ..#..
            .....
            .....
            Ө
            .###.
            #...#
            #...#
            #...#
            #####
            #...#
            #...#
            #...#
            .###.
            Ң
            .....
            .....
            #...#
            #...#
            #...#
            #...#
            #####
            #...#
            #...#
            #...#
            #..##
            ....#
            ....#
            “
            ..#.#
            .#.#.
            .#.#.
            .....
            .....
            .....
            .....
            .....
            .....
            ”
            .#.#.
            .#.#.
            #.#..
            .....
            .....
            .....
            .....
            .....
            .....
            """;

    /** Letters that share a drawing with another one. */
    static final String SAME_AS = "АAВBЕEКKМMНHОOРPСCТTХXЁЁҮY";

    record Rect(int x0, int y0, int x1, int y1) {}

    record Glyph(String name, List<Rect> rects) {}

    public static void main(String[] args) throws IOException {
        Map<Character, boolean[][]> bitmaps = parse(GLYPHS);
        for (int i = 0; i + 1 < SAME_AS.length(); i += 2) {
            bitmaps.putIfAbsent(SAME_AS.charAt(i), bitmaps.get(SAME_AS.charAt(i + 1)));
        }
        // the code point → glyph map; lower case uses the capitals
        TreeMap<Integer, boolean[][]> byCode = new TreeMap<>();
        bitmaps.forEach((c, bm) -> byCode.put((int) c, bm));
        for (char c = 'a'; c <= 'z'; c++) byCode.put((int) c, bitmaps.get(Character.toUpperCase(c)));
        for (char c = 'а'; c <= 'я'; c++) byCode.put((int) c, bitmaps.get(Character.toUpperCase(c)));
        byCode.put((int) 'ё', bitmaps.get('Ё'));
        for (char c : "ңөү".toCharArray()) byCode.put((int) c, bitmaps.get(Character.toUpperCase(c)));
        byCode.put(0x00A0, new boolean[ROWS][6]); // no-break space
        byCode.put((int) ' ', new boolean[ROWS][6]);

        List<Glyph> glyphs = new ArrayList<>();
        glyphs.add(new Glyph(".notdef", notdef()));
        Map<Integer, Integer> cmap = new LinkedHashMap<>();
        Map<boolean[][], Integer> seen = new java.util.IdentityHashMap<>();
        for (var e : byCode.entrySet()) {
            Integer id = seen.get(e.getValue());
            if (id == null) {
                id = glyphs.size();
                glyphs.add(new Glyph("g" + id, rects(e.getValue())));
                seen.put(e.getValue(), id);
            }
            cmap.put(e.getKey(), id);
        }
        byte[] font = build(glyphs, cmap);
        Files.write(Path.of(args[0]), font);
        System.out.println("Wrote " + args[0] + ": " + glyphs.size() + " glyphs, " + cmap.size() + " characters, " + font.length + " bytes");
    }

    // ------------------------------------------------------------------ glyph parsing

    static Map<Character, boolean[][]> parse(String text) {
        Map<Character, boolean[][]> out = new LinkedHashMap<>();
        String[] lines = text.strip().split("\n");
        int i = 0;
        while (i < lines.length) {
            String head = lines[i].strip();
            if (head.length() != 1) throw new IllegalStateException("Bad glyph header at line " + (i + 1) + ": '" + head + "'");
            char c = head.charAt(0);
            List<String> rows = new ArrayList<>();
            i++;
            while (i < lines.length && lines[i].strip().length() >= 5 && lines[i].strip().matches("[#.]+")) {
                rows.add(lines[i].strip());
                i++;
            }
            if (rows.size() != 9 && rows.size() != ROWS) throw new IllegalStateException("Glyph '" + c + "' has " + rows.size() + " rows");
            boolean[][] bm = new boolean[ROWS][6];
            int offset = rows.size() == 9 ? 2 : 0;
            for (int r = 0; r < rows.size(); r++) {
                String row = rows.get(r);
                for (int col = 0; col < row.length() && col < 6; col++) bm[r + offset][col] = row.charAt(col) == '#';
            }
            if (out.put(c, bm) != null) throw new IllegalStateException("Duplicate glyph '" + c + "'");
        }
        return out;
    }

    /** Horizontal runs, merged downwards when the next row has the same run. */
    static List<Rect> rects(boolean[][] bm) {
        List<Rect> out = new ArrayList<>();
        boolean[][] used = new boolean[ROWS][6];
        for (int r = 0; r < ROWS; r++) {
            int c = 0;
            while (c < 6) {
                if (!bm[r][c] || used[r][c]) { c++; continue; }
                int c1 = c;
                while (c1 < 6 && bm[r][c1] && !used[r][c1]) c1++;
                int r1 = r + 1;
                outer:
                while (r1 < ROWS) {
                    for (int x = c; x < c1; x++) if (!bm[r1][x] || used[r1][x]) break outer;
                    if ((c > 0 && bm[r1][c - 1]) || (c1 < 6 && bm[r1][c1])) break; // run differs there
                    r1++;
                }
                for (int y = r; y < r1; y++) for (int x = c; x < c1; x++) used[y][x] = true;
                // row r spans y from (BASELINE_ROW - 1 - r) to (BASELINE_ROW - r) pixels
                out.add(new Rect(c * PX, (BASELINE_ROW - r1) * PX, c1 * PX, (BASELINE_ROW - r) * PX));
                c = c1;
            }
        }
        return out;
    }

    static List<Rect> notdef() {
        List<Rect> r = new ArrayList<>();
        int top = 9 * PX;
        r.add(new Rect(0, 0, 5 * PX, PX));
        r.add(new Rect(0, top - PX, 5 * PX, top));
        r.add(new Rect(0, PX, PX, top - PX));
        r.add(new Rect(4 * PX, PX, 5 * PX, top - PX));
        return r;
    }

    // ------------------------------------------------------------------ TrueType writer

    static byte[] build(List<Glyph> glyphs, Map<Integer, Integer> cmap) throws IOException {
        int ascent = (BASELINE_ROW) * PX;            // 11 px
        int descent = (ROWS - BASELINE_ROW) * PX;    // 2 px
        int n = glyphs.size();

        // glyf + loca
        ByteArrayOutputStream glyf = new ByteArrayOutputStream();
        int[] loca = new int[n + 1];
        int maxPoints = 0, maxContours = 0;
        for (int g = 0; g < n; g++) {
            loca[g] = glyf.size();
            List<Rect> rects = glyphs.get(g).rects();
            if (!rects.isEmpty()) {
                DataOutputStream d = new DataOutputStream(glyf);
                int xMin = rects.stream().mapToInt(Rect::x0).min().orElse(0);
                int yMin = rects.stream().mapToInt(Rect::y0).min().orElse(0);
                int xMax = rects.stream().mapToInt(Rect::x1).max().orElse(0);
                int yMax = rects.stream().mapToInt(Rect::y1).max().orElse(0);
                d.writeShort(rects.size());
                d.writeShort(xMin); d.writeShort(yMin); d.writeShort(xMax); d.writeShort(yMax);
                for (int i = 0; i < rects.size(); i++) d.writeShort(i * 4 + 3);
                d.writeShort(0); // no instructions
                for (int i = 0; i < rects.size() * 4; i++) d.writeByte(0x01); // on-curve, 16-bit deltas
                int px = 0, py = 0;
                List<int[]> pts = new ArrayList<>();
                for (Rect r : rects) { // clockwise: bottom-left, top-left, top-right, bottom-right
                    pts.add(new int[]{r.x0(), r.y0()});
                    pts.add(new int[]{r.x0(), r.y1()});
                    pts.add(new int[]{r.x1(), r.y1()});
                    pts.add(new int[]{r.x1(), r.y0()});
                }
                for (int[] p : pts) { d.writeShort(p[0] - px); px = p[0]; }
                for (int[] p : pts) { d.writeShort(p[1] - py); py = p[1]; }
                while (glyf.size() % 4 != 0) glyf.write(0);
                maxPoints = Math.max(maxPoints, rects.size() * 4);
                maxContours = Math.max(maxContours, rects.size());
            }
        }
        loca[n] = glyf.size();

        Map<String, byte[]> tables = new TreeMap<>();
        tables.put("glyf", glyf.toByteArray());
        tables.put("loca", bytes(d -> { for (int v : loca) d.writeInt(v); }));
        tables.put("head", bytes(d -> {
            d.writeInt(0x00010000); d.writeInt(0x00010000);
            d.writeInt(0);                 // checkSumAdjustment, patched below
            d.writeInt(0x5F0F3CF5);
            d.writeShort(0x000B);          // baseline at y=0, lsb at x=0, integer scaling
            d.writeShort(EM);
            d.writeLong(0); d.writeLong(0);
            d.writeShort(0); d.writeShort(-descent); d.writeShort(ADVANCE); d.writeShort(ascent);
            d.writeShort(0); d.writeShort(8); d.writeShort(2);
            d.writeShort(1);               // long loca
            d.writeShort(0);
        }));
        tables.put("hhea", bytes(d -> {
            d.writeInt(0x00010000);
            d.writeShort(ascent); d.writeShort(-descent); d.writeShort(0);
            d.writeShort(ADVANCE); d.writeShort(0); d.writeShort(0); d.writeShort(ADVANCE);
            d.writeShort(1); d.writeShort(0); d.writeShort(0);
            for (int i = 0; i < 5; i++) d.writeShort(0);
            d.writeShort(n);
        }));
        int fMaxPoints = maxPoints, fMaxContours = maxContours;
        tables.put("maxp", bytes(d -> {
            d.writeInt(0x00010000); d.writeShort(n);
            d.writeShort(fMaxPoints); d.writeShort(fMaxContours);
            d.writeShort(0); d.writeShort(0); d.writeShort(2);
            for (int i = 0; i < 9; i++) d.writeShort(0);
        }));
        tables.put("hmtx", bytes(d -> {
            for (Glyph g : glyphs) {
                d.writeShort(ADVANCE);
                d.writeShort(g.rects().stream().mapToInt(Rect::x0).min().orElse(0));
            }
        }));
        tables.put("cmap", cmap4(cmap));
        tables.put("post", bytes(d -> {
            d.writeInt(0x00030000); d.writeInt(0);
            d.writeShort(-PX); d.writeShort(PX);
            d.writeInt(1); d.writeInt(0); d.writeInt(0); d.writeInt(0); d.writeInt(0);
        }));
        tables.put("name", name());
        int first = cmap.keySet().stream().min(Integer::compare).orElse(32);
        int last = cmap.keySet().stream().max(Integer::compare).orElse(0x7E);
        tables.put("OS/2", bytes(d -> {
            d.writeShort(4);
            d.writeShort(ADVANCE);
            d.writeShort(400); d.writeShort(5);
            d.writeShort(0);                                   // installable
            d.writeShort(5 * PX); d.writeShort(6 * PX); d.writeShort(0); d.writeShort(PX);   // subscript
            d.writeShort(5 * PX); d.writeShort(6 * PX); d.writeShort(0); d.writeShort(4 * PX); // superscript
            d.writeShort(PX); d.writeShort(4 * PX);           // strikeout
            d.writeShort(0);
            d.write(new byte[]{2, 0, 5, 9, 0, 0, 0, 0, 0, 0}); // panose: text, monospaced
            d.writeInt((1) | (1 << 1) | (1 << 9) | (1 << 31)); // Basic Latin, Latin-1, Cyrillic, punctuation
            d.writeInt(1 << (45 - 32));                        // box drawing (bit 45)
            d.writeInt(0); d.writeInt(0);
            d.write("WINX".getBytes(StandardCharsets.US_ASCII));
            d.writeShort(0x0040);                              // regular
            d.writeShort(Math.min(first, 0xFFFF)); d.writeShort(Math.min(last, 0xFFFF));
            d.writeShort(ascent); d.writeShort(-descent); d.writeShort(0);
            d.writeShort(ascent); d.writeShort(descent);
            d.writeInt((1) | (1 << 2));                        // code pages 1252, 1251
            d.writeInt(0);
            d.writeShort(9 * PX); d.writeShort(9 * PX);       // x-height = cap height (all caps)
            d.writeShort(0); d.writeShort(32); d.writeShort(0);
        }));

        // assemble
        int num = tables.size();
        int pow = Integer.highestOneBit(num);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(out);
        d.writeInt(0x00010000);
        d.writeShort(num); d.writeShort(pow * 16); d.writeShort(Integer.numberOfTrailingZeros(pow)); d.writeShort(num * 16 - pow * 16);
        int offset = 12 + 16 * num;
        int headOffset = 0;
        List<byte[]> bodies = new ArrayList<>();
        for (var e : tables.entrySet()) {
            byte[] body = e.getValue();
            d.write(e.getKey().getBytes(StandardCharsets.US_ASCII));
            d.writeInt((int) checksum(body));
            d.writeInt(offset);
            d.writeInt(body.length);
            if (e.getKey().equals("head")) headOffset = offset;
            bodies.add(body);
            offset += (body.length + 3) & ~3;
        }
        for (byte[] body : bodies) {
            d.write(body);
            for (int p = body.length; p % 4 != 0; p++) d.write(0);
        }
        byte[] font = out.toByteArray();
        long adjust = (0xB1B0AFBAL - checksum(font)) & 0xFFFFFFFFL;
        font[headOffset + 8] = (byte) (adjust >>> 24);
        font[headOffset + 9] = (byte) (adjust >>> 16);
        font[headOffset + 10] = (byte) (adjust >>> 8);
        font[headOffset + 11] = (byte) adjust;
        return font;
    }

    static byte[] cmap4(Map<Integer, Integer> cmap) throws IOException {
        List<Integer> codes = new ArrayList<>(new TreeMap<>(cmap).keySet());
        // segments of consecutive codes with consecutive glyph ids
        List<int[]> segs = new ArrayList<>(); // start, end, delta
        for (int i = 0; i < codes.size(); ) {
            int start = codes.get(i);
            int delta = cmap.get(start) - start;
            int j = i;
            while (j + 1 < codes.size() && codes.get(j + 1) == codes.get(j) + 1 && cmap.get(codes.get(j + 1)) - codes.get(j + 1) == delta) j++;
            segs.add(new int[]{start, codes.get(j), delta});
            i = j + 1;
        }
        segs.add(new int[]{0xFFFF, 0xFFFF, 1});
        int segCount = segs.size();
        int pow = Integer.highestOneBit(segCount);
        byte[] sub = bytes(d -> {
            d.writeShort(4);
            d.writeShort(16 + segCount * 8);
            d.writeShort(0);
            d.writeShort(segCount * 2);
            d.writeShort(pow * 2);
            d.writeShort(Integer.numberOfTrailingZeros(pow));
            d.writeShort(segCount * 2 - pow * 2);
            for (int[] s : segs) d.writeShort(s[1]);
            d.writeShort(0);
            for (int[] s : segs) d.writeShort(s[0]);
            for (int[] s : segs) d.writeShort(s[2] & 0xFFFF);
            for (int[] s : segs) d.writeShort(0);
        });
        return bytes(d -> {
            d.writeShort(0); d.writeShort(1);
            d.writeShort(3); d.writeShort(1); d.writeInt(12);
            d.write(sub);
        });
    }

    static byte[] name() throws IOException {
        String[][] records = {
                {"0", "Drawn for the WINX project"},
                {"1", FAMILY},
                {"2", "Regular"},
                {"3", FAMILY + " Regular 1.0"},
                {"4", FAMILY},
                {"5", "Version 1.0"},
                {"6", "WINXTerminal-Regular"},
        };
        ByteArrayOutputStream strings = new ByteArrayOutputStream();
        return bytes(d -> {
            d.writeShort(0); d.writeShort(records.length); d.writeShort(6 + 12 * records.length);
            for (String[] r : records) {
                byte[] s = r[1].getBytes(StandardCharsets.UTF_16BE);
                d.writeShort(3); d.writeShort(1); d.writeShort(0x0409); d.writeShort(Integer.parseInt(r[0]));
                d.writeShort(s.length); d.writeShort(strings.size());
                strings.write(s);
            }
            d.write(strings.toByteArray());
        });
    }

    interface Writer { void write(DataOutputStream d) throws IOException; }

    static byte[] bytes(Writer w) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        w.write(new DataOutputStream(b));
        return b.toByteArray();
    }

    static long checksum(byte[] data) {
        long sum = 0;
        for (int i = 0; i < data.length; i += 4) {
            long v = 0;
            for (int k = 0; k < 4; k++) v = (v << 8) | (i + k < data.length ? data[i + k] & 0xFF : 0);
            sum = (sum + v) & 0xFFFFFFFFL;
        }
        return sum;
    }
}
