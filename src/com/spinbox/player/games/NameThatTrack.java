package com.spinbox.player.games;

import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.MediaPlayer;

import com.spinbox.player.model.Artist;
import com.spinbox.player.model.Track;
import com.spinbox.player.play.StreamSource;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.ui.Controller;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Name That Track: a clip from your own Plex library plays; spin to the right title and press Select.
 * Ten rounds, faster answers score more. Modes: whole library, a decade, or one of your playlists.
 *
 * Clips are MP3s the server starts making partway into the song (no seeking through the original
 * file), fed through StreamSource like normal playback. The answer clock only runs while you can
 * actually hear the clip, a clip that won't play is swapped for another song, and the next round's
 * clip loads while you answer. It pauses your music while it plays and resumes it when you leave.
 */
public final class NameThatTrack extends GameScreen {
    private static final int ROUNDS = 10;
    private static final float CLIP_S = 10, ANSWER_S = 12, REVEAL_S = 3.4f, LOAD_TIMEOUT_S = 15;

    private static final String[] RIGHT = {
            "Nailed it!", "Golden ears!", "You know your stuff!", "Too easy!", "Record-store clerk energy!",
            "Certified music nerd.", "Encore! Encore!", "Chef's kiss.", "Did you write this one?", "Flawless."};
    private static final String[] FAST = {"Lightning fast!", "Before the chorus, even!", "Speed run!", "Instant classic!"};
    private static final String[] WRONG = {
            "Nope. Not even close.", "Bold guess. Wrong, but bold.", "Your Plex library is disappointed.",
            "Were your earbuds in?", "That's a different song, friend.", "The artist felt that one.",
            "Swing and a miss!", "Close! (It wasn't close.)", "Somewhere, a DJ just sighed.",
            "Have you met your own music?", "Wrong, but we still like you.", "Is that your final answer? Oof.",
            "Plot twist: no.", "That one's going in the blooper reel."};
    private static final String[] TIMEOUT = {
            "Hello? Anyone home?", "Time's up! Too busy vibing?", "The clock wins this round.",
            "Asleep at the click wheel.", "Still thinking? The song left."};

    private static final class Clip {
        Track t;
        MediaPlayer mp;
        StreamSource src;
        boolean prepared, started, failed;
    }

    private final List<String[]> modes = new ArrayList<>(); // {label, kind, value}
    private int mode;
    private boolean playlistsLoaded;

    private final Random rnd = new Random();
    private List<Track> pool, remaining;
    private String loadError, note;
    private int round, correct, sel, chosen, rightCount, streak, fails, seq, lastPoints;
    private final String[] choices = new String[4];
    private Track answer;
    private int phase; // 0 loading songs, 1 asking, 2 reveal
    private float waitT, heard, revealT;
    private boolean audible;
    private String verdict;
    private int verdictColor;
    private boolean musicWasPlaying;
    private Clip cur, next;

    public NameThatTrack(Controller ctl) {
        super(ctl, "NAME THAT TRACK", "namethattrack");
        modes.add(new String[]{"Whole library", "all", ""});
        for (int d = 1960; d <= 2020; d += 10)
            modes.add(new String[]{d + "s", "decade", String.valueOf(d)});
    }

    @Override protected int accent() { return 0xFFFF5AD9; }
    @Override protected int accent2() { return 0xFFFFB04D; }

    @Override
    protected String[] howTo() {
        return new String[]{"Hear a clip from your library", "Spin to the title, Select to answer", "Faster answers score more"};
    }

    // ---- title screen: pick a mode ----

    @Override
    public void onShown() {
        super.onShown();
        if (!playlistsLoaded && ctl.library() != null) {
            playlistsLoaded = true;
            PlexLibrary lib = ctl.library();
            ctl.async(lib::playlists, (List<Artist> pls) -> {
                for (Artist p : pls) modes.add(new String[]{"Playlist: " + p.title, "playlist", p.ratingKey});
            }, e -> playlistsLoaded = false); // try again next time
        }
    }

    @Override
    protected boolean titleTick(int dir) {
        if (!playlistsLoaded) onShown(); // the first try failed: ask again
        mode = (mode + dir + modes.size()) % modes.size();
        return true;
    }

