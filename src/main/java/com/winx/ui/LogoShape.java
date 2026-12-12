package com.winx.ui;

/** Squares of the logo. Plain Java: the Android app draws the same ones. */
public final class LogoShape {

    private LogoShape() {}

    /** Traced from the reference: X = square. Centre of the asterisk is row 18, column 19. */
    public static final String[] ASTERISK = {
            ".................XXXX..................",
            ".................XXXXX....XX...........",
            ".................XXXXX....XXXX.........",
            ".................XXXXX...XXXXXX........",
            ".................XXXXX...XXXXXX........",
            ".................XXXXX..XXXXXX.........",
            ".................XXXXX..XXXXXX.........",
            "....X............XXXXX.XXXXXX..........",
            "...XXXX..........XXXXXXXXXXXX..........",
            "...XXXXXX........XXXXXXXXXXX...........",
            "..XXXXXXXX.......XXXXXXXXXX............",
            "..XXXXXXXXXX.....XXXXXXXXXX............",
            "...XXXXXXXXXXX...XXXXXXXXX.............",
            ".....XXXXXXXXXXX.XXXXXXXXX.............",
            ".......XXXXXXXXXXXXXXXXXX..............",
            ".........XXXXXXXXXXXXXXX...............",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
            "...............XXXXXXXXXXXXXX..........",
            "..............XXXXXXXXXXXXXXXXX........",
            "..............XXXXXXXXXXXXXXXXXXX......",
            ".............XXXXXXXXX..XXXXXXXXXXX....",
            ".............XXXXXXXXX....XXXXXXXXXX...",
            "............XXXXXXXXXX.....XXXXXXXXXX..",
            "............XXXXXXXXXX.......XXXXXXXX..",
            "...........XXXXXXXXXXX.........XXXXX...",
            "..........XXXXXX.XXXXX...........XXX...",
            "..........XXXXXX.XXXXX............X....",
            ".........XXXXXX..XXXXX.................",
            ".........XXXXXX..XXXXX.................",
            "........XXXXXX...XXXXX.................",
            "........XXXXXX...XXXXX.................",
            "..........XXX....XXXXX.................",
            ".................XXXXX.................",
            ".................XXXXX.................",
    };

    public static final int CENTER_ROW = 18;
    public static final int CENTER_COL = 19;
    /** Stars run here, under the horizontal bar. */
    public static final int STAR_ROW = 21;

    /** Letters on a unit grid, 7 rows high, '#' = filled. */
    private static final String[] O = {"######", "##..##", "##..##", "##..##", "##..##", "##..##", "######"};
    public static final String[][] LETTERS = {
            O,
            {"######", "##..##", "##..##", "######", "##....", "##....", "##...."},             // P
            {"######", "..##..", "..##..", "..##..", "..##..", "..##..", "..##.."},             // T
            {"##", "##", "##", "##", "##", "##", "##"},                                       // I
            {"######", "##....", "##....", "##....", "##....", "##....", "######"},             // C
            O,
            {"######", "##..##", "##..##", "#####.", "##.##.", "##..##", "##..##"},             // R
            {"######", "##....", "##....", "#####.", "##....", "##....", "######"},             // E
    };
}
