package com.spinbox.player.play;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexLibrary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How loud each song is, as measured by the Plex server's loudness analysis: the change in dB that
 * brings it to a common level, for the song alone and for its whole album. Remembered on the phone,
 * so downloads are leveled offline too.
 */
public final class Levels {
    /** Used for songs without a measurement when others have one: about typical for modern masters. */
    private static final float TYPICAL_DB = -8;
    private static final int BATCH = 40;

    private static Levels instance;

    public static synchronized Levels get(Context c) {
        if (instance == null) instance = new Levels(c.getApplicationContext());
        return instance;
    }

    private final SharedPreferences prefs;
    private final Map<String, float[]> known = new ConcurrentHashMap<>(); // ratingKey -> {song dB, album dB}
    /** Asked this session, but the server hasn't analyzed them. */
    private final Set<String> none = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private Levels(Context ctx) {
        prefs = ctx.getSharedPreferences("levels", Context.MODE_PRIVATE);
        for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
            try {
                String[] p = String.valueOf(e.getValue()).split(",");
                known.put(e.getKey(), new float[]{Float.parseFloat(p[0]), Float.parseFloat(p[1])});
            } catch (RuntimeException ignored) {}
        }
    }

    /** The server answered, but has no loudness data for anything we asked about. */
    public boolean noData() { return known.isEmpty() && !none.isEmpty(); }

    private boolean missing(Track t) {
        return t != null && t.ratingKey != null && !known.containsKey(t.ratingKey) && !none.contains(t.ratingKey);
    }

    /** Ask the server about the songs we don't know yet (blocking). True if anything new was learned. */
    public boolean fetch(PlexLibrary lib, List<Track> tracks) throws java.io.IOException {
        List<String> keys = new ArrayList<>();
        for (Track t : tracks) if (missing(t) && !keys.contains(t.ratingKey)) keys.add(t.ratingKey);
        boolean learned = false;
        for (int i = 0; i < keys.size(); i += BATCH) {
            List<String> part = keys.subList(i, Math.min(keys.size(), i + BATCH));
            Map<String, float[]> got = lib.levels(part);
            SharedPreferences.Editor ed = prefs.edit();
            for (Map.Entry<String, float[]> e : got.entrySet()) {
                known.put(e.getKey(), e.getValue());
                ed.putString(e.getKey(), e.getValue()[0] + "," + e.getValue()[1]);
                learned = true;
            }
            ed.apply();
            for (String k : part) if (!got.containsKey(k)) none.add(k);
            Log.i("Spinbox", "levels: asked " + part.size() + ", measured " + got.size());
        }
        return learned;
    }

    /**
     * Playback level 0..1 for a song. It only ever turns songs down (loud ones to the common level):
     * turning quiet ones up would distort their peaks.
     */
    public float level(Track t, boolean wholeAlbum) {
        if (known.isEmpty() || t == null) return 1;
        float[] g = t.ratingKey == null ? null : known.get(t.ratingKey);
        float db = g == null ? TYPICAL_DB : g[wholeAlbum ? 1 : 0];
        return (float) Math.pow(10, Math.max(-24, Math.min(0, db)) / 20);
    }
}
