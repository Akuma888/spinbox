package com.spinbox.player.games;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;

import com.spinbox.player.model.Track;
import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.Gfx;
import com.spinbox.player.ui.Glyph;
import com.spinbox.player.ui.NowPlayingScreen;
import com.spinbox.player.ui.PixelFont;
import com.spinbox.player.ui.Screen;
import com.spinbox.player.ui.Theme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Shared game host: full-LCD screen with a Now Playing ticker, title screen with high scores,
 * pause overlay (Menu), game over and 3-letter initials entry. Music keeps playing throughout;
 * Play/Pause and Next/Prev stay music controls.
 */
public abstract class GameScreen extends Screen {
    protected enum State { TITLE, PLAYING, PAUSED, OVER, INITIALS }

    protected static final int TICKER = 10;
    protected State state = State.TITLE;
    protected int score;
    protected Theme t;

    private final String key;
    private long lastFrame, stateAt, songAt;
    private Track lastSong;
    private int pauseSel;
    private final char[] initials = {'A', 'A', 'A'};
    private int initPos;
    private final List<String[]> scores = new ArrayList<>(); // {initials, score}

    // pixel buffer for the play field
    protected int[] buf;
    protected int bw, bh;
    private Bitmap bufBmp;

    protected GameScreen(Controller ctl, String title, String key) {
        super(ctl, title);
        this.key = key;
        loadScores();
    }

    // ---- the game's part ----
    protected abstract void reset();
    /** Called each frame while PLAYING (and OVER, so falling bits can finish). */
    protected abstract void update(float dt);
    /** Draw the field: fill buf (bw x bh) and/or draw on g (g.w x g.h = field size). */
    protected abstract void render(Gfx g, long now);
    protected abstract String[] howTo();
    protected boolean gameTick(int dir) { return false; }
    protected void gameRotate(float deg) {}
    protected void gameSelect() {}

    protected void gameOver() {
        if (state != State.PLAYING) return;
        state = State.OVER;
        stateAt = android.os.SystemClock.uptimeMillis();
        ctl.haptics.heavy();
        if (ctl.gameSounds) ctl.sound.boom();
    }

    protected void sfx(float pitch) { if (ctl.gameSounds) ctl.sound.blip(pitch); }
    protected void tap() { ctl.haptics.tick(); }
    protected void thump() { ctl.haptics.heavy(); }

    // ---- Screen ----

    @Override public boolean fullScreen() { return true; }
    @Override public boolean animating(long now) { return true; }
    @Override public int frameMs(long now) { return 0; }

    @Override
    public void onShown() {
        lastFrame = 0;
    }

    @Override
    public void onHidden() {
        if (state == State.PLAYING) { state = State.PAUSED; pauseSel = 0; }
    }

    @Override
    public boolean onMenu() {
        switch (state) {
            case PLAYING: state = State.PAUSED; pauseSel = 0; return true;
            case PAUSED: state = State.PLAYING; return true;
            case INITIALS: saveScore(); return true;
            default: return false;
        }
    }

    @Override
    public boolean onTick(int dir, int mult) {
        switch (state) {
            case PLAYING: return gameTick(dir);
            case PAUSED: {
                int n = Math.max(0, Math.min(2, pauseSel + dir));
                if (n == pauseSel) return false;
                pauseSel = n;
                return true;
            }
            case INITIALS: {
                int c = initials[initPos] - 'A';
                c = ((c + dir) % 26 + 26) % 26;
                initials[initPos] = (char) ('A' + c);
                return true;
            }
            case TITLE: return titleTick(dir);
            default: return false;
        }
    }

    @Override
    public void onSelectHold() {
        if (state == State.PLAYING) gameSelectHold();
    }

    /** Wheel on the title screen (e.g. to pick a mode). */
    protected boolean titleTick(int dir) { return false; }
    /** A line shown on the title screen above PRESS SELECT, e.g. "< 90S >"; null for none. */
    protected String titleOption() { return null; }
    /** False (with titleOption explaining why) to refuse starting. */
    protected boolean canStart() { return true; }
    protected void gameSelectHold() {}

    @Override
    public void onRotate(float degrees) {
        if (state == State.PLAYING) gameRotate(degrees);
    }