    @Override
    protected String titleHint() {
        int n = modes.size() - 8;
        return n > 0 ? "Spin to pick: library, a decade or one of " + n + " playlists" : "Spin to pick the whole library or a decade";
    }

    @Override
    protected String titleOption() {
        if (cur != null || next != null) releaseAll(); // came back to the title from the pause menu
        if (ctl.library() == null) return "Sign in to Plex first";
        return modes.get(mode)[0];
    }

    @Override
    protected boolean canStart() { return ctl.library() != null; }

    // ---- game ----

    @Override
    protected void reset() {
        round = 0;
        rightCount = 0;
        streak = 0;
        fails = 0;
        pool = null;
        loadError = null;
        note = null;
        phase = 0;
        releaseAll();
        musicWasPlaying = ctl.player.isPlaying() || musicWasPlaying;
        if (ctl.player.isPlaying()) ctl.player.pause();
        PlexLibrary lib = ctl.library();
        String[] m = modes.get(mode);
        ctl.async(() -> fetchPool(lib, m), (List<Track> list) -> {
            pool = list;
            if (pool.size() < 4) loadError = "Not enough songs here";
            else {
                remaining = new ArrayList<>(pool);
                Collections.shuffle(remaining, rnd);
                ctl.player.loadLevels(new ArrayList<>(remaining.subList(Math.max(0, remaining.size() - 15), remaining.size())));
                nextRound();
            }
        }, e -> loadError = PlexHttp.describe(e));
    }

    private static List<Track> fetchPool(PlexLibrary lib, String[] m) throws Exception {
        List<Track> raw = new ArrayList<>();
        if (m[1].equals("playlist")) raw.addAll(lib.playlistTracks(m[2]));
        else if (m[1].equals("all")) raw.addAll(lib.randomTracks(150));
        else {
            int d = Integer.parseInt(m[2]);
            for (int tries = 0; tries < 4 && raw.size() < 40; tries++)
                for (Track t : lib.randomTracks(300))
                    if (t.year >= d && t.year < d + 10 && !raw.contains(t)) raw.add(t);
        }
        List<Track> out = new ArrayList<>();
        for (Track t : raw)
            if (t.ratingKey != null && t.title != null && t.durationMs > 30000 && !t.title.startsWith("(")) out.add(t);
        return out;
    }

    private void nextRound() {
        round++;
        if (round > ROUNDS || remaining.isEmpty()) {
            releaseAll();
            gameOver();
            return;
        }
        setupRound();
    }

    /** Pick this round's song (the preloaded one if it's ready) and its three decoys. */
    private void setupRound() {
        if (cur != null) { release(cur); cur = null; }
        if (next != null && !next.failed && remaining.remove(next.t)) {
            cur = next;
            next = null;
        } else {
            if (next != null) { release(next); next = null; }
            cur = load(remaining.remove(remaining.size() - 1));
        }
        answer = cur.t;
        List<String> wrong = new ArrayList<>();
        List<Track> others = new ArrayList<>(pool);
        Collections.shuffle(others, rnd);
        String right = answer.title.trim();
        for (Track t : others) {
            if (wrong.size() >= 3) break;
            String ti = t.title.trim();
            if (ti.equalsIgnoreCase(right) || wrong.contains(ti)) continue;
            wrong.add(ti);
        }
        while (wrong.size() < 3) wrong.add("???");
        correct = rnd.nextInt(4);
        for (int i = 0, w = 0; i < 4; i++) choices[i] = i == correct ? right : wrong.get(w++);
        sel = 0;
        chosen = -1;
        phase = 1;
        waitT = 0;
        heard = 0;
        audible = false;
        ctl.art(answer.thumb, 320); // start fetching the cover for the reveal
    }

    private Clip load(Track t) {
        Clip c = new Clip();
        c.t = t;
        PlexLibrary lib = ctl.library();
        if (lib == null) { c.failed = true; return c; }
        try {
            int durS = (int) (t.durationMs / 1000);
            int off = (int) (durS * (0.25f + rnd.nextFloat() * 0.3f));
            File tmp = new File(new File(ctl.view().getContext().getCacheDir(), "clips"), "clip-" + (++seq) + ".mp3");
            c.src = new StreamSource(lib.clipUrl(t, off, 160, seq % 2), lib.streamHeaders("-clip" + seq % 2), tmp); // the next clip loads beside this one
            MediaPlayer mp = new MediaPlayer();
            c.mp = mp;
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(c.src);
            mp.setOnPreparedListener(p -> { float v = ctl.player.gain(t); p.setVolume(v, v); c.prepared = true; });
            mp.setOnErrorListener((p, w, x) -> { c.failed = true; return true; });
            mp.prepareAsync();
        } catch (Exception e) {
            c.failed = true;
        }
        return c;
    }

