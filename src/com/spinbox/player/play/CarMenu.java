package com.spinbox.player.play;

import android.content.Context;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser.MediaItem;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.spinbox.player.model.Album;
import com.spinbox.player.model.Artist;
import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.plex.PlexLink;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * What Android Auto shows and plays. Menus are ids: "album:123" opens an album, "t|album:123|456" plays
 * song 456 as part of it, "shuffle|playlist:9" shuffles a playlist. Long A-Z lists are split by letter.
 */
public final class CarMenu {
    static final String ROOT = "root";
    static final int STYLE_LIST = 1, STYLE_GRID = 2;
    private static final int SPLIT_OVER = 100, MAX_SHOWN = 500;
    private static final String SIGN_IN = "Open Spinbox on your phone and sign in to Plex";

    private final Context ctx;
    private final Player p;
    private final Downloads downloads;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());
    private int gen;

    /** Song lists opened recently, so picking a song starts at once. */
    private final Map<String, List<Track>> recent = Collections.synchronizedMap(new LinkedHashMap<String, List<Track>>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<Track>> e) { return size() > 12; }
    });

    CarMenu(Context ctx, Player p) {
        this.ctx = ctx;
        this.p = p;
        downloads = Downloads.get(ctx);
    }

    /** Thrown with words for the car's screen. */
    private static final class Say extends Exception { Say(String s) { super(s); } }

    private PlexLibrary lib() throws Say {
        PlexLibrary l = PlexLink.get(ctx).library();
        if (l == null) throw new Say(SIGN_IN);
        return l;
    }

    // ---------------------------------------------------------------- menus

    /** A menu's items, off the main thread; null if it couldn't load. */
    void children(String id, Consumer<List<MediaItem>> done) {
        pool.execute(() -> {
            List<MediaItem> out = null;
            try {
                out = build(id);
            } catch (Exception e) {
                String why = words(e);
                main.post(() -> p.showError(why));
            }
            done.accept(out);
        });
    }

    private List<MediaItem> build(String id) throws Exception {
        List<MediaItem> out = new ArrayList<>();
        if (id.equals(ROOT)) {
            out.add(folder("home", "Home", null, icon("car_home"), STYLE_LIST));
            out.add(folder("playlists", "Playlists", null, icon("car_playlist"), STYLE_LIST));
            out.add(folder("artists", "Artists", null, icon("car_artist"), STYLE_LIST));
            out.add(folder("albums", "Albums", null, icon("car_album"), STYLE_LIST));
        } else if (id.equals("home")) {
            out.add(song("shuffle|all", "Shuffle Songs", "Your whole library", icon("car_shuffle")));
            out.add(folder("recent", "Recently Added", null, icon("car_recent"), STYLE_GRID));
            out.add(folder("genres", "Genres", null, icon("car_genre"), STYLE_LIST));
            int n = downloads.count(true) + downloads.count(false);
            if (n > 0) out.add(folder("downloads", "Downloads", n == 1 ? "1 song" : n + " songs", icon("car_download"), STYLE_LIST));
        } else if (id.equals("playlists")) {
            for (Artist a : lib().playlists()) out.add(folder("playlist:" + a.ratingKey, a.title, null, art(a.thumb, "car_playlist"), STYLE_LIST));
        } else if (id.equals("artists") || id.equals("albums")) {
            byLetter(out, id.equals("artists"));
        } else if (id.startsWith("ar:") || id.startsWith("al:")) {
            String[] r = id.split(":");
            range(out, r[0].equals("ar"), Integer.parseInt(r[1]), Integer.parseInt(r[2]));
        } else if (id.equals("recent")) {
            for (Album a : lib().recentAlbums()) out.add(album(a));
        } else if (id.equals("genres")) {
            for (String[] g : lib().genres()) out.add(folder("genre:" + g[1], g[0], null, null, STYLE_LIST));
        } else if (id.startsWith("genre:")) {
            for (Artist a : lib().artistPage(id.substring(6), 0, MAX_SHOWN).items) out.add(artist(a));
        } else if (id.startsWith("artist:")) {
            out.add(song("shuffle|" + id, "Shuffle all", null, icon("car_shuffle")));
            for (Album a : lib().artistAlbums(id.substring(7))) out.add(album(a));
        } else if (id.startsWith("album:") || id.startsWith("playlist:") || id.equals("downloads")) {
            List<Track> list = tracks(id);
            boolean isAlbum = id.startsWith("album:");
            if (!isAlbum && list.size() > 1) out.add(song("shuffle|" + id, "Shuffle all", null, icon("car_shuffle")));
            for (Track t : list.subList(0, Math.min(MAX_SHOWN, list.size())))
                out.add(song("t|" + id + "|" + t.ratingKey, t.title, t.artist, isAlbum ? null : art(t.thumb, "car_album")));
        } else throw new Say("That menu isn't available");
        return out;
    }

    /** Artists or albums: one list if it's short, else a folder per letter. */
    private void byLetter(List<MediaItem> out, boolean artists) throws Exception {
        List<Object[]> l = letters(artists);
        int total = (Integer) l.get(l.size() - 1)[1];
        if (total <= SPLIT_OVER || l.size() < 3) { range(out, artists, 0, Math.min(total, MAX_SHOWN)); return; }
        for (int i = 0; i + 1 < l.size(); i++) {
            int start = (Integer) l.get(i)[1], n = (Integer) l.get(i + 1)[1] - start;
            if (n <= 0) continue;
            out.add(folder((artists ? "ar:" : "al:") + start + ":" + n, String.valueOf(l.get(i)[0]), count(artists, n), null,
                    artists || n > SPLIT_OVER * 2 ? STYLE_LIST : STYLE_GRID));
        }
    }

    private static String count(boolean artists, int n) {
        return n + (artists ? (n == 1 ? " artist" : " artists") : (n == 1 ? " album" : " albums"));
    }

    private void range(List<MediaItem> out, boolean artists, int start, int n) throws Exception {
        if (n > SPLIT_OVER * 2) { chunks(out, artists, start, n); return; }
        if (artists) for (Artist a : lib().artists(start, n).items) out.add(artist(a));
        else for (Album a : lib().albums(start, n).items) out.add(album(a));
    }

    /** A letter with hundreds of entries: folders named after the first entry in each stretch. */
    private void chunks(List<MediaItem> out, boolean artists, int start, int n) throws Exception {
        PlexLibrary l = lib();
        int size = Math.max(SPLIT_OVER, (n + 29) / 30); // at most 30 folders
        List<java.util.concurrent.Future<String>> names = new ArrayList<>();
        for (int at = start; at < start + n; at += size) {
            int i = at;
            names.add(small.submit(() -> {
                if (artists) { List<Artist> r = l.artists(i, 1).items; return r.isEmpty() ? "" : r.get(0).title; }
                List<Album> r = l.albums(i, 1).items;
                return r.isEmpty() ? "" : r.get(0).title;
            }));
        }
        for (int k = 0; k < names.size(); k++) {
            int at = start + k * size, m = Math.min(size, start + n - at);
            // sized to open as a plain list next time, not split again
            out.add(folder((artists ? "ar:" : "al:") + at + ":" + Math.min(m, SPLIT_OVER * 2), "From \u201c" + names.get(k).get() + "\u201d",
                    count(artists, m), null, artists ? STYLE_LIST : STYLE_GRID));
        }
    }

    // ---- the letter index, remembered: on a big library the server takes many seconds to work it out ----

    private static final long FRESH_MS = 6 * 3600 * 1000L;
    private final ExecutorService small = Executors.newFixedThreadPool(8);
    private final Map<String, List<Object[]>> index = new java.util.concurrent.ConcurrentHashMap<>();

    /** {letter, first row} for each letter, ending with {'.', total}. */
    private List<Object[]> letters(boolean artists) throws Exception {
        PlexLibrary l = lib();
        String k = (artists ? "artists" : "albums") + "-" + l.section();
        List<Object[]> have = index.get(k);
        android.content.SharedPreferences prefs = ctx.getSharedPreferences("car", Context.MODE_PRIVATE);
        if (have == null) {
            have = unpack(prefs.getString(k, ""));
            if (have != null) index.put(k, have);
        }
        if (have != null && System.currentTimeMillis() - prefs.getLong(k + "-at", 0) < FRESH_MS) return have;
        java.util.concurrent.Future<List<Object[]>> f = small.submit(() -> {
            List<Object[]> r = new ArrayList<>(l.letters(artists ? PlexLibrary.ARTIST : PlexLibrary.ALBUM));
            int total = artists ? l.artists(0, 1).total : l.albums(0, 1).total;
            r.add(new Object[]{'.', total});
            StringBuilder s = new StringBuilder();
            for (Object[] e : r) s.append(e[0]).append(e[1]).append('\n');
            prefs.edit().putString(k, s.toString()).putLong(k + "-at", System.currentTimeMillis()).apply();
            index.put(k, r);
            return r;
        });
        return have != null ? have : f.get(); // an old index is close enough while the new one loads
    }

    private static List<Object[]> unpack(String s) {
        List<Object[]> r = new ArrayList<>();
        try {
            for (String line : s.split("\n")) // (saved text can gain blanks at the end)
                if (line.trim().length() > 1) r.add(new Object[]{line.charAt(0), Integer.parseInt(line.substring(1).trim())});
        } catch (NumberFormatException e) { return null; }
        return r.isEmpty() ? null : r;
    }

    /** Get the letter indexes ready before anyone opens Artists or Albums. */
    void warm() {
        pool.execute(() -> {
            try { letters(true); letters(false); } catch (Exception ignored) {}
        });
    }
    private MediaItem artist(Artist a) {
        return folder("artist:" + a.ratingKey, a.title, null, art(a.thumb, "car_artist"), STYLE_GRID);
    }

    private MediaItem album(Album a) {
        String sub = a.year > 0 ? (a.artist.isEmpty() ? "" : a.artist + " \u00b7 ") + a.year : a.artist;
        return folder("album:" + a.ratingKey, a.title, sub, art(a.thumb, "car_album"), STYLE_LIST);
    }

    private static MediaItem folder(String id, String title, String sub, Uri icon, int style) {
        Bundle x = new Bundle();
        x.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", style);
        x.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", STYLE_LIST);
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub)
                .setIconUri(icon).setExtras(x).build(), MediaItem.FLAG_BROWSABLE);
    }

    private static MediaItem song(String id, String title, String sub, Uri icon) {
        return new MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub)
                .setIconUri(icon).build(), MediaItem.FLAG_PLAYABLE);
    }

    private Uri icon(String name) { return Uri.parse("android.resource://" + ctx.getPackageName() + "/drawable/" + name); }

    private Uri art(String thumb, String fallback) {
        Uri u = ArtProvider.uri(thumb);
        return u != null ? u : icon(fallback);
    }

    // ---------------------------------------------------------------- playing

    /** The songs behind an id like "album:123". */
    private List<Track> tracks(String id) throws Exception {
        if (id.equals("downloads")) return downloads.tracks(false);
        List<Track> l = recent.get(id);
        if (l != null) return l;
        String key = id.substring(id.indexOf(':') + 1);
        if (id.startsWith("album:")) l = lib().albumTracks(key);
        else if (id.startsWith("playlist:")) l = lib().playlistTracks(key);
        else if (id.startsWith("artist:")) l = lib().artistTracks(key);
        else throw new Say("That can't be played");
        recent.put(id, l);
        return l;
    }

    /** Fetch in the background, then start on the main thread; a newer request wins. */
    private void start(Callable<Runnable> work) {
        int g = ++gen;
        p.beginLoad();
        pool.execute(() -> {
            Runnable go = null;
            String err = null;
            try { go = work.call(); } catch (Exception e) { err = words(e); }
            Runnable fgo = go;
            String ferr = err;
            main.post(() -> {
                if (g != gen) return;
                if (fgo != null) fgo.run();
                p.endLoad(ferr);
            });
        });
    }

    void play(String id) {
        start(() -> {
            if (id.equals("shuffle|all")) return shuffleAll();
            if (id.startsWith("shuffle|artist:")) return artistMix(id.substring(15));
            if (id.startsWith("shuffle|")) return shuffled(tracks(id.substring(8)));
            String[] s = id.split("\\|");
            if (s.length != 3 || !s[0].equals("t")) throw new Say("That can't be played");
            return from(tracks(s[1]), s[2]);
        });
    }

    /** Play with nothing chosen: carry on where you left off, else shuffle the library. */
    void anything() {
        if (p.hasQueue()) p.resume();
        else start(this::shuffleAll);
    }

    private Runnable shuffleAll() throws Exception {
        if (p.offlineOnly) return shuffled(downloads.tracks(false));
        PlexLibrary l = lib();
        List<Track> first = quickMix(l, 10);
        if (first.isEmpty()) {
            PlexLibrary.Queue q = l.libraryQueue(true, null);
            if (q.items.isEmpty()) throw new Say("No songs in this library");
            return () -> p.playQueue(q);
        }
        return () -> {
            p.play(first, 0);
            int seq = p.playSeq();
            pool.execute(() -> followOn(l, seq));
        };
    }

    /** The whole library, shuffled by the server, to come after the quick mix. */
    private void followOn(PlexLibrary l, int seq) {
        for (int tries = 0; tries < 2; tries++) {
            try {
                PlexLibrary.Queue q = l.libraryQueue(true, null);
                main.post(() -> p.extend(q, seq));
                return;
            } catch (Exception ignored) {}
        }
        PlexLibrary.Queue more = new PlexLibrary.Queue(); // the server's too busy: keep going with more picks
        more.items.addAll(quickMix(l, 40));
        main.post(() -> p.extend(more, seq));
    }

    /**
     * Random songs within a second or two: one each from random albums. Shuffling a library of hundreds
     * of thousands of songs takes the server 10 seconds or more. Empty if the album index isn't known yet.
     */
    private List<Track> quickMix(PlexLibrary l, int n) {
        List<Track> out = Collections.synchronizedList(new ArrayList<>());
        List<Object[]> idx = index.get("albums-" + l.section());
        if (idx == null) idx = unpack(ctx.getSharedPreferences("car", Context.MODE_PRIVATE).getString("albums-" + l.section(), ""));
        int albums = idx == null ? 0 : (Integer) idx.get(idx.size() - 1)[1];
        if (albums <= 0) return out;
        long t0 = android.os.SystemClock.elapsedRealtime();
        java.util.Random rnd = new java.util.Random();
        java.util.concurrent.CountDownLatch left = new java.util.concurrent.CountDownLatch(n);
        for (int i = 0; i < n; i++) small.execute(() -> {
            try {
                List<Album> a = l.albums(rnd.nextInt(albums), 1).items;
                List<Track> t = a.isEmpty() ? new ArrayList<>() : l.albumTracks(a.get(0).ratingKey);
                if (!t.isEmpty()) out.add(t.get(rnd.nextInt(t.size())));
            } catch (Exception ignored) {}
            left.countDown();
            if (left.getCount() == n - 1 || left.getCount() == 0) android.util.Log.i("Spinbox", "quick mix: " + (n - left.getCount()) + " of " + n + " after " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms");
        });
        try { left.await(n > 10 ? 15 : 3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        synchronized (out) { return new ArrayList<>(out); }
    }

    private Runnable shuffled(List<Track> list) throws Say {
        if (list.isEmpty()) throw new Say("No songs here");
        List<Track> l = new ArrayList<>(list);
        Collections.shuffle(l);
        return () -> p.play(l, 0);
    }

    private Runnable from(List<Track> list, String key) throws Say {
        for (int i = 0; i < list.size(); i++) {
            int at = i;
            if (list.get(i).ratingKey.equals(key)) return () -> p.play(list, at);
        }
        throw new Say("That song isn't there any more");
    }

    // ---------------------------------------------------------------- "play ... on Spinbox"
    //
    // The Assistant waits 10 seconds for music, then says it can't help. So: ask the server several ways
    // at once, stop at the first clear match, and after a few seconds take the best answer so far.

    private static final long SEARCH_MS = 5500;

    public void search(String query, Bundle extras) {
        Bundle x = extras == null ? Bundle.EMPTY : extras;
        String q = Spoken.request(query == null ? "" : query.trim());
        String title = part(x, "title"), album = part(x, "album"), artist = part(x, "artist"), playlist = part(x, "playlist");
        if (q.isEmpty() && title.isEmpty() && album.isEmpty() && artist.isEmpty() && playlist.isEmpty()) { anything(); return; }
        long t0 = android.os.SystemClock.elapsedRealtime();
        start(() -> {
            Search s = new Search(lib());
            Runnable r = null;
            if (!title.isEmpty()) r = s.byArtist(title, artist);
            else if (!album.isEmpty()) r = s.byArtist(album, artist);
            else if (!artist.isEmpty()) r = s.any(artist, false);
            else if (!playlist.isEmpty()) r = s.any(playlist, true);
            if (r == null && !q.isEmpty()) r = s.free(q);
            String heard = !q.isEmpty() ? q : !title.isEmpty() ? title : !album.isEmpty() ? album : !artist.isEmpty() ? artist : playlist;
            android.util.Log.i("Spinbox", "voice: \"" + heard + "\" -> " + (r == null ? s.unreachable ? "server unreachable" : "nothing" : s.found)
                    + " in " + (android.os.SystemClock.elapsedRealtime() - t0) + " ms");
            if (r == null) throw new Say(s.unreachable ? "Can't reach your Plex server right now" : "Couldn't find " + heard);
            return r;
        });
    }

    private static String part(Bundle x, String name) {
        String s = x.getString("android.intent.extra." + name);
        return s == null ? "" : s.trim();
    }

    /** One spoken request. */
    private final class Search {
        private final PlexLibrary l;
        private final long until = android.os.SystemClock.elapsedRealtime() + SEARCH_MS;
        boolean unreachable;
        String found = "";

        Search(PlexLibrary l) { this.l = l; }

        private <T> java.util.concurrent.Future<T> ask(Callable<T> c) { return small.submit(c); }

        /** The answer, or null if it failed or time's up. */
        private <T> T get(java.util.concurrent.Future<T> f) {
            if (f == null) return null;
            try {
                return f.get(Math.max(1, until - android.os.SystemClock.elapsedRealtime()), java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.ExecutionException e) {
                unreachable = true;
            } catch (Exception ignored) {}
            return null;
        }

        /** Plain words: "X by Y", else a playlist, artist, song or album by that name. */
        Runnable free(String q) throws Exception {
            int by = q.toLowerCase(java.util.Locale.ROOT).lastIndexOf(" by ");
            String bare = Spoken.bare(q);
            if (by > 0 && bare.equals(q)) {
                Runnable r = byArtist(q.substring(0, by).trim(), q.substring(by + 4).trim());
                if (r != null) return r;
            }
            String name = bare.replaceAll("(?i)^(my |the )?playlist (called |named )?|( playlist)$", "").trim();
            return any(name.isEmpty() ? bare : name, !name.equals(bare));
        }

        Runnable any(String said, boolean saidPlaylist) throws Exception {
            java.util.concurrent.Future<List<PlexLibrary.Hit>> names = ask(() -> l.titled("artist", said, 60, null));
            String word = Spoken.keyword(said);
            java.util.concurrent.Future<List<PlexLibrary.Hit>> loose = word.isEmpty() || word.equalsIgnoreCase(said) ? null
                    : ask(() -> l.titled("artist", word, 200, null));
            java.util.concurrent.Future<List<Artist>> lists = ask(l::playlists);

            List<Artist> pl = get(lists);
            Artist bestList = null;
            int listScore = Spoken.NO;
            for (Artist a : pl == null ? new ArrayList<Artist>() : pl) {
                int sc = Spoken.score(a.title, said);
                if (sc < listScore) { listScore = sc; bestList = a; }
            }
            if (bestList != null && listScore <= (saidPlaylist ? Spoken.CONTAINS : Spoken.SAME)) {
                found = "playlist " + bestList.title;
                return shuffled(tracks("playlist:" + bestList.ratingKey));
            }
            Best best = new Best(said, "");
            if (best.see(get(names)) || best.see(get(loose))) return play(best.hit);
            // the heavier search only now: run alongside, it slows the server's quick answers down
            java.util.concurrent.Future<List<PlexLibrary.Hit>> quick = ask(() -> l.quickSearch(said));
            if (best.see(get(quick))) return play(best.hit);
            // no clear match yet: the slower, complete title searches
            java.util.concurrent.Future<List<PlexLibrary.Hit>> songs = ask(() -> l.titled("track", said, 60, null));
            java.util.concurrent.Future<List<PlexLibrary.Hit>> albums = ask(() -> l.titled("album", said, 60, null));
            if (!best.see(get(songs))) best.see(get(albums));
            if (best.hit == null) best.takeFirst(get(quick));
            return best.hit == null ? null : play(best.hit);
        }

        /** A song or album, by an artist if one was named. If only the artist turns up, play the artist. */
        Runnable byArtist(String what, String who) throws Exception {
            if (who.isEmpty()) return any(what, false);
            java.util.concurrent.Future<List<PlexLibrary.Hit>> quick = ask(() -> l.quickSearch(what));
            java.util.concurrent.Future<List<PlexLibrary.Hit>> names = ask(() -> l.titled("artist", who, 60, null));
            String word = Spoken.keyword(who);
            java.util.concurrent.Future<List<PlexLibrary.Hit>> loose = word.isEmpty() || word.equalsIgnoreCase(who) ? null
                    : ask(() -> l.titled("artist", word, 200, null));
            Best artist = new Best(who, "");
            if (!artist.see(get(names))) artist.see(get(loose));
            Artist a = artist.hit != null && artist.hit.item instanceof Artist ? (Artist) artist.hit.item : null;
            Best best = new Best(what, who);
            if (a != null) { // straight to that artist's titles
                java.util.concurrent.Future<List<PlexLibrary.Hit>> songs = ask(() -> l.titled("track", what, 40, a.ratingKey));
                java.util.concurrent.Future<List<PlexLibrary.Hit>> albums = ask(() -> l.titled("album", what, 40, a.ratingKey));
                if (best.see(get(songs)) || best.see(get(albums))) return play(best.hit);
            }
            best.see(get(quick));
            if (best.hit != null) return play(best.hit);
            return a == null ? null : play(artist.hit);
        }

        private Runnable play(PlexLibrary.Hit h) throws Exception {
            found = h.kind + " " + title(h);
            return playHit(h);
        }
    }

    private static String title(PlexLibrary.Hit h) {
        return h.item instanceof Artist ? ((Artist) h.item).title : h.item instanceof Album ? ((Album) h.item).title : ((Track) h.item).title;
    }

    /** Keeps the closest result seen. On a tie an artist beats a song, and a song beats an album. */
    private static final class Best {
        final String said, who;
        PlexLibrary.Hit hit;
        int score = Spoken.NO * 10;

        Best(String said, String who) { this.said = said; this.who = who; }

        private static int kind(PlexLibrary.Hit h) { return h.kind.equals("artist") ? 0 : h.kind.equals("track") ? 1 : 2; }

        /** True once there's a clear match. */
        boolean see(List<PlexLibrary.Hit> hits) {
            if (hits != null) for (PlexLibrary.Hit h : hits) {
                int sc = Spoken.score(title(h), said);
                if (sc == Spoken.NO) continue;
                if (!who.isEmpty()) {
                    String by = h.item instanceof Track ? ((Track) h.item).artist : h.item instanceof Album ? ((Album) h.item).artist : "";
                    if (Spoken.score(by, who) == Spoken.NO) continue;
                }
                int s = sc * 10 + kind(h);
                if (s < score) { score = s; hit = h; }
            }
            return hit != null && score < (Spoken.NEARLY + 1) * 10;
        }

        /** Nothing resembles what was said: trust the server's own first guess. */
        void takeFirst(List<PlexLibrary.Hit> hits) {
            if (hits != null) for (PlexLibrary.Hit h : hits) if (hit == null || kind(h) < kind(hit)) hit = h;
        }
    }

    private Runnable playHit(PlexLibrary.Hit h) throws Exception {
        if (h.item instanceof Artist) return artistMix(((Artist) h.item).ratingKey);
        if (h.item instanceof Album) {
            List<Track> l = tracks("album:" + ((Album) h.item).ratingKey);
            if (l.isEmpty()) throw new Say("That album is empty");
            return () -> p.play(l, 0);
        }
        Track t = (Track) h.item;
        if (t.albumKey != null) { // the song, then the rest of its album
            List<Track> l = tracks("album:" + t.albumKey);
            if (l.contains(t)) return from(l, t.ratingKey);
        }
        return () -> p.play(Collections.singletonList(t), 0);
    }

    /** An artist, shuffled: starts with a few albums, since listing hundreds of songs takes the server seconds. */
    private Runnable artistMix(String key) throws Exception {
        PlexLibrary l = lib();
        List<Album> albums = new ArrayList<>(l.artistAlbums(key));
        Collections.shuffle(albums);
        List<java.util.concurrent.Future<List<Track>>> parts = new ArrayList<>();
        for (Album a : albums.subList(0, Math.min(4, albums.size()))) parts.add(small.submit(() -> l.albumTracks(a.ratingKey)));
        List<Track> mix = new ArrayList<>();
        long t0 = android.os.SystemClock.elapsedRealtime(), first = 0;
        List<java.util.concurrent.Future<List<Track>>> left = new ArrayList<>(parts);
        while (!left.isEmpty()) { // start with the first album in, plus any others within half a second
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - t0 > 4000 || first > 0 && now - first > 500) break;
            for (java.util.Iterator<java.util.concurrent.Future<List<Track>>> it = left.iterator(); it.hasNext(); ) {
                java.util.concurrent.Future<List<Track>> f = it.next();
                if (!f.isDone()) continue;
                it.remove();
                try { mix.addAll(f.get()); } catch (Exception ignored) {}
                if (first == 0 && !mix.isEmpty()) first = now;
            }
            Thread.sleep(25);
        }
        if (mix.isEmpty()) return shuffled(tracks("artist:" + key));
        Collections.shuffle(mix);
        return () -> {
            p.play(mix, 0);
            if (left.isEmpty() && albums.size() <= 4) return;
            int seq = p.playSeq();
            pool.execute(() -> { // everything else by them, to follow
                try {
                    PlexLibrary.Queue rest = new PlexLibrary.Queue();
                    for (Track t : tracks("artist:" + key)) if (!mix.contains(t)) rest.items.add(t);
                    Collections.shuffle(rest.items);
                    main.post(() -> p.extend(rest, seq));
                } catch (Exception ignored) {}
            });
        };
    }
    private static String words(Exception e) {
        if (e instanceof Say) return e.getMessage();
        android.util.Log.w("Spinbox", "car: " + e.getClass().getSimpleName());
        return "Can't reach your Plex server right now";
    }
}
