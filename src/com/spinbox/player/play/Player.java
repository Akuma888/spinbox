package com.spinbox.player.play;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexLibrary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The real player (one per app process). Streams tracks from Plex with the framework MediaPlayer,
 * pre-loads the next track and chains it with setNextMediaPlayer for (near) gapless playback, falls
 * back to a server MP3 transcode if a file can't be decoded, and drives the MediaSession that the
 * lock screen, notification and Bluetooth/headset buttons use. All calls on the main thread.
 */
public final class Player {
    public static final int REPEAT_OFF = 0, REPEAT_ALL = 1, REPEAT_ONE = 2;

    private static Player instance;

    public static synchronized Player get(Context c) {
        if (instance == null) instance = new Player(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final AudioManager am;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final MediaSession session;
    private final WifiManager.WifiLock wifi;
    private final AudioAttributes attrs = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    private Supplier<PlexLibrary> libs;
    private PlexLibrary lib;
    private List<Track> queue = new ArrayList<>(), original = new ArrayList<>();
    private int index;
    public boolean shuffle;
    public int repeat = REPEAT_OFF;
    public final HashMap<Track, Integer> ratings = new HashMap<>();

    private MediaPlayer cur, nxt;
    private int nxtIndex = -1;
    private boolean curPrepared, nxtPrepared, playWhenReady, curTranscoded;
    private long pendingSeek;
    private AudioFocusRequest focusReq;
    private boolean resumeOnGain, ducked;
    private Bitmap art;
    private Track artFor;
    private PlaybackService service;
    /** A message for the LCD (e.g. a track that can't play); the UI shows and clears it. */
    public String message;

    private Player(Context ctx) {
        this.ctx = ctx;
        downloads = Downloads.get(ctx);
        levels = Levels.get(ctx);
        java.io.File[] stale = new java.io.File(ctx.getCacheDir(), "stream").listFiles();
        if (stale != null) for (java.io.File f : stale) f.delete(); // temp files from a previous run
        am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        eq = new Eq(ctx, am);
        output = new Output(ctx, am, attrs, this::outputChanged);
        eq.use(output.place());
        WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        wifi = wm == null ? null : wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "spinbox:stream");
        if (wifi != null) wifi.setReferenceCounted(false);
        session = new MediaSession(ctx, "Spinbox");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { car.anything(); }
            @Override public void onPlayFromMediaId(String id, android.os.Bundle x) { car.play(id); }
            @Override public void onPlayFromSearch(String q, android.os.Bundle x) { car.search(q, x); }
            @Override public void onSkipToQueueItem(long id) { jumpTo((int) id); }
            @Override public void onCustomAction(String a, android.os.Bundle x) {
                if (a.equals("shuffle")) setShuffle(!shuffle);
                else if (a.equals("repeat")) setRepeat((repeat + 1) % 3);
                save();
            }
            @Override public void onPause() { pause(); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { prev(); }
            @Override public void onSeekTo(long pos) { seekTo(pos); }
            @Override public void onStop() { stop(); }
        }, main);
        // Headphones unplugged / Bluetooth audio dropped: pause.
        BroadcastReceiver noisy = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { if (playWhenReady) pause(); }
        };
        IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(noisy, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(noisy, f);
        initVolume();
        // Settings and the Plex connection load here, not with the screen: the car can start us on its own.
        android.content.SharedPreferences prefs = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        leveling = prefs.getBoolean("leveling", true);
        wifiKbps = prefs.getInt("wifiKbps", 0);
        cellKbps = prefs.getInt("cellKbps", 192);
        offlineOnly = prefs.getBoolean("offlineOnly", false);
        downloads.autoCap = prefs.getInt("autoCacheGb", 0) * (1L << 30);
        downloads.cellularOk = prefs.getBoolean("dlCell", false);
        libs = com.spinbox.player.plex.PlexLink.get(ctx)::library;
        downloads.setLibrarySource(libs);
        car = new CarMenu(ctx, this);
        restore();
    }

    /** Android Auto's menus and voice requests. */
    public final CarMenu car;

    // ---------------------------------------------------------------- queue info

    public boolean hasQueue() { return !queue.isEmpty(); }
    public Track current() { return hasQueue() ? queue.get(index) : null; }
    public int index() { return index; }
    public int size() { return queue.size(); }
    public Track at(int i) { return queue.get(i); }
    public boolean isPlaying() { return playWhenReady && hasQueue(); }
    public boolean isBuffering() { return playWhenReady && hasQueue() && (!curPrepared || holding); }

