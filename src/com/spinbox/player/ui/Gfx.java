package com.spinbox.player.ui;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Drawing helpers for the low-res LCD. Coordinates are LCD pixels relative to the current translation. */
public final class Gfx {
    public Canvas c;
    public Theme t;
    public int w, h;
    private final Paint p = new Paint();

    public Gfx() {
        p.setAntiAlias(false);
        p.setFilterBitmap(false);
        p.setDither(false);
    }

    public void fill(int x, int y, int ww, int hh, int color) {
        p.setColorFilter(null);
        p.setColor(color);
        c.drawRect(x, y, x + ww, y + hh, p);
    }

    public void rect(int x, int y, int ww, int hh, int color) {
        fill(x, y, ww, 1, color);
        fill(x, y + hh - 1, ww, 1, color);
        fill(x, y, 1, hh, color);
        fill(x + ww - 1, y, 1, hh, color);
    }

    public int textW(String s) { return PixelFont.width(s); }

    public void text(String s, int x, int y, int color) {
        p.setColor(0xFFFFFFFF);
        PixelFont.draw(c, s, x, y, color, 1, p);
    }

    public void textBig(String s, int x, int y, int color, int scale) {
        p.setColor(0xFFFFFFFF);
        PixelFont.draw(c, s, x, y, color, scale, p);
    }

    public void textCenter(String s, int y, int color) {
        text(s, (w - textW(s)) / 2, y, color);
    }

    /** Text clipped to maxW, shifted left by scroll pixels (for marquees). */
    public void textClip(String s, int x, int y, int maxW, int color, int scroll) {
        if (maxW <= 0) return;
        c.save();
        c.clipRect(x, y, x + maxW, y + PixelFont.H);
        text(s, x - scroll, y, color);
        c.restore();
    }

    public void icon(Glyph g, int x, int y, int color) {
        p.setColor(0xFFFFFFFF);
        p.setColorFilter(PixelFont.filter(color));
        c.drawBitmap(g.bmp, x, y, p);
        p.setColorFilter(null);
    }

    /** Scroll offset for a marquee: wait, slide to the end, pause, jump back. */
    public static int marquee(int textW, int maxW, long sinceMs) {
        int travel = textW - maxW;
        if (travel <= 0) return 0;
        long t = sinceMs - 800;
        if (t < 0) return 0;
        long slide = travel * 45L;
        long cycle = slide + 1200 + 800;
        long tt = t % cycle;
        if (tt < slide) return (int) (tt / 45);
        if (tt < slide + 1200) return travel;
        return 0;
    }
}
