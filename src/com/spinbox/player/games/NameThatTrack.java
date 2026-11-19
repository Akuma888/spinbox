package com.spinbox.player.games;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.SystemClock;

import com.spinbox.player.model.Artist;
import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.Gfx;
import com.spinbox.player.ui.PixelFont;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Name That Track: a clip from your own Plex library plays; spin to the right title and press Select.
 * Ten rounds, faster answers score more. Modes: whole library, a decade, or one of your playlists.
 * It pauses your music while it plays (and resumes it when you leave). Clips aren't reported to Plex.
 */
public final class NameThatTrack extends GameScreen {
    private static final int ROUNDS = 10;
    private static final long CLIP_MS = 9000, ANSWER_MS = 12000, REVEAL_MS = 2300;

    private final List<String[]> modes = new ArrayList<>(); // {label, kind, value}
    private int mode;
    private boolean playlistsLoaded;

    private final Random rnd = new Random();
    private List<Track> pool, remaining;
    private String loadError;
    private int round, correct, sel, chosen;
    private final String[] choices = new String[4];
    private Track answer;
    private int phase; // 0 loading, 1 asking, 2 reveal
    private long roundStart, revealAt, clipStart;
    private boolean musicWasPlaying;
    private MediaPlayer clip;

    public NameThatTrack(Controller ctl) {
        super(ctl, "NAME THAT TRACK", "namethattrack");
        modes.add(new String[]{"WHOLE LIBRARY", "all", ""});
        for (int d = 1960; d <= 2020; d += 10)
            modes.add(new String[]{String.valueOf(d).substring(2) + "S", "decade", String.valueOf(d)});
    }

    @Override
    protected String[] howTo() {
        return new String[]{"HEAR A CLIP FROM YOUR", "LIBRARY. SPIN TO THE", "TITLE, SELECT TO ANSWER"};
    }

    // ---- title screen: pick a mode ----

    @Override
    public void onShown() {
        super.onShown();
        if (!playlistsLoaded && ctl.library() != null) {
            playlistsLoaded = true;
            PlexLibrary lib = ctl.library();
            ctl.async(lib::playlists, (List<Artist> pls) -> {
                for (Artist p : pls) modes.add(new String[]{"PLAYLIST: " + p.title, "playlist", p.ratingKey});
            }, e -> {});
        }
    }

    @Override
    protected boolean titleTick(int dir) {
        mode = (mode + dir + modes.size()) % modes.size();
        return true;
    }

    @Override
    protected String titleOption() {
        if (clip != null) stopClip(); // came back to the title from the pause menu
        if (ctl.library() == null) return "SIGN IN TO PLEX FIRST";
        return "< " + modes.get(mode)[0] + " >";
    }

    @Override
    protected boolean canStart() { return ctl.library() != null; }

    // ---- game ----

