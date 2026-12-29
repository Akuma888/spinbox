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
        if (mode == Mode.VOLUME && hasLyrics()) { ctl.push(new LyricsScreen(ctl, this)); return; }
        Mode[] all = Mode.values();
        mode = all[(mode.ordinal() + 1) % all.length];
        modeAt = android.os.SystemClock.uptimeMillis();
    }

    /** Looks them up as each song comes on, so Select knows whether to offer them. */
    private boolean hasLyrics() {
        Track t = ctl.player.current();
        // not while skipping through songs: each lookup is a request to somebody's server
        if (t != lastSong || android.os.SystemClock.uptimeMillis() - songAt < 1200) return false;
        com.spinbox.player.model.Lyrics l = t == null ? null : ctl.lyrics(t);
        return l != null && !l.isEmpty();
    }

    /** Back from the lyrics with Select: carry on to the next wheel mode. */
    void afterLyrics() {
        mode = Mode.SCRUB;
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
        return overflow || hiOverflow;
    }

    /** TAPE: the reels turn every 110 ms, so ~18 fps is plenty; when paused only the clock/labels change. */
    private boolean tapeDrawn, tapeScroll, tapePlaying;

    @Override
    public int frameMs(long now) {
        if (!tapeDrawn) return 33;
        if (tapeScroll) return 33;
        return tapePlaying ? 55 : 250;
    }

    // ---- TAPE style: the retroTape cassette deck (positions from the theme's .wps, 320x240) ----

    /** A label line on the cassette: centred when it fits, else scrolling. */
    private void tapeLine(Hi h, String s, float x, float y, float w, float size, int color, boolean bold, boolean center, long since) {
        float tw = h.textW(s, size, bold);
        if (tw > w) tapeScroll = true;
        if (tw <= w && center) h.text(s, x + (w - tw) / 2, y, size, color, bold);
        else h.textClip(s, x, y, w, size, color, bold, Hi.marquee(tw, w, since));
    }

    public void drawTape(Hi h, long now) {
        Player p = ctl.player;
        if (mode != Mode.VOLUME && now - modeAt > 6000) mode = Mode.VOLUME;
        hiOverflow = true; // the clock, reels and labels change; frameMs() sets the pace
        tapeDrawn = true;
        tapeScroll = false;
        h.image(Hi.tDeck, 0, 0, 320, 240);
        Track s = p.current();
        boolean playing = p.isPlaying();
        tapePlaying = playing || p.isBuffering();
        long dur = Math.max(1, p.duration()), pos = s == null ? 0 : p.position();

        // cassette label: art thumbnail + artist / title / album
        if (s != null) {
            if (s != lastSong) { lastSong = s; songAt = now; }
            long since = now - songAt;
            Bitmap art = ctl.art(s.thumb, 640);
            float lx = 24, lw = 214;
            if (art != null) { h.roundImage(art, 25, 23, 37, 37, 2); lx = 67; lw = 171; }
            boolean center = art == null;
            tapeLine(h, s.artist, lx, 24, lw, 10.5f, 0xFF4A3F00, false, center, since);
            tapeLine(h, s.title, lx, 36, lw, 10.5f, 0xFF000000, true, center, since);
            tapeLine(h, s.album, lx, 48, lw, 10.5f, 0xFF4A3F00, false, center, since);
        } else {
            tapeLine(h, "No tape", 24, 36, 214, 10.5f, 0xFF000000, true, true, 0);
        }

        // tape on the spools (left empties, right fills) and the turning reels
        float f = Math.min(1f, pos / (float) dur);
        h.frame(Hi.tPb, 36, Math.min(35, (int) (f * 36)), 94, 64, 37, 26, 255);
        h.frame(Hi.tPb2, 38, Math.min(37, (int) (f * 38)), 131, 64, 40, 26, 255);
        int wf = playing ? (int) ((now / 110) % 3) : 0;
        h.frame(Hi.tWheel, 3, wf, 65, 64, 26, 26, 255);
        h.frame(Hi.tWheel, 3, (wf + 1) % 3, 174, 64, 26, 26, 255);
        if (s != null) h.small(time(dur), 204, 80, 7, 0xFF282200, false, 37);

        // position / format lines (the second shows what the wheel controls when it isn't volume)
        if (s != null) {
            String posLine = (p.index() + 1) + " / " + p.size();
            h.small(posLine, 24 + Math.max(0, (214 - h.textW(posLine, 9, true)) / 2), 97, 9, 0xFF282200, false, 214);
            String info;
            switch (mode) {
                case SCRUB: info = "SCRUB"; break;
                case RATING: {
                    int r = p.rating(s);
                    StringBuilder b = new StringBuilder("RATING ");
                    for (int i = 0; i < 5; i++) b.append(i < r ? '★' : '☆');
                    info = b.toString();
                    break;
                }
                case SHUFFLE: info = "SHUFFLE " + (p.shuffle ? "ON" : "OFF"); break;
                case REPEAT: info = "REPEAT " + (p.repeat == 0 ? "OFF" : p.repeat == 1 ? "ALL" : "ONE"); break;
                default:
                    info = p.isBuffering() ? "LOADING…"
                            : (format(s) + (s.year > 0 ? "  /  " + s.year : "") + (p.curLocal ? "  /  ON PHONE" : "") + (hasLyrics() ? "  /  LYRICS" : ""));
            }
            float iw = h.textW(info, 8, true);
            h.small(info, 24 + Math.max(0, (214 - iw) / 2), 111, 8, 0xFF282200, false, 214);
        }

        // head mechanism shows when the tape isn't moving
        if (!playing) h.image(Hi.tMec, 117, 166, 99, 6);

        // counter, battery meter, volume knob
        h.small(time(pos), 266, 14, 10, 0xFFFFFFFF, true, 38);
        int lvl = ctl.battery < 0 ? 100 : ctl.battery;
        h.frame(Hi.tBatt, 9, Math.round(lvl / 100f * 8), 274, 67, 33, 20, 255);
        if (ctl.charging) h.frame(Hi.tCharge, 2, (now / 600) % 2 == 0 ? 1 : 0, 265, 97, 10, 10, 255);
        h.small(lvl + "%", 274, 98, 7, 0xFF2A2A2A, true, 40);
        int vol = p.volume();
        h.frame(Hi.tVol, 19, Math.round(vol / 100f * 18), 271, 118, 39, 41, 255);
        h.small(String.valueOf(vol), 290, 162, 7, 0xFF2A2A2A, true, 24);

        // buttons: shuffle, transport (pressed), repeat
        if (p.shuffle) h.image(Hi.tShuffle, 32, 175, 20, 33);
        if (s != null) {
            if (playing || p.hasQueue()) h.image(Hi.tPlay, 60, 179, 37, 37);
            if (!playing && p.hasQueue()) h.image(Hi.tPause, 173, 179, 37, 37);
        }
        if (p.repeat == 1) h.frame(Hi.tRepeat, 4, 0, 218, 175, 28, 33, 255);
        else if (p.repeat == 2) h.frame(Hi.tRepeat, 4, 1, 218, 175, 28, 33, 255);
        if (p.isBuffering()) h.image(Hi.tHdd, 291, 210, 23, 11);

        // next track
        String next = p.hasQueue() && p.index() + 1 < p.size() ? p.at(p.index() + 1).title
                + ((now / 5000) % 2 == 1 ? "  by  " + p.at(p.index() + 1).artist : "") : "-  End  -";
        float nw = h.textW(next, 9, true);
        h.small(next, 64 + Math.max(0, (192 - nw) / 2), 228, 9, 0xFFDDDDDD, false, 192);
    }

    // ---- REFRESH style: the theme's Now Playing layout ----

    private boolean hiOverflow;

    @Override public boolean hasHi() { return true; }

    private static boolean lossless(Track t) {
        if (t.partKey == null) return false;
        String k = t.partKey.toLowerCase(java.util.Locale.US).split("\\?")[0];
        return k.endsWith(".flac") || k.endsWith(".wav") || k.endsWith(".aif") || k.endsWith(".aiff")
                || k.endsWith(".alac") || k.endsWith(".ape") || k.endsWith(".wv");
    }

    private static String format(Track t) {
        if (t.partKey == null) return "";
        String k = t.partKey.split("\\?")[0];
        int dot = k.lastIndexOf('.');
        return dot > k.lastIndexOf('/') ? k.substring(dot + 1).toUpperCase(java.util.Locale.US) : "";
    }

    @Override
    public void drawHi(Hi h, long now) {
        Player p = ctl.player;
        if (mode != Mode.VOLUME && now - modeAt > 6000) mode = Mode.VOLUME;
        hiOverflow = false;
        tapeDrawn = false;
        if (!p.hasQueue()) {
            h.textCenter("Nothing playing", h.h / 2 - 10, 18, Hi.DIM, false);
            return;
        }
        Track s = p.current();
        if (s != lastSong) { lastSong = s; songAt = now; }

        // album art, rounded, left
        float S = Math.max(70, Math.min(136, Math.min(h.w * 0.43f, h.h - 110)));
        float ax = 13, ay = 6;
        Bitmap art = ctl.art(s.thumb, 640);
        if (art != null) h.roundImage(art, ax, ay, S, S, 12);
        else {
            h.round(ax, ay, S, S, 12, 0x33000000);
            h.icon(0, ax + S / 2 - 24, ay + S / 2 - 24, 48);
        }

        // title / artist / album / badge / details, right
        float tx = ax + S + 14, tw = h.w - tx - 12;
        long since = now - songAt;
        float y = ay + Math.max(4, S * 0.16f);
        float tW = h.textW(s.title, 24, true), aW = h.textW(s.artist, 18, false), lW = h.textW(s.album, 15, false);
        hiOverflow = tW > tw || aW > tw || lW > tw;
        h.textClip(s.title, tx, y, tw, 24, Hi.WHITE, true, Hi.marquee(tW, tw, since));
        y += 32;
        h.textClip(s.artist, tx, y, tw, 18, Hi.WHITE, false, Hi.marquee(aW, tw, since));
        y += 25;
        h.textClip(s.album, tx, y, tw, 15, Hi.DIM, false, Hi.marquee(lW, tw, since));
        y += 26;
        if (lossless(s) && Hi.lossless != null) { h.image(Hi.lossless, tx, y, 63, 17); y += 24; }
        String details = p.isBuffering() ? "Loading…"
                : (format(s) + (s.year > 0 ? " · " + s.year : "") + (p.curLocal ? " · On phone" : "") + (hasLyrics() ? " · Lyrics" : "")).replaceFirst("^ · ", "");
        h.textClip(details, tx, y, tw, 13, Hi.DIM, false, 0);
        h.textClip((p.index() + 1) + " of " + p.size(), tx, y + 19, tw, 13, Hi.FAINT, false, 0);

        // mode line (what the wheel controls right now)
        String modeText = null;
        switch (mode) {
            case SCRUB: modeText = "Scrub"; break;
            case RATING: {
                int r = p.rating(s);
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < 5; i++) b.append(i < r ? '★' : '☆');
                modeText = b.toString();
                break;
            }
            case SHUFFLE: modeText = "Shuffle: " + (p.shuffle ? "On" : "Off"); break;
            case REPEAT: modeText = "Repeat: " + (p.repeat == 0 ? "Off" : p.repeat == 1 ? "All" : "One"); break;
            default: if (now - volAt < 1500) modeText = "Volume " + p.volume();
        }
        if (modeText != null) h.textCenter(modeText, h.h - 92, 15, Hi.WHITE, true);

        // progress + times
        long dur = Math.max(1, p.duration()), pos = p.position();
        h.progress(13, h.h - 68, h.w - 26, 5, pos / (float) dur, mode == Mode.SCRUB);
        h.text(time(pos), 13, h.h - 58, 14, Hi.WHITE, false);
        h.textRight("-" + time(dur - pos), h.w - 13, h.h - 58, 14, Hi.WHITE, false);

        // the pill: volume / repeat / shuffle
        float pw = 132, ph = 34, px = (h.w - pw) / 2, py = h.h - 38;
        h.round(px, py, pw, ph, ph / 2, 0x40001A20);
        h.frame(Hi.volume, 21, Math.round(p.volume() / 5f), px + 12, py + 3, 28, 28, 255);
        h.frame(Hi.repeat, 4, p.repeat == 2 ? 1 : 0, px + 53, py + 7, 26, 20, p.repeat == 0 ? 90 : 255);
        if (Hi.shuffle != null) { h.frame(Hi.shuffle, 1, 0, px + 94, py + 7, 26, 20, p.shuffle ? 255 : 90); }
    }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        Player p = ctl.player;
        if (mode != Mode.VOLUME && now - modeAt > 6000) mode = Mode.VOLUME;
        hiOverflow = false; // pixel themes: only the marquee (overflow) animates
        tapeDrawn = false;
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
        String flags = p.isBuffering() ? "LOADING" : (p.curLocal ? "LOCAL " : "") + (p.shuffle ? "SHUF" : "") + (p.repeat == 1 ? " RPT" : p.repeat == 2 ? " RPT1" : "") + (hasLyrics() ? " LYR" : "");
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
