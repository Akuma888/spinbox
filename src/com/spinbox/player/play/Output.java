package com.spinbox.player.play;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where the music is coming out: the car, headphones or a speaker, so each can have its own equalizer.
 * Android Auto counts as the car. Bluetooth devices all look alike, so they start with a guess from their
 * name, which can be changed on the Equalizer screen and is remembered per device.
 */
public final class Output {
    public static final int CAR = 0, HEADPHONES = 1, SPEAKER = 2;
    public static final String[] NAMES = {"Car", "Headphones", "Speaker"};
    private static final Uri AUTO = Uri.parse("content://androidx.car.app.connection");

    private final Context ctx;
    private final AudioManager am;
    private final AudioAttributes attrs;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private boolean auto;
    private int place = SPEAKER;
    private String bluetooth;

    Output(Context ctx, AudioManager am, AudioAttributes attrs, Runnable changed) {
        this.ctx = ctx;
        this.am = am;
        this.attrs = attrs;
        this.changed = changed;
        prefs = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        detect();
        am.registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { checkSoon(); }
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { checkSoon(); }
        }, main);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { askAuto(); }
        };
        IntentFilter f = new IntentFilter("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED");
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        else ctx.registerReceiver(r, f);
        askAuto();
    }

    /** CAR, HEADPHONES or SPEAKER. */
    public int place() { return place; }

    /** The Bluetooth device playing, or null (also null in Android Auto, which is always the car). */
    public String bluetooth() { return auto ? null : bluetooth; }

    /** Say what the current Bluetooth device is. */
    public void setBluetoothPlace(int p) {
        if (bluetooth() == null || p < 0 || p >= NAMES.length) return;
        prefs.edit().putInt("eqBt:" + bluetooth, p).apply();
        check();
    }

    /** Routing takes a moment to settle after something connects. */
    void checkSoon() {
        main.removeCallbacks(check);
        main.postDelayed(check, 400);
    }

    private final Runnable check = this::check;

    private void check() {
        int was = place;
        String wasBt = bluetooth;
        detect();
        if (was != place || !java.util.Objects.equals(wasBt, bluetooth)) {
            android.util.Log.i("Spinbox", "output: " + NAMES[place] + (auto ? " (Android Auto)" : bluetooth != null ? " (Bluetooth)" : ""));
            changed.run();
        }
    }

    private void detect() {
        AudioDeviceInfo d = active();
        int type = d == null ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER : d.getType();
        bluetooth = null;
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
            case 23: // hearing aid
            case 26: // Bluetooth LE headset
            case 27: // Bluetooth LE speaker
            case 30: // Bluetooth LE broadcast
                bluetooth = String.valueOf(d.getProductName());
                place = prefs.getInt("eqBt:" + bluetooth, type == 27 ? SPEAKER : guess(bluetooth));
                break;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_DEVICE: // mostly headphone adapters
                place = HEADPHONES;
                break;
            default:
                place = SPEAKER;
        }
        if (auto) place = CAR;
    }

    private static int guess(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.matches(".*(\\bcar\\b|hands ?free|honda|toyota|lexus|nissan|mazda|subaru|hyundai|\\bkia\\b|\\bford\\b|\\bsync\\b|uconnect|chevrolet|mylink|\\bbmw\\b|\\baudi\\b|\\bvw\\b|volkswagen).*")) return CAR;
        if (n.matches(".*(speaker|sound ?bar|\\bboom\\b|\\becho\\b|sonos|homepod|\\btv\\b).*")) return SPEAKER;
        return HEADPHONES;
    }

    private AudioDeviceInfo active() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                List<AudioDeviceInfo> l = am.getAudioDevicesForAttributes(attrs);
                if (!l.isEmpty()) return l.get(0);
            } catch (RuntimeException ignored) {}
        }
        // older Android: music goes to Bluetooth if it's there, else to whatever is plugged in
        AudioDeviceInfo best = null;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return d;
            if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_USB_HEADSET) best = d;
        }
        return best;
    }

    /** Android Auto says whether the phone is showing on a car's screen. */
    private void askAuto() {
        bg.execute(() -> {
            boolean on = false;
            try (Cursor c = ctx.getContentResolver().query(AUTO, new String[]{"CarConnectionState"}, null, null, null)) {
                int col = c == null ? -1 : c.getColumnIndex("CarConnectionState");
                if (col >= 0 && c.moveToNext()) on = c.getInt(col) == 2; // 2 = projecting to a car
            } catch (RuntimeException ignored) {} // Android Auto isn't installed
            boolean now = on;
            main.post(() -> {
                auto = now;
                check();
            });
        });
    }
}