    private static void release(Clip c) {
        if (c == null) return;
        if (c.mp != null) {
            try { c.mp.reset(); } catch (Exception ignored) {}
            try { c.mp.release(); } catch (Exception ignored) {}
        }
        if (c.src != null) c.src.close();
    }

    private void releaseAll() {
        release(cur);
        release(next);
        cur = next = null;
    }

    private void pauseClip() {
        if (cur != null && cur.started) try { if (cur.mp.isPlaying()) cur.mp.pause(); } catch (Exception ignored) {}
    }

    /** This round's clip won't play: swap in another song without using up the round. */
    private void clipFailed() {
        release(cur);
        cur = null;
        if (++fails >= 4) {
            loadError = "Clips won't play from your server right now";
            phase = 0;
            return;
        }
        if (remaining.isEmpty()) { gameOver(); return; }
        note = "That one wouldn't play, trying another";
        setupRound();
    }

    @Override
    protected boolean gameTick(int dir) {
        if (phase != 1) return false;
        int n = Math.max(0, Math.min(3, sel + dir));
        if (n == sel) return false;
        sel = n;
        return true;
    }

    @Override
    protected void gameSelect() {
        if (phase == 1 && audible) answer(sel);
        else if (phase == 2 && revealT > 0.5f) nextRound();
    }

    private static String pick(Random r, String[] list) { return list[r.nextInt(list.length)]; }

    private void answer(int i) {
        chosen = i;
        float left = Math.max(0, ANSWER_S - heard);
        float cx = 160, cy = 60;
        if (i == correct) {
            lastPoints = 100 + (int) (left * 10) + 20 * Math.min(streak, 5);
            score += lastPoints;
            rightCount++;
            streak++;
            verdict = streak >= 3 ? streak + " in a row! You're on fire!" : left > 8 ? pick(rnd, FAST) : pick(rnd, RIGHT);
            verdictColor = 0xFF3BE58A;
            thump();
            sfx(1.8f);
            parts.confetti(fw, 70, new int[]{0xFFFF5AD9, 0xFFFFB04D, 0xFF3BE58A, 0xFF36E2FF, 0xFFFFE066});
            flash(0xFF3BE58A);
            pop("+" + lastPoints, cx, cy, 0xFFFFE066, 20);
        } else {
            streak = 0;
            lastPoints = 0;
            verdict = i < 0 ? pick(rnd, TIMEOUT) : pick(rnd, WRONG);
            verdictColor = i < 0 ? 0xFFFFC23D : 0xFFFF5A7A;
            tap();
            sfx(0.6f);
            shake(i < 0 ? 3 : 6);
            flash(0xFFFF2D55);
        }
        phase = 2;
        revealT = 0;
        note = null;
    }

    @Override
    protected void update(float dt) {
        if (state != State.PLAYING) return;
        if (phase == 1 && cur != null) {
            if (cur.prepared && !cur.started && !cur.failed) {
                try { cur.mp.start(); cur.started = true; } catch (Exception e) { cur.failed = true; }
            }
            if (!audible) {
                waitT += dt;
                if (cur.started) {
                    int pos = 0;
                    try { pos = cur.mp.getCurrentPosition(); } catch (Exception ignored) {}
                    if (pos >= 120) { // sound is coming out: the clock starts now
                        audible = true;
                        fails = 0;
                        note = null;
                        if (next == null && !remaining.isEmpty()) next = load(remaining.get(remaining.size() - 1));
                    }
                }
                if (cur.failed || waitT > LOAD_TIMEOUT_S) clipFailed();
            } else {
                // resumed from pause: carry on
                try { if (heard < CLIP_S && !cur.mp.isPlaying()) cur.mp.start(); } catch (Exception ignored) {}
                heard += dt;
                if (heard >= CLIP_S) pauseClip();
                if (heard >= ANSWER_S) answer(-1);
            }
        } else if (phase == 2) {
            revealT += dt;
            if (revealT > REVEAL_S) nextRound();
        }
    }

