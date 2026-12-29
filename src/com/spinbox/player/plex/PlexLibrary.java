package com.spinbox.player.plex;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import com.spinbox.player.model.Album;
import com.spinbox.player.model.Artist;
import com.spinbox.player.model.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Browsing one music library on one server. If a request can't reach the server (not an HTTP error),
 * it asks for a fresh connection once (e.g. you left home Wi-Fi) and retries.
 */
public final class PlexLibrary {
    public interface Reconnect {
        /** Blocking: re-race the server's connections; return the new base URI or null. */
        String newUri();
    }

    public static final class Page<T> {
        public int total;
        public final List<T> items = new ArrayList<>();
    }

    public static final class Hit {
        public final String kind; // "artist", "album", "track"
        public final Object item;
        Hit(String kind, Object item) { this.kind = kind; this.item = item; }
    }

    public static final int ARTIST = 8, ALBUM = 9, TRACK = 10;

    private final Plex plex;
    private final String token, section, machineId;
    private final Reconnect reconnect;
    private volatile String uri;

    public PlexLibrary(Plex plex, String uri, String token, String section, String machineId, Reconnect reconnect) {
        this.plex = plex;
        this.uri = uri;
        this.token = token;
        this.section = section;
        this.machineId = machineId;
        this.reconnect = reconnect;
    }

    public String uri() { return uri; }
    public void setUri(String u) { if (u != null) uri = u; }
    public String section() { return section; }

    // ---------------------------------------------------------------- requests

    private JSONObject get(String path) throws IOException { return call("GET", path); }

    private String raw(String method, String path) throws IOException {
        try {
            return PlexHttp.send(method, uri + path, plex.headers(token), 20000);
        } catch (PlexHttp.HttpError e) {
            throw e;
        } catch (IOException e) {
            // Reached but slow: asking again only adds to its work. Look for a new route when it can't be reached.
            if (e instanceof java.net.SocketTimeoutException && !String.valueOf(e.getMessage()).contains("connect")) throw e;
            String u = reconnect == null ? null : reconnect.newUri();
            if (u == null) throw e;
            uri = u;
            return PlexHttp.send(method, uri + path, plex.headers(token), 20000);
        }
    }

    private JSONObject call(String method, String path) throws IOException {
        String body = raw(method, path);
        try {
            return new JSONObject(body).getJSONObject("MediaContainer");
        } catch (JSONException e) {
            throw PlexHttp.fail("BAD REPLY FROM SERVER");
        }
    }

    private static String paging(String path, int start, int size) {
        return path + (path.contains("?") ? "&" : "?") + "X-Plex-Container-Start=" + start + "&X-Plex-Container-Size=" + size;
    }

    private static JSONArray metadata(JSONObject mc) {
        JSONArray a = mc.optJSONArray("Metadata");
        return a == null ? new JSONArray() : a;
    }

    // ---------------------------------------------------------------- parsing

    /** A visible name: blank titles (common for untagged files) get a placeholder. */
    private static String name(JSONObject m, String field, String fallback) {
        String s = m.optString(field, "");
        return s.trim().isEmpty() ? fallback : s;
    }

    static Artist artist(JSONObject m) {
        Artist a = new Artist();
        a.ratingKey = m.optString("ratingKey");
        a.title = name(m, "title", "(UNKNOWN ARTIST)");
        a.thumb = m.optString("thumb", null);
        return a;
    }

    static Album album(JSONObject m) {
        Album a = new Album();
        a.ratingKey = m.optString("ratingKey");
        a.title = name(m, "title", "(UNTITLED)");
        a.artist = m.optString("parentTitle", "");
        a.artistKey = m.optString("parentRatingKey", null);
        a.year = m.optInt("year", 0);
        a.thumb = m.optString("thumb", null);
        return a;
    }

