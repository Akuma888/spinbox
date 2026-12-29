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
        File f = file(ctx, lib, t, online);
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

    /** One version of the song on the site; off = how far its length is from ours, in seconds. */
    private static final class Version {
        final Lyrics words;
        final double off;
        final boolean exact;
        private String[] keys; // the lines, simplified for comparing (worked out once)
        Version(Lyrics words, double off, boolean exact) { this.words = words; this.off = off; this.exact = exact; }

        String[] keys() {
            if (keys == null) {
                keys = new String[words.lines.size()];
                for (int i = 0; i < keys.length; i++) keys[i] = Spoken.plain(words.lines.get(i));
            }
            return keys;
        }
    }

    private static Lyrics lrclib(Track t) throws IOException {
        long secs = Math.round(t.durationMs / 1000.0);
        if (secs <= 0 || t.title.startsWith("(")) return new Lyrics(); // untagged: nothing to go on
        List<Version> all = new ArrayList<>();
        try { // the exact release
            all.add(new Version(read(new JSONObject(PlexHttp.get(SITE + "get?track_name=" + Uri.encode(t.title) + "&artist_name=" + Uri.encode(t.artist)
                    + "&album_name=" + Uri.encode(t.album) + "&duration=" + secs, HEADERS, 12000))), 0, true));
        } catch (PlexHttp.HttpError e) {
            if (e.code != 404) throw e;
        } catch (org.json.JSONException e) { throw new IOException("bad reply", e); }

        // every other version of it, to compare timings
        String title = t.title.replaceAll("\\s*[(\\[].*$", "").replaceAll("(?i)\\s+-\\s+.*(remaster|version|mix|edit).*$", "").trim();
        String artist = t.artist.split("(?i)\\s*(,|;|/| feat\\.? | ft\\.? )\\s*")[0].trim();
        if (!title.isEmpty() && !artist.isEmpty()) try {
            JSONArray a = new JSONArray(PlexHttp.get(SITE + "search?track_name=" + Uri.encode(title) + "&artist_name=" + Uri.encode(artist), HEADERS, 12000));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || Spoken.score(o.optString("trackName"), title) > Spoken.NEARLY || Spoken.score(o.optString("artistName"), artist) == Spoken.NO) continue;
                double off = Math.abs(o.optDouble("duration", 0) - secs);
                if (off <= 15) all.add(new Version(read(o), off, false));
            }
        } catch (org.json.JSONException e) { throw new IOException("bad reply", e); }

        List<Version> makers = new ArrayList<>(); // one of each separately made timing
        for (Version v : all) {
            boolean copy = !v.words.timed;
            for (int i = 0; i < makers.size() && !copy; i++) copy = makers.get(i).words.at.equals(v.words.at);
            if (!copy) makers.add(v);
        }
        Version best = null;
        int bestVotes = -1;
        Map<List<Long>, Integer> counted = new java.util.HashMap<>();
        for (Version v : all) {
            if (!v.words.timed || v.off > 4) continue;
            Integer known = counted.get(v.words.at);
            int votes = known != null ? known : votes(v, makers);
            counted.put(v.words.at, votes);
            if (best == null || votes > bestVotes || votes == bestVotes && !best.exact && (v.exact || v.off < best.off)) { best = v; bestVotes = votes; }
        }
        if (best == null) for (Version v : all) // no usable timing: the words alone
            if (!v.words.isEmpty() && (best == null || v.exact || !best.exact && v.off < best.off)) best = v;
        if (best == null) return new Lyrics();
        if (best.words.timed && best.off > 4) best.words.untime();
        return best.words;
    }

    /**
     * How many separately made timings agree with this one. The site is full of copies of one person's
     * timing, right or wrong, so copies (of this one or of each other) don't count twice.
     */
    private static int votes(Version v, List<Version> all) {
        List<Version> counted = new ArrayList<>();
        for (Version o : all) {
            if (o == v || !o.words.timed) continue;
            double d = apart(v, o);
            if (d < 0.05 || d > 1.2) continue; // a copy, or it disagrees
            boolean copy = false;
            for (Version c : counted) copy |= apart(c, o) < 0.05;
            if (!copy) counted.add(o);
        }
        return counted.size();
    }

    /** Typical gap in seconds between two timings of the same lines; 99 if they have too little in common. */
    private static double apart(Version a, Version b) {
        Map<String, java.util.ArrayDeque<Long>> times = new java.util.HashMap<>();
        String[] ka = a.keys(), kb = b.keys();
        for (int i = 0; i < kb.length; i++) times.computeIfAbsent(kb[i], k -> new java.util.ArrayDeque<>()).add(b.words.at.get(i));
        List<Long> gaps = new ArrayList<>();
        for (int i = 0; i < ka.length; i++) {
            java.util.ArrayDeque<Long> q = ka[i].isEmpty() ? null : times.get(ka[i]);
            if (q != null && !q.isEmpty()) gaps.add(Math.abs(a.words.at.get(i) - q.poll()));
        }
        if (gaps.size() < 5) return 99;
        Collections.sort(gaps);
        return gaps.get(gaps.size() / 2) / 1000.0;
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

    private static final int FORMAT = 2; // 1: before timings were compared

    private static File file(Context ctx, PlexLibrary lib, Track t, boolean online) {
        return new File(new File(ctx.getFilesDir(), "lyrics"), (lib == null ? "x" : lib.section()) + "-" + t.ratingKey + (online ? "" : "-plex") + ".json");
    }

    /** Keep the timing you nudged. */
    public static void remember(Context ctx, PlexLibrary lib, Track t, boolean online, Lyrics l) { save(file(ctx, lib, t, online), l); }

    private static Lyrics load(File f) {
        if (!f.exists()) return null;
        try {
            JSONObject o = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            if (o.optInt("v", 1) < FORMAT) return null;
            Lyrics l = new Lyrics();
            l.shift = o.optInt("shift", 0);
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
            JSONObject o = new JSONObject().put("v", FORMAT).put("shift", l.shift).put("lines", new JSONArray(l.lines));
            if (l.timed) o.put("at", new JSONArray(l.at));
            Files.write(f.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.w("Spinbox", "lyrics not saved: " + e.getClass().getSimpleName());
        }
    }
}
