package com.spinbox.player.play;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import com.spinbox.player.MainActivity;

/** Fetches kept playlists with a progress notification, so a long first download survives leaving the app. */
public final class KeepService extends Service {
    private static final String CHANNEL = "keeping";
    private static final int ID = 2;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stop;
    private Thread worker;
    private int total;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Playlists kept on phone", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, build());
        } catch (IllegalStateException e) {
            Keeper.get(this).resumeLater();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (worker == null) {
            worker = new Thread(this::work, "spinbox-keep");
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
            main.postDelayed(progress, 1500);
        }
        return START_NOT_STICKY;
    }

    private void work() {
        PowerManager.WakeLock wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "spinbox:keep");
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        WifiManager.WifiLock wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "spinbox:keep");
        wake.acquire(12 * 3600 * 1000L);
        wifi.acquire();
        Keeper k = Keeper.get(this);
        try {
            if (!k.run(() -> stop)) k.resumeLater();
        } finally {
            wifi.release();
            if (wake.isHeld()) wake.release();
            main.post(this::stopSelf);
        }
    }

    private final Runnable progress = new Runnable() {
        @Override
        public void run() {
            if (stop) return;
            getSystemService(NotificationManager.class).notify(ID, build());
            main.postDelayed(this, 3000);
        }
    };

    private Notification build() {
        int left = Keeper.get(this).leftNow();
        total = Math.max(total, left);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Updating playlists on your phone")
                .setContentText(left > 0 ? left + (left == 1 ? " song to go" : " songs to go") : "Checking for changes")
                .setProgress(Math.max(1, total), total - left, left == 0)
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
                .setContentIntent(PendingIntent.getActivity(this, 2, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build();
    }

    @Override
    public void onDestroy() {
        stop = true;
        main.removeCallbacks(progress);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