    static Track track(JSONObject m) {
        Track t = new Track();
        t.ratingKey = m.optString("ratingKey");
        t.title = name(m, "title", "(UNTITLED)");
        String orig = m.optString("originalTitle", "");
        t.artist = orig.trim().isEmpty() ? name(m, "grandparentTitle", "(UNKNOWN ARTIST)") : orig;
        t.album = name(m, "parentTitle", "(UNTITLED)");
        t.albumKey = m.optString("parentRatingKey", null);
        t.artistKey = m.optString("grandparentRatingKey", null);
        t.year = m.optInt("parentYear", m.optInt("year", 0));
        t.trackNo = m.optInt("index", 0);
        t.durationMs = m.optLong("duration", 0);
        t.userRating = (float) m.optDouble("userRating", 0);
        t.playQueueItemID = m.optLong("playQueueItemID", 0);
        String thumb = m.optString("parentThumb", "");
        if (thumb.isEmpty()) thumb = m.optString("thumb", "");
        if (thumb.isEmpty()) thumb = m.optString("grandparentThumb", "");
        t.thumb = thumb.isEmpty() ? null : thumb;
        JSONArray media = m.optJSONArray("Media");
        if (media != null && media.length() > 0) {
            JSONArray parts = media.optJSONObject(0).optJSONArray("Part");
            if (parts != null && parts.length() > 0) t.partKey = parts.optJSONObject(0).optString("key", null);
        }
        return t;
    }

