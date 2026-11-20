package com.spinbox.player.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import java.util.Collections;

/**
 * The whole device: body, LCD and click wheel, drawn into a small bitmap and scaled up with
 * nearest-neighbour so every pixel is chunky. Also turns touches on the wheel into ticks and presses.
 */
public final class DeviceView extends View {
    public final Controller ctl;

    private final Paint blit = new Paint();
    private final Paint p = new Paint();
    private final Gfx g = new Gfx();
    private final Rect dst = new Rect();
    private final Rect lcd = new Rect();
    private Bitmap low;
    private Canvas lc;
    private int scale = 1, lw, lh, offX, offY;

    // wheel geometry (logical pixels)
    private float wcx, wcy;
    private int wR, wIn, wC, wheelLeft, wheelTop, wheelSize;
    private Bitmap wheelBmp;
    private boolean wheelDirty = true;
    private Controller.Btn pressed;

    // touch state
    private boolean tracking, dragging, holdFired;
    private Controller.Btn downZone;
    private float downX, downY, accum, slop;
    private double lastAng, dragAng;
    private final long[] tickTimes = new long[16];
    private int tickIdx;

    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean running;
    private long lastBattery;

    private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};

    public DeviceView(Activity a) {
        super(a);
        for (Paint q : new Paint[]{blit, p}) {
            q.setAntiAlias(false);
            q.setFilterBitmap(false);
            q.setDither(false);
        }
        slop = 8 * getResources().getDisplayMetrics().density;
        Hi.load(a);
        ctl = new Controller(a, this);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false); // no system outline around the device on key input
        setHapticFeedbackEnabled(true);
    }

    // ---------------------------------------------------------------- lifecycle

    private final Runnable beat = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long now = SystemClock.uptimeMillis();
            ctl.player.update(now);
            if (ctl.player.message != null) { ctl.toast(ctl.player.message); ctl.player.message = null; }
            if (now - lastBattery > 30000) { readBattery(); lastBattery = now; }
            invalidate();
            h.postDelayed(this, 250);
        }
    };

    public void resume() {
        running = true;
        lastBattery = 0;
        h.removeCallbacks(beat);
        h.post(beat);
        ctl.top().onShown();
        ctl.ensureLibrary();
        ctl.refreshConnection();
    }

    public void pause() {
        running = false;
        h.removeCallbacks(beat);
        ctl.top().onHidden();
    }

    private void readBattery() {
        BatteryManager bm = (BatteryManager) getContext().getSystemService(Context.BATTERY_SERVICE);
        if (bm == null) return;
        ctl.battery = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        ctl.charging = bm.isCharging();
    }

    void themeChanged() {
        wheelDirty = true;
        invalidate();
    }

    // ---------------------------------------------------------------- layout

    @Override
    protected void onSizeChanged(int w, int hgt, int ow, int oh) {
        if (w <= 0 || hgt <= 0) return;
        scale = Math.max(1, Math.min(w, hgt) / 180);
        lw = w / scale;
        lh = hgt / scale;
        offX = (w - lw * scale) / 2;
        offY = (hgt - lh * scale) / 2;
        low = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888);
        lc = new Canvas(low);
        layoutDevice();
        wheelDirty = true;
        if (Build.VERSION.SDK_INT >= 29) {
            Rect r = new Rect(offX + wheelLeft * scale, offY + wheelTop * scale,
                    offX + (wheelLeft + wheelSize) * scale, offY + (wheelTop + wheelSize) * scale);
            setSystemGestureExclusionRects(Collections.singletonList(r));
        }
    }

    private void layoutDevice() {
        if (lh >= lw) { // portrait: LCD on top, wheel below
            wR = (int) Math.min(lw / 2f - 12, (lh - 20) * 0.27f);
            wheelSize = 2 * wR + 2;
            wheelLeft = (lw - wheelSize) / 2;
            wheelTop = lh - 16 - wheelSize;
            int lcdBottom = (int) Math.min(wheelTop - 20, 12 + (lw - 20) * 0.95f);
            lcd.set(10, 12, lw - 10, lcdBottom);
        } else { // landscape: LCD left, wheel right
            wR = (int) Math.min(lh / 2f - 16, lw * 0.19f); // a wider screen panel on tablets
            wheelSize = 2 * wR + 2;
            wheelTop = (lh - wheelSize) / 2;
            wheelLeft = lw - 18 - wheelSize;
            lcd.set(12, 12, wheelLeft - 20, lh - 12);
        }
        wcx = wheelLeft + wheelSize / 2f;
        wcy = wheelTop + wheelSize / 2f;
        wC = Math.round(wR * 0.36f);
        wIn = wC + 3;
    }

    // ---------------------------------------------------------------- drawing

    private void fillL(int x, int y, int w, int hh, int color) {
        p.setColorFilter(null);
        p.setColor(color);
        lc.drawRect(x, y, x + w, y + hh, p);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (low == null) return;
        long now = SystemClock.uptimeMillis();
        Theme t = ctl.theme;
        lc.drawBitmap(bodyBitmap(t), 0, 0, null);
        PixelFont.beginOverlays();

        // REFRESH style: screens that support it are drawn at full resolution after the pixel pass.
        Screen topNow = ctl.top(), fromNow = ctl.animFrom;
        // full-resolution screens (games) don't slide: they just appear
        if (fromNow != null && (topNow.drawsFull() || fromNow.drawsFull())) { ctl.animFrom = null; fromNow = null; }
        fullMode = topNow.drawsFull();
        hiMode = !fullMode && t.hires && topNow.hasHi() && (fromNow == null || fromNow.hasHi());
        drawLcd(now);

        if (lh >= lw) { // wordmark between screen and wheel
            String mark = "SPINBOX";
            int y = (lcd.bottom + 3 + wheelTop) / 2 - 3;
            g.c = lc; g.t = t;
            g.text(mark, (lw - PixelFont.width(mark)) / 2, y, t.wordmark);
        }

        if (wheelDirty) renderWheel();
        lc.drawBitmap(wheelBmp, wheelLeft, wheelTop, blit);
        drawWheelLabels(t);

        canvas.drawColor(t.body);
        dst.set(offX, offY, offX + lw * scale, offY + lh * scale);
        PixelFont.endOverlays();
        canvas.drawBitmap(low, null, dst, blit);
        if (fullMode) drawFull(canvas, now);
        else if (hiMode) drawHi(canvas, now);
        else {
            drawColorArt(canvas);
            PixelFont.paintOverlays(canvas, offX, offY, scale);
        }

        // Pace redraws: slides and drags follow the display; marquees, reels and the like tick slower so
        // the full-resolution skins don't load the CPU (that starved playback into stuttering).
        removeCallbacks(frameTick);
        if (dragging || ctl.animFrom != null) postInvalidateOnAnimation();
        else if (ctl.needsFrame(now)) {
            int ms = ctl.top().frameMs(now);
            if (ms <= 0) postInvalidateOnAnimation();
            else postDelayed(frameTick, ms);
        }
    }

    private final Runnable frameTick = this::invalidate;

    // ---- cached body and LCD backgrounds (textures are per-pixel, so build them once per theme/size) ----

    private Bitmap bodyBmp, lcdBgBmp;
    private String bodyKey, lcdKey;

    private Bitmap bodyBitmap(Theme t) {
        String key = t.name + lw + "x" + lh;
        if (key.equals(bodyKey) && bodyBmp != null) return bodyBmp;
        bodyKey = key;
        int[] px = new int[lw * lh];
        java.util.Arrays.fill(px, t.body);
        java.util.Random r = new java.util.Random(7);
        if (t.texture == 1) { // brushed steel: long faint horizontal streaks
            for (int y = 0; y < lh; y++) {
                int x = r.nextInt(lw);
                while (x < lw) {
                    int len = 6 + r.nextInt(40);
                    int c = r.nextInt(3) == 0 ? t.bodyLight : t.bodyTex;
                    for (int i = 0; i < len && x + i < lw; i++) if (r.nextInt(4) != 0) px[y * lw + x + i] = c;
                    x += len + 8 + r.nextInt(50);
                }
            }
        } else if (t.texture == 2) { // circuit board under tinted plastic: traces with pads
            for (int n = 0; n < lw * lh / 260; n++) {
                int x = r.nextInt(lw), y = r.nextInt(lh);
                int steps = 2 + r.nextInt(3);
                for (int s = 0; s < steps; s++) {
                    boolean horiz = (s % 2 == 0) == r.nextBoolean();
                    int len = 4 + r.nextInt(18), dir = r.nextBoolean() ? 1 : -1;
                    for (int i = 0; i < len; i++) {
                        if (x < 0 || y < 0 || x >= lw || y >= lh) break;
                        px[y * lw + x] = t.bodyTex;
                        if (horiz) x += dir; else y += dir;
                    }
                }
                for (int dy = 0; dy < 2; dy++)
                    for (int dx = 0; dx < 2; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx >= 0 && yy >= 0 && xx < lw && yy < lh) px[yy * lw + xx] = t.bodyLight;
                    }
            }
        }
        for (int x = 0; x < lw; x++) { px[x] = t.bodyLight; px[(lh - 1) * lw + x] = t.bodyShadow; }
        for (int y = 0; y < lh; y++) { px[y * lw] = t.bodyLight; px[y * lw + lw - 1] = t.bodyShadow; }
        if (bodyBmp == null || bodyBmp.getWidth() != lw || bodyBmp.getHeight() != lh)
            bodyBmp = Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888);
        bodyBmp.setPixels(px, 0, lw, 0, 0, lw, lh);
        return bodyBmp;
    }

    /** Vertical gradient lcdBg -> lcdBg2, ordered-dithered between the two so it stays chunky. */
    private Bitmap lcdBitmap(Theme t, int w, int hh) {
        String key = t.name + w + "x" + hh;
        if (key.equals(lcdKey) && lcdBgBmp != null) return lcdBgBmp;
        lcdKey = key;
        int[] px = new int[w * hh];
        int steps = 6;
        int[] band = new int[steps + 1];
        for (int i = 0; i <= steps; i++) band[i] = mix(t.lcdBg, t.lcdBg2, i / (float) steps);
        for (int y = 0; y < hh; y++) {
            float v = y / (float) Math.max(1, hh - 1) * steps;
            int b = Math.min(steps - 1, (int) v);
            float f = v - b;
            for (int x = 0; x < w; x++) px[y * w + x] = BAYER[(y & 3) * 4 + (x & 3)] / 16f < f ? band[b + 1] : band[b];
        }
        if (lcdBgBmp == null || lcdBgBmp.getWidth() != w || lcdBgBmp.getHeight() != hh)
            lcdBgBmp = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        lcdBgBmp.setPixels(px, 0, w, 0, 0, w, hh);
        return lcdBgBmp;
    }

    private static int mix(int a, int b, float f) {
        int r = (int) (((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f);
        int g = (int) (((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f);
        int bl = (int) ((a & 255) * (1 - f) + (b & 255) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private final Paint smooth = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final android.graphics.RectF artDst = new android.graphics.RectF();

    /** Now Playing's album cover, painted at the screen's full resolution so it stays sharp and in colour. */
    private void drawColorArt(Canvas canvas) {
        Screen top = ctl.top();
        if (!(top instanceof NowPlayingScreen) || ctl.animFrom != null) return;
        NowPlayingScreen np = (NowPlayingScreen) top;
        if (np.overlayArt == null || np.overlayArt.isRecycled()) return;
        float x = offX + (lcd.left + np.overlayX) * (float) scale;
        float y = offY + (lcd.top + 12 + np.overlayY) * (float) scale;
        artDst.set(x, y, x + np.overlaySize * (float) scale, y + np.overlaySize * (float) scale);
        canvas.drawBitmap(np.overlayArt, null, artDst, smooth);
    }

    // ---- REFRESH style (full resolution) ----

    private boolean hiMode;
    private final Hi hi = new Hi();

    /**
     * TAPE style: the retroTape theme's fixed 320x240 layout, fitted (4:3) into the screen. Now Playing is
     * the cassette deck; menus are the J-card, with the list in its ruled left column and the current
     * album's cover on the right.
     */
    private void drawTape(Canvas canvas, long now) {
        Hi.loadTape(getContext());
        float k = scale;
        float L = offX + lcd.left * k, T = offY + lcd.top * k, PW = lcd.width() * k, PH = lcd.height() * k;
        float u = Math.min(PW / 320f, PH / 240f), fw = 320 * u, fh = 240 * u;
        Screen top = ctl.top(), from = ctl.animFrom;
        boolean deck = top instanceof NowPlayingScreen;
        canvas.save();
        canvas.clipRect(L, T, L + PW, T + PH);
        canvas.drawColor(deck ? 0xFF1C1C1C : 0xFFF6F6F4);
        canvas.translate(L + (PW - fw) / 2, T + (PH - fh) / 2);
        hi.u = u;
        hi.c = canvas;
        hi.setStyle(true);
        hi.w = 320;
        hi.h = 240;
        float pr = 1;
        if (from != null) {
            pr = (now - ctl.animStart) / (float) Controller.ANIM_MS;
            if (pr >= 1 || deck || from instanceof NowPlayingScreen) { ctl.animFrom = null; from = null; }
        }

        if (deck) ((NowPlayingScreen) top).drawTape(hi, now);
        else {
            hi.image(Hi.tJcard, 0, 0, 320, 240);
            // right half: the current album's cover (as the theme does with album art)
            com.spinbox.player.model.Track cur = ctl.player.current();
            Bitmap art = cur == null ? null : ctl.art(cur.thumb, 640);
            if (art != null) hi.imageCrop(art, 160, 0, 160, 240);
            else if (cur != null) {
                hi.small(cur.artist, 161, 138, 11, 0xFF4A4A4A, false, 158);
                hi.small(cur.title, 161, 160, 11, 0xFF353535, false, 158);
                hi.small(cur.album, 161, 182, 11, 0xFF4A4A4A, false, 158);
            }
            // date / time and the menu title
            java.util.Date d = new java.util.Date();
            hi.small(new java.text.SimpleDateFormat("EEE d", java.util.Locale.US).format(d), 77, 4, 7, 0xFF000000, false, 79);
            hi.small(android.text.format.DateFormat.getTimeFormat(getContext()).format(d), 77, 4, 7, 0xFF000000, true, 79);
            String title = Hi.nice(top.hiTitle != null ? top.hiTitle : top.title);
            float tw = hi.textW(title, 13, true);
            hi.textClip(title, 1 + Math.max(0, (158 - tw) / 2), 28, 158, 13, 0xFF000000, true, 0);
            // the list, in the ruled column
            canvas.save();
            canvas.clipRect(0, 49 * u, 160 * u, 230 * u);
            if (from == null) drawTapeScreen(top, 0, now);
            else {
                float e = 1 - (1 - pr) * (1 - pr), off = 160 * e;
                if (ctl.animDir > 0) { drawTapeScreen(from, -off, now); drawTapeScreen(top, 160 - off, now); }
                else { drawTapeScreen(from, off, now); drawTapeScreen(top, -160 + off, now); }
            }
            canvas.restore();
            // what's playing, along the bottom
            hi.w = 320;
            hi.h = 240;
            if (cur != null) {
                String bottom = cur.title + (ctl.player.isPlaying() ? "" : "  (paused)");
                float bw2 = hi.textW(bottom, 7, true);
                hi.small(bottom, 1 + Math.max(0, (158 - bw2) / 2), 231, 7, 0xFF767676, false, 158);
            }
        }

        hi.w = 320;
        hi.h = 240;
        String toast = ctl.toastText(now);
        if (toast != null) hi.toast(toast);
        char big = ctl.bigLetter(now);
        if (big != 0) hi.bigLetter(big);
        hi.setStyle(false);
        canvas.restore();
    }

    private void drawTapeScreen(Screen s, float dx, long now) {
        hi.c.save();
        hi.c.translate(dx * hi.u, 49 * hi.u);
        hi.w = 160;
        hi.h = 181;
        s.drawHi(hi, now);
        hi.c.restore();
    }

    private boolean fullMode;

    /** A screen that paints the whole LCD itself (the games), then any toast on top. */
    private void drawFull(Canvas canvas, long now) {
        float k = scale;
        float L = offX + lcd.left * k, T = offY + lcd.top * k, PW = lcd.width() * k, PH = lcd.height() * k;
        canvas.save();
        canvas.clipRect(L, T, L + PW, T + PH);
        canvas.translate(L, T);
        ctl.top().drawFull(canvas, PW, PH, now);
        String toast = ctl.toastText(now);
        if (toast != null) {
            hi.c = canvas;
            hi.u = PW / 320f;
            hi.w = 320;
            hi.h = PH / hi.u;
            hi.setStyle(false);
            hi.toast(toast);
        }
        canvas.restore();
    }

    private void drawHi(Canvas canvas, long now) {
        if (ctl.theme.tapeSkin) { drawTape(canvas, now); return; }
        float k = scale;
        float L = offX + lcd.left * k, T = offY + lcd.top * k, PW = lcd.width() * k, PH = lcd.height() * k;
        hi.u = PW / 320f;
        hi.c = canvas;
        float W = 320f, H = PH / hi.u;
        canvas.save();
        canvas.clipRect(L, T, L + PW, T + PH);
        canvas.translate(L, T);
        hi.w = W;
        hi.h = H;
        hi.backdrop();

        Screen top = ctl.top(), from = ctl.animFrom;
        float pr = 1;
        if (from != null) {
            pr = (now - ctl.animStart) / (float) Controller.ANIM_MS;
            if (pr >= 1) { ctl.animFrom = null; from = null; }
        }
        int playState = ctl.player.hasQueue() ? (ctl.player.isPlaying() ? 0 : 1) : -1;
        hi.statusBar(top.hiTitle != null ? top.hiTitle : top.title, playState, ctl.battery, ctl.charging);

        canvas.save();
        canvas.clipRect(0, Hi.STATUS * hi.u, PW, PH);
        if (from == null) drawHiScreen(top, 0, W, H, now);
        else {
            float e = 1 - (1 - pr) * (1 - pr), off = W * e;
            if (ctl.animDir > 0) { drawHiScreen(from, -off, W, H, now); drawHiScreen(top, W - off, W, H, now); }
            else { drawHiScreen(from, off, W, H, now); drawHiScreen(top, -W + off, W, H, now); }
        }
        canvas.restore();

        hi.w = W;
        hi.h = H;
        String toast = ctl.toastText(now);
        if (toast != null) hi.toast(toast);
        char big = ctl.bigLetter(now);
        if (big != 0) hi.bigLetter(big);
        canvas.restore();
    }

    private void drawHiScreen(Screen s, float dx, float W, float H, long now) {
        hi.c.save();
        hi.c.translate(dx * hi.u, Hi.STATUS * hi.u);
        hi.w = W;
        hi.h = H - Hi.STATUS;
        s.drawHi(hi, now);
        hi.c.restore();
    }

    private void drawLcd(long now) {
        Theme t = ctl.theme;
        int x = lcd.left, y = lcd.top, w = lcd.width(), hh = lcd.height();
        fillL(x - 3, y - 3, w + 6, hh + 6, t.bezel);
        fillL(x - 4, y - 4, w + 8, 1, t.bodyShadow);
        fillL(x - 4, y - 4, 1, hh + 8, t.bodyShadow);
        fillL(x - 4, y + hh + 3, w + 8, 1, t.bodyLight);
        fillL(x + w + 3, y - 4, 1, hh + 8, t.bodyLight);
        if (hiMode || fullMode) { fillL(x, y, w, hh, 0xFF000000); return; } // drawn later at full resolution

        lc.save();
        lc.clipRect(lcd);
        lc.translate(x, y);
        g.c = lc;
        g.t = t;
        g.w = w;
        g.h = hh;
        if (t.lcdBg2 != 0) lc.drawBitmap(lcdBitmap(t, w, hh), 0, 0, null);
        else g.fill(0, 0, w, hh, t.lcdBg);

        Screen top = ctl.top();
        Screen from = ctl.animFrom;
        float pr = 1;
        if (from != null) {
            pr = (now - ctl.animStart) / (float) Controller.ANIM_MS;
            if (pr >= 1) { ctl.animFrom = null; from = null; pr = 1; }
        }
        if (!top.fullScreen()) drawTitleBar(top.title, w);

        if (from == null) {
            drawScreen(top, 0, w, hh, now);
        } else {
            float e = 1 - (1 - pr) * (1 - pr);
            int off = Math.round(w * e);
            if (ctl.animDir > 0) {
                drawScreen(from, -off, w, hh, now);
                drawScreen(top, w - off, w, hh, now);
            } else {
                drawScreen(from, off, w, hh, now);
                drawScreen(top, -w + off, w, hh, now);
            }
        }
        g.w = w;
        g.h = hh;

        String toast = ctl.toastText(now);
        if (toast != null) {
            int tw = g.textW(toast) + 10;
            int tx = (w - tw) / 2, ty = hh - 20;
            g.fill(tx, ty, tw, 13, t.lcdHiBg);
            g.rect(tx, ty, tw, 13, t.lcdInk);
            g.text(toast, tx + 5, ty + 3, t.lcdHiInk);
        }
        char big = ctl.bigLetter(now);
        if (big != 0) {
            int bw = 34, bh = 40, bx = (w - bw) / 2, by = (hh - bh) / 2 + 5;
            g.fill(bx, by, bw, bh, t.lcdHiBg);
            g.rect(bx, by, bw, bh, t.lcdInk);
            g.textBig(String.valueOf(big), bx + 7, by + 6, t.lcdHiInk, 4);
        }
        if (t.scanlines) for (int yy = 0; yy < hh; yy += 2) g.fill(0, yy, w, 1, 0x30000000);
        lc.restore();
    }

    private void drawTitleBar(String title, int w) {
        Theme t = ctl.theme;
        int ink = t.lcdInk;
        if (ctl.player.hasQueue()) g.icon(ctl.player.isPlaying() ? Glyph.PLAY : Glyph.PAUSE, 3, 2, ink);
        int bx = w - 16;
        g.rect(bx, 2, 12, 7, ink);
        g.fill(bx + 12, 4, 1, 3, ink);
        int lvl = ctl.battery < 0 ? 100 : ctl.battery;
        g.fill(bx + 2, 4, Math.max(1, Math.round(8 * lvl / 100f)), 3, ink);
        int maxW = w - 2 * 20;
        int tw = Math.min(g.textW(title), maxW);
        g.textClip(title, (w - tw) / 2, 2, maxW, ink, 0);
        g.fill(0, 10, w, 1, ink);
    }

    private void drawScreen(Screen s, int dx, int w, int hh, long now) {
        int top = s.fullScreen() ? 0 : 12;
        lc.save();
        lc.clipRect(0, top, w, hh);
        lc.translate(dx, top);
        g.w = w;
        g.h = hh - top;
        s.draw(g, now);
        lc.restore();
    }

    private Controller.Btn zoneAt(float dx, float dy) {
        float d = (float) Math.hypot(dx, dy);
        if (d <= wIn) return Controller.Btn.SELECT;
        if (d > wR + 8) return null;
        double a = Math.toDegrees(Math.atan2(dy, dx));
        if (a >= -135 && a < -45) return Controller.Btn.MENU;
        if (a >= -45 && a < 45) return Controller.Btn.NEXT;
        if (a >= 45 && a < 135) return Controller.Btn.PLAY;
        return Controller.Btn.PREV;
    }

    /** Per-pixel wheel: bevelled ring with dithered texture, a gap, and a bevelled center button. */
    private void renderWheel() {
        Theme t = ctl.theme;
        wheelDirty = false;
        if (wheelBmp == null || wheelBmp.getWidth() != wheelSize)
            wheelBmp = Bitmap.createBitmap(wheelSize, wheelSize, Bitmap.Config.ARGB_8888);
        int[] px = new int[wheelSize * wheelSize];
        float c = wheelSize / 2f;
        for (int y = 0; y < wheelSize; y++) {
            for (int x = 0; x < wheelSize; x++) {
                float dx = x + 0.5f - c, dy = y + 0.5f - c;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                int col = 0;
                if (d <= wR) {
                    float nx = d > 0 ? dx / d : 0, ny = d > 0 ? dy / d : 0;
                    float lit = -(nx + ny) * 0.7071f; // light from top-left
                    if (d > wIn) {
                        boolean isPressed = pressed != null && pressed != Controller.Btn.SELECT && zoneAt(dx, dy) == pressed;
                        int base = isPressed ? t.wheelPressed : t.wheel;
                        if (d > wR - 2) col = lit > 0.25f ? t.wheelLight : lit < -0.25f ? t.wheelShadow : base;
                        else if (d < wIn + 2) col = lit > 0.25f ? t.wheelShadow : lit < -0.25f ? t.wheelLight : base;
                        else {
                            float tv = (1 - dy / wR) / 2; // lighter toward the top
                            col = BAYER[(y & 3) * 4 + (x & 3)] < tv * 5 && !isPressed ? t.wheelTex : base;
                        }
                    } else if (d > wC) {
                        col = t.gap;
                    } else {
                        boolean isPressed = pressed == Controller.Btn.SELECT;
                        int base = isPressed ? t.wheelPressed : t.center;
                        if (d > wC - 2) col = (lit > 0.25f) != isPressed ? t.centerLight : lit < -0.25f || isPressed ? t.centerShadow : base;
                        else col = base;
                    }
                }
                px[y * wheelSize + x] = col;
            }
        }
        wheelBmp.setPixels(px, 0, wheelSize, 0, 0, wheelSize, wheelSize);
    }

    private void drawWheelLabels(Theme t) {
        g.c = lc;
        g.t = t;
        float mid = (wR + wIn) / 2f;
        int cx = Math.round(wcx), cy = Math.round(wcy), m = Math.round(mid);
        String menu = "MENU";
        g.text(menu, cx - PixelFont.width(menu) / 2, cy - m - 3, t.wheelLabel);
        g.icon(Glyph.NEXT, cx + m - 4, cy - 3, t.wheelLabel);
        g.icon(Glyph.PREV, cx - m - 4, cy - 3, t.wheelLabel);
        g.icon(Glyph.PLAYPAUSE, cx - 5, cy + m - 3, t.wheelLabel);
        if (dragging) {
            int dx = (int) Math.round(wcx + Math.cos(dragAng) * mid), dy = (int) Math.round(wcy + Math.sin(dragAng) * mid);
            fillL(dx - 1, dy - 1, 3, 3, t.dragDot);
        }
    }

    // ---------------------------------------------------------------- input

    private final Runnable holdR = new Runnable() {
        @Override
        public void run() {
            if (!tracking || dragging || downZone == null) return;
            holdFired = true;
            ctl.hold(downZone);
            if (downZone == Controller.Btn.NEXT || downZone == Controller.Btn.PREV) h.postDelayed(repeatR, 220);
            invalidate();
        }
    };

    private final Runnable repeatR = new Runnable() {
        @Override
        public void run() {
            if (!tracking || !holdFired || downZone == null) return;
            ctl.holdRepeat(downZone);
            invalidate();
            h.postDelayed(this, 180);
        }
    };

    private void setPressed(Controller.Btn b) {
        if (pressed != b) {
            pressed = b;
            wheelDirty = true;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = (e.getX() - offX) / scale, y = (e.getY() - offY) / scale;
        float dx = x - wcx, dy = y - wcy;
        float d = (float) Math.hypot(dx, dy);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downZone = zoneAt(dx, dy);
                tracking = downZone != null;
                if (!tracking) return true;
                dragging = false;
                holdFired = false;
                downX = e.getX();
                downY = e.getY();
                lastAng = Math.atan2(dy, dx);
                accum = 0;
                setPressed(downZone);
                h.postDelayed(holdR, 500);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) return true;
                if (!dragging && !holdFired && downZone != Controller.Btn.SELECT
                        && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                    dragging = true;
                    h.removeCallbacks(holdR);
                    setPressed(null);
                    lastAng = Math.atan2(dy, dx);
                }
                if (dragging && d > wC * 0.7f) {
                    double a = Math.atan2(dy, dx);
                    double da = a - lastAng;
                    if (da > Math.PI) da -= 2 * Math.PI;
                    if (da < -Math.PI) da += 2 * Math.PI;
                    lastAng = a;
                    dragAng = a;
                    float deg = (float) Math.toDegrees(da);
                    ctl.rotate(deg);
                    accum += deg;
                    float step = 360f / ctl.ticksPerTurn;
                    while (accum >= step) { accum -= step; tick(1); }
                    while (accum <= -step) { accum += step; tick(-1); }
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                h.removeCallbacks(holdR);
                h.removeCallbacks(repeatR);
                if (tracking && !dragging && !holdFired && zoneAt(dx, dy) == downZone) ctl.press(downZone);
                endTouch();
                return true;
            case MotionEvent.ACTION_CANCEL:
                h.removeCallbacks(holdR);
                h.removeCallbacks(repeatR);
                endTouch();
                return true;
        }
        return true;
    }

    private void endTouch() {
        tracking = false;
        dragging = false;
        holdFired = false;
        downZone = null;
        setPressed(null);
        invalidate();
    }

    private void tick(int dir) {
        long now = SystemClock.uptimeMillis();
        tickTimes[(tickIdx++) & 15] = now;
        int n = 0;
        for (long tt : tickTimes) if (now - tt < 300) n++;
        int mult = 1;
        if (ctl.accel) {
            if (n >= 13) mult = 6;
            else if (n >= 9) mult = 3;
        }
        if (ctl.wheel(dir, mult, n >= 9)) ctl.feedbackTick();
    }

    /** Keyboard / D-pad wheel step (for testing without touch). */
    public void keyTick(int dir) {
        if (ctl.wheel(dir, 1, false)) ctl.feedbackTick();
        ctl.rotate(dir * 360f / ctl.ticksPerTurn);
        invalidate();
    }
}
