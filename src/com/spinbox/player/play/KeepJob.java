package com.spinbox.player.play;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.SystemClock;

/** Checks kept playlists for changes a few times a day on Wi-Fi, without the app open. */
public final class KeepJob extends JobService {
    private static final long MAX_MS = 8 * 60 * 1000L; // Android stops jobs after about 10 minutes
    private volatile boolean stop;

    @Override
    public boolean onStartJob(JobParameters p) {
        stop = false;
        long until = SystemClock.elapsedRealtime() + MAX_MS;
        Keeper k = Keeper.get(this);
        new Thread(() -> {
            boolean done = k.run(() -> stop || SystemClock.elapsedRealtime() > until);
            if (!done && !stop) k.resumeLater();
            jobFinished(p, false);
        }, "spinbox-keep-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        stop = true;
        return true; // e.g. Wi-Fi went away: run it again
    }
}
