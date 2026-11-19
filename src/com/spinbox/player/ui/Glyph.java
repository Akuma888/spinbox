package com.spinbox.player.ui;

import android.graphics.Bitmap;

/** A tiny 1-bit sprite (white pixels on transparent), tinted when drawn. */
public final class Glyph {
    public final Bitmap bmp;
    public final int w, h;

    private Glyph(int w, int h) {
        this.w = w;
        this.h = h;
        bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    }

    /** From rows of '#' (on) and anything else (off). */
    public static Glyph rows(String... rows) {
        int w = 0;
        for (String r : rows) w = Math.max(w, r.length());
        Glyph g = new Glyph(w, rows.length);
        for (int y = 0; y < rows.length; y++)
            for (int x = 0; x < rows[y].length(); x++)
                if (rows[y].charAt(x) == '#') g.bmp.setPixel(x, y, 0xFFFFFFFF);
        return g;
    }

    /** From row bit masks; bit (w-1) is the leftmost column. */
    public static Glyph mask(int w, int[] rows) {
        Glyph g = new Glyph(w, rows.length);
        for (int y = 0; y < rows.length; y++)
            for (int x = 0; x < w; x++)
                if ((rows[y] & (1 << (w - 1 - x))) != 0) g.bmp.setPixel(x, y, 0xFFFFFFFF);
        return g;
    }

    // ---- shared icons ----
    public static final Glyph ARROW = rows("#...", "##..", ".##.", "..##", ".##.", "##..", "#...");
    public static final Glyph PLAY = rows("#....", "##...", "###..", "####.", "###..", "##...", "#....");
    public static final Glyph PAUSE = rows("##.##", "##.##", "##.##", "##.##", "##.##", "##.##", "##.##");
    public static final Glyph NEXT = rows(
            "#...#...#",
            "##..##..#",
            "###.###.#",
            "#########",
            "###.###.#",
            "##..##..#",
            "#...#...#");
    public static final Glyph PREV = rows(
            "#...#...#",
            "#..##..##",
            "#.###.###",
            "#########",
            "#.###.###",
            "#..##..##",
            "#...#...#");
    public static final Glyph PLAYPAUSE = rows(
            "#.....##.##",
            "##....##.##",
            "###...##.##",
            "####..##.##",
            "###...##.##",
            "##....##.##",
            "#.....##.##");
    public static final Glyph STAR = rows(
            "...#...",
            "..###..",
            "#######",
            ".#####.",
            "..###..",
            ".##.##.",
            "##...##");
    public static final Glyph SPEAKER = rows(
            "...#...",
            "..##.#.",
            "####..#",
            "####..#",
            "####..#",
            "..##.#.",
            "...#...");
    public static final Glyph HEART = rows(
            ".##.##.",
            "#######",
            "#######",
            ".#####.",
            "..###..",
            "...#...");
}