    @Override
    protected void reset() {
        round = 0;
        pool = null;
        loadError = null;
        phase = 0;
        musicWasPlaying = ctl.player.isPlaying() || musicWasPlaying;
        if (ctl.player.isPlaying()) ctl.player.pause();
        PlexLibrary lib = ctl.library();
        String[] m = modes.get(mode);
        ctl.async(() -> fetchPool(lib, m), (List<Track> list) -> {
            pool = list;
            if (pool.size() < 4) loadError = "NOT ENOUGH SONGS HERE";
            else {
                remaining = new ArrayList<>(pool);
                Collections.shuffle(remaining, rnd);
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
        for (Track t : raw) if (t.partKey != null && t.durationMs > 20000 && !t.title.startsWith("(")) out.add(t);
        return out;
    }

    private void nextRound() {
        round++;
        if (round > ROUNDS || remaining.isEmpty()) {
            stopClip();
            gameOver();
            return;
        }
        answer = remaining.remove(remaining.size() - 1);
        List<String> wrong = new ArrayList<>();
        List<Track> others = new ArrayList<>(pool);
        Collections.shuffle(others, rnd);
        for (Track t : others) {
            if (wrong.size() >= 3) break;
            String ti = PixelFont.clean(t.title);
            if (ti.equalsIgnoreCase(PixelFont.clean(answer.title)) || wrong.contains(ti)) continue;
            wrong.add(ti);
        }
        while (wrong.size() < 3) wrong.add("???");
        correct = rnd.nextInt(4);
        for (int i = 0, w = 0; i < 4; i++) choices[i] = i == correct ? PixelFont.clean(answer.title) : wrong.get(w++);
        sel = 0;
        chosen = -1;
        phase = 1;
        roundStart = SystemClock.uptimeMillis();
        playClip(answer);
    }

    private void playClip(Track t) {
        stopClip();
        PlexLibrary lib = ctl.library();
        if (lib == null) return;
        MediaPlayer mp = new MediaPlayer();
        clip = mp;
        clipStart = 0;
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(ctl.view().getContext(), Uri.parse(lib.directUrl(t)), lib.streamHeaders());
            mp.setOnPreparedListener(p -> {
                if (p != clip) return;
                int d = p.getDuration();
                if (d <= 0) d = (int) t.durationMs;
                p.seekTo((int) (d * (0.25f + rnd.nextFloat() * 0.3f)));
                p.start();
                clipStart = SystemClock.uptimeMillis();
                roundStart = clipStart; // the answer clock starts when you can hear it
            });
            mp.setOnErrorListener((p, w, x) -> { if (p == clip) ctl.toast("CLIP WOULDN'T PLAY"); return true; });
            mp.prepareAsync();
        } catch (Exception e) {
            ctl.toast("CLIP WOULDN'T PLAY");
        }
    }

    private void stopClip() {
        MediaPlayer mp = clip;
        clip = null;
        if (mp == null) return;
        try { mp.reset(); } catch (Exception ignored) {}
        try { mp.release(); } catch (Exception ignored) {}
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
        if (phase == 1) answer(sel);
        else if (phase == 2) nextRound();
    }

    private void answer(int i) {
        chosen = i;
        long left = Math.max(0, ANSWER_MS - (SystemClock.uptimeMillis() - roundStart));
        if (i == correct) {
            score += 100 + (int) (left / 100);
            thump();
            sfx(1.8f);
        } else {
            tap();
            sfx(0.6f);
        }
        phase = 2;
        revealAt = SystemClock.uptimeMillis();
    }

    @Override
    protected void update(float dt) {
        if (state != State.PLAYING) return;
        long now = SystemClock.uptimeMillis();
        if (phase == 1) {
            if (clip != null && clipStart > 0 && now - clipStart > CLIP_MS) {
                try { if (clip.isPlaying()) clip.pause(); } catch (Exception ignored) {}
            }
            if (clipStart > 0 && now - roundStart > ANSWER_MS) answer(-1);
        } else if (phase == 2 && now - revealAt > REVEAL_MS) {
            nextRound();
        }
    }

    @Override
    protected void gameOver() {
        stopClip();
        super.gameOver();
    }

    @Override
    public boolean onMenu() {
        boolean r = super.onMenu();
        if (state == State.PAUSED && clip != null) {
            try { clip.pause(); } catch (Exception ignored) {}
        }
        return r;
    }

    @Override
    public void onHidden() {
        super.onHidden();
        if (!ctl.inStack(this)) { // left the game: tidy up and give the music back
            stopClip();
            if (musicWasPlaying) {
                musicWasPlaying = false;
                ctl.player.resume();
                ctl.toast("MUSIC RESUMED");
            }
        } else if (clip != null) {
            try { clip.pause(); } catch (Exception ignored) {}
        }
    }

    // ---- drawing ----

    @Override
    protected void render(Gfx g, long now) {
        g.text("ROUND " + Math.min(round, ROUNDS) + "/" + ROUNDS, 2, 1, t.lcdDim);
        String sc = String.valueOf(score);
        g.text(sc, g.w - 2 - g.textW(sc), 1, t.lcdInk);
        if (phase == 0) {
            g.textCenter(loadError != null ? loadError : "PICKING SONGS" + "....".substring(0, (int) ((now / 300) % 4)),
                    g.h / 2 - 4, t.lcdInk);
            if (loadError != null) g.textCenter("MENU TO GO BACK", g.h / 2 + 8, t.lcdDim);
            return;
        }
        // timer bar
        long left = phase == 1 && clipStart > 0 ? Math.max(0, ANSWER_MS - (now - roundStart)) : phase == 1 ? ANSWER_MS : 0;
        g.rect(2, 11, g.w - 4, 5, t.lcdInk);
        g.fill(3, 12, (int) ((g.w - 6) * left / ANSWER_MS), 3, t.lcdInk);

        // equalizer while the clip plays
        boolean playing = false;
        try { playing = clip != null && clip.isPlaying(); } catch (Exception ignored) {}
        int eqTop = 20, eqH = Math.max(10, Math.min(28, g.h - 20 - 4 * 11 - 16));
        int bars = 13, bw = 5, x0 = (g.w - bars * (bw + 2)) / 2;
        for (int i = 0; i < bars; i++) {
            float v = playing ? 0.25f + 0.75f * Math.abs((float) Math.sin(now / (110.0 + i * 17) + i * 1.7)) : 0.12f;
            int h = Math.max(1, (int) (eqH * v));
            g.fill(x0 + i * (bw + 2), eqTop + eqH - h, bw, h, i % 2 == 0 ? t.lcdInk : t.lcdDim);
        }
        if (clipStart == 0 && phase == 1) g.textCenter("LOADING CLIP", eqTop + eqH / 2 - 3, t.lcdDim);

        // choices
        int y0 = eqTop + eqH + 4;
        for (int i = 0; i < 4; i++) {
            int y = y0 + i * 11;
            boolean s = phase == 1 && i == sel;
            boolean right = phase == 2 && i == correct, wrongPick = phase == 2 && i == chosen && i != correct;
            int ink = t.lcdInk;
            if (s || right) { g.fill(0, y, g.w, 11, t.lcdHiBg); ink = t.lcdHiInk; }
            String mark = right ? "*" : wrongPick ? "X" : "";
            int mw = mark.isEmpty() ? 0 : 8;
            g.textClip(choices[i], 3 + mw, y + 2, g.w - 6 - mw, ink, 0);
            if (!mark.isEmpty()) g.text(mark, 3, y + 2, ink);
        }
        if (phase == 2) {
            int y = y0 + 4 * 11 + 2;
            String verdict = chosen == correct ? "YES! +" : chosen < 0 ? "TIME!" : "NOPE";
            if (y + 8 < g.h) g.textClip(verdict + "  " + PixelFont.clean(answer.artist), 3, y, g.w - 6, t.lcdInk, 0);
        }
    }
}
