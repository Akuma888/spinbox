package com.spinbox.player.play;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Offline copies of songs, in app-private storage (no permissions; removed with the app).
 * Downloads you ask for are kept until you remove them; songs cached automatically after you play
 * them are dropped oldest-first once they pass the Auto-Cache size. One background worker.
 */
public final class Downloads {
    public static final class Entry {
        public Track track;
        public String file;
        public long size, lastUsed;
        /** pinned: you downloaded it. kept: it is in a playlist kept on the phone (see Keeper). Neither: auto-cached. */
        public boolean pinned, kept;

        boolean cached() { return !pinned && !kept; }
    }

    private static Downloads instance;

    public static synchronized Downloads get(Context c) {
        if (instance == null) instance = new Downloads(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final File dir, index;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private final ArrayDeque<Object[]> queue = new ArrayDeque<>(); // {Track, Boolean pinned}
    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread worker;
    private volatile Track current;
    private Supplier<PlexLibrary> libs;
    public volatile boolean cellularOk;
    /** Auto-cache cap in bytes; 0 = don't auto-cache. */
    public volatile long autoCap;
    public volatile int failed;

    private Downloads(Context ctx) {
        this.ctx = ctx;
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        dir = new File(base, "music");
        dir.mkdirs();
        index = new File(dir, "index.json");
        load();
    }

    public void setLibrarySource(Supplier<PlexLibrary> libs) { this.libs = libs; }

    // ---------------------------------------------------------------- queries

    public synchronized boolean has(Track t) {
        if (t == null || t.ratingKey == null) return false;
        Entry e = entries.get(t.ratingKey);
        return e != null && new File(e.file).exists();
    }

    /** The local file for a track, or null. */
    public synchronized File fileFor(Track t) {
        if (!has(t)) return null;
        Entry e = entries.get(t.ratingKey);
        e.lastUsed = System.currentTimeMillis();
        return new File(e.file);
    }

    public synchronized boolean isPinned(Track t) {
        Entry e = t == null ? null : entries.get(t.ratingKey);
        return e != null && e.pinned;
    }

    /** Your downloads (kept) first, then auto-cached songs, each sorted by artist, album, track. */
    public synchronized List<Track> tracks(boolean pinnedOnly) {
        List<Entry> list = new ArrayList<>();
        for (Entry e : entries.values()) if (!pinnedOnly || e.pinned) list.add(e);
        Collections.sort(list, (a, b) -> {
            int c = a.track.artist.compareToIgnoreCase(b.track.artist);
            if (c == 0) c = a.track.album.compareToIgnoreCase(b.track.album);
            if (c == 0) c = Integer.compare(a.track.trackNo, b.track.trackNo);
            return c;
        });
        List<Track> out = new ArrayList<>();
        for (Entry e : list) out.add(e.track);
        return out;
    }

    public synchronized int count(boolean pinned) {
        int n = 0;
        for (Entry e : entries.values()) if (pinned ? e.pinned : e.cached()) n++;
        return n;
    }

    /** Songs on the phone, for any reason. */
    public synchronized int total() { return entries.size(); }

    public synchronized boolean isCached(Track t) {
        Entry e = t == null ? null : entries.get(t.ratingKey);
        return e != null && e.cached();
    }

    // ---------------------------------------------------------------- for kept playlists

    File dir() { return dir; }

    synchronized long keptBytes() {
        long n = 0;
        for (Entry e : entries.values()) if (e.kept) n += e.size;
        return n;
    }

    /** The song is in a kept playlist. False if it still has to be fetched. */
    synchronized boolean markKept(Track t) {
        if (!has(t)) return false;
        Entry e = entries.get(t.ratingKey);
        if (!e.kept) { e.kept = true; save(); }
        return true;
    }

    synchronized void putKept(Track t, File f) {
        Entry e = entries.get(t.ratingKey);
        if (e == null) e = new Entry();
        else if (!f.getPath().equals(e.file)) new File(e.file).delete();
        e.track = t;
        e.file = f.getPath();
        e.size = f.length();
        e.kept = true;
        e.lastUsed = System.currentTimeMillis();
        entries.put(t.ratingKey, e);
        save();
    }

    /** Let go of songs no kept playlist has any more; ones you downloaded yourself stay. */
    synchronized void unkeep(java.util.Set<String> stillWanted) {
        boolean changed = false;
        for (java.util.Iterator<Entry> it = entries.values().iterator(); it.hasNext(); ) {
            Entry e = it.next();
            if (!e.kept || stillWanted.contains(e.track.ratingKey)) continue;
            e.kept = false;
            changed = true;
            if (e.pinned) continue;
            new File(e.file).delete();
            it.remove();
        }
        if (changed) save();
    }

    public synchronized long bytes(boolean pinned) {
        long n = 0;
        for (Entry e : entries.values()) if (pinned ? e.pinned : e.cached()) n += e.size;
        return n;
    }

    public synchronized long totalBytes() {
        long n = 0;
        for (Entry e : entries.values()) n += e.size;
        return n;
    }

    public synchronized int queued() { return queue.size() + (current != null ? 1 : 0); }

    public static String size(long b) {
        if (b >= 1L << 30) return String.format(java.util.Locale.US, "%.1f GB", b / (double) (1L << 30));
        return Math.max(0, b >> 20) + " MB";
    }

    // ---------------------------------------------------------------- changes

    /** Queue songs; pinned = keep until removed (a download you asked for), else auto-cache. */
    public synchronized int download(List<Track> tracks, boolean pinned) {
        int added = 0;
        for (Track t : tracks) {
            if (t.ratingKey == null || t.partKey == null) continue;
            Entry e = entries.get(t.ratingKey);
            if (e != null && new File(e.file).exists()) {
                if (pinned && !e.pinned) { e.pinned = true; added++; }
                continue;
            }
            boolean inQueue = current != null && current.ratingKey.equals(t.ratingKey);
            for (Object[] j : queue) if (((Track) j[0]).ratingKey.equals(t.ratingKey)) { inQueue = true; if (pinned) j[1] = true; }
            if (inQueue) continue;
            queue.add(new Object[]{t, pinned});
            added++;
        }
        save();
        startWorker();
        return added;
    }

    public synchronized void remove(Track t) {
        Entry e = entries.get(t.ratingKey);
        if (e != null && e.kept) e.pinned = false; // a kept playlist still needs it
        else if (e != null) {
            entries.remove(t.ratingKey);
            new File(e.file).delete();
        }
        save();
    }

    public synchronized void removeAll() {
        queue.clear();
        for (Entry e : entries.values()) new File(e.file).delete();
        entries.clear();
        save();
    }

    /** Drop auto-cached songs (oldest first) until they fit under the Auto-Cache size. */
    private synchronized void evict() {
        long cap = autoCap;
        long used = bytes(false);
        if (used <= cap) return;
        List<Entry> cached = new ArrayList<>();
        for (Entry e : entries.values()) if (e.cached()) cached.add(e);
        Collections.sort(cached, (a, b) -> Long.compare(a.lastUsed, b.lastUsed));
        for (Entry e : cached) {
            if (used <= cap) break;
            entries.remove(e.track.ratingKey);
            new File(e.file).delete();
            used -= e.size;
        }
        save();
    }

    public void trim() { evict(); }

    // ---------------------------------------------------------------- worker

    private synchronized void startWorker() {
        if (worker != null && worker.isAlive()) return;
        worker = new Thread(this::run, "spinbox-downloads");
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
    }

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

    private void run() {
        while (true) {
            Object[] job;
            synchronized (this) {
                job = queue.poll();
                if (job == null) { current = null; worker = null; return; }
                current = (Track) job[0];
            }
            Track t = (Track) job[0];
            boolean pinned = (Boolean) job[1];
            while (!cellularOk && onCellular()) { // wait for Wi-Fi
                try { Thread.sleep(15000); } catch (InterruptedException e) { return; }
            }
            PlexLibrary lib = libs == null ? null : libs.get();
            if (lib == null) { failed++; continue; }
            try {
                File f = fetch(lib, t);
                try { Levels.get(ctx).fetch(lib, Collections.singletonList(t)); } catch (Exception ignored) {} // to level it offline
                Entry e = new Entry();
                e.track = t;
                e.file = f.getPath();
                e.size = f.length();
                e.pinned = pinned;
                e.lastUsed = System.currentTimeMillis();
                synchronized (this) {
                    entries.put(t.ratingKey, e);
                    current = null;
                    save();
                }
                if (!pinned) evict();
            } catch (Exception ex) {
                failed++;
                synchronized (this) { current = null; }
            }
        }
    }

    private File fetch(PlexLibrary lib, Track t) throws Exception {
        String url = lib.directUrl(t);
        if (url == null) throw PlexHttp.fail("NO FILE");
        String ext = "audio";
        String path = t.partKey.split("\\?")[0];
        int dot = path.lastIndexOf('.');
        if (dot > path.lastIndexOf('/') && path.length() - dot <= 6) ext = path.substring(dot + 1).toLowerCase(java.util.Locale.US);
        File out = new File(dir, t.ratingKey + "." + ext), tmp = new File(dir, t.ratingKey + ".part");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            for (Map.Entry<String, String> h : lib.streamHeaders().entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
            if (c.getResponseCode() >= 400) throw PlexHttp.fail("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(tmp)) {
                byte[] b = new byte[64 * 1024];
                int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
            }
        } finally {
            c.disconnect();
        }
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) throw PlexHttp.fail("SAVE FAILED");
        return out;
    }

    // ---------------------------------------------------------------- index file

    private synchronized void save() {
        try {
            JSONArray a = new JSONArray();
            for (Entry e : entries.values()) {
                JSONObject o = Player.toJson(e.track);
                o.put("_f", e.file).put("_s", e.size).put("_p", e.pinned).put("_k", e.kept).put("_u", e.lastUsed);
                a.put(o);
            }
            File tmp = new File(index.getPath() + ".tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes(StandardCharsets.UTF_8)); }
            if (!tmp.renameTo(index)) { index.delete(); tmp.renameTo(index); }
        } catch (Exception ignored) {}
    }

    private void load() {
        if (!index.exists()) return;
        try {
            byte[] b = new byte[(int) index.length()];
            try (FileInputStream in = new FileInputStream(index)) {
                int n = 0;
                while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            }
            JSONArray a = new JSONArray(new String(b, StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry();
                e.track = Player.fromJson(o);
                e.file = o.optString("_f");
                e.size = o.optLong("_s");
                e.pinned = o.optBoolean("_p");
                e.kept = o.optBoolean("_k");
                e.lastUsed = o.optLong("_u");
                if (e.track.ratingKey != null && new File(e.file).exists()) entries.put(e.track.ratingKey, e);
            }
        } catch (Exception ignored) {}
    }
}
