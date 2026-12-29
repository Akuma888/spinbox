package com.spinbox.player.ui;

import android.os.SystemClock;

import com.spinbox.player.model.Lyrics;
import com.spinbox.player.model.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * The playing song's words. Timed lyrics follow the song: spin to look around (it drifts back after a
 * few seconds) and Select to play from that line. Others just scroll. Otherwise Select moves on to
 * Now Playing's next wheel mode, and Menu goes back.
 */
public final class LyricsScreen extends Screen {
    private static final long BROWSE_MS = 5000;

    private static final class Row {
        final int line;
        final String text;
        Row(int line, String text) { this.line = line; this.text = text; }
    }

    private interface Width { float of(String s); }

    private final NowPlayingScreen np;
    private Track song;
    private Lyrics words, laidOut;
    private float laidOutFor;
    private List<Row> rows = new ArrayList<>();
    private int browse = -1, shown;
    private long browseAt;
    private float at = -1; // the row at the middle, eased
    private boolean moving;

    LyricsScreen(Controller ctl, NowPlayingScreen np) {
        super(ctl, "LYRICS");
        this.np = np;
        follow();
    }

    /** Switch to the playing song's lyrics when it changes. */
    private void follow() {
        Track t = ctl.player.current();
        if (t != song) {
            song = t;
            browse = -1;
            at = -1;
            shown = 0;
            title = t == null ? "LYRICS" : PixelFont.clean(t.title);
            hiTitle = t == null ? "Lyrics" : t.title;
        }
        words = t == null ? null : ctl.lyrics(t);
    }

    private boolean ready() { return words != null && !words.isEmpty(); }

    @Override
    public boolean onTick(int dir, int mult) {
        if (!ready()) return false;
        int from = browse >= 0 ? browse : words.timed ? Math.max(0, words.lineAt(ctl.player.position())) : shown;
        int to = Math.max(0, Math.min(words.lines.size() - 1, from + dir));
        browse = to;
        browseAt = SystemClock.uptimeMillis();
        return to != from;
    }

    @Override
    public void onSelect() {
        if (ready() && words.timed && browse >= 0) {
            ctl.player.seekTo(words.at.get(browse));
            browse = -1;
            return;
        }
        ctl.pop();
        np.afterLyrics();
    }

    @Override
    public boolean animating(long now) {
        return moving || words == null || ready() && words.timed && (browse >= 0 || ctl.player.isPlaying());
    }

    @Override public int frameMs(long now) { return moving ? 33 : 100; }

    /** Wrap the lines to the width. */
    private void layout(float width, Width w) {
        if (laidOut == words && laidOutFor == width) return;
        laidOut = words;
        laidOutFor = width;
        rows = new ArrayList<>();
        at = -1;
        for (int i = 0; i < words.lines.size(); i++) {
            StringBuilder b = new StringBuilder();
            for (String word : words.lines.get(i).split(" ")) {
                if (b.length() > 0 && w.of(b + " " + word) > width) {
                    rows.add(new Row(i, b.toString()));
                    b.setLength(0);
                }
                if (b.length() > 0) b.append(' ');
                b.append(word);
            }
            rows.add(new Row(i, b.toString()));
        }
    }

    /** The line to show in the middle: the one you spun to, else the one being sung. */
    private int focus(long now) {
        if (browse >= 0 && words.timed && now - browseAt > BROWSE_MS) browse = -1;
        shown = browse >= 0 ? browse : words.timed ? words.lineAt(ctl.player.position() + 200) : shown;
        return shown;
    }

    /** Ease towards that line; returns the (fractional) row to centre. half = rows above the middle. */
    private float ease(int line, float half) {
        float target = 0;
        int n = 0;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).line == line) { target += i; n++; }
        target = n == 0 ? 0 : target / n;
        if (!words.timed && target < half) { // untimed: a plain page, starting at its top
            target = Math.min(half, Math.max(0, rows.size() - 1));
            if (browse < 0) shown = rows.get(Math.round(target)).line;
        }
        if (at < 0) at = target;
        at += (target - at) * 0.25f;
        moving = Math.abs(target - at) > 0.02f;
        if (!moving) at = target;
        return at;
    }

    private String status() {
        return song == null ? "Nothing playing" : words == null ? "Loading lyrics" : "No lyrics for this song";
    }

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        follow();
        float fs = h.tape ? 11.5f : 18, row = h.tape ? 15 : 25, m = h.tape ? 5 : 14;
        if (!ready()) { h.textCenter(status(), h.h / 2 - 10, fs, h.dim, false); return; }
        layout(h.w - 2 * m, s -> h.textW(s, fs, true));
        int line = focus(now);
        float mid = ease(line, h.h / row / 2 - 0.7f), cy = h.h / 2 - row / 2;
        for (int i = 0; i < rows.size(); i++) {
            float y = cy + (i - mid) * row;
            if (y < -row || y > h.h) continue;
            Row r = rows.get(i);
            boolean on = r.line == line && words.timed;
            String s = r.text.isEmpty() && on ? "♪" : r.text;
            h.textCenter(s, y, fs, on || !words.timed ? h.ink : h.tape ? 0xFFA8A8A8 : Hi.FAINT, on);
        }
    }

    @Override
    public void draw(Gfx g, long now) {
        follow();
        Theme t = g.t;
        if (!ready()) { g.textCenter(PixelFont.clean(status()), g.h / 2 - 4, t.lcdDim); return; }
        layout(g.w - 6, s -> g.textW(PixelFont.clean(s)));
        int line = focus(now), row = ListScreen.ROW;
        float mid = ease(line, g.h / (float) row / 2 - 0.7f);
        int cy = g.h / 2 - row / 2;
        for (int i = 0; i < rows.size(); i++) {
            int y = Math.round(cy + (i - mid) * row);
            if (y < -row || y > g.h) continue;
            Row r = rows.get(i);
            boolean on = r.line == line && words.timed;
            if (r.text.isEmpty()) { // an instrumental stretch
                if (on) g.textCenter("*  *  *", y + 2, t.lcdInk);
                continue;
            }
            if (on) g.fill(0, y, g.w, row, t.lcdHiBg);
            g.textCenter(PixelFont.clean(r.text), y + 2, on ? t.lcdHiInk : words.timed ? t.lcdDim : t.lcdInk);
        }
    }
}
