package com.spinbox.player.ui;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Random;

/** Our own synthesized wheel tick (a few ms of filtered noise and a blip), played through SoundPool. */
public final class ClickSound {
    private SoundPool pool;
    private int tickId, blipId, boomId;
    private volatile int loaded;

    public ClickSound(Context ctx) {
        try {
            File tick = new File(ctx.getCacheDir(), "tick.wav");
            File blip = new File(ctx.getCacheDir(), "blip.wav");
            File boom = new File(ctx.getCacheDir(), "boom.wav");
            writeWav(tick, synthTick());
            writeWav(blip, synthBlip(1320, 0.05));
            writeWav(boom, synthBoom());
            pool = new SoundPool.Builder().setMaxStreams(6).setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool.setOnLoadCompleteListener((p, id, status) -> { if (status == 0) loaded++; });
            tickId = pool.load(tick.getPath(), 1);
            blipId = pool.load(blip.getPath(), 1);
            boomId = pool.load(boom.getPath(), 1);
        } catch (Exception e) {
            pool = null;
        }
    }

    public void tick() { play(tickId, 0.55f, 1f); }
    public void click() { play(tickId, 0.9f, 0.7f); }
    /** Game blip; pitch 0.5..2. */
    public void blip(float pitch) { play(blipId, 0.35f, pitch); }
    public void boom() { play(boomId, 0.5f, 1f); }

    private void play(int id, float vol, float rate) {
        if (pool != null && loaded >= 3) pool.play(id, vol, vol, 1, 0, rate);
    }

    public void release() {
        if (pool != null) pool.release();
        pool = null;
    }

    private static final int RATE = 22050;

    private static short[] synthTick() {
        int n = (int) (RATE * 0.012);
        short[] s = new short[n];
        Random r = new Random(7);
        double lp = 0;
        for (int i = 0; i < n; i++) {
            double env = Math.exp(-i / 38.0);
            double noise = r.nextDouble() * 2 - 1;
            lp += (noise - lp) * 0.55;
            double v = (lp * 0.7 + Math.sin(2 * Math.PI * 2400 * i / RATE) * 0.5) * env;
            s[i] = (short) (Math.max(-1, Math.min(1, v)) * 30000);
        }
        return s;
    }

    private static short[] synthBlip(double hz, double sec) {
        int n = (int) (RATE * sec);
        short[] s = new short[n];
        for (int i = 0; i < n; i++) {
            double env = 1 - (double) i / n;
            double sq = Math.sin(2 * Math.PI * hz * i / RATE) >= 0 ? 1 : -1;
            s[i] = (short) (sq * env * 9000);
        }
        return s;
    }

    private static short[] synthBoom() {
        int n = (int) (RATE * 0.25);
        short[] s = new short[n];
        Random r = new Random(3);
        double lp = 0;
        for (int i = 0; i < n; i++) {
            double env = Math.exp(-i / (RATE * 0.06));
            lp += ((r.nextDouble() * 2 - 1) - lp) * 0.12;
            s[i] = (short) (Math.max(-1, Math.min(1, lp * 2.2 * env)) * 26000);
        }
        return s;
    }

    private static void writeWav(File f, short[] pcm) throws Exception {
        int dataLen = pcm.length * 2;
        byte[] b = new byte[44 + dataLen];
        putStr(b, 0, "RIFF"); put32(b, 4, 36 + dataLen); putStr(b, 8, "WAVE");
        putStr(b, 12, "fmt "); put32(b, 16, 16); put16(b, 20, 1); put16(b, 22, 1);
        put32(b, 24, RATE); put32(b, 28, RATE * 2); put16(b, 32, 2); put16(b, 34, 16);
        putStr(b, 36, "data"); put32(b, 40, dataLen);
        for (int i = 0; i < pcm.length; i++) put16(b, 44 + i * 2, pcm[i]);
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); }
    }

    private static void putStr(byte[] b, int o, String s) { for (int i = 0; i < 4; i++) b[o + i] = (byte) s.charAt(i); }
    private static void put16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }
    private static void put32(byte[] b, int o, int v) { put16(b, o, v); put16(b, o + 2, v >> 16); }
}
