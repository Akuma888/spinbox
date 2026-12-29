package com.spinbox.player.play;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaMetadataRetriever;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import android.util.Log;

import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.plex.PlexLink;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * "Keep on Phone" playlists: their songs are downloaded and follow the playlist as it changes. Wi-Fi only,
 * up to a space limit. KeepService does the work while there's a lot to fetch; KeepJob checks for changes
 * a few times a day without the app open.
 */
public final class Keeper {
    public static final class Kept {
        public String key, title;
        public List<Track> songs = new ArrayList<>();
        /** How many of its songs are on the phone. */
        public volatile int have;
    }

    private static final int JOB_CHECK = 71, JOB_RESUME = 72;
    private static final int AT_ONCE = 1; // the server cuts off one transfer when another starts
    private static final long SPARE = 3L << 30; // always leave this much free on the phone
    public static final int[] LIMITS_GB = {5, 10, 20, 40, 80};

    private static Keeper instance;

    public static synchronized Keeper get(Context c) {
        if (instance == null) instance = new Keeper(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final Downloads downloads;
    private final SharedPreferences prefs;
    private final File file;
    private final List<Kept> lists = new ArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile String status = "";
    private volatile int left;

    private Keeper(Context ctx) {
        this.ctx = ctx;
        downloads = Downloads.get(ctx);
        prefs = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        file = new File(ctx.getFilesDir(), "kept.json");
        load();
        recount();
    }

    // ---------------------------------------------------------------- what's kept

    public synchronized List<Kept> lists() { return new ArrayList<>(lists); }

    private synchronized Kept find(String key) {
        for (Kept k : lists) if (k.key.equals(key)) return k;
        return null;
    }

    public boolean keeps(String key) { return find(key) != null; }

    /** The playlist's songs that are on the phone. */
    public List<Track> ready(String key) {
        Kept k = find(key);
        List<Track> out = new ArrayList<>();
        if (k != null) for (Track t : songs(k)) if (downloads.has(t)) out.add(t);
        return out;
    }

    private synchronized List<Track> songs(Kept k) { return new ArrayList<>(k.songs); }

    public void keep(String key, String title) {
        synchronized (this) {
            if (find(key) != null) return;
            Kept k = new Kept();
            k.key = key;
            k.title = title;
            lists.add(k);
            save();
        }
        schedule();
        start();
    }

    /** Stop keeping a playlist; its songs go unless another kept playlist has them or you downloaded them yourself. */
    public void drop(String key) {
        synchronized (this) {
            Kept k = find(key);
            if (k == null) return;
            lists.remove(k);
            save();
        }
        downloads.unkeep(wanted().keySet());
        recount();
        schedule();
    }

    /** Stop keeping everything (Delete All). */
    public void clear() {
        synchronized (this) {
            lists.clear();
            save();
        }
        schedule();
    }

    public int limitGb() { return prefs.getInt("keepGb", 20); }

    public void nextLimit() {
        int i = 0;
        while (i < LIMITS_GB.length && LIMITS_GB[i] != limitGb()) i++;
        prefs.edit().putInt("keepGb", LIMITS_GB[(i + 1) % LIMITS_GB.length]).apply();
    }

    public boolean working() { return running.get(); }

    /** For the Downloads screen. */
    public String status() {
        if (running.get()) return left > 0 ? left + " LEFT" : "CHECKING";
        return status.isEmpty() ? "UP TO DATE" : status;
    }

    int leftNow() { return left; }

    private synchronized Map<String, Track> wanted() {
        Map<String, Track> m = new LinkedHashMap<>();
        for (Kept k : lists) for (Track t : k.songs) m.put(t.ratingKey, t);
        return m;
    }

    private void recount() {
        for (Kept k : lists()) {
            int n = 0;
            for (Track t : songs(k)) if (downloads.has(t)) n++;
            k.have = n;
        }
    }

    // ---------------------------------------------------------------- when it runs

    /** Work now, with a notification, until everything's here (called with the app on screen). */
    public void start() {
        if (running.get() || lists().isEmpty()) return;
        if (!onWifi()) { status = "WAITING FOR WI-FI"; resumeLater(); return; }
        try { ctx.startForegroundService(new Intent(ctx, KeepService.class)); } catch (RuntimeException e) { resumeLater(); }
    }

    private boolean opened;

    /** The app came up: catch up if the last check was a while ago or there's more to fetch. */
    void appOpened() {
        if (opened) return;
        opened = true;
        int missing = 0;
        for (Kept k : lists()) missing += songs(k).size() - k.have;
        if (missing > 0 && !"FULL".equals(status) || System.currentTimeMillis() - prefs.getLong("keptAt", 0) > 6 * 3600 * 1000L) start();
        schedule();
    }

    private void schedule() {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (lists().isEmpty()) { js.cancel(JOB_CHECK); js.cancel(JOB_RESUME); return; }
        if (js.getPendingJob(JOB_CHECK) != null) return;
        js.schedule(new JobInfo.Builder(JOB_CHECK, new ComponentName(ctx, KeepJob.class))
                .setPeriodic(6 * 3600 * 1000L).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build());
    }

    /** Carry on when there's Wi-Fi again. */
    void resumeLater() {
        ctx.getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(JOB_RESUME, new ComponentName(ctx, KeepJob.class))
                .setMinimumLatency(60000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build());
    }

    private boolean onWifi() {
        ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
        NetworkCapabilities c = cm.getNetworkCapabilities(cm.getActiveNetwork());
        return c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
    }

    // ---------------------------------------------------------------- the work

    /** Blocking. Follow the playlists and fetch what's missing until done or told to stop. True if there's nothing left to do. */
    boolean run(BooleanSupplier stop) {
        if (!running.compareAndSet(false, true)) return true;
        left = 0;
        status = "";
        try {
            return work(stop);
        } catch (RuntimeException e) {
            Log.w("Spinbox", "keep: " + e);
            return false;
        } finally {
            left = 0;
            recount();
            running.set(false);
        }
    }

    private boolean work(BooleanSupplier stop) {
        if (!onWifi()) { status = "WAITING FOR WI-FI"; return false; }
        PlexLibrary lib = PlexLink.get(ctx).library();
        if (lib == null) { status = "SIGN IN TO PLEX"; return false; }
        boolean ok = true;
        for (Kept k : lists()) {
            if (stop.getAsBoolean()) return false;
            try {
                List<Track> now = lib.playlistTracks(k.key);
                // An empty answer for a playlist that had songs is more likely a hiccup than an emptied playlist.
                if (now.isEmpty() && !k.songs.isEmpty()) { ok = false; continue; }
                synchronized (this) { k.songs = now; save(); }
            } catch (PlexHttp.HttpError e) { // deleted on the server, or refused: keep what we have
                Log.i("Spinbox", "keep: playlist answered " + e.getMessage());
            } catch (IOException e) { ok = false; }
        }
        Map<String, Track> want = wanted();
        if (ok) {
            prefs.edit().putLong("keptAt", System.currentTimeMillis()).apply();
            downloads.unkeep(want.keySet());
        }
        List<Track> todo = new ArrayList<>();
        for (Track t : want.values()) if (!downloads.markKept(t)) todo.add(t);
        recount();
        left = todo.size();
        long t0 = SystemClock.elapsedRealtime();
        Round r = new Round(lib, todo, stop);
        Thread[] crew = new Thread[AT_ONCE];
        for (int i = 0; i < crew.length; i++) {
            String slot = "-keep" + i;
            crew[i] = new Thread(() -> r.work(slot), "spinbox" + slot);
            crew[i].setPriority(Thread.MIN_PRIORITY);
            crew[i].start();
        }
        try {
            for (Thread w : crew) w.join();
        } catch (InterruptedException e) { return false; }
        if (r.fetched > 0) {
            Log.i("Spinbox", "keep: " + r.fetched + " songs, " + (r.bytes >> 20) + " MB in " + (SystemClock.elapsedRealtime() - t0) / 1000 + " s, " + r.failed + " failed");
            try { Levels.get(ctx).fetch(lib, new ArrayList<>(want.values())); } catch (IOException ignored) {} // to level them offline
        }
        if (r.ended != null) { status = r.ended; return r.ended.equals("FULL"); }
        int skipped = r.failed;
        if (skipped > 0) status = skipped + " FAILED";
        return ok && skipped == 0;
    }

    /** One pass over the missing songs, shared by a few threads. */
    private final class Round {
        private final PlexLibrary lib;
        private final java.util.Iterator<Track> todo;
        private final BooleanSupplier stop;
        private long coming; // bytes expected from downloads in progress
        private int troubles;
        int fetched, failed;
        long bytes;
        volatile String ended; // why it stopped early

        Round(PlexLibrary lib, List<Track> todo, BooleanSupplier stop) {
            this.lib = lib;
            this.todo = todo.iterator();
            this.stop = stop;
        }

        private synchronized Track next() {
            while (ended == null && todo.hasNext()) {
                if (stop.getAsBoolean()) { ended = left + " TO GO"; return null; }
                if (!onWifi()) { ended = "WAITING FOR WI-FI"; return null; }
                Track t = todo.next();
                if (!wanted().containsKey(t.ratingKey)) { left--; continue; } // no longer kept
                long guess = t.durationMs * 40; // 320 kbps
                if (downloads.keptBytes() + coming + guess > limitGb() * (1L << 30) || downloads.dir().getUsableSpace() < SPARE + coming + guess) {
                    ended = "FULL";
                    return null;
                }
                coming += guess;
                return t;
            }
            return null;
        }

        void work(String slot) {
            Track t;
            while ((t = next()) != null) {
                File f = null;
                IOException wrong = null;
                try {
                    f = fetch(lib, t, slot, () -> ended != null || stop.getAsBoolean());
                } catch (IOException e) { wrong = e; }
                synchronized (this) {
                    coming -= t.durationMs * 40;
                    if (wrong != null) {
                        Log.i("Spinbox", "keep: song failed, " + wrong.getMessage());
                        failed++;
                        left--;
                        if (++troubles >= 6) ended = "SERVER BUSY"; // later
                        continue;
                    }
                    if (f == null) { if (ended == null) ended = left + " TO GO"; return; }
                    left--;
                    if (!wanted().containsKey(t.ratingKey)) { f.delete(); continue; } // let go while it came in
                    downloads.putKept(t, f);
                    bytes += f.length();
                    fetched++;
                    troubles = 0;
                    for (Kept k : lists()) if (k.songs.contains(t)) k.have++;
                }
            }
        }
    }
    /** Wait until no music is being streamed. False if told to stop. */
    private static boolean quiet(BooleanSupplier stop) throws InterruptedException {
        while (StreamSource.ACTIVE.get() > 0) {
            if (stop.getAsBoolean()) return false;
            Thread.sleep(700);
        }
        return !stop.getAsBoolean();
    }

    /**
     * Already compressed files are copied as they are; the rest (FLAC and such) are converted to 320K MP3 by
     * the server. A second connection makes the server cut off the first, so this gets out of the way
     * whenever music starts streaming, and carries on afterwards (a conversion has to start over).
     * Null if told to stop.
     */
    private File fetch(PlexLibrary lib, Track t, String slot, BooleanSupplier stop) throws IOException {
        String ext = "";
        String path = t.partKey == null ? "" : t.partKey.split("\\?")[0];
        int dot = path.lastIndexOf('.');
        if (dot > path.lastIndexOf('/')) ext = path.substring(dot + 1).toLowerCase(Locale.ROOT);
        boolean copy = ext.equals("mp3") || ext.equals("aac") || ext.equals("ogg") || ext.equals("opus");
        File out = new File(downloads.dir(), t.ratingKey + "." + (copy ? ext : "mp3")), tmp = new File(downloads.dir(), t.ratingKey + ".keeping");
        long pos = 0;
        int tries = 0;
        try {
            while (true) {
                if (!quiet(stop)) return null;
                HttpURLConnection c = (HttpURLConnection) new URL(copy ? lib.directUrl(t) : lib.transcodeUrl(t, 320, slot)).openConnection();
                boolean aside = false;
                try {
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(45000);
                    for (Map.Entry<String, String> h : lib.streamHeaders(slot).entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
                    if (pos > 0) c.setRequestProperty("Range", "bytes=" + pos + "-");
                    int code = c.getResponseCode();
                    if (code >= 400) throw new PlexError(code);
                    if (code != 206) pos = 0;
                    try (InputStream in = c.getInputStream(); java.io.RandomAccessFile o = new java.io.RandomAccessFile(tmp, "rw")) {
                        o.setLength(pos);
                        o.seek(pos);
                        byte[] b = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(b)) > 0) {
                            o.write(b, 0, n);
                            pos += n;
                            if (stop.getAsBoolean()) return null;
                            if (StreamSource.ACTIVE.get() > 0) { aside = true; break; }
                        }
                    }
                    if (!aside) {
                        check(tmp, t, copy);
                        break;
                    }
                } catch (PlexError e) {
                    if (e.code < 500 || ++tries >= 4) throw e;
                    Thread.sleep(2000L * tries);
                } catch (IOException e) {
                    if (++tries >= 4) throw e;
                    Thread.sleep(1500L * tries);
                } finally {
                    c.disconnect();
                }
                if (!copy) pos = 0;
            }
            if (out.exists()) out.delete();
            if (!tmp.renameTo(out)) throw new IOException("couldn't save");
            return out;
        } catch (InterruptedException e) {
            return null;
        } finally {
            tmp.delete();
        }
    }

    private static final class PlexError extends IOException {
        final int code;
        PlexError(int code) { super("HTTP " + code); this.code = code; }
    }

    /**
     * Playable, and for a conversion the whole song: a dropped connection can look like its end. (A copy that
     * ends early is noticed while reading; its length isn't checked because some MP3s misreport it.)
     */
    private static void check(File f, Track t, boolean copy) throws IOException {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        long ms = 0;
        try {
            r.setDataSource(f.getPath());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            ms = d == null ? 0 : Long.parseLong(d);
        } catch (RuntimeException e) {
            throw new IOException("not a playable file");
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
        if (ms <= 0) throw new IOException("not a playable file");
        if (!copy && t.durationMs > 0 && ms < t.durationMs * 0.95 - 2000)
            throw new IOException("incomplete: " + ms / 1000 + " of " + t.durationMs / 1000 + " s");
    }
    // ---------------------------------------------------------------- saved list

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (Kept k : lists) {
                JSONArray s = new JSONArray();
                for (Track t : k.songs) s.put(Player.toJson(t));
                a.put(new JSONObject().put("key", k.key).put("title", k.title).put("songs", s));
            }
            File tmp = new File(file.getPath() + ".tmp");
            Files.write(tmp.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file); }
        } catch (Exception e) {
            Log.w("Spinbox", "keep: list not saved");
        }
    }

    private void load() {
        if (!file.exists()) return;
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Kept k = new Kept();
                k.key = o.getString("key");
                k.title = o.optString("title", "?");
                JSONArray s = o.getJSONArray("songs");
                for (int j = 0; j < s.length(); j++) k.songs.add(Player.fromJson(s.getJSONObject(j)));
                lists.add(k);
            }
        } catch (Exception ignored) {}
    }
}