    public long position() {
        if (cur != null && curPrepared) {
            try { return cur.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        }
        return pendingSeek;
    }

    public long duration() {
        if (cur != null && curPrepared) {
            try { int d = cur.getDuration(); if (d > 0) return d; } catch (IllegalStateException ignored) {}
        }
        Track t = current();
        return t == null ? 0 : Math.max(1000, t.durationMs);
    }

    /** Stars 0..5: what you set here, else what Plex has. */
    public int rating(Track t) {
        Integer r = ratings.get(t);
        return r != null ? r : Math.round(t.userRating / 2f);
    }

    private Track pendingRate;
    private final Runnable rateNow = () -> {
        Track t = pendingRate;
        PlexLibrary l = lib;
        if (t == null || l == null) return;
        int stars = rating(t);
        bg.execute(() -> { try { l.rate(t, stars); } catch (Exception ignored) {} });
    };

    /** Set stars and send them to Plex once the wheel settles. */
    public void setRating(Track t, int stars) {
        ratings.put(t, stars);
        t.userRating = stars * 2;
        pendingRate = t;
        main.removeCallbacks(rateNow);
        main.postDelayed(rateNow, 1200);
    }

    // ---------------------------------------------------------------- reporting to Plex

    private Track reportedTrack, scrobbled;
    private String reportedState;
    private long reportedDur;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!playWhenReady || !hasQueue()) return;
            report(true);
            Track t = current();
            long d = duration();
            if (t != null && t != scrobbled && curPrepared && d > 0 && position() >= d * 0.9) scrobble(t);
            // Auto-cache: keep a copy of songs you play past halfway (if enabled; oldest dropped past the size cap).
            if (t != null && t != autoCached && !curLocal && downloads.autoCap > 0 && curPrepared && d > 0
                    && position() >= d * 0.5 && !downloads.has(t)) {
                autoCached = t;
                downloads.download(Collections.singletonList(t), false);
            }
            save();
            main.postDelayed(this, 10000);
        }
    };

    /** Timeline: on every state/track change, and every 10 s while playing (force). */
    private void report(boolean force) {
        Track t = current();
        String st = !hasQueue() ? "stopped" : playWhenReady ? "playing" : "paused";
        if (reportedTrack != null && reportedTrack != t && !"stopped".equals(reportedState))
            send(reportedTrack, "stopped", reportedDur, reportedDur);
        if (t == null) { reportedTrack = null; reportedState = null; return; }
        if (force || t != reportedTrack || !st.equals(reportedState)) {
            reportedDur = duration();
            send(t, st, position(), reportedDur);
            reportedTrack = t;
            reportedState = st;
        }
    }

    /** Last reporting result, for Settings/About ("OK 12:04 PLAYING", "ERROR: ..."). */
    public volatile String reportStatus = "NONE YET";
    public volatile int scrobbleCount;

    private void send(Track t, String st, long pos, long dur) {
        PlexLibrary l = lib;
        if (l == null) return;
        bg.execute(() -> {
            try {
                l.timeline(t, st, pos, dur);
                flushPendingScrobbles(l);
                reportStatus = "OK " + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date())
                        + " " + st.toUpperCase(java.util.Locale.US);
            } catch (Exception e) {
                reportStatus = "ERROR: " + com.spinbox.player.plex.PlexHttp.describe(e);
            }
        });
    }

    private void scrobble(Track t) {
        scrobbled = t;
        PlexLibrary l = lib;
        if (l != null) bg.execute(() -> {
            try { l.scrobble(t); scrobbleCount++; } catch (Exception e) { savePendingScrobble(t); }
        });
        else savePendingScrobble(t);
    }

    // ---------------------------------------------------------------- server play queues

    private long pqId;
    private boolean pqDone, feeding;

    /** Play a server play queue (Shuffle Songs, the Songs list); more of it loads as you get near the end. */
    public void playQueue(PlexLibrary.Queue q) {
        if (q.items.isEmpty()) return;
        int start = 0;
        for (int i = 0; i < q.items.size(); i++) if (q.items.get(i).playQueueItemID == q.selectedItemId) start = i;
        boolean sh = shuffle;
        shuffle = false; // the server already ordered it
        play(q.items, start);
        shuffle = sh;
        pqId = q.id;
        pqDone = q.total > 0 && q.items.size() >= q.total;
        feedIfNeeded();
    }

    private int playSeq;

    /** Changes whenever something new is played. */
    int playSeq() { return playSeq; }

    /** Add a server queue after what's playing, unless something else was played since. */
    void extend(PlexLibrary.Queue q, int seq) {
        if (seq != playSeq || !hasQueue() || q.items.isEmpty()) return;
        queue.addAll(q.items);
        original.addAll(q.items);
        pqId = q.id;
        pqDone = q.id <= 0 || q.total > 0 && q.items.size() >= q.total;
        if (nxt == null && !nextWaiting && cur != null && curPrepared) prepareNext();
        changed();
        save();
    }

    private int mixSeq = -1; // the play that is an endless shuffle (see CarMenu)

    /** Play an endless shuffle of the library, starting with these songs. */
    void playMix(List<Track> list) {
        play(list, 0);
        mixSeq = playSeq;
        save();
    }

    void fed() { feeding = false; }

    private void feedIfNeeded() {
        if (mixSeq == playSeq && hasQueue()) {
            if (feeding || index < queue.size() - 8) return;
            feeding = true;
            car.feedMix(playSeq);
            return;
        }
        if (pqId <= 0 || pqDone || feeding || !hasQueue() || index < queue.size() - 5) return;
        long after = queue.get(queue.size() - 1).playQueueItemID;
        PlexLibrary l = lib;
        if (after <= 0 || l == null) return;
        feeding = true;
        long id = pqId;
        bg.execute(() -> {
            List<Track> more = null;
            try { more = l.moreQueue(id, after); } catch (Exception ignored) {}
            List<Track> got = more;
            main.post(() -> {
                feeding = false;
                if (id != pqId || got == null) return;
                if (got.isEmpty()) { pqDone = true; return; }
                queue.addAll(got);
                original.addAll(got);
                if (nxt == null && cur != null && curPrepared) prepareNext();
                save();
            });
        });
    }

    // ---------------------------------------------------------------- resume (survives app restarts)

    private int savedIndex = -1;
    private boolean savedPlaying;

    private java.io.File stateFile() { return new java.io.File(ctx.getFilesDir(), "queue.json"); }

    /** Remember the queue, track and position (on track changes, pauses, every 10 s and when the app is left). */
    public void save() {
        savedIndex = index;
        savedPlaying = playWhenReady;
        java.io.File f = stateFile();
        if (!hasQueue()) { bg.execute(f::delete); return; }
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("index", index).put("pos", position()).put("shuffle", shuffle).put("repeat", repeat).put("pq", pqId).put("pqDone", pqDone).put("mix", mixSeq == playSeq);
            org.json.JSONArray a = new org.json.JSONArray();
            for (Track t : queue) a.put(toJson(t));
            o.put("queue", a);
            String s = o.toString();
            bg.execute(() -> {
                try {
                    java.io.File tmp = new java.io.File(f.getPath() + ".tmp");
                    try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                        out.write(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
                } catch (Exception ignored) {}
            });
        } catch (org.json.JSONException ignored) {}
    }

    /** Load the last queue, paused at the saved position. */
    private void restore() {
        java.io.File f = stateFile();
        if (!f.exists()) return;
        try {
            byte[] b = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int n = 0;
                while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            }
            org.json.JSONObject o = new org.json.JSONObject(new String(b, java.nio.charset.StandardCharsets.UTF_8));
            org.json.JSONArray a = o.getJSONArray("queue");
            List<Track> list = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) list.add(fromJson(a.getJSONObject(i)));
            if (list.isEmpty()) return;
            queue = list;
            original = new ArrayList<>(list);
            index = Math.max(0, Math.min(list.size() - 1, o.optInt("index", 0)));
            pendingSeek = o.optLong("pos", 0);
            shuffle = o.optBoolean("shuffle", false);
            repeat = o.optInt("repeat", REPEAT_OFF);
            pqId = o.optLong("pq", 0);
            pqDone = o.optBoolean("pqDone", false);
            if (o.optBoolean("mix", false)) mixSeq = playSeq;
            playWhenReady = false;
            savedIndex = index;
            updateState();
        } catch (Exception ignored) {}
    }

    static org.json.JSONObject toJson(Track t) throws org.json.JSONException {
        return new org.json.JSONObject().put("k", t.ratingKey).put("t", t.title).put("ar", t.artist).put("al", t.album)
                .put("alk", t.albumKey).put("ark", t.artistKey).put("th", t.thumb).put("p", t.partKey)
                .put("y", t.year).put("n", t.trackNo).put("d", t.durationMs).put("r", t.userRating).put("q", t.playQueueItemID);
    }

    static Track fromJson(org.json.JSONObject o) {
        Track t = new Track();
        t.ratingKey = o.optString("k", null);
        t.title = o.optString("t", "?");
        t.artist = o.optString("ar", "");
        t.album = o.optString("al", "");
        t.albumKey = o.optString("alk", null);
        t.artistKey = o.optString("ark", null);
        t.thumb = o.optString("th", null);
        t.partKey = o.optString("p", null);
        t.year = o.optInt("y", 0);
        t.trackNo = o.optInt("n", 0);
        t.durationMs = o.optLong("d", 0);
        t.userRating = (float) o.optDouble("r", 0);
        t.playQueueItemID = o.optLong("q", 0);
        return t;
    }

    // ---------------------------------------------------------------- volume
    //
    // Phones have only ~15 music volume steps (about 7% each). For 1% steps we set the phone to the step
    // at or just above the wanted level and turn our own playback down to land in between.

    private int volPct = -1, volIdx = -1; // the level we set, and the phone step it was set with
    private float gain = 1;               // our share: 0..1 on top of the phone's volume

    /** 0..100. If the phone's volume was changed elsewhere (side buttons, new headphones), that wins. */
    public int volume() {
        syncVolume();
        return volPct;
    }

    /** Our playback level for a song on top of the phone's volume, for clips that should match the music. */
    public float gain(Track t) { return leveling ? gain * levels.level(t, false) : gain; }

    private void syncVolume() {
        int idx = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (idx == volIdx && volPct >= 0) return;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        volIdx = idx;
        volPct = max <= 0 ? 0 : Math.round(100f * idx / max);
        gain = 1;
        applyGain();
        saveVolume();
    }

    /** Set 0..100 in 1% steps. False if nothing changed (at the end, or the phone refused). */
    public boolean setVolume(int pct) {
        int before = volume();
        pct = Math.max(0, Math.min(100, pct));
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (pct == before || max <= 0) return false;
        int idx = (pct * max + 99) / 100; // the phone step at or above pct
        float g = gainFor(pct, idx, max);
        boolean up = idx > volIdx;
        // Quieter part first, so crossing a phone step never blips louder.
        if (up) { gain = g; applyGain(); }
        if (idx != volIdx) {
            try { am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0); } catch (SecurityException ignored) {}
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) != idx) { // refused (e.g. the hearing-safety limit)
                volIdx = -1;
                syncVolume();
                return volPct != before;
            }
        }
        volIdx = idx;
        volPct = pct;
        if (!up) { gain = g; applyGain(); }
        saveVolume();
        return true;
    }

    /** One 1% step (the wheel's Volume mode). */
    public boolean stepVolume(int dir) { return setVolume(volume() + (dir > 0 ? 1 : -1)); }

    /** How far to turn ourselves down from phone step idx to sound like pct, along the phone's loudness curve. */
    private float gainFor(int pct, int idx, int max) {
        if (idx <= 0) return 1;
        float below = idx - pct * max / 100f; // 0 = exactly on the step, towards 1 = the step below
        float stepDb = 3;
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                int out = outputType();
                float hi = am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, idx, out);
                float lo = am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, idx - 1, out);
                stepDb = hi - lo; // the step above silence is infinite: capped below
            } catch (Exception ignored) {}
        }
        if (Float.isNaN(stepDb)) stepDb = 3;
        stepDb = Math.max(0.5f, Math.min(12, stepDb));
        return (float) Math.pow(10, -stepDb * Math.max(0, below) / 20);
    }

    private int outputType() {
        int type = android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER;
        for (android.media.AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (d.getType()) {
                case android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                    return d.getType();
                case android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case android.media.AudioDeviceInfo.TYPE_USB_HEADSET:
                    type = d.getType();
            }
        }
        return type;
    }

    private void applyGain() {
        applyGain(cur, curLevel);
        applyGain(nxt, levelAt(nxtIndex));
    }

    private void applyGain(MediaPlayer mp, float level) {
        if (mp == null) return;
        float g = gain * Math.min(level, eq.headroom()) * (ducked ? 0.2f : 1);
        try { mp.setVolume(g, g); } catch (IllegalStateException ignored) {}
    }

    // ---------------------------------------------------------------- equalizer

    public final Eq eq;
    public final Output output;

    /** Change the equalizer for one place (Output.CAR, HEADPHONES or SPEAKER). */
    public void setEq(int place, int preset, int bass, int treble) {
        eq.set(place, preset, bass, treble);
        applyGain(); // boosts need headroom
    }

    private void outputChanged() {
        eq.use(output.place());
        applyGain();
    }

    private final android.media.AudioRouting.OnRoutingChangedListener routed = r -> outputMoved();

    private void outputMoved() { output.checkSoon(); }

    // ---------------------------------------------------------------- volume leveling

    /** Play every song at about the same loudness (needs the Plex server's loudness analysis). */
    public boolean leveling = true;
    private final Levels levels;
    private final ExecutorService levelBg = Executors.newSingleThreadExecutor();
    private float curLevel = 1;
    private boolean levelsPrimed, carWarmed;

    /** "ON", "OFF", or "NO DATA" when the server hasn't analyzed the music. */
    public String levelingLabel() { return !leveling ? "OFF" : levels.noData() ? "NO DATA" : "ON"; }

    public void setLeveling(boolean on) {
        leveling = on;
        if (on) loadLevels();
        applyGain();
        glideLevel();
    }

    /** The level for a queue position. Played as part of an album, songs keep the album's own dynamics. */
    private float levelAt(int i) {
        if (!leveling || i < 0 || i >= queue.size()) return 1;
        Track t = queue.get(i);
        boolean album = !shuffle && t.albumKey != null
                && (i > 0 && t.albumKey.equals(queue.get(i - 1).albumKey)
                || i + 1 < queue.size() && t.albumKey.equals(queue.get(i + 1).albumKey));
        return levels.level(t, album);
    }

    /** Look up the current and coming songs (and any downloads we haven't yet) ahead of time. */
    private void loadLevels() {
        if (!leveling || !hasQueue()) return;
        List<Track> want = new ArrayList<>(queue.subList(index, Math.min(queue.size(), index + 25)));
        want.addAll(downloads.tracks(false));
        loadLevels(want);
    }

    public void loadLevels(List<Track> want) {
        PlexLibrary l = libs == null ? lib : libs.get();
        if (!leveling || l == null) return;
        levelBg.execute(() -> {
            boolean learned = false;
            try { learned = levels.fetch(l, want); } catch (Exception ignored) {}
            if (learned) main.post(() -> { applyGain(); glideLevel(); });
        });
    }

    /** Ease the playing song to its level when that arrives (or changes) mid-song. */
    private void glideLevel() {
        main.removeCallbacks(glide);
        main.post(glide);
    }

    private final Runnable glide = new Runnable() {
        @Override
        public void run() {
            float to = levelAt(index), d = to - curLevel;
            curLevel = Math.abs(d) < 0.03f ? to : curLevel + Math.signum(d) * 0.03f;
            applyGain(cur, curLevel);
            if (curLevel != to) main.postDelayed(this, 40);
        }
    };

    private final Runnable volumeSaver = () -> ctx().getSharedPreferences("spinbox", Context.MODE_PRIVATE).edit()
            .putInt("volPct", volPct).putInt("volIdx", volIdx).putFloat("volGain", gain).apply();

    private Context ctx() { return ctx; }

    private void saveVolume() {
        main.removeCallbacks(volumeSaver);
        main.postDelayed(volumeSaver, 800);
    }

    /** Pick up the in-between level from last time, and follow the phone's volume from then on. */
    private void initVolume() {
        android.content.SharedPreferences p = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        volPct = p.getInt("volPct", -1);
        volIdx = p.getInt("volIdx", -1);
        gain = Math.max(0, Math.min(1, p.getFloat("volGain", 1)));
        syncVolume();
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { syncVolume(); }
        };
        IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(r, f);
    }

    // ---------------------------------------------------------------- transport

    public void play(List<Track> list, int start) {
        if (list.isEmpty()) return;
        playSeq++;
        lib = libs == null ? null : libs.get();
        pqId = 0;
        pqDone = false;
        original = new ArrayList<>(list);
        queue = new ArrayList<>(list);
        index = Math.max(0, Math.min(start, queue.size() - 1));
        if (shuffle) applyShuffle();
        startTrack(index, true, 0);
    }

    public void toggle() {
        if (!hasQueue()) return;
        if (playWhenReady) pause();
        else resume();
    }

    public void pause() {
        playWhenReady = false;
        endHold();
        if (cur != null && curPrepared) {
            try { cur.pause(); } catch (IllegalStateException ignored) {}
        }
        changed();
    }

    public void resume() {
        if (!hasQueue() || !requestFocus()) return;
        playWhenReady = true;
        if (cur == null) startTrack(index, true, pendingSeek);
        else if (curPrepared) startCur();
        changed();
    }

    public void next() {
        if (!hasQueue()) return;
        int ni = index + 1;
        if (ni >= queue.size()) {
            if (repeat != REPEAT_OFF) ni = 0;
            else return;
        }
        startTrack(ni, playWhenReady || cur == null, 0);
    }

    public void prev() {
        if (!hasQueue()) return;
        if (position() > 3000) { seekTo(0); return; }
        if (index > 0) startTrack(index - 1, playWhenReady || cur == null, 0);
        else if (repeat == REPEAT_ALL) startTrack(queue.size() - 1, playWhenReady || cur == null, 0);
        else seekTo(0);
    }

    public void jumpTo(int i) {
        if (i >= 0 && i < queue.size()) startTrack(i, true, 0);
    }

    public void seek(long deltaMs) {
        if (hasQueue()) seekTo(Math.max(0, Math.min(duration() - 1000, position() + deltaMs)));
    }

    public void seekTo(long ms) {
        if (cur != null && curPrepared) {
            try { cur.seekTo((int) ms); } catch (IllegalStateException ignored) {}
        } else pendingSeek = ms;
        changed();
    }

    /** Stop and clear the queue. */
    public void stop() {
        release(cur);
        cur = null;
        dropNext();
        queue = new ArrayList<>();
        original = new ArrayList<>();
        index = 0;
        playWhenReady = false;
        curPrepared = false;
        pendingSeek = 0;
        if (focusReq != null) am.abandonAudioFocusRequest(focusReq);
        session.setActive(false);
        changed();
        save();
    }

    public void playNext(Track t) {
        if (!hasQueue()) { play(Collections.singletonList(t), 0); return; }
        queue.add(index + 1, t);
        original.add(t);
        refreshNext();
    }

    public void addToQueue(Track t) {
        if (!hasQueue()) { play(Collections.singletonList(t), 0); return; }
        queue.add(t);
        original.add(t);
        refreshNext();
    }

    public void setShuffle(boolean on) {
        if (on == shuffle) return;
        shuffle = on;
        if (!hasQueue()) return;
        if (on) applyShuffle();
        else {
            Track c = current();
            queue = new ArrayList<>(original);
            index = Math.max(0, queue.indexOf(c));
        }
        refreshNext();
    }

    public void setRepeat(int r) {
        repeat = r;
        refreshNext();
    }

    private void applyShuffle() {
        Track c = queue.get(index);
        List<Track> rest = new ArrayList<>(queue);
        rest.remove(index);
        Collections.shuffle(rest);
        queue = new ArrayList<>();
        queue.add(c);
        queue.addAll(rest);
        index = 0;
    }

    /** The UI's heartbeat: once Plex is reachable, look up levels for the restored queue. */
    public void update(long now) {
        if (!carWarmed && libs != null && libs.get() != null) { carWarmed = true; car.warm(); Keeper.get(ctx).appOpened(); }
        if (levelsPrimed || !hasQueue() || libs == null || libs.get() == null) return;
        levelsPrimed = true;
        loadLevels();
    }

    // ---------------------------------------------------------------- MediaPlayer plumbing

    private void startTrack(int i, boolean play, long seekMs) {
        if (offlineOnly) { // only songs that are on the phone
            int j = i;
            while (j < queue.size() && !downloads.has(queue.get(j))) j++;
            if (j >= queue.size()) { message = "NOT DOWNLOADED"; pause(); return; }
            i = j;
        }
        endHold();
        release(cur);
        cur = null;
        dropNext();
        index = i;
        curPrepared = false;
        curTranscoded = false;
        scrobbled = null;
        pendingSeek = seekMs;
        playWhenReady = play && requestFocus();
        if (lib == null && libs != null) lib = libs.get();
        loadLevels();
        cur = create(queue.get(i), false);
        curLocal = curLocalNext;
        loadArt();
        changed();
    }

    // ---------------------------------------------------------------- streaming quality

    /** kbps for Wi-Fi / cellular; 0 = the original file. */
    public int wifiKbps = 0, cellKbps = 192;

    private boolean onCellular() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkCapabilities c = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return c != null && c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
                    && !c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception e) {
            return false;
        }
    }

    /** "ORIGINAL" or "192K MP3" for the network we're on now. */
    public String qualityNow() {
        int k = onCellular() ? cellKbps : wifiKbps;
        return (onCellular() ? "CELL " : "WIFI ") + (k == 0 ? "ORIGINAL" : k + "K MP3");
    }

    /**
     * alt = false: the preferred stream (original file, or an MP3 at the quality setting);
     * alt = true: the other one, tried if the first fails.
     */
    private MediaPlayer create(Track t, boolean alt) {
        java.io.File local = alt ? null : downloads.fileFor(t);
        curLocalNext = local != null;
        if (local != null) return createFile(local);
        int kbps = onCellular() ? cellKbps : wifiKbps;
        boolean transcode = alt != (kbps > 0);
        return createStream(t, transcode, kbps > 0 ? kbps : 320);
    }

    // ---------------------------------------------------------------- offline

    private final Downloads downloads;
    /** Play only songs that are downloaded (skips the rest). */
    public boolean offlineOnly;
    /** The current song is playing from a file on the phone. */
    public boolean curLocal;
    private boolean curLocalNext;
    private Track autoCached;

    private MediaPlayer createFile(java.io.File f) {
        MediaPlayer mp = new MediaPlayer();
        mp.setAudioSessionId(eq.session()); // one session for every song, so the equalizer stays on
        mp.setAudioAttributes(attrs);
        mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK);
        mp.setOnPreparedListener(this::onPrepared);
        mp.setOnCompletionListener(this::onCompletion);
        mp.setOnErrorListener(this::onError);
        try {
            mp.setDataSource(f.getPath());
            mp.prepareAsync();
        } catch (Exception e) {
            main.post(() -> onError(mp, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0));
        }
        return mp;
    }

    /** Play counts that couldn't reach Plex (offline) wait here and go out with the next successful report. */
    private void savePendingScrobble(Track t) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        java.util.Set<String> s = new java.util.HashSet<>(p.getStringSet("pendingScrobbles", new java.util.HashSet<>()));
        s.add(t.ratingKey);
        p.edit().putStringSet("pendingScrobbles", s).apply();
    }

    private void flushPendingScrobbles(PlexLibrary l) {
        android.content.SharedPreferences p = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        java.util.Set<String> s = p.getStringSet("pendingScrobbles", null);
        if (s == null || s.isEmpty()) return;
        java.util.Set<String> left = new java.util.HashSet<>();
        for (String k : new ArrayList<>(s)) {
            Track t = new Track();
            t.ratingKey = k;
            try { l.scrobble(t); scrobbleCount++; } catch (Exception e) { left.add(k); }
        }
        p.edit().putStringSet("pendingScrobbles", left).apply();
    }

    private MediaPlayer createStream(Track t, boolean transcode, int kbps) {
        MediaPlayer mp = new MediaPlayer();
        mp.setAudioSessionId(eq.session()); // one session for every song, so the equalizer stays on
        mp.setAudioAttributes(attrs);
        mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK);
        mp.setOnPreparedListener(this::onPrepared);
        mp.setOnCompletionListener(this::onCompletion);
        mp.setOnErrorListener(this::onError);
        String url = lib == null ? null : transcode ? lib.transcodeUrl(t, kbps) : lib.directUrl(t);
        try {
            if (url == null) throw new java.io.IOException("no stream");
            // Our own download feeds the player (see StreamSource): it survives flaky remote connections.
            java.io.File tmp = new java.io.File(new java.io.File(ctx.getCacheDir(), "stream"),
                    t.ratingKey + "-" + (++streamSeq) + (transcode ? ".mp3" : ".part"));
            StreamSource src = new StreamSource(url, lib.streamHeaders(), tmp);
            sources.put(mp, src);
            mp.setDataSource(src);
            mp.prepareAsync();
        } catch (Exception e) {
            main.post(() -> onError(mp, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0));
        }
        return mp;
    }

    private void onPrepared(MediaPlayer mp) {
        try { // to notice a switch from, say, the speaker to a headset; older Android refuses before this point
            mp.addOnRoutingChangedListener(routed, main);
        } catch (IllegalStateException ignored) {}
        if (mp == cur) {
            curLevel = levelAt(index);
            applyGain(mp, curLevel);
            curPrepared = true;
            if (pendingSeek > 0) mp.seekTo((int) pendingSeek);
            if (playWhenReady) startCur();
            changed();
            prepareNext();
        } else if (mp == nxt) {
            applyGain(mp, levelAt(nxtIndex));
            nxtPrepared = true;
            if (cur != null && curPrepared) {
                try { cur.setNextMediaPlayer(nxt); } catch (Exception ignored) {}
            }
        }
    }

    private void onCompletion(MediaPlayer mp) {
        if (mp != cur) return;
        Track done = current();
        if (done != null && done != scrobbled) scrobble(done);
        scrobbled = null;
        if (nxt != null && nxtPrepared) {
            // The chained player has already started: just move along.
            MediaPlayer old = cur;
            cur = nxt;
            index = nxtIndex;
            nxt = null;
            nxtIndex = -1;
            nxtPrepared = false;
            curPrepared = true;
            curTranscoded = false;
            pendingSeek = 0;
            curLevel = levelAt(index);
            applyGain(cur, curLevel);
            release(old);
            loadLevels();
            loadArt();
            changed();
            prepareNext();
            return;
        }
        int ni = nextIndex();
        if (sleepEndOfSong && ni >= 0) { // sleep timer: stop here, ready to continue with the next song
            sleepEndOfSong = false;
            message = "SLEEP TIMER: GOOD NIGHT";
            release(cur);
            cur = null;
            curPrepared = false;
            playWhenReady = false;
            index = ni;
            pendingSeek = 0;
            loadArt();
            changed();
            return;
        }
        if (ni < 0) { // end of the queue
            release(cur);
            cur = null;
            curPrepared = false;
            playWhenReady = false;
            pendingSeek = 0;
            changed();
        } else startTrack(ni, true, 0);
    }

    // ---------------------------------------------------------------- sleep timer

    private boolean sleepEndOfSong;
    private long sleepAt; // elapsedRealtime, 0 = off
    private final Runnable sleepNow = () -> {
        sleepAt = 0;
        if (playWhenReady) { pause(); message = "SLEEP TIMER: GOOD NIGHT"; }
    };

    /** minutes > 0: pause after that long; -1: at the end of this song; 0: off. */
    public void setSleep(int minutes) {
        main.removeCallbacks(sleepNow);
        sleepAt = 0;
        sleepEndOfSong = minutes < 0;
        if (minutes > 0) {
            sleepAt = SystemClock.elapsedRealtime() + minutes * 60000L;
            main.postDelayed(sleepNow, minutes * 60000L);
        }
        if (cur != null && curPrepared) prepareNext(); // end-of-song mode must not chain the next track
    }

    /** "" when off, "SONG" for end of song, else minutes left like "14M". */
    public String sleepLabel() {
        if (sleepEndOfSong) return "SONG";
        if (sleepAt <= 0) return "";
        long left = sleepAt - SystemClock.elapsedRealtime();
        return Math.max(1, (left + 59999) / 60000) + "M";
    }

    private boolean onError(MediaPlayer mp, int what, int extra) {
        if (mp == nxt) { dropNext(); return true; }
        if (mp != cur) { release(mp); return true; }
        Track t = current();
        if (!curTranscoded && t != null) {
            // Android couldn't decode (or reach) the original file: ask the server for an MP3.
            release(cur);
            curTranscoded = true;
            curPrepared = false;
            cur = create(t, true);
            curTranscoded = true;
            return true;
        }
        message = "CAN'T PLAY THIS SONG";
        int ni = nextIndex();
        if (ni < 0 || ni == index) {
            release(cur);
            cur = null;
            curPrepared = false;
            playWhenReady = false;
            changed();
        } else startTrack(ni, playWhenReady, 0);
        return true;
    }

    private int nextIndex() {
        if (repeat == REPEAT_ONE) return index;
        if (index + 1 < queue.size()) return index + 1;
        if (repeat == REPEAT_ALL && !queue.isEmpty()) return 0;
        return -1;
    }

    private void prepareNext() {
        dropNext();
        int ni = nextIndex();
        if (ni < 0 || cur == null || sleepEndOfSong) return;
        StreamSource src = sources.get(cur);
        if (src != null && !src.finished() && duration() - position() > 25000) { // the playing song gets the connection first
            nextWaiting = true;
            watch();
            return;
        }
        nxtIndex = ni;
        nxt = create(queue.get(ni), false);
    }

    // ---------------------------------------------------------------- slow connections
    //
    // One song downloads at a time: the next waits until the playing one is all here. If the download falls
    // behind the music, playback holds until a few seconds are ready, instead of stuttering on every scrap.

    private static final float LOW_S = 1, READY_S = 5, START_S = 2.5f;
    private boolean nextWaiting, holding;
    private PowerManager.WakeLock holdLock;

    /** Seconds of music downloaded past the play position; a big number when it's not a concern. */
    private float ahead() {
        StreamSource src = cur == null ? null : sources.get(cur);
        if (src == null || src.finished()) return 9999;
        float dur = duration() / 1000f, pos = position() / 1000f;
        long len = src.length();
        int kbps = onCellular() ? cellKbps : wifiKbps;
        float bytesPerSec = len > 0 && dur > 0 ? len / dur : (kbps > 0 && !curTranscoded ? kbps : 320) * 125f;
        float gap = src.have() - pos * bytesPerSec;
        if (len > 0 && gap < -StreamSource.FAR) return 9999; // jumped far ahead: that part is fetched directly
        return gap / bytesPerSec;
    }

    private void startCur() {
        if (ahead() < needed()) {
            hold();
            return;
        }
        endHold();
        try { cur.start(); } catch (IllegalStateException ignored) {}
        watch();
    }

    /** Less at the start of a song (it should start promptly), more after running dry. */
    private float needed() { return position() < 1000 ? START_S : READY_S; }

    private void hold() {
        holding = true;
        if (holdLock == null) {
            holdLock = ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "spinbox:buffer");
            holdLock.setReferenceCounted(false);
        }
        holdLock.acquire(120000); // a paused player doesn't keep the phone awake by itself
        watch();
    }

    private void endHold() {
        holding = false;
        if (holdLock != null && holdLock.isHeld()) holdLock.release();
    }

    private void watch() {
        main.removeCallbacks(watcher);
        main.postDelayed(watcher, 250);
    }

    private final Runnable watcher = new Runnable() {
        @Override
        public void run() {
            if (cur == null || !curPrepared) return;
            float s = ahead();
            if (holding) {
                if (s >= needed()) { startCur(); changed(); return; }
            } else if (playWhenReady && s < LOW_S) {
                try { cur.pause(); } catch (IllegalStateException ignored) {}
                android.util.Log.i("Spinbox", "buffer low at " + position() / 1000 + " s: refilling");
                hold();
                changed();
                return;
            }
            StreamSource src = sources.get(cur);
            boolean busy = src != null && !src.finished();
            if (nextWaiting && (!busy || duration() - position() <= 25000)) prepareNext();
            if (busy || holding || nextWaiting) watch();
        }
    };

    /** The queue or repeat changed: re-pick the track we pre-load. */
    private void refreshNext() {
        if (cur != null && curPrepared) prepareNext();
        changed();
    }

    private void dropNext() {
        nextWaiting = false;
        if (nxt != null) {
            if (cur != null && curPrepared) {
                try { cur.setNextMediaPlayer(null); } catch (Exception ignored) {}
            }
            release(nxt);
        }
        nxt = null;
        nxtIndex = -1;
        nxtPrepared = false;
    }

    private final HashMap<MediaPlayer, StreamSource> sources = new HashMap<>();
    private int streamSeq;

    private void release(MediaPlayer mp) {
        if (mp == null) return;
        try { mp.reset(); } catch (Exception ignored) {}
        try { mp.release(); } catch (Exception ignored) {}
        StreamSource src = sources.remove(mp);
        if (src != null) bg.execute(src::close); // stops its download and deletes the temp file
    }

    // ---------------------------------------------------------------- audio focus

    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                resumeOnGain = false;
                pause();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (playWhenReady) { resumeOnGain = true; pause(); }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                ducked = true;
                applyGain();
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (ducked) {
                    ducked = false;
                    applyGain();
                }
                if (resumeOnGain) { resumeOnGain = false; resume(); }
                break;
        }
    };

    private boolean requestFocus() {
        if (focusReq == null) {
            focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusListener, main)
                    .build();
        }
        return am.requestAudioFocus(focusReq) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    // ---------------------------------------------------------------- session, art, service

    public MediaSession.Token sessionToken() { return session.getSessionToken(); }
    public Bitmap art() { return artFor == current() ? art : null; }

    private void loadArt() {
        Track t = current();
        PlexLibrary l = lib;
        if (t == null || l == null || t.thumb == null || t == artFor) { updateMetadata(); return; }
        art = null;
        artFor = null;
        updateMetadata();
        bg.execute(() -> {
            Bitmap b = null;
            try { b = l.art(t.thumb, 400); } catch (Exception ignored) {}
            Bitmap fb = b;
            main.post(() -> {
                if (t != current()) return;
                art = fb;
                artFor = t;
                updateMetadata();
                if (service != null) service.refresh();
            });
        });
    }

    private void updateMetadata() {
        Track t = current();
        if (t == null) return;
        MediaMetadata.Builder b = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, t.ratingKey)
                .putString(MediaMetadata.METADATA_KEY_TITLE, t.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, t.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration());
        if (art() != null) b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art());
        session.setMetadata(b.build());
    }

    private void updateState() {
        int st = loading && !playWhenReady ? PlaybackState.STATE_BUFFERING
                : !hasQueue() ? PlaybackState.STATE_STOPPED
                : isBuffering() ? PlaybackState.STATE_BUFFERING
                : playWhenReady ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH
                        | PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM | PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
                .setState(st, position(), st == PlaybackState.STATE_PLAYING ? 1f : 0f, SystemClock.elapsedRealtime());
        if (hasQueue()) {
            b.setActiveQueueItemId(index);
            button(b, "shuffle", shuffle ? "Shuffle is on" : "Shuffle is off", shuffle ? "car_shuffle_on" : "car_shuffle");
            button(b, "repeat", repeat == REPEAT_ONE ? "Repeating this song" : repeat == REPEAT_ALL ? "Repeating all" : "Repeat is off",
                    repeat == REPEAT_ONE ? "car_repeat_one" : repeat == REPEAT_ALL ? "car_repeat_on" : "car_repeat");
        }
        session.setPlaybackState(b.build());
    }

    private void button(PlaybackState.Builder b, String action, String label, String icon) {
        int id = ctx.getResources().getIdentifier(icon, "drawable", ctx.getPackageName());
        if (id != 0) b.addCustomAction(new PlaybackState.CustomAction.Builder(action, label, id).build());
    }

    // ---------------------------------------------------------------- for the car

    private boolean loading;
    private String queueKey = "";

    boolean isLoading() { return loading; }

    /** A car or voice request is fetching its songs: go foreground now, while we're allowed to. */
    void beginLoad() {
        loading = true;
        updateState();
        if (service != null) service.refresh();
        else try { ctx.startForegroundService(new Intent(ctx, PlaybackService.class)); } catch (Exception ignored) {}
    }

    void endLoad(String error) {
        loading = false;
        if (error != null) showError(error);
        else updateState();
        if (service != null) service.refresh();
    }

    /** Words for the car's screen; leaves music that's already playing alone. */
    void showError(String words) {
        if (playWhenReady) return;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH)
                .setState(PlaybackState.STATE_ERROR, 0, 0f, SystemClock.elapsedRealtime())
                .setErrorMessage(words).build());
    }

    /** The car connected: show what's ready to play. */
    void publish() {
        if (lib == null) lib = libs.get();
        updateState();
        if (!hasQueue()) return;
        if (!session.isActive()) session.setActive(true);
        loadArt();
        publishQueue();
        loadLevels();
    }

    /** The songs around the current one, for the car's Up Next list. */
    private void publishQueue() {
        String k = System.identityHashCode(queue) + ":" + queue.size() + ":" + index;
        if (k.equals(queueKey)) return;
        queueKey = k;
        List<MediaSession.QueueItem> q = new ArrayList<>();
        for (int i = Math.max(0, index - 10); i < Math.min(queue.size(), index + 50); i++) {
            Track t = queue.get(i);
            q.add(new MediaSession.QueueItem(new android.media.MediaDescription.Builder().setMediaId(t.ratingKey)
                    .setTitle(t.title).setSubtitle(t.artist).setIconUri(ArtProvider.uri(t.thumb)).build(), i));
        }
        session.setQueueTitle("Up Next");
        session.setQueue(q);
    }
    private void changed() {
        updateState();
        if (hasQueue()) {
            if (!session.isActive()) session.setActive(true);
            updateMetadata();
        }
        publishQueue();
        if (wifi != null) {
            if (playWhenReady && !wifi.isHeld()) wifi.acquire();
            else if (!playWhenReady && wifi.isHeld()) wifi.release();
        }
        report(false);
        feedIfNeeded();
        main.removeCallbacks(tick);
        if (playWhenReady) main.postDelayed(tick, 10000);
        if (index != savedIndex || playWhenReady != savedPlaying) save();
        if (service != null) service.refresh();
        else if (playWhenReady && hasQueue()) {
            Intent i = new Intent(ctx, PlaybackService.class);
            try { ctx.startForegroundService(i); } catch (Exception ignored) {}
        }
    }

    void attach(PlaybackService s) { service = s; }
    void detach(PlaybackService s) { if (service == s) service = null; }
}
