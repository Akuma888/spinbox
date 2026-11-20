package com.spinbox.player.games;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.os.SystemClock;

import com.spinbox.player.model.Track;
import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.Gfx;
import com.spinbox.player.ui.NowPlayingScreen;
import com.spinbox.player.ui.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared game host, drawn at the screen's full resolution: a Now Playing ticker, title screen with
 * high scores, pause card (Menu), game over and 3-letter initials. Music keeps playing throughout;
 * Play/Pause and Next/Prev stay music controls. Games draw into the field (g.W x g.H units, 320 wide)
 * and get particles, floating score pops, screen shake and colour flashes for free.
 */
public abstract class GameScreen extends Screen {
    protected enum State { TITLE, PLAYING, PAUSED, OVER, INITIALS }

    static final float TICKER = 17;
    static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFB9C2E6, FAINT = 0x66B9C2E6;

    protected State state = State.TITLE;
    protected int score;
    /** The field's size in units (320 x whatever the screen's shape gives), valid from the first frame. */
    protected float fw = 320, fh = 220;
    protected final Particles parts = new Particles();

    private final String key;
    private final Fx fx = new Fx();
    private long lastFrame, stateAt, songAt;
    private Track lastSong;
    private int pauseSel;
    private final char[] initials = {'A', 'A', 'A'};
    private int initPos;
    private final List<String[]> scores = new ArrayList<>(); // {initials, score}

    private static final class Pop { String text; float x, y, t; int color; float size; }
    private final ArrayList<Pop> pops = new ArrayList<>();
    private float shakeT, shakeAmt, flashT;
    private int flashColor;

    protected GameScreen(Controller ctl, String title, String key) {
        super(ctl, title);
        this.key = key;
        loadScores();
    }

    // ---- the game's part ----
    protected abstract void reset();
    /** Called each frame while PLAYING (and OVER, so falling bits can finish). */
    protected abstract void update(float dt);
    /** Draw the play field, g.W x g.H units. */
    protected abstract void render(Fx g, long now);
    /** The game's backdrop (also shown behind the title screen). */
    protected abstract void background(Fx g, long now);
    protected abstract String[] howTo();
    /** The game's colours: accent for highlights, accent2 the other end of its gradients. */
    protected abstract int accent();
    protected int accent2() { return WHITE; }
    protected boolean gameTick(int dir) { return false; }
    protected void gameRotate(float deg) {}
    protected void gameSelect() {}

    protected void gameOver() {
        if (state != State.PLAYING) return;
        state = State.OVER;
        stateAt = SystemClock.uptimeMillis();
        ctl.haptics.heavy();
        if (ctl.gameSounds) ctl.sound.boom();
    }

    protected void sfx(float pitch) { if (ctl.gameSounds) ctl.sound.blip(pitch); }
    protected void tap() { ctl.haptics.tick(); }
    protected void thump() { ctl.haptics.heavy(); }

    /** A floating "+25" that drifts up and fades. */
    protected void pop(String text, float x, float y, int color) { pop(text, x, y, color, 13); }

    protected void pop(String text, float x, float y, int color, float size) {
        Pop p = new Pop();
        p.text = text; p.x = x; p.y = y; p.color = color; p.size = size;
        pops.add(p);
    }

    protected void shake(float amount) { shakeAmt = Math.max(shakeAmt * (shakeT > 0 ? 1 : 0), amount); shakeT = 0.3f; }

    protected void flash(int color) { flashColor = color; flashT = 1; }

    // ---- Screen ----

    @Override public boolean fullScreen() { return true; }
    @Override public boolean animating(long now) { return true; }
    @Override public int frameMs(long now) { return 0; }
    @Override public boolean drawsFull() { return true; }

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
    /** A choice shown on the title screen (spin to change), e.g. "80s"; null for none. */
    protected String titleOption() { return null; }
    /** A small line above the option, e.g. what spinning does. */
    protected String titleHint() { return null; }
    /** False (with titleOption explaining why) to refuse starting. */
    protected boolean canStart() { return true; }
    protected void gameSelectHold() {}