    @Override
    public void onSelect() {
        long now = android.os.SystemClock.uptimeMillis();
        switch (state) {
            case TITLE:
                if (!canStart()) return;
                score = 0;
                reset();
                state = State.PLAYING;
                lastFrame = 0;
                break;
            case PLAYING:
                gameSelect();
                break;
            case PAUSED:
                if (pauseSel == 0) state = State.PLAYING;
                else if (pauseSel == 1) ctl.push(new NowPlayingScreen(ctl));
                else state = State.TITLE;
                break;
            case OVER:
                if (now - stateAt < 700) return;
                if (qualifies(score)) { state = State.INITIALS; initPos = 0; }
                else state = State.TITLE;
                break;
            case INITIALS:
                initPos++;
                if (initPos >= 3) saveScore();
                break;
        }
    }

    @Override
    public final void draw(Gfx g, long now) {
        t = g.t;
        float dt = lastFrame == 0 ? 0 : Math.min(50, now - lastFrame) / 1000f;
        lastFrame = now;
        drawTicker(g, now);

        int ow = g.w, oh = g.h;
        g.c.save();
        g.c.translate(0, TICKER);
        g.c.clipRect(0, 0, ow, oh - TICKER);
        g.h = oh - TICKER;
        ensureBuffer(g.w, g.h);
        if (state == State.PLAYING || state == State.OVER) update(dt);
        switch (state) {
            case TITLE: drawTitle(g, now); break;
            case PLAYING: render(g, now); break;
            case PAUSED: render(g, now); drawPause(g); break;
            case OVER: render(g, now); drawOver(g, now); break;
            case INITIALS: drawInitials(g, now); break;
        }
        g.c.restore();
        g.w = ow;
        g.h = oh;
    }

    private void drawTicker(Gfx g, long now) {
        Track s = ctl.player.current();
        if (s != lastSong) { lastSong = s; songAt = now; }
        String text = s == null ? "NO MUSIC - PICK SOME IN MUSIC" : PixelFont.clean(s.title + " - " + s.artist);
        int x = 3;
        if (s != null) { g.icon(ctl.player.isPlaying() ? Glyph.PLAY : Glyph.PAUSE, 3, 1, t.lcdDim); x = 11; }
        int maxW = g.w - x - 3;
        g.textClip(text, x, 1, maxW, t.lcdDim, Gfx.marquee(g.textW(text), maxW, now - songAt));
        g.fill(0, TICKER - 1, g.w, 1, t.lcdDim);
    }

    private void drawTitle(Gfx g, long now) {
        String name = PixelFont.clean(title);
        int scale = g.textW(name) * 2 + 8 <= g.w ? 2 : 1;
        int y = 4;
        g.textBig(name, (g.w - g.textW(name) * scale) / 2, y, t.lcdInk, scale);
        y += 7 * scale + 6;
        for (String line : howTo()) {
            g.textCenter(PixelFont.clean(line), y, t.lcdDim);
            y += 9;
        }
        y += 4;
        if (y + 12 < g.h) {
            g.textCenter("HIGH SCORES", y, t.lcdInk);
            y += 10;
            for (int i = 0; i < scores.size() && y + 8 < g.h - (titleOption() != null ? 24 : 12); i++, y += 9) {
                String[] e = scores.get(i);
                g.textCenter((i + 1) + " " + e[0] + " " + pad(e[1], 6), y, t.lcdInk);
            }
        }
        String opt = titleOption();
        if (opt != null) {
            String o = PixelFont.clean(opt);
            int w = g.textW(o) + 8;
            g.fill((g.w - w) / 2, g.h - 22, w, 11, t.lcdHiBg);
            g.textCenter(o, g.h - 20, t.lcdHiInk);
        }
        if ((now / 500) % 2 == 0) g.textCenter("PRESS SELECT", g.h - 9, t.lcdInk);
    }

    private void drawPause(Gfx g) {
        String[] opts = {"RESUME", "NOW PLAYING", "QUIT"};
        int bw2 = 80, bh2 = 46, x = (g.w - bw2) / 2, y = (g.h - bh2) / 2;
        g.fill(x, y, bw2, bh2, t.lcdBg);
        g.rect(x, y, bw2, bh2, t.lcdInk);
        g.text("PAUSED", x + (bw2 - g.textW("PAUSED")) / 2, y + 3, t.lcdInk);
        for (int i = 0; i < 3; i++) {
            int ry = y + 13 + i * 10;
            boolean s = i == pauseSel;
            if (s) g.fill(x + 2, ry, bw2 - 4, 10, t.lcdHiBg);
            g.text(opts[i], x + (bw2 - g.textW(opts[i])) / 2, ry + 2, s ? t.lcdHiInk : t.lcdInk);
        }
    }

