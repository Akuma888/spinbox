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

    public List<Hit> search(String query) throws IOException {
        JSONObject mc = get("/hubs/search?query=" + Uri.encode(query) + "&sectionId=" + section + "&limit=8");
        List<Hit> out = new ArrayList<>();
        JSONArray hubs = mc.optJSONArray("Hub");
        if (hubs == null) return out;
        String[] order = {"artist", "album", "track"};
        for (String kind : order) {
            for (int i = 0; i < hubs.length(); i++) {
                JSONObject h = hubs.optJSONObject(i);
                if (!kind.equals(h.optString("type"))) continue;
                JSONArray a = metadata(h);
                for (int j = 0; j < a.length(); j++) {
                    JSONObject m = a.optJSONObject(j);
                    Object item = kind.equals("artist") ? artist(m) : kind.equals("album") ? album(m) : track(m);
                    out.add(new Hit(kind, item));
                }
            }
        }
        return out;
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

    /** The original file, as stored on the server. */
    public String directUrl(Track t) {
        return t.partKey == null ? null : uri + t.partKey;
    }

    /** Server-side conversion to MP3 at kbps (for files Android can't decode, or to save data). */
    public String transcodeUrl(Track t, int kbps) {
        return uri + "/music/:/transcode/universal/start.mp3?path=" + Uri.encode("/library/metadata/" + t.ratingKey)
                + "&mediaIndex=0&partIndex=0&protocol=http&directPlay=0&directStream=0&musicBitrate=" + kbps
                // The transcoder redirects, and Android's player drops custom headers on redirects (403),
                // so this one URL carries the client identity + token as query parameters.
                + "&X-Plex-Product=" + Uri.encode(Plex.PRODUCT) + "&X-Plex-Platform=Android"
                + "&X-Plex-Client-Identifier=" + Uri.encode(plex.clientId) + "&X-Plex-Token=" + Uri.encode(token)
                + "&session=" + java.util.UUID.randomUUID();
    }

    /**
     * A game clip: an MP3 the server starts making offsetSec into the song, so the sound begins
     * right away instead of after seeking through the original file.
     */
    public String clipUrl(Track t, int offsetSec, int kbps) {
        return transcodeUrl(t, kbps) + "&offset=" + offsetSec;
    }

    /** Album art, resized by the server to about px square. */
    public Bitmap art(String thumb, int px) throws IOException {
        String path = "/photo/:/transcode?width=" + px + "&height=" + px + "&minSize=1&upscale=1&url=" + Uri.encode(thumb);
        byte[] b = PlexHttp.getBytes(uri + path, plex.headers(token), 15000);
        return BitmapFactory.decodeByteArray(b, 0, b.length);
    }
}
