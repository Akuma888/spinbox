package com.spinbox.player.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.io.InputStream;

/**
 * Full-resolution drawing for the REFRESH screen style, a port of the Rockbox theme
 * "iPod reFresh Four" by Ciprian Dragu (CC BY-SA 3.0; artwork in assets/refresh_*).
 * Coordinates are in theme units: the screen is 320 units wide (like the theme's 320x240
 * iPod screen) and as tall as it needs to be; u = pixels per unit.
 */
public final class Hi {
    public Canvas c;
    /** Size of the current drawing area in units. */
    public float w, h;
    /** Pixels per unit. */
    public float u;
    /** Set by list drawing when the highlighted row is scrolling (needs frames). */
    public boolean overflow;

    public static final int WHITE = 0xFFFFFFFF, DIM = 0xB3FFFFFF, FAINT = 0x66FFFFFF, BAR = 0xFF2592AA;
    public static final float STATUS = 30, ROW = 28;

    /**
     * TAPE style (port of "retroTape" v3.0 by Humberto Santana, CC BY-SA 3.0; artwork in assets/tape_*):
     * dark ink on the J-card's ruled paper, a blue gradient selection bar, rows on the paper's lines.
     */
    public boolean tape;
    /** Text colours for the current style. */
    public int ink = WHITE, dim = DIM, faint = FAINT;
    public static final float TAPE_ROW = 18.2f;

    public void setStyle(boolean tapeStyle) {
        tape = tapeStyle;
        ink = tape ? 0xFF393939 : WHITE;
        dim = tape ? 0xFF7A7A7A : DIM;
        faint = tape ? 0x55393939 : FAINT;
    }

    // ---- retroTape artwork ----
    static Bitmap tDeck, tJcard, tPb, tPb2, tWheel, tBatt, tCharge, tVol, tRepeat, tShuffle, tPlay, tPause, tFfw, tRew, tMec, tHdd;

    static void loadTape(Context ctx) {
        if (tDeck != null) return;
        tDeck = asset(ctx, "tape_", "deck");
        tJcard = asset(ctx, "tape_", "jcard");
        tPb = asset(ctx, "tape_", "pb");
        tPb2 = asset(ctx, "tape_", "pb2");
        tWheel = asset(ctx, "tape_", "wheel");
        tBatt = asset(ctx, "tape_", "batt");
        tCharge = asset(ctx, "tape_", "charge");
        tVol = asset(ctx, "tape_", "vol");
        tRepeat = asset(ctx, "tape_", "repeat");
        tShuffle = asset(ctx, "tape_", "shuffle");
        tPlay = asset(ctx, "tape_", "play");
        tPause = asset(ctx, "tape_", "pause");
        tFfw = asset(ctx, "tape_", "ffw");
        tRew = asset(ctx, "tape_", "rew");
        tMec = asset(ctx, "tape_", "mec_in");
        tHdd = asset(ctx, "tape_", "hdd");
    }

