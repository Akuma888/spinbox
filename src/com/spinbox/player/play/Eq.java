package com.spinbox.player.play;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.audiofx.Equalizer;

/**
 * The equalizer: a preset plus bass and treble, kept separately for the car, headphones and speaker
 * (see Output). All songs play in one audio session, so Android's equalizer stays attached from song
 * to song. Boosts are matched by turning the music down first, so loud songs don't distort.
 */
public final class Eq {
    public static final int MAX_DB = 10;
    public static final String[] PRESETS = {"Flat", "Rock", "Pop", "Hip-Hop", "Electronic", "Acoustic", "Vocal", "Car", "Small Speaker"};
    private static final int CAR_PRESET = 7;
    private static final float[] HZ = {60, 230, 910, 3600, 14000};
    private static final float[][] CURVES = { // dB at each of HZ
            {0, 0, 0, 0, 0}, {4, 2, -1, 2, 4}, {-1, 2, 3, 2, -1}, {5, 3, 0, 1, 2}, {5, 2, -1, 2, 5},
            {2, 1, 1, 2, 3}, {-3, -1, 3, 3, 1}, {4, 2, 0, 2, 3}, {-4, 2, 3, 2, 1}};

    private final SharedPreferences prefs;
    private final int session;
    private final int[] preset = new int[3], bass = new int[3], treble = new int[3]; // by Output place
    private int place;
    private Equalizer fx;
    private boolean broken;
    private float boost;

    Eq(Context ctx, AudioManager am) {
        prefs = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        session = am.generateAudioSessionId();
        // One setting used to cover everything. The Car preset belongs to the car; any other goes to all three.
        int oldP = prefs.getInt("eqPreset", 0), oldB = prefs.getInt("eqBass", 0), oldT = prefs.getInt("eqTreble", 0);
        for (int i = 0; i < 3; i++) {
            boolean mine = oldP != CAR_PRESET || i == Output.CAR;
            preset[i] = Math.max(0, Math.min(PRESETS.length - 1, prefs.getInt("eqPreset" + i, mine ? oldP : 0)));
            bass[i] = clamp(prefs.getInt("eqBass" + i, mine ? oldB : 0));
            treble[i] = clamp(prefs.getInt("eqTreble" + i, mine ? oldT : 0));
        }
    }

    private static int clamp(int db) { return Math.max(-MAX_DB, Math.min(MAX_DB, db)); }

    int session() { return session; }

    public int preset(int at) { return preset[at]; }
    public int bass(int at) { return bass[at]; }
    public int treble(int at) { return treble[at]; }

    private boolean on() { return preset[place] != 0 || bass[place] != 0 || treble[place] != 0; }

    /** For Settings, for where the music plays now: "OFF", the preset, or "CUSTOM" once bass or treble is changed. */
    public String label() {
        return broken ? "NOT AVAILABLE" : !on() ? "OFF" : bass[place] != 0 || treble[place] != 0 ? "CUSTOM"
                : PRESETS[preset[place]].toUpperCase(java.util.Locale.US);
    }

    public boolean available() { return !broken; }

    /** The music moved to the car, headphones or speaker. */
    void use(int newPlace) {
        place = newPlace;
        apply();
    }

    void set(int at, int p, int b, int t) {
        preset[at] = Math.max(0, Math.min(PRESETS.length - 1, p));
        bass[at] = clamp(b);
        treble[at] = clamp(t);
        prefs.edit().putInt("eqPreset" + at, preset[at]).putInt("eqBass" + at, bass[at]).putInt("eqTreble" + at, treble[at]).apply();
        if (at == place) apply();
    }

    /** The boost or cut at a frequency, in dB. */
    public float dbAt(int at, float hz) {
        float[] c = CURVES[preset[at]];
        float db = hz <= HZ[0] ? c[0] : c[c.length - 1];
        for (int i = 0; i + 1 < HZ.length; i++)
            if (hz >= HZ[i] && hz <= HZ[i + 1]) db = c[i] + (c[i + 1] - c[i]) * shelf(hz, HZ[i], HZ[i + 1]);
        db += bass[at] * (1 - shelf(hz, 100, 1000)) + treble[at] * shelf(hz, 1500, 9000);
        return Math.max(-15, Math.min(15, db));
    }

    /** 0 up to "from", rising to 1 at "to" and beyond (log scale). */
    private static float shelf(float hz, float from, float to) {
        return (float) Math.max(0, Math.min(1, Math.log(hz / from) / Math.log(to / from)));
    }

    /** How far to turn the music down so boosts have room: 1 when nothing is boosted. */
    float headroom() { return fx == null || !on() ? 1 : (float) Math.pow(10, -Math.max(0, boost) / 20); }

    private void apply() {
        if (broken || fx == null && !on()) return;
        try {
            if (fx == null) fx = new Equalizer(0, session);
            short[] range = fx.getBandLevelRange();
            boost = 0;
            for (short i = 0; i < fx.getNumberOfBands(); i++) {
                float db = dbAt(place, fx.getCenterFreq(i) / 1000f);
                boost = Math.max(boost, db);
                fx.setBandLevel(i, (short) Math.max(range[0], Math.min(range[1], Math.round(db * 100))));
            }
            fx.setEnabled(on());
        } catch (RuntimeException e) { // no equalizer on this device
            broken = true;
            boost = 0;
            if (fx != null) try { fx.release(); } catch (RuntimeException ignored) {}
            fx = null;
        }
    }
}