    @Override
    public void onRotate(float degrees) {
        if (state == State.PLAYING) gameRotate(degrees);
    }

    @Override
    public void onSelect() {
        long now = SystemClock.uptimeMillis();
        switch (state) {
            case TITLE:
                if (!canStart()) return;
                score = 0;
                parts.clear();
                pops.clear();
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

    /** Never used: games always draw at full resolution (drawFull). */
    @Override
    public final void draw(Gfx g, long now) { g.fill(0, 0, g.w, g.h, 0xFF000000); }

    @Override
    public final void drawFull(Canvas c, float pw, float ph, long now) {
        Fx g = fx;
        g.c = c;
        g.u = pw / 320f;
        g.W = 320;
        g.H = ph / g.u;
        float dt = lastFrame == 0 ? 0 : Math.min(50, now - lastFrame) / 1000f;
        lastFrame = now;

        c.drawColor(0xFF070A18);
        fw = 320;
        fh = g.H - TICKER;
        g.save();
        g.translate(0, TICKER);
        g.clip(0, 0, fw, fh);
        g.H = fh;
        boolean live = state == State.PLAYING || state == State.OVER;
        if (live) {
            update(dt);
            parts.update(dt);
            for (int i = pops.size() - 1; i >= 0; i--) {
                Pop p = pops.get(i);
                p.t += dt;
                p.y -= 22 * dt;
                if (p.t > 1.1f) pops.remove(i);
            }
            shakeT = Math.max(0, shakeT - dt);
            flashT = Math.max(0, flashT - dt * 3);
        }

        background(g, now);
        switch (state) {
            case TITLE: drawTitle(g, now); break;
            case INITIALS: drawInitials(g, now); break;
            default: {
                g.save();
                if (shakeT > 0) {
                    float k = shakeAmt * shakeT / 0.3f;
                    g.translate((float) (Math.random() - 0.5) * 2 * k, (float) (Math.random() - 0.5) * 2 * k);
                }
                render(g, now);
                parts.draw(g);
                for (Pop p : pops) {
                    float a = p.t < 0.75f ? 1 : 1 - (p.t - 0.75f) / 0.35f;
                    float sc = p.t < 0.12f ? 0.6f + p.t / 0.12f * 0.4f : 1;
                    g.textShadow(p.text, p.x, p.y, p.size * sc, Fx.alpha(p.color, a), Fx.BLACK, 0);
                }
                g.restore();
                if (flashT > 0) g.rect(0, 0, fw, fh, Fx.alpha(flashColor, flashT * 0.35f));
                if (state == State.PAUSED) drawPause(g);
                else if (state == State.OVER) drawOver(g, now);
            }
        }
        g.restore();
        g.H = fh + TICKER;
        drawTicker(g, now);
    }

    // ---- the host's screens ----

    private void drawTicker(Fx g, long now) {
        Track s = ctl.player.current();
        if (s != lastSong) { lastSong = s; songAt = now; }
        g.rect(0, 0, 320, TICKER, 0xFF0C1022);
        g.rect(0, TICKER - 1, 320, 1, Fx.alpha(accent(), 0.35f));
        float cy = TICKER / 2, x = 8;
        if (s != null) {
            if (ctl.player.isPlaying()) { // little equaliser
                for (int i = 0; i < 3; i++) {
                    float h = 3 + 4.5f * Math.abs((float) Math.sin(now / (150.0 + i * 40) + i));
                    g.round(x + i * 3.2f, cy + 4 - h, 2.2f, h, 1, accent());
                }
            } else {
                g.round(x, cy - 4, 2.4f, 8, 1, SOFT);
                g.round(x + 4.4f, cy - 4, 2.4f, 8, 1, SOFT);
            }
            x = 22;
            g.textScroll(s.title + "  ·  " + s.artist, x, cy, 320 - x - 8, 9, SOFT, Fx.MEDIUM, now - songAt);
        } else {
            g.text("No music playing", x, cy, 9, FAINT, Fx.MEDIUM, -1);
        }
    }

    private void drawTitle(Fx g, long now) {
        g.rect(0, 0, fw, fh, 0x99070A18);
        float y = Math.max(28, fh * 0.13f);
        String name = title;
        float size = Math.min(34, 34 * 290 / Math.max(1, g.textW(name, 34, Fx.BLACK)));
        g.text(name, 160 + 1.5f, y + 2.5f, size, 0x88000000, Fx.BLACK, 0);
        g.textGrad(name, 160, y, size, accent(), accent2(), Fx.BLACK);
        y += size * 0.62f + 10;
        for (String line : howTo()) {
            g.text(line, 160, y, 11, SOFT, Fx.MEDIUM, 0);
            y += 15;
        }
        String opt = titleOption();
        float bottom = fh - 22 - (opt != null ? (titleHint() != null ? 52 : 36) : 0);

        // high scores card
        y += 6;
        int rows = Math.min(scores.size(), (int) ((bottom - y - 26) / 14));
        if (rows > 0 || scores.isEmpty()) {
            float ch = 24 + Math.max(1, rows) * 14;
            if (y + ch <= bottom) {
                g.round(70, y, 180, ch, 10, 0x14FFFFFF);
                g.roundStroke(70, y, 180, ch, 10, 1, 0x22FFFFFF);
                g.text("HIGH SCORES", 160, y + 12, 9, accent(), Fx.BOLD, 0);
                if (scores.isEmpty()) g.text("No scores yet", 160, y + 27, 10, FAINT, Fx.MEDIUM, 0);
                for (int i = 0; i < rows; i++) {
                    String[] e = scores.get(i);
                    float ry = y + 27 + i * 14;
                    int col = i == 0 ? WHITE : SOFT;
                    g.text((i + 1) + ".", 92, ry, 11, FAINT, Fx.BOLD, -1);
                    g.text(e[0], 112, ry, 11, col, Fx.BOLD, -1);
                    g.text(e[1], 228, ry, 11, col, Fx.BLACK, 1);
                }
            }
        }

        if (opt != null) {
            float ow = Math.min(280, g.textW(opt, 13, Fx.BOLD) + 56), oy = fh - 56;
            String hint = titleHint();
            if (hint != null) g.textFit(hint, 160, oy - 9, 290, 8.5f, SOFT, Fx.MEDIUM, 0);
            g.roundHGrad(160 - ow / 2, oy, ow, 26, 13, accent(), Fx.mix(accent(), accent2(), 0.5f));
            g.textFit(opt, 160, oy + 13, ow - 44, 13, 0xFF0A0D1C, Fx.BOLD, 0);
            g.text("‹", 160 - ow / 2 + 12, oy + 12, 17, 0xFF0A0D1C, Fx.BLACK, 0);
            g.text("›", 160 + ow / 2 - 12, oy + 12, 17, 0xFF0A0D1C, Fx.BLACK, 0);
        }
        float a = 0.55f + 0.45f * (float) Math.sin(now / 260.0);
        g.text(canStart() ? "Press Select to play" : "", 160, fh - 15, 12, Fx.alpha(WHITE, a), Fx.BOLD, 0);
    }

    private void card(Fx g, float x, float y, float w, float h) {
        g.round(x + 2, y + 4, w, h, 16, 0x66000000);
        g.roundGrad(x, y, w, h, 16, 0xF2202748, 0xF2141932);
        g.roundStroke(x, y, w, h, 16, 1.2f, Fx.alpha(accent(), 0.55f));
    }

    private void drawPause(Fx g) {
        g.rect(0, 0, fw, fh, 0xAA05070F);
        String[] opts = {"Resume", "Now Playing", "Quit"};
        float w = 180, h = 136, x = 160 - w / 2, y = fh / 2 - h / 2;
        card(g, x, y, w, h);
        g.text("Paused", 160, y + 22, 16, WHITE, Fx.BLACK, 0);
        for (int i = 0; i < 3; i++) {
            float ry = y + 42 + i * 30;
            boolean s = i == pauseSel;
            if (s) g.roundHGrad(x + 12, ry, w - 24, 26, 13, accent(), Fx.mix(accent(), accent2(), 0.5f));
            g.text(opts[i], 160, ry + 13, 13, s ? 0xFF0A0D1C : SOFT, Fx.BOLD, 0);
        }
    }

    private void drawOver(Fx g, long now) {
        float t = Math.min(1, (now - stateAt) / 350f);
        g.rect(0, 0, fw, fh, Fx.alpha(0xFF05070F, 0.7f * t));
        float w = 210, h = 128, x = 160 - w / 2, y = fh / 2 - h / 2 + (1 - t) * 30;
        card(g, x, y, w, h);
        g.text("GAME OVER", 160, y + 26, 22, WHITE, Fx.BLACK, 0);
        g.text("SCORE", 160, y + 52, 9, FAINT, Fx.BOLD, 0);
        g.textGrad(String.valueOf(score), 160, y + 74, 28, accent(), accent2(), Fx.BLACK);
        if (now - stateAt > 700) {
            boolean best = qualifies(score);
            float a = 0.5f + 0.5f * (float) Math.sin(now / 200.0);
            g.text(best ? "New high score!" : "Press Select", 160, y + 106, 12,
                    best ? Fx.alpha(accent(), 0.6f + 0.4f * a) : Fx.alpha(SOFT, a), Fx.BOLD, 0);
        }
    }

    private void drawInitials(Fx g, long now) {
        g.rect(0, 0, fw, fh, 0x99070A18);
        float y = Math.max(26, fh * 0.14f);
        g.textGrad("New high score!", 160, y, 22, accent(), accent2(), Fx.BLACK);
        g.text(String.valueOf(score), 160, y + 28, 18, WHITE, Fx.BLACK, 0);
        float sw = 46, sh = 58, gap = 12, x0 = 160 - (3 * sw + 2 * gap) / 2, sy = y + 52;
        for (int i = 0; i < 3; i++) {
            float x = x0 + i * (sw + gap);
            boolean cur = i == initPos;
            if (cur) {
                g.glow(x + sw / 2, sy + sh / 2, sw, Fx.alpha(accent(), 0.35f));
                g.roundGrad(x, sy, sw, sh, 10, accent(), Fx.mix(accent(), accent2(), 0.6f));
            } else g.round(x, sy, sw, sh, 10, 0x22FFFFFF);
            g.text(String.valueOf(initials[i]), x + sw / 2, sy + sh / 2, 34, cur ? 0xFF0A0D1C : WHITE, Fx.BLACK, 0);
        }
        g.text("Spin to pick a letter", 160, sy + sh + 20, 11, SOFT, Fx.MEDIUM, 0);
        g.text("Select for the next one", 160, sy + sh + 35, 11, FAINT, Fx.MEDIUM, 0);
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

    // ---- shared backdrop pieces ----

    private static final float[] STARS = new float[180];
    static {
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < STARS.length; i += 3) {
            STARS[i] = r.nextFloat();
            STARS[i + 1] = r.nextFloat();
            STARS[i + 2] = r.nextFloat();
        }
    }

    /** A twinkling starfield across the field; drift scrolls it slowly sideways. */
    static void stars(Fx g, long now, float drift, float bright) {
        for (int i = 0; i < STARS.length; i += 3) {
            float z = STARS[i + 2];
            float x = (STARS[i] * 340 + now / 1000f * drift * (0.3f + z)) % 340 - 10;
            float y = STARS[i + 1] * g.H;
            float tw = 0.45f + 0.55f * (float) Math.abs(Math.sin(now / (500.0 + z * 900) + i));
            g.circle(x, y, 0.45f + z * 0.9f, Fx.alpha(0xFFDDE6FF, bright * tw * (0.35f + z * 0.65f)));
        }
    }
}