    private static Bitmap asset(Context ctx, String prefix, String name) {
        try (InputStream in = ctx.getAssets().open(prefix + name + ".png")) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            return null;
        }
    }

    /** Text with its top at y, in the condensed face used for the tape's small labels. */
    public void small(String s, float x, float y, float size, int color, boolean right, float maxW) {
        text.setTypeface(condensed);
        text.setTextSize(px(size));
        float tw = text.measureText(s) / u;
        float xx = right ? x + maxW - Math.min(tw, maxW) : x;
        c.save();
        c.clipRect(px(x), px(y - size), px(x + maxW), px(y + size * 1.4f));
        text.setColor(color);
        c.drawText(s, px(xx), px(y + size * 0.82f), text);
        c.restore();
    }

    private final Typeface condensed = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rf = new RectF();
    private final Rect src = new Rect();
    private final Path path = new Path();
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);

    // ---- theme artwork (loaded once) ----
    static Bitmap backdrop, battery, volume, repeat, shuffle, status, lossless, pb, pbBack, icons;

    static void load(Context ctx) {
        if (backdrop != null) return;
        backdrop = asset(ctx, "backdrop-sbs");
        battery = asset(ctx, "battery");
        volume = asset(ctx, "volume");
        repeat = asset(ctx, "repeat");
        shuffle = asset(ctx, "shuffle");
        status = asset(ctx, "status");
        lossless = asset(ctx, "lossless");
        pb = asset(ctx, "pb");
        pbBack = asset(ctx, "pb_back");
        icons = asset(ctx, "icons");
    }

    private static Bitmap asset(Context ctx, String name) {
        return asset(ctx, "refresh_", name);
    }

    // ---- basics (all in units) ----

    private float px(float units) { return units * u; }

    public void rect(float x, float y, float ww, float hh, int color) {
        fill.setColor(color);
        c.drawRect(px(x), px(y), px(x + ww), px(y + hh), fill);
    }

    public void round(float x, float y, float ww, float hh, float r, int color) {
        fill.setColor(color);
        rf.set(px(x), px(y), px(x + ww), px(y + hh));
        c.drawRoundRect(rf, px(r), px(r), fill);
    }

    public void circle(float cx, float cy, float r, int color) {
        fill.setColor(color);
        c.drawCircle(px(cx), px(cy), px(r), fill);
    }

    private void font(float size, boolean b) {
        text.setTypeface(b ? bold : medium);
        text.setTextSize(px(size));
    }

    public float textW(String s, float size, boolean b) {
        font(size, b);
        return text.measureText(s) / u;
    }

    /** Text with its top at y. */
    public void text(String s, float x, float y, float size, int color, boolean b) {
        font(size, b);
        text.setColor(color);
        c.drawText(s, px(x), px(y + size * 0.82f), text);
    }

    public void textRight(String s, float right, float y, float size, int color, boolean b) {
        text(s, right - textW(s, size, b), y, size, color, b);
    }

    public void textCenter(String s, float y, float size, int color, boolean b) {
        text(s, (w - textW(s, size, b)) / 2, y, size, color, b);
    }

    /** Text clipped to maxW, scrolled left by scroll units. */
    public void textClip(String s, float x, float y, float maxW, float size, int color, boolean b, float scroll) {
        c.save();
        c.clipRect(px(x), px(y - size * 0.2f), px(x + maxW), px(y + size * 1.3f));
        text(s, x - scroll, y, size, color, b);
        c.restore();
    }

    /** Marquee offset in units: wait, glide to the end, pause, jump back. */
    public static float marquee(float textW, float maxW, long since) {
        float travel = textW - maxW;
        if (travel <= 0) return 0;
        long t = since - 900;
        if (t < 0) return 0;
        long slide = (long) (travel * 28);
        long cycle = slide + 1400 + 900;
        long tt = t % cycle;
        if (tt < slide) return tt / 28f;
        if (tt < slide + 1400) return travel;
        return 0;
    }

    /** Frame i of a vertical sprite strip with n frames, drawn into (x,y,ww,hh). */
    public void frame(Bitmap strip, int n, int i, float x, float y, float ww, float hh, int alpha) {
        if (strip == null) return;
        int fh = strip.getHeight() / n;
        i = Math.max(0, Math.min(n - 1, i));
        src.set(0, i * fh, strip.getWidth(), (i + 1) * fh);
        rf.set(px(x), px(y), px(x + ww), px(y + hh));
        bmp.setAlpha(alpha);
        c.drawBitmap(strip, src, rf, bmp);
        bmp.setAlpha(255);
    }

    public void image(Bitmap b, float x, float y, float ww, float hh) {
        if (b == null) return;
        rf.set(px(x), px(y), px(x + ww), px(y + hh));
        c.drawBitmap(b, null, rf, bmp);
    }

    /** A bitmap scaled to fill (x,y,ww,hh), centre-cropped. */
    public void imageCrop(Bitmap b, float x, float y, float ww, float hh) {
        if (b == null) return;
        float bw = b.getWidth(), bh = b.getHeight();
        float s = Math.max(px(ww) / bw, px(hh) / bh);
        float sw = px(ww) / s, sh = px(hh) / s;
        src.set((int) ((bw - sw) / 2), (int) ((bh - sh) / 2), (int) ((bw + sw) / 2), (int) ((bh + sh) / 2));
        rf.set(px(x), px(y), px(x + ww), px(y + hh));
        c.drawBitmap(b, src, rf, bmp);
    }

    /** A bitmap inside a rounded rectangle (album art). */
    public void roundImage(Bitmap b, float x, float y, float ww, float hh, float r) {
        c.save();
        path.reset();
        rf.set(px(x), px(y), px(x + ww), px(y + hh));
        path.addRoundRect(rf, px(r), px(r), Path.Direction.CW);
        c.clipPath(path);
        c.drawBitmap(b, null, rf, bmp);
        c.restore();
    }

    /** The theme's progress bar: pb is the track (backdrop), pb_back the fill clipped to frac (as in its %pb tag). */
    public void progress(float x, float y, float ww, float hh, float frac, boolean knob) {
        frac = Math.max(0, Math.min(1, frac));
        if (pb != null) image(pb, x, y, ww, hh); else round(x, y, ww, hh, hh / 2, FAINT);
        c.save();
        c.clipRect(px(x), px(y - 2), px(x + ww * frac), px(y + hh + 2));
        if (pbBack != null) image(pbBack, x, y, ww, hh); else round(x, y, ww, hh, hh / 2, WHITE);
        c.restore();
        if (knob) circle(x + ww * frac, y + hh / 2, hh * 1.4f, WHITE);
    }

    /** The theme's blurred teal backdrop, cropped to fill (0,0,w,h). */
    public void backdrop() {
        if (backdrop == null) { rect(0, 0, w, h, 0xFF0E3B45); return; }
        float bw = backdrop.getWidth(), bh = backdrop.getHeight();
        float pw = px(w), ph = px(h);
        float s = Math.max(pw / bw, ph / bh);
        float sw = pw / s, sh = ph / s;
        // skip the theme's rounded screen corners at the very edge
        int inset = 3;
        src.set((int) ((bw - sw) / 2) + inset, (int) ((bh - sh) / 2) + inset,
                (int) ((bw + sw) / 2) - inset, (int) ((bh + sh) / 2) - inset);
        rf.set(0, 0, pw, ph);
        c.drawBitmap(backdrop, src, rf, bmp);
    }

    /** Icon i from the theme's 16x16 icon set (0 audio, 1 folder, 2 playlist ...). */
    public void icon(int i, float x, float y, float size) {
        frame(icons, icons == null ? 1 : icons.getHeight() / 16, i, x, y, size, size, 255);
    }

    public void chevron(float x, float y, float size, int color) {
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(px(size * 0.22f));
        fill.setStrokeCap(Paint.Cap.ROUND);
        fill.setStrokeJoin(Paint.Join.ROUND);
        path.reset();
        path.moveTo(px(x), px(y));
        path.lineTo(px(x + size * 0.45f), px(y + size * 0.5f));
        path.lineTo(px(x), px(y + size));
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.FILL);
    }

    // ---- shared pieces ----

    /** "NOW PLAYING" -> "Now Playing" (fixed screen titles are stored in capitals for the pixel font). */
    public static String nice(String s) {
        if (s == null) return "";
        if (!s.equals(s.toUpperCase(java.util.Locale.ROOT)) || !s.matches(".*[A-Z].*")) return s;
        StringBuilder b = new StringBuilder(s.length());
        boolean start = true;
        for (char ch : s.toCharArray()) {
            b.append(start ? ch : Character.toLowerCase(ch));
            start = !Character.isLetterOrDigit(ch) && ch != '\'';
        }
        return b.toString();
    }

    /** The theme's status bar: play state, title, battery % and icon. */
    public void statusBar(String title, int playState, int battery, boolean charging) {
        if (playState >= 0) frame(status, 4, playState, 5, 8, 23, 15, 255);
        String t = nice(title);
        float tw = Math.min(textW(t, 16, true), w - 140);
        textClip(t, (w - tw) / 2, 6, w - 140, 16, WHITE, true, 0);
        int lvl = battery < 0 ? 100 : battery;
        textRight(lvl + "%", w - 45, 8, 13, WHITE, false);
        // frames 0-11: full..empty; 12-23: charging full..empty
        int f = Math.round((100 - lvl) / 100f * 11);
        frame(Hi.battery, 25, (charging ? 12 : 0) + f, w - 41, 8, 31, 15, 255);
    }

    public interface Rows {
        int count();
        String label(int i);        // null = not loaded yet
        String right(int i);        // null = none
        boolean arrow(int i);
        int icon(int i);            // -1 = none
    }

    /** A scrolling list with the theme's teal selection bar. Returns the new top row. */
    public int list(Rows r, int sel, int top, long selAge) {
        overflow = false;
        int n = r.count();
        float row = tape ? TAPE_ROW : ROW, fs = tape ? 12.5f : 17, rfs = tape ? 11 : 15;
        float top0 = tape ? 0 : 4, tpad = tape ? 3.5f : 4;
        if (n == 0) { textCenter("Empty", h / 2 - 10, fs, dim, false); return 0; }
        int rows = Math.max(1, (int) ((h - top0 - 2) / row));
        if (sel < top) top = sel;
        if (sel >= top + rows) top = sel - rows + 1;
        top = Math.max(0, Math.min(top, Math.max(0, n - rows)));
        boolean bar = n > rows;
        float rw = w - (bar ? (tape ? 6 : 12) : 0);
        int selInk = tape ? 0xFF292929 : WHITE;
        for (int k = 0; k < rows && top + k < n; k++) {
            int i = top + k;
            float y = top0 + k * row;
            boolean s = i == sel;
            if (s) {
                if (tape) { // the theme's gradient bar (55b0ed -> 30a1ed)
                    fill.setShader(new android.graphics.LinearGradient(0, px(y), 0, px(y + row), 0xFF55B0ED, 0xFF30A1ED,
                            android.graphics.Shader.TileMode.CLAMP));
                    c.drawRect(px(1), px(y + 0.5f), px(rw - 1), px(y + row - 0.5f), fill);
                    fill.setShader(null);
                } else round(4, y, rw - 8, ROW - 2, 7, BAR);
            }
            float x = tape ? 5 : 12;
            int ic = tape ? -1 : r.icon(i);
            if (ic >= 0) { icon(ic, x, y + (ROW - 2 - 18) / 2, 18); x += 26; }
            float x2 = rw - (tape ? 6 : 14);
            if (r.arrow(i)) {
                if (tape) { chevron(x2 - 3, y + 5, 8, s ? selInk : dim); x2 -= 10; }
                else { chevron(x2 - 5, y + 8, 11, s ? WHITE : DIM); x2 -= 16; }
            }
            String right = r.right(i);
            if (right != null && !right.isEmpty()) {
                String rt = nice(right);
                float tw = textW(rt, rfs, false);
                text(rt, x2 - tw, y + tpad + (fs - rfs) * 0.6f, rfs, s ? selInk : dim, false);
                x2 -= tw + (tape ? 6 : 10);
            }
            String l = r.label(i);
            float maxW = x2 - x;
            if (l == null) { text("…", x, y + tpad, fs, faint, false); continue; }
            float lw = textW(l, fs, tape);
            float sc = 0;
            if (s && lw > maxW) { overflow = true; sc = marquee(lw, maxW, selAge); }
            textClip(l, x, y + tpad, maxW, fs, s ? selInk : ink, tape, sc);
        }
        if (bar) {
            float bh = rows * row;
            float bx = tape ? w - 4 : w - 8, bwid = tape ? 2.5f : 4;
            round(bx, top0 + 2, bwid, bh - 4, bwid / 2, faint);
            float th = Math.max(tape ? 10 : 16, (bh - 4) * rows / n);
            float ty = top0 + 2 + (bh - 4 - th) * top / Math.max(1, n - rows);
            round(bx, ty, bwid, th, bwid / 2, tape ? 0xFF30A1ED : WHITE);
        }
        return top;
    }

    /** Word-wrapped, centred paragraphs. Returns the number of lines that didn't fit (for scrolling). */
    public int paragraphs(String[] paras, int scroll, float size) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        float maxW = w - 30;
        for (String p : paras) {
            if (p.isEmpty()) { lines.add(""); continue; }
            StringBuilder line = new StringBuilder();
            for (String word : p.split(" ")) {
                String t = line.length() == 0 ? word : line + " " + word;
                if (textW(t, size, false) > maxW && line.length() > 0) { lines.add(line.toString()); line.setLength(0); line.append(word); }
                else { line.setLength(0); line.append(t); }
            }
            lines.add(line.toString());
        }
        float lh = size * 1.45f;
        int rows = Math.max(1, (int) ((h - 10) / lh));
        int extra = Math.max(0, lines.size() - rows);
        scroll = Math.min(scroll, extra);
        int shown = Math.min(rows, lines.size());
        float y0 = lines.size() <= rows ? (h - shown * lh) / 2 : 6;
        for (int i = 0; i < shown; i++) textCenter(lines.get(scroll + i), y0 + i * lh, size, ink, false);
        return extra;
    }

    /** Three pulsing dots (loading). */
    public void dots(float cy, long now) {
        int rgb = ink & 0xFFFFFF;
        for (int i = 0; i < 3; i++) {
            float a = (float) (0.35 + 0.65 * Math.max(0, Math.sin(now / 220.0 - i * 0.9)));
            circle(w / 2 - 16 + i * 16, cy, tape ? 3 : 4, ((int) (a * 255) << 24) | rgb);
        }
    }

    public void toast(String s) {
        String t = nice(s);
        float fs = tape ? 12 : 15, th = tape ? 22 : 30;
        float tw = textW(t, fs, true) + (tape ? 18 : 28);
        round((w - tw) / 2, h - th - 14, tw, th, th / 2, tape ? 0xF030A1ED : 0xE60B2F38);
        textCenter(t, h - th - 14 + (th - fs) / 2 - 1, fs, tape ? 0xFF292929 : WHITE, true);
    }

    public void bigLetter(char ch) {
        float s = tape ? 58 : 86;
        round((w - s) / 2, (h - s) / 2, s, s, tape ? 8 : 16, tape ? 0xF030A1ED : 0xE62592AA);
        String l = String.valueOf(ch);
        float fs = tape ? 38 : 56;
        text(l, (w - textW(l, fs, true)) / 2, (h - s) / 2 + (s - fs) / 2 - 2, fs, tape ? 0xFF292929 : WHITE, true);
    }
}
