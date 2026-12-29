package com.spinbox.player.play;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.spinbox.player.model.Lyrics;
import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a song's lyrics: from Plex, else (if allowed in Settings) from LRCLIB, a free community site.
 * LRCLIB is sent the title, artist, album and length, nothing else. Results are saved on the phone,
 * so each song is looked up once and its lyrics work offline afterwards.
 */
public final class LyricsFinder {
    private static final String SITE = "https://lrclib.net/api/";
    private static final Map<String, String> HEADERS = Collections.singletonMap("User-Agent", "android-music-player");
    private static final long RETRY_NONE_MS = 7 * 24 * 3600 * 1000L; // songs without lyrics: ask again after a week
    private static final Pattern STAMP = Pattern.compile("\\[(\\d+):(\\d+(?:\\.\\d+)?)]");

    private LyricsFinder() {}

    /** Blocking. Empty if there are none; throws if nobody could be asked. */
    public static Lyrics find(Context ctx, PlexLibrary lib, Track t, boolean online) throws IOException {
        File f = new File(new File(ctx.getFilesDir(), "lyrics"), (lib == null ? "x" : lib.section()) + "-" + t.ratingKey + (online ? "" : "-plex") + ".json");
        Lyrics saved = load(f);
        if (saved != null) return saved;

        Lyrics plex = new Lyrics();
        IOException failed = null;
        try {
            if (lib != null) plex = lib.lyrics(t);
        } catch (IOException e) { failed = e; }
        if (plex.badTiming()) plex.untime();
        Lyrics best = plex;
        if (online && !plex.timed) {
            try {
                Lyrics web = lrclib(t);
                if (web.timed || plex.isEmpty()) best = web;
            } catch (IOException e) { failed = e; }
        }
        if (failed != null && best.isEmpty()) throw failed; // try again another time
        if (failed == null || best.timed) save(f, best);
        return best;
    }

    // ---- LRCLIB ----

    private static Lyrics lrclib(Track t) throws IOException {
        long secs = Math.round(t.durationMs / 1000.0);
        if (secs <= 0 || t.title.startsWith("(")) return new Lyrics(); // untagged: nothing to go on
        Lyrics exact = new Lyrics();
        try { // the exact release
            exact = read(new JSONObject(PlexHttp.get(SITE + "get?track_name=" + Uri.encode(t.title) + "&artist_name=" + Uri.encode(t.artist)
                    + "&album_name=" + Uri.encode(t.album) + "&duration=" + secs, HEADERS, 12000)));
            if (exact.timed) return exact;
        } catch (PlexHttp.HttpError e) {
            if (e.code != 404) throw e;
        } catch (org.json.JSONException e) { throw new IOException("bad reply", e); }

        // the same recording on another release: same artist and title, nearly the same length
        String title = t.title.replaceAll("\\s*[(\\[].*$", "").replaceAll("(?i)\\s+-\\s+.*(remaster|version|mix|edit).*$", "").trim();
        String artist = t.artist.split("(?i)\\s*(,|;|/| feat\\.? | ft\\.? )\\s*")[0].trim();
        if (title.isEmpty() || artist.isEmpty()) return exact;
        try {
            JSONArray a = new JSONArray(PlexHttp.get(SITE + "search?track_name=" + Uri.encode(title) + "&artist_name=" + Uri.encode(artist), HEADERS, 12000));
            JSONObject plain = null;
            Lyrics timed = null;
            double timedOff = 3.01, plainOff = 15;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || Spoken.score(o.optString("trackName"), title) > Spoken.NEARLY || Spoken.score(o.optString("artistName"), artist) == Spoken.NO) continue;
                double off = Math.abs(o.optDouble("duration", 0) - secs);
                if (off < timedOff) {
                    Lyrics l = read(o);
                    if (l.timed) { timed = l; timedOff = off; }
                }
                if (off < plainOff && !text(o, "plainLyrics").isEmpty()) { plain = o; plainOff = off; }
            }
            if (timed != null) return timed;
            return exact.isEmpty() && plain != null ? read(plain) : exact;
        } catch (org.json.JSONException e) { throw new IOException("bad reply", e); }
    }

    private static String text(JSONObject o, String k) { return o.isNull(k) ? "" : o.optString(k).trim(); }

    private static Lyrics read(JSONObject o) {
        Lyrics out = new Lyrics();
        List<Object[]> stamped = new ArrayList<>();
        for (String line : text(o, "syncedLyrics").split("\n")) {
            Matcher m = STAMP.matcher(line);
            int end = 0;
            List<Long> at = new ArrayList<>();
            while (m.find() && m.start() == end) { // a repeated line can carry several times
                at.add(Math.round((Integer.parseInt(m.group(1)) * 60 + Double.parseDouble(m.group(2))) * 1000));
                end = m.end();
            }
            for (Long ms : at) stamped.add(new Object[]{ms, line.substring(end).trim()});
        }
        if (stamped.size() > 1) {
            Collections.sort(stamped, (a, b) -> Long.compare((Long) a[0], (Long) b[0]));
            for (Object[] s : stamped) { out.at.add((Long) s[0]); out.lines.add((String) s[1]); }
            out.timed = true;
            if (!out.badTiming()) return out;
            out.untime(); // the plain text below is usually more complete
        }
        String plain = text(o, "plainLyrics");
        if (!plain.isEmpty()) out.lines.clear();
        if (!plain.isEmpty()) for (String line : plain.split("\n")) out.lines.add(line.trim());
        return out;
    }

    // ---- saved on the phone ----

    private static Lyrics load(File f) {
        if (!f.exists()) return null;
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            Lyrics l = new Lyrics();
            JSONArray lines = o.getJSONArray("lines"), at = o.optJSONArray("at");
            for (int i = 0; i < lines.length(); i++) l.lines.add(lines.getString(i));
            for (int i = 0; at != null && i < at.length(); i++) l.at.add(at.getLong(i));
            l.timed = !l.lines.isEmpty() && l.at.size() == l.lines.size();
            if (l.badTiming()) return null; // saved before we checked: look again
            return l.isEmpty() && System.currentTimeMillis() - f.lastModified() > RETRY_NONE_MS ? null : l;
        } catch (Exception e) {
            return null;
        }
    }

    private static void save(File f, Lyrics l) {
        try {
            f.getParentFile().mkdirs();
            JSONObject o = new JSONObject().put("lines", new JSONArray(l.lines));
            if (l.timed) o.put("at", new JSONArray(l.at));
            Files.write(f.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w("Spinbox", "lyrics not saved: " + e.getClass().getSimpleName());
        }
    }
}