    private void drawOver(Gfx g, long now) {
        int bw2 = 90, bh2 = 36, x = (g.w - bw2) / 2, y = (g.h - bh2) / 2;
        g.fill(x, y, bw2, bh2, t.lcdHiBg);
        g.rect(x, y, bw2, bh2, t.lcdInk);
        g.text("GAME OVER", x + (bw2 - g.textW("GAME OVER")) / 2, y + 4, t.lcdHiInk);
        String sc = "SCORE " + score;
        g.text(sc, x + (bw2 - g.textW(sc)) / 2, y + 14, t.lcdHiInk);
        if (now - stateAt > 700 && (now / 500) % 2 == 0) {
            String hint = qualifies(score) ? "NEW HIGH SCORE!" : "SELECT";
            g.text(hint, x + (bw2 - g.textW(hint)) / 2, y + 25, t.lcdHiInk);
        }
    }

    private void drawInitials(Gfx g, long now) {
        g.textCenter("NEW HIGH SCORE", 6, t.lcdInk);
        g.textCenter(String.valueOf(score), 18, t.lcdInk);
        int x0 = (g.w - (3 * 18 - 4)) / 2, y = 34;
        for (int i = 0; i < 3; i++) {
            int x = x0 + i * 18;
            boolean cur = i == initPos;
            if (cur) g.fill(x - 2, y - 2, 14 + 4, 14 + 4 + 2, t.lcdHiBg);
            g.textBig(String.valueOf(initials[i]), x + 2, y, cur ? t.lcdHiInk : t.lcdInk, 2);
        }
        g.textCenter("SPIN TO PICK", y + 26, t.lcdDim);
        g.textCenter("SELECT FOR NEXT", y + 35, t.lcdDim);
    }

    // ---- pixel buffer ----

    private void ensureBuffer(int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (buf == null || bw != w || bh != h) {
            bw = w;
            bh = h;
            buf = new int[w * h];
            bufBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }
    }

    protected void clear(int c) { Arrays.fill(buf, c); }

    protected void px(int x, int y, int c) {
        if (x >= 0 && y >= 0 && x < bw && y < bh) buf[y * bw + x] = c;
    }

    protected void box(int x, int y, int w, int h, int c) {
        int x0 = Math.max(0, x), y0 = Math.max(0, y), x1 = Math.min(bw, x + w), y1 = Math.min(bh, y + h);
        for (int yy = y0; yy < y1; yy++) Arrays.fill(buf, yy * bw + x0, Math.max(yy * bw + x0, yy * bw + x1), c);
    }

    protected void blit(Gfx g) {
        bufBmp.setPixels(buf, 0, bw, 0, 0, bw, bh);
        g.c.drawBitmap(bufBmp, 0, 0, null);
    }

    // ---- high scores ----

    private SharedPreferences prefs() {
        return ctl.view().getContext().getSharedPreferences("scores", Context.MODE_PRIVATE);
    }

    private void loadScores() {
        scores.clear();
        String raw = prefs().getString(key, "");
        for (String e : raw.split(",")) {
            String[] kv = e.split(":");
            if (kv.length == 2) scores.add(kv);
        }
    }

    private boolean qualifies(int s) {
        return s > 0 && (scores.size() < 5 || s > Integer.parseInt(scores.get(scores.size() - 1)[1]));
    }

    private void saveScore() {
        String[] e = {new String(initials), String.valueOf(score)};
        int i = 0;
        while (i < scores.size() && Integer.parseInt(scores.get(i)[1]) >= score) i++;
        scores.add(i, e);
        while (scores.size() > 5) scores.remove(scores.size() - 1);
        StringBuilder b = new StringBuilder();
        for (String[] s : scores) { if (b.length() > 0) b.append(','); b.append(s[0]).append(':').append(s[1]); }
        prefs().edit().putString(key, b.toString()).apply();
        state = State.TITLE;
    }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = s.length(); i < n; i++) b.append(' ');
        return b.append(s).toString();
    }
}
