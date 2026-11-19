package com.spinbox.player.ui;

import android.graphics.Bitmap;

import com.spinbox.player.play.Player;
import com.spinbox.player.model.Track;

import java.util.Random;

/** Now Playing: art, track info, progress. Select cycles what the wheel controls. */
public final class NowPlayingScreen extends Screen {
    private enum Mode { VOLUME, SCRUB, RATING, SHUFFLE, REPEAT }

    private Mode mode = Mode.VOLUME;
    private long modeAt, volAt = -100000, songAt;
    private Track lastSong;
    private boolean overflow;

    public NowPlayingScreen(Controller ctl) {
        super(ctl, "NOW PLAYING");
    }

    @Override
    public void onShown() {
        mode = Mode.VOLUME;
    }

    @Override
    public void onSelect() {
        if (!ctl.player.hasQueue()) return;
        Mode[] all = Mode.values();
        mode = all[(mode.ordinal() + 1) % all.length];
        modeAt = android.os.SystemClock.uptimeMillis();
    }

    @Override
    public void onSelectHold() {
        if (ctl.player.hasQueue()) ctl.push(Menus.upNext(ctl));
    }

    @Override
    public boolean onTick(int dir, int mult) {
        Player p = ctl.player;
        long now = android.os.SystemClock.uptimeMillis();
        modeAt = now;
        switch (mode) {
            case VOLUME: {
                boolean changedVol = p.stepVolume(dir);
                volAt = now;
                return changedVol;

            }
            case SCRUB:
                if (!p.hasQueue()) return false;
                p.seek(dir * 2000L * mult);
                return true;
            case RATING: {
                Track s = p.current();
                if (s == null) return false;
                int r = Math.max(0, Math.min(5, p.rating(s) + dir));
                if (r == p.rating(s)) return false;
                p.setRating(s, r);
                return true;
            }
            case SHUFFLE: {
                boolean want = dir > 0;
                if (want == p.shuffle) return false;
                p.setShuffle(want);
                return true;
            }
            case REPEAT: {
                int r = Math.max(0, Math.min(2, p.repeat + dir));
                if (r == p.repeat) return false;
                p.setRepeat(r);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean animating(long now) {
        return overflow;
    }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        Player p = ctl.player;
        if (mode != Mode.VOLUME && now - modeAt > 6000) mode = Mode.VOLUME;
        if (!p.hasQueue()) {
            overlayArt = null;
            g.textCenter("NOTHING PLAYING", g.h / 2 - 4, t.lcdDim);
            overflow = false;
            return;
        }
        Track s = p.current();
        if (s != lastSong) { lastSong = s; songAt = now; }

        String count = (p.index() + 1) + " OF " + p.size();
        g.text(count, 3, 1, t.lcdDim);
        String flags = p.isBuffering() ? "LOADING" : (p.curLocal ? "LOCAL " : "") + (p.shuffle ? "SHUF" : "") + (p.repeat == 1 ? " RPT" : p.repeat == 2 ? " RPT1" : "");
        if (!p.sleepLabel().isEmpty() && !p.isBuffering()) flags += " ZZ" + p.sleepLabel();
        flags = flags.trim();
        if (!flags.isEmpty()) g.text(flags, g.w - 3 - g.textW(flags), 1, t.lcdDim);

        int top = 11;
        int art = Math.max(20, Math.min(Math.min(80, (int) (g.w * 0.46f)), g.h - 54));
        drawArt(g, s, 3, top, art);
        int tx = 3 + art + 5, tw = g.w - tx - 3;
        String title = PixelFont.clean(s.title), artist = PixelFont.clean(s.artist),
                album = PixelFont.clean(s.album);
        long since = now - songAt;
        overflow = g.textW(title) > tw || g.textW(artist) > tw || g.textW(album) > tw;
        g.textClip(title, tx, top + 2, tw, t.lcdInk, Gfx.marquee(g.textW(title), tw, since));
        g.textClip(artist, tx, top + 13, tw, t.lcdInk, Gfx.marquee(g.textW(artist), tw, since));
        g.textClip(album, tx, top + 24, tw, t.lcdDim, Gfx.marquee(g.textW(album), tw, since));
        if (art >= 44 && s.year > 0) g.textClip(String.valueOf(s.year), tx, top + 35, tw, t.lcdDim, 0);

        int barY = Math.min(top + art + 6, g.h - 30);
        if (mode == Mode.VOLUME && now - volAt < 1500) drawVolume(g, barY);
        else drawProgress(g, barY, mode == Mode.SCRUB);

        int y2 = barY + 20;
        switch (mode) {
            case SCRUB: g.textCenter("SCRUB", y2, t.lcdInk); break;
            case RATING: drawStars(g, y2, p.rating(s)); break;
            case SHUFFLE: g.textCenter("< SHUFFLE: " + (p.shuffle ? "ON" : "OFF") + " >", y2, t.lcdInk); break;
            case REPEAT:
                g.textCenter("< REPEAT: " + (p.repeat == 0 ? "OFF" : p.repeat == 1 ? "ALL" : "ONE") + " >", y2, t.lcdInk);
                break;
            default:
                if (p.rating(s) > 0) drawStars(g, y2, p.rating(s));
        }
    }

    private void drawProgress(Gfx g, int y, boolean scrub) {
        Theme t = g.t;
        Player p = ctl.player;
        int x = 3, w = g.w - 6;
        long dur = Math.max(1, p.duration()), pos = p.position();
        g.rect(x, y, w, 7, t.lcdInk);
        int fw = (int) ((w - 4) * pos / dur);
        if (scrub) {
            g.fill(x + 2, y + 3, w - 4, 1, t.lcdDim);
            int mx = x + 2 + fw;
            g.fill(mx - 1, y + 1, 3, 5, t.lcdInk);
            g.fill(mx - 2, y + 2, 5, 3, t.lcdInk);
        } else {
            g.fill(x + 2, y + 2, fw, 3, t.lcdInk);
        }
        String el = time(pos), rem = "-" + time(dur - pos);
        g.text(el, x, y + 10, t.lcdInk);
        g.text(rem, x + w - g.textW(rem), y + 10, t.lcdInk);
    }

    private void drawVolume(Gfx g, int y) {
        Theme t = g.t;
        int x = 3, w = g.w - 6;
        g.icon(Glyph.SPEAKER, x, y, t.lcdInk);
        int bx = x + 11, bw = w - 11;
        g.rect(bx, y, bw, 7, t.lcdInk);
        g.fill(bx + 2, y + 2, (bw - 4) * ctl.player.volume() / 100, 3, t.lcdInk);
        g.textCenter("VOLUME " + ctl.player.volume(), y + 10, t.lcdInk);
    }

    private void drawStars(Gfx g, int y, int rating) {
        int total = 5 * 7 + 4 * 3;
        int x = (g.w - total) / 2;
        for (int i = 0; i < 5; i++) g.icon(Glyph.STAR, x + i * 10, y, i < rating ? g.t.lcdInk : g.t.lcdShade);
    }

    private static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        long m = s / 60;
        s %= 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    // ---- album art: the real cover in full colour (drawn crisp by DeviceView at screen resolution),
    //      or, with Settings > Album Art = LCD, ordered-dithered into the LCD's 4 shades ----

    private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};
    private String artKey;
    private Bitmap artBmp;

    /** Full-colour cover for DeviceView to paint over the LCD, in LCD content pixels; null = none. */
    Bitmap overlayArt;
    int overlayX, overlayY, overlaySize;

    private void drawArt(Gfx g, Track s, int x, int y, int size) {
        Theme t = g.t;
        overlayArt = null;
        Bitmap src = ctl.art(s.thumb, 640);
        if (src == null) {
            drawPlaceholder(g, s, x, y, size);
            return;
        }
        if (ctl.colorArt) {
            g.fill(x, y, size, size, t.lcdInk); // frame; the cover is painted inside it at full resolution
            overlayArt = src;
            overlayX = x + 1;
            overlayY = y + 1;
            overlaySize = size - 2;
            return;
        }
        String key = s.thumb + "@" + size + "@" + t.name;
        if (!key.equals(artKey)) {
            artKey = key;
            artBmp = dither(src, size, t);
        }
        g.c.drawBitmap(artBmp, x, y, null);
        g.rect(x, y, size, size, t.lcdInk);
    }

    /** Scale to size, stretch contrast, then 4x4 Bayer dither onto the theme's LCD shades (dark to light). */
    static Bitmap dither(Bitmap src, int size, Theme t) {
        Bitmap sc = Bitmap.createScaledBitmap(src, size, size, true);
        int[] px = new int[size * size];
        sc.getPixels(px, 0, size, 0, 0, size, size);
        float[] lum = new float[px.length];
        float lo = 255, hi = 0;
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            float l = 0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255);
            lum[i] = l;
            lo = Math.min(lo, l);
            hi = Math.max(hi, l);
        }
        float span = Math.max(24, hi - lo);
        int[] shades = byBrightness(t);
        for (int i = 0; i < px.length; i++) {
            float v = (lum[i] - lo) / span * 3f + (BAYER[((i / size) & 3) * 4 + ((i % size) & 3)] / 16f - 0.47f) * 0.95f;
            px[i] = shades[Math.max(0, Math.min(3, Math.round(v)))];
        }
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, size, 0, 0, size, size);
        return out;
    }

    /** The four LCD colours sorted dark to light, so dithering works on light and dark themes alike. */
    private static int[] byBrightness(Theme t) {
        Integer[] c = {t.lcdInk, t.lcdDim, t.lcdShade, t.lcdBg};
        java.util.Arrays.sort(c, (a, b) -> Float.compare(bright(a), bright(b)));
        return new int[]{c[0], c[1], c[2], c[3]};
    }

    private static float bright(int c) {
        return 0.299f * ((c >> 16) & 255) + 0.587f * ((c >> 8) & 255) + 0.114f * (c & 255);
    }

    /** While the cover loads (or if there is none): a pattern seeded by the album. */
    private static void drawPlaceholder(Gfx g, Track s, int x, int y, int size) {
        Theme t = g.t;
        Random r = new Random(((s.album == null ? "" : s.album) + s.artist).hashCode());
        int fg = r.nextBoolean() ? t.lcdDim : t.lcdInk;
        g.fill(x, y, size, size, t.lcdShade);
        int cell = Math.max(2, size / 8);
        for (int yy = 0; yy + cell <= size; yy += cell)
            for (int xx = 0; xx + cell <= size; xx += cell)
                if (r.nextInt(3) == 0) g.fill(x + xx, y + yy, cell, cell, fg);
        g.rect(x, y, size, size, t.lcdInk);
    }
}