    @Override
    protected void gameOver() {
        releaseAll();
        if (state == State.PLAYING) pop(rightCount + " of " + Math.min(round, ROUNDS) + " right", 160, fh / 2 - 90, WHITE, 15);
        super.gameOver();
    }

    @Override
    public boolean onMenu() {
        boolean r = super.onMenu();
        if (state == State.PAUSED) pauseClip();
        return r;
    }

    @Override
    public void onHidden() {
        super.onHidden();
        if (!ctl.inStack(this)) { // left the game: tidy up and give the music back
            releaseAll();
            if (musicWasPlaying) {
                musicWasPlaying = false;
                ctl.player.resume();
                ctl.toast("MUSIC RESUMED");
            }
        } else pauseClip();
    }

    // ---- drawing ----

    @Override
    protected void background(Fx g, long now) {
        g.vgrad(0, 0, fw, fh, 0xFF140A2E, 0xFF2B0B3A);
        float t = now / 1000f;
        g.glow(fw * 0.2f + (float) Math.sin(t * 0.3f) * 30, fh * 0.25f, 120, 0x30FF5AD9);
        g.glow(fw * 0.85f, fh * 0.7f + (float) Math.cos(t * 0.25f) * 25, 120, 0x28FFB04D);
        if (state == State.TITLE) { // a lazy equaliser behind the title
            for (int i = 0; i < 24; i++) {
                float h = 10 + 40 * Math.abs((float) Math.sin(t * (1.1 + i * 0.07) + i));
                g.round(10 + i * 12.6f, fh - 6 - h, 8, h, 3, Fx.alpha(Fx.mix(accent2(), accent(), i / 23f), 0.25f));
            }
        }
    }

