package com.spinbox.player.play;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;

import com.spinbox.player.MainActivity;
import com.spinbox.player.model.Track;

/**
 * Keeps music going with the app in the background: a foreground service (type mediaPlayback) with
 * a media-style notification. The lock screen and quick panel controls come from the Player's MediaSession.
 */
public final class PlaybackService extends Service {
    static final String ACT_TOGGLE = "com.spinbox.player.TOGGLE", ACT_NEXT = "com.spinbox.player.NEXT",
            ACT_PREV = "com.spinbox.player.PREV", ACT_STOP = "com.spinbox.player.STOP";
    private static final String CHANNEL = "playback";
    private static final int ID = 1;

    private Player p;
    private NotificationManager nm;
    private boolean foreground;

    @Override
    public void onCreate() {
        super.onCreate();
        p = Player.get(this);
        nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        p.attach(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Must go foreground promptly after startForegroundService.
        goForeground(build());
        String a = intent == null ? null : intent.getAction();
        if (ACT_TOGGLE.equals(a)) p.toggle();
        else if (ACT_NEXT.equals(a)) p.next();
        else if (ACT_PREV.equals(a)) p.prev();
        else if (ACT_STOP.equals(a)) p.stop();
        refresh();
        return START_NOT_STICKY;
    }

    private void goForeground(Notification n) {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(ID, n);
            foreground = true;
        } catch (IllegalStateException e) { // not allowed from the background right now: keep playing anyway
            nm.notify(ID, n);
        }
    }

    /** Called by the Player whenever something changes. */
    void refresh() {
        if (p.isLoading() && !p.isPlaying()) { goForeground(build()); return; }
        if (!p.hasQueue()) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground = false;
            stopSelf();
            return;
        }
        Notification n = build();
        if (p.isPlaying()) goForeground(n);
        else {
            if (foreground) {
                stopForeground(STOP_FOREGROUND_DETACH); // paused: the notification stays but can be swiped away
                foreground = false;
            }
            nm.notify(ID, n);
        }
    }

    private PendingIntent action(String act, int code) {
        Intent i = new Intent(this, PlaybackService.class).setAction(act);
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification build() {
        Track t = p.current();
        boolean playing = p.isPlaying();
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(playing ? android.R.drawable.ic_media_play : android.R.drawable.ic_media_pause)
                .setContentTitle(t == null ? "Spinbox" : t.title)
                .setContentText(t == null ? "Loading" : t.artist)
                .setSubText(t == null ? null : t.album)
                .setLargeIcon(p.art())
                .setContentIntent(open)
                .setDeleteIntent(action(ACT_STOP, 4))
                .setOngoing(playing)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                        "Previous", action(ACT_PREV, 1)).build())
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this,
                        playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play),
                        playing ? "Pause" : "Play", action(ACT_TOGGLE, 2)).build())
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_next),
                        "Next", action(ACT_NEXT, 3)).build())
                .setStyle(new Notification.MediaStyle().setMediaSession(p.sessionToken()).setShowActionsInCompactView(0, 1, 2));
        return b.build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (!p.isPlaying()) stopSelf();
    }

    @Override
    public void onDestroy() {
        p.detach(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