    /** Loudness analysis for songs: ratingKey -> {song gain, album gain} in dB. Unanalyzed songs are left out. */
    public java.util.Map<String, float[]> levels(List<String> keys) throws IOException {
        java.util.Map<String, float[]> out = new java.util.HashMap<>();
        if (keys.isEmpty()) return out;
        JSONArray a = metadata(get("/library/metadata/" + String.join(",", keys)));
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            JSONArray media = m == null ? null : m.optJSONArray("Media");
            JSONObject first = media == null ? null : media.optJSONObject(0);
            JSONArray parts = first == null ? null : first.optJSONArray("Part");
            JSONObject part = parts == null ? null : parts.optJSONObject(0);
            JSONArray streams = part == null ? null : part.optJSONArray("Stream");
            for (int j = 0; streams != null && j < streams.length(); j++) {
                JSONObject s = streams.optJSONObject(j);
                if (s == null || s.optInt("streamType") != 2) continue; // 2 = audio
                double g = s.optDouble("gain", Double.NaN), ag = s.optDouble("albumGain", g);
                if (Double.isNaN(g)) continue;
                out.put(m.optString("ratingKey"), new float[]{(float) g, (float) (Double.isNaN(ag) ? g : ag)});
                break;
            }
        }
        return out;
    }

    /**
     * The song's lyrics; empty if it has none that load. Your own lyric files come before LyricFind's,
     * which the server may list but fail to deliver (404), and timed ones before plain text.
     */
    public com.spinbox.player.model.Lyrics lyrics(Track t) throws IOException {
        com.spinbox.player.model.Lyrics out = new com.spinbox.player.model.Lyrics();
        JSONArray a = metadata(get("/library/metadata/" + t.ratingKey));
        JSONArray media = a.length() == 0 ? null : a.optJSONObject(0).optJSONArray("Media");
        java.util.TreeMap<Integer, String> keys = new java.util.TreeMap<>(); // best first
        for (int i = 0; media != null && i < media.length(); i++) {
            JSONArray parts = media.optJSONObject(i).optJSONArray("Part");
            for (int j = 0; parts != null && j < parts.length(); j++) {
                JSONArray st = parts.optJSONObject(j).optJSONArray("Stream");
                for (int k = 0; st != null && k < st.length(); k++) {
                    JSONObject s = st.optJSONObject(k);
                    if (s.optInt("streamType") != 4 || s.optString("key").isEmpty()) continue; // 4 = lyrics
                    int order = ("lrc".equals(s.optString("codec")) ? 0 : 2) + (s.optString("provider").endsWith("localmedia") ? 0 : 1);
                    if (!keys.containsKey(order)) keys.put(order, s.optString("key"));
                }
            }
        }
        JSONObject set = null;
        for (String key : keys.values()) {
            try {
                JSONArray sets = get(key).optJSONArray("Lyrics");
                set = sets == null ? null : sets.optJSONObject(0);
                if (set != null) break;
            } catch (PlexHttp.HttpError e) { // listed but not there: try the next
            }
        }
        JSONArray lines = set == null ? null : set.optJSONArray("Line");
        long last = 0;
        for (int i = 0; lines != null && i < lines.length(); i++) {
            JSONObject line = lines.optJSONObject(i);
            StringBuilder b = new StringBuilder();
            JSONArray spans = line.optJSONArray("Span");
            long start = line.optLong("startOffset", -1);
            for (int j = 0; spans != null && j < spans.length(); j++) {
                JSONObject s = spans.optJSONObject(j);
                if (start < 0) start = s.optLong("startOffset", -1);
                b.append(s.optString("text"));
            }
            if (start > 0) out.timed = true;
            last = Math.max(last, start);
            out.lines.add(b.toString().trim());
            out.at.add(last);
        }
        if (!out.timed) out.at.clear();
        return out;
    }

    private static List<Track> tracks(JSONObject mc) {
        List<Track> out = new ArrayList<>();
        JSONArray a = metadata(mc);
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m != null && "track".equals(m.optString("type", "track"))) out.add(track(m));
        }
        return out;
    }

    private static List<Album> albums(JSONObject mc) {
        List<Album> out = new ArrayList<>();
        JSONArray a = metadata(mc);
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i) != null) out.add(album(a.optJSONObject(i)));
        return out;
    }

    // ---------------------------------------------------------------- big sorted lists (paged)

    private String allPath(int type) {
        return "/library/sections/" + section + "/all?type=" + type + "&sort=titleSort:asc";
    }

    public Page<Artist> artists(int start, int n) throws IOException { return artistPage(allPath(ARTIST), start, n); }

    public Page<Artist> artistPage(String path, int start, int n) throws IOException {
        JSONObject mc = get(paging(path, start, n));
        Page<Artist> p = new Page<>();
        p.total = mc.optInt("totalSize", mc.optInt("size", 0));
        JSONArray a = metadata(mc);
        for (int i = 0; i < a.length(); i++) p.items.add(artist(a.optJSONObject(i)));
        return p;
    }

    public Page<Album> albums(int start, int n) throws IOException {
        JSONObject mc = get(paging(allPath(ALBUM), start, n));
        Page<Album> p = new Page<>();
        p.total = mc.optInt("totalSize", mc.optInt("size", 0));
        p.items.addAll(albums(mc));
        return p;
    }

    public Page<Track> tracks(int start, int n) throws IOException {
        JSONObject mc = get(paging(allPath(TRACK), start, n));
        Page<Track> p = new Page<>();
        p.total = mc.optInt("totalSize", mc.optInt("size", 0));
        p.items.addAll(tracks(mc));
        return p;
    }

    /** First letters and where each starts in the sorted list, for the fast-scroll letter. */
    public List<Object[]> letters(int type) throws IOException {
        JSONObject mc = get("/library/sections/" + section + "/firstCharacter?type=" + type);
        List<Object[]> out = new ArrayList<>();
        JSONArray d = mc.optJSONArray("Directory");
        int at = 0;
        if (d != null) {
            for (int i = 0; i < d.length(); i++) {
                JSONObject o = d.optJSONObject(i);
                String t = o.optString("title", "#");
                out.add(new Object[]{t.isEmpty() ? '#' : Character.toUpperCase(t.charAt(0)), at});
                at += o.optInt("size", 0);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- small lists

    public List<Album> artistAlbums(String artistKey) throws IOException {
        return albums(get("/library/metadata/" + artistKey + "/children"));
    }

    public List<Track> albumTracks(String albumKey) throws IOException {
        return tracks(get("/library/metadata/" + albumKey + "/children"));
    }

    public List<Track> artistTracks(String artistKey) throws IOException {
        return tracks(get("/library/metadata/" + artistKey + "/allLeaves"));
    }

    public List<Album> recentAlbums() throws IOException {
        return albums(get(paging("/library/sections/" + section + "/all?type=9&sort=addedAt:desc", 0, 60)));
    }

    /** Genres as {title, path that lists that genre's artists}. */
    public List<String[]> genres() throws IOException {
        JSONObject mc = get("/library/sections/" + section + "/genre?type=8");
        List<String[]> out = new ArrayList<>();
        JSONArray d = mc.optJSONArray("Directory");
        if (d != null) {
            for (int i = 0; i < d.length(); i++) {
                JSONObject o = d.optJSONObject(i);
                String key = o.optString("key"), fast = o.optString("fastKey", "");
                String path;
                if (fast.startsWith("/")) path = fast;
                else if (key.startsWith("/")) path = key;
                else path = "/library/sections/" + section + "/all?genre=" + Uri.encode(key);
                path = path.replaceAll("([?&])type=\\d+&?", "$1");
                path += (path.contains("?") ? (path.endsWith("?") || path.endsWith("&") ? "" : "&") : "?") + "type=8&sort=titleSort:asc";
                out.add(new String[]{o.optString("title", "?"), path});
            }
        }
        return out;
    }

    /** Audio playlists on the server (title + ratingKey, reusing Artist). */
    public List<Artist> playlists() throws IOException {
        JSONObject mc = get("/playlists?playlistType=audio");
        List<Artist> out = new ArrayList<>();
        JSONArray a = metadata(mc);
        for (int i = 0; i < a.length(); i++) {
            JSONObject m = a.optJSONObject(i);
            if (m.optBoolean("smart", false) && m.optInt("leafCount", 1) == 0) continue;
            Artist p = new Artist();
            p.ratingKey = m.optString("ratingKey");
            p.title = m.optString("title", "?");
            p.thumb = m.optString("composite", m.optString("thumb", null));
            out.add(p);
        }
        return out;
    }

    public List<Track> playlistTracks(String key) throws IOException {
        return tracks(get(paging("/playlists/" + key + "/items", 0, 2000)));
    }

    public List<Track> randomTracks(int n) throws IOException {
        return tracks(get(paging("/library/sections/" + section + "/all?type=10&sort=random", 0, n)));
    }

    /**
     * Search built for big libraries. Two kinds of lookup run in parallel and are merged:
     * the library's own "title contains" filter for artists, albums and songs (complete, so nothing
     * is missed however many matches there are) and Plex's quick search (fuzzy: it forgives a
     * missing "The" or an accent). Results are grouped artists, albums, songs, and within each the
     * best matches come first: exact, then starts-with, then a word starting with it, then the rest.
     */
    public List<Hit> search(String query) throws IOException {
        final String q = Uri.encode(query);
        final String base = "/library/sections/" + section + "/all?title=" + q + "&sort=titleSort:asc";
        final String[] kinds = {"artist", "album", "track"};
        final int[] types = {8, 9, 10}, limits = {60, 80, 150};
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            List<java.util.concurrent.Future<JSONObject>> parts = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                final String path = paging(base + "&type=" + types[i], 0, limits[i]);
                parts.add(pool.submit(() -> get(path)));
            }
            java.util.concurrent.Future<JSONObject> hub =
                    pool.submit(() -> get("/hubs/search?query=" + q + "&sectionId=" + section + "&limit=15"));

            java.util.LinkedHashMap<String, Hit> seen = new java.util.LinkedHashMap<>();
            List<List<Hit>> byKind = new ArrayList<>();
            for (int i = 0; i < 3; i++) byKind.add(new ArrayList<>());
            IOException firstError = null;
            for (int i = 0; i < 3; i++) {
                try { addHits(byKind.get(i), seen, kinds[i], metadata(parts.get(i).get())); }
                catch (Exception e) { if (firstError == null) firstError = unwrap(e); }
            }
            try {
                JSONArray hubs = hub.get().optJSONArray("Hub");
                if (hubs != null)
                    for (int i = 0; i < hubs.length(); i++) {
                        JSONObject h = hubs.optJSONObject(i);
                        int k = java.util.Arrays.asList(kinds).indexOf(h.optString("type"));
                        if (k >= 0) addHits(byKind.get(k), seen, kinds[k], metadata(h));
                    }
            } catch (Exception e) { if (firstError == null) firstError = unwrap(e); }
            if (seen.isEmpty() && firstError != null) throw firstError;

            String needle = fold(query);
            List<Hit> out = new ArrayList<>();
            for (List<Hit> l : byKind) {
                java.util.Collections.sort(l, (a, b) -> rank(a, needle) - rank(b, needle)); // stable: A-Z within a rank
                out.addAll(l);
            }
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Plex's quick search alone: forgiving about punctuation, usually the fastest way to a likely answer. */
    public List<Hit> quickSearch(String text) throws IOException {
        List<Hit> out = new ArrayList<>();
        java.util.Map<String, Hit> seen = new java.util.HashMap<>();
        JSONArray hubs = get("/hubs/search?query=" + Uri.encode(text) + "&sectionId=" + section + "&limit=15").optJSONArray("Hub");
        for (int i = 0; hubs != null && i < hubs.length(); i++) {
            JSONObject h = hubs.optJSONObject(i);
            String kind = h.optString("type");
            if (kind.equals("artist") || kind.equals("album") || kind.equals("track")) addHits(out, seen, kind, metadata(h));
        }
        return out;
    }

    /** Titles of one kind containing the text, optionally only by one artist. */
    public List<Hit> titled(String kind, String text, int n, String artistKey) throws IOException {
        int type = kind.equals("artist") ? ARTIST : kind.equals("album") ? ALBUM : TRACK;
        List<Hit> out = new ArrayList<>();
        addHits(out, new java.util.HashMap<>(), kind, metadata(get(paging("/library/sections/" + section + "/all?type=" + type
                + "&title=" + Uri.encode(text) + (artistKey == null ? "" : "&artist.id=" + artistKey), 0, n))));
        return out;
    }
    private void addHits(List<Hit> into, java.util.Map<String, Hit> seen, String kind, JSONArray a) {
        for (int j = 0; j < a.length(); j++) {
            JSONObject m = a.optJSONObject(j);
            String key = kind + ":" + m.optString("ratingKey");
            if (seen.containsKey(key)) continue;
            Hit h = new Hit(kind, kind.equals("artist") ? artist(m) : kind.equals("album") ? album(m) : track(m));
            seen.put(key, h);
            into.add(h);
        }
    }

    private static IOException unwrap(Exception e) {
        Throwable c = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
        return c instanceof IOException ? (IOException) c : new IOException(c.getMessage(), c);
    }

    /** Lower case, accents off, a leading "the " dropped: how titles are compared for ranking. */
    public static String fold(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT).trim();
        return n.startsWith("the ") ? n.substring(4) : n;
    }

    public static int rank(Hit h, String needle) {
        String title = h.item instanceof Artist ? ((Artist) h.item).title
                : h.item instanceof Album ? ((Album) h.item).title : ((Track) h.item).title;
        String t = fold(title);
        if (t.equals(needle)) return 0;
        if (t.startsWith(needle)) return 1;
        if (t.contains(" " + needle)) return 2;
        return t.contains(needle) ? 3 : 4; // 4: quick search found it some other way
    }

    // ---------------------------------------------------------------- play queues

    /** A server play queue: its id and the window of items we have so far. */
    public static final class Queue {
        public long id, selectedItemId;
        public int total;
        public final List<Track> items = new ArrayList<>();
    }

    private static Queue queue(JSONObject mc) {
        Queue q = new Queue();
        q.id = mc.optLong("playQueueID", 0);
        q.total = mc.optInt("playQueueTotalCount", 0);
        q.selectedItemId = mc.optLong("playQueueSelectedItemID", 0);
        q.items.addAll(tracks(mc));
        return q;
    }

    /** All songs in this library as a play queue (shuffled or A-Z, optionally starting at one song). */
    public Queue libraryQueue(boolean shuffle, String startKey) throws IOException {
        String path = "/library/sections/" + section + "/all?type=10" + (shuffle ? "" : "&sort=titleSort:asc");
        String u = "server://" + machineId + "/com.plexapp.plugins.library" + path;
        String q = "/playQueues?type=audio&shuffle=" + (shuffle ? 1 : 0) + "&repeat=0&continuous=0&own=1&uri=" + Uri.encode(u)
                + (startKey != null ? "&key=" + Uri.encode("/library/metadata/" + startKey) : "");
        return queue(call("POST", q));
    }

    /** The next window of a play queue, after the given item. */
    public List<Track> moreQueue(long queueId, long afterItemId) throws IOException {
        JSONObject mc = get("/playQueues/" + queueId + "?center=" + afterItemId + "&window=100&includeBefore=0&includeAfter=1");
        List<Track> out = new ArrayList<>();
        boolean past = false;
        for (Track t : tracks(mc)) {
            if (past) out.add(t);
            else if (t.playQueueItemID == afterItemId) past = true;
        }
        if (!past) { // server didn't echo the centre item; keep everything newer than it
            for (Track t : tracks(mc)) if (t.playQueueItemID > afterItemId) out.add(t);
        }
        return out;
    }

    // ---------------------------------------------------------------- reporting back to Plex

    /** Tell the server what's playing (shows in the Plex dashboard, keeps resume points). */
    public void timeline(Track t, String state, long timeMs, long durationMs) throws IOException {
        String p = "/:/timeline?ratingKey=" + t.ratingKey + "&key=" + Uri.encode("/library/metadata/" + t.ratingKey)
                + "&state=" + state + "&time=" + timeMs + "&duration=" + durationMs
                + "&identifier=com.plexapp.plugins.library"
                + (t.playQueueItemID > 0 ? "&playQueueItemID=" + t.playQueueItemID : "");
        raw("GET", p);
    }

    /** Mark a track played (play count, last played). */
    public void scrobble(Track t) throws IOException {
        raw("GET", "/:/scrobble?key=" + t.ratingKey + "&identifier=com.plexapp.plugins.library");
    }

    /** Star rating, 0..5 stars (Plex stores 0..10). */
    public void rate(Track t, int stars) throws IOException {
        raw("PUT", "/:/rate?key=" + t.ratingKey + "&identifier=com.plexapp.plugins.library&rating=" + (stars * 2));
    }

    // ---------------------------------------------------------------- streaming

    /** Headers for audio requests: the Plex identity + token (in a header, not the URL). */
    public java.util.Map<String, String> streamHeaders() {
        java.util.Map<String, String> h = plex.headers(token);
        h.remove("Accept");
        return h;
    }

    public java.util.Map<String, String> streamHeaders(String slot) {
        java.util.Map<String, String> h = streamHeaders();
        h.put("X-Plex-Client-Identifier", plex.clientId + slot);
        return h;
    }

    /** The original file, as stored on the server. */
    public String directUrl(Track t) {
        return t.partKey == null ? null : uri + t.partKey;
    }

    /** Server-side conversion to MP3 at kbps (for files Android can't decode, or to save data). */
    public String transcodeUrl(Track t, int kbps) { return transcodeUrl(t, kbps, ""); }

    /**
     * The server runs one conversion per client and drops the old one when a new one starts, so anything
     * that runs alongside playback (downloads, the next game clip) needs a slot of its own, e.g. "-keep1".
     */
    public String transcodeUrl(Track t, int kbps, String slot) {
        return uri + "/music/:/transcode/universal/start.mp3?path=" + Uri.encode("/library/metadata/" + t.ratingKey)
                + "&mediaIndex=0&partIndex=0&protocol=http&directPlay=0&directStream=0&musicBitrate=" + kbps
                // The transcoder redirects, and Android's player drops custom headers on redirects (403),
                // so this one URL carries the client identity + token as query parameters.
                + "&X-Plex-Product=" + Uri.encode(Plex.PRODUCT) + "&X-Plex-Platform=Android"
                + "&X-Plex-Client-Identifier=" + Uri.encode(plex.clientId + slot) + "&X-Plex-Token=" + Uri.encode(token)
                + "&session=" + java.util.UUID.randomUUID();
    }

    /**
     * A game clip: an MP3 the server starts making offsetSec into the song, so the sound begins
     * right away instead of after seeking through the original file.
     */
    public String clipUrl(Track t, int offsetSec, int kbps, int slot) {
        return transcodeUrl(t, kbps, "-clip" + slot) + "&offset=" + offsetSec;
    }

    /** Album art, resized by the server to about px square. */
    public Bitmap art(String thumb, int px) throws IOException {
        String path = "/photo/:/transcode?width=" + px + "&height=" + px + "&minSize=1&upscale=1&url=" + Uri.encode(thumb);
        byte[] b = PlexHttp.getBytes(uri + path, plex.headers(token), 15000);
        return BitmapFactory.decodeByteArray(b, 0, b.length);
    }
}