    @Override
    protected void render(Fx g, long now) {
        // header
        g.text("ROUND " + Math.max(1, Math.min(round, ROUNDS)) + " / " + ROUNDS, 10, 12, 9.5f, SOFT, Fx.BOLD, -1);
        g.textShadow(String.valueOf(score), fw - 10, 12, 17, WHITE, Fx.BLACK, 1);
        if (streak >= 2) g.text("STREAK x" + streak, fw / 2, 12, 9, 0xFFFFE066, Fx.BOLD, 0);

        if (phase == 0) {
            float cy = fh / 2 - 10;
            if (loadError != null) {
                g.textFit(loadError, 160, cy, 290, 15, WHITE, Fx.BOLD, 0);
                g.text("Press Menu to go back", 160, cy + 24, 11, SOFT, Fx.MEDIUM, 0);
            } else {
                g.text("Picking songs", 160, cy, 16, WHITE, Fx.BOLD, 0);
                dots(g, 160, cy + 22, now);
            }
            return;
        }

        // timer bar
        float bx = 10, by = 25, bw = fw - 20, bh = 7;
        g.round(bx, by, bw, bh, 3.5f, 0x22FFFFFF);
        if (phase == 1 && !audible) {
            float s = (now % 1200) / 1200f;
            g.round(bx + (bw - 60) * s, by, 60, bh, 3.5f, 0x44FFFFFF);
        } else {
            float frac = phase == 1 ? Math.max(0, 1 - heard / ANSWER_S) : 0;
            int col = frac > 0.5f ? 0xFF3BE58A : frac > 0.25f ? 0xFFFFC23D : 0xFFFF4D6D;
            if (frac > 0) {
                g.round(bx - 2, by - 2, bw * frac + 4, bh + 4, 5, Fx.alpha(col, 0.25f));
                g.round(bx, by, Math.max(bh, bw * frac), bh, 3.5f, col);
            }
        }

        float cardH = 30, gap = 6, cardsTop = fh - 8 - 4 * cardH - 3 * gap;
        float areaTop = 40, areaH = cardsTop - 8 - areaTop;

        if (phase == 1) {
            boolean playing = false;
            try { playing = cur != null && cur.started && cur.mp.isPlaying(); } catch (Exception ignored) {}
            int bars = 26;
            float slot = (fw - 24) / bars, mid = areaTop + areaH / 2;
            for (int i = 0; i < bars; i++) {
                float v = playing ? 0.18f + 0.82f * Math.abs((float) Math.sin(now / (95.0 + i * 13) + i * 1.7)
                        * (float) Math.sin(now / (310.0 + i * 7) + i)) : 0.06f + 0.04f * (float) Math.sin(now / 300.0 + i * 0.5);
                float h = Math.max(3, areaH * 0.9f * v);
                int col = Fx.mix(accent2(), accent(), i / (float) (bars - 1));
                g.round(12 + i * slot + slot * 0.18f, mid - h / 2, slot * 0.64f, h, slot * 0.32f, col);
            }
            if (!audible) {
                g.round(160 - 70, mid - 13, 140, 26, 13, 0xCC140A2E);
                g.text(note != null ? "Trying another song" : "Loading clip", 160, mid - 1, 11, WHITE, Fx.BOLD, 0);
                if (note != null) g.text(note, 160, mid + 20, 8.5f, SOFT, Fx.MEDIUM, 0);
            } else if (heard >= CLIP_S) {
                g.text("Clip's over: make your guess!", 160, areaTop + areaH - 4, 9, SOFT, Fx.MEDIUM, 0);
            }
        } else {
            // reveal: cover, verdict, the right answer
            float in = Math.min(1, revealT / 0.25f);
            Bitmap art = ctl.art(answer.thumb, 320);
            float as = Math.min(areaH, 96), tx = 14, tw = fw - 28;
            if (art != null) {
                float ax = 14, ay = areaTop + (areaH - as) / 2;
                g.round(ax + 2, ay + 3, as, as, 8, 0x66000000);
                g.image(art, ax, ay, as, as, 8);
                tx = ax + as + 12;
                tw = fw - tx - 12;
            }
            float cy = areaTop + areaH / 2;
            boolean center = art == null;
            float x = center ? 160 : tx;
            int al = center ? 0 : -1;
            g.textFit(verdict, x, cy - 20, tw, 15, Fx.alpha(verdictColor, in), Fx.BLACK, al);
            g.textFit(answer.title, x, cy + 4, tw, 13, Fx.alpha(WHITE, in), Fx.BOLD, al);
            g.textFit(answer.artist, x, cy + 21, tw, 10.5f, Fx.alpha(SOFT, in), Fx.MEDIUM, al);
        }

        // the four answers
        for (int i = 0; i < 4; i++) {
            float y = cardsTop + i * (cardH + gap);
            boolean s = phase == 1 && i == sel;
            boolean right = phase == 2 && i == correct, wrongPick = phase == 2 && i == chosen && i != correct;
            int ink = WHITE;
            String mark = null;
            if (right) {
                g.round(8, y - 2, fw - 16, cardH + 4, 12, 0x333BE58A);
                g.roundGrad(10, y, fw - 20, cardH, 10, 0xFF3BE58A, 0xFF1FA862);
                ink = 0xFF06130C;
                mark = "✓";
            } else if (wrongPick) {
                g.roundGrad(10, y, fw - 20, cardH, 10, 0xFFFF5A7A, 0xFFC92A4A);
                mark = "✕";
            } else if (s) {
                g.round(8, y - 2, fw - 16, cardH + 4, 12, Fx.alpha(accent(), 0.25f));
                g.roundHGrad(10, y, fw - 20, cardH, 10, accent(), accent2());
                ink = 0xFF1A0820;
            } else {
                g.round(10, y, fw - 20, cardH, 10, phase == 2 ? 0x0CFFFFFF : 0x16FFFFFF);
                g.roundStroke(10, y, fw - 20, cardH, 10, 0.8f, 0x18FFFFFF);
                if (phase == 2) ink = 0x66FFFFFF;
            }
            float lx = 22;
            if (mark != null) {
                g.text(mark, 24, y + cardH / 2, 14, ink, Fx.BLACK, 0);
                lx = 36;
            }
            g.textFit(choices[i], lx, y + cardH / 2, fw - 20 - lx, 12.5f, ink, Fx.BOLD, -1);
        }
    }

    private static void dots(Fx g, float x, float y, long now) {
        for (int i = 0; i < 3; i++) {
            float a = 0.3f + 0.7f * Math.max(0, (float) Math.sin(now / 200.0 - i * 0.9));
            g.circle(x - 12 + i * 12, y, 3, Fx.alpha(0xFFFF5AD9, a));
        }
    }
}
