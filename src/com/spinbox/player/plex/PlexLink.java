package com.spinbox.player.plex;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The app's one connection to your Plex library, shared by the screen, the player, downloads and
 * Android Auto. It doesn't need the app to be open, so the car works on its own.
 */
public final class PlexLink {
    private static PlexLink instance;

    public static synchronized PlexLink get(Context c) {
        if (instance == null) instance = new PlexLink(c.getApplicationContext());
        return instance;
    }

    public final Plex plex;
    public final PlexState state;
    private final ExecutorService io = Executors.newCachedThreadPool();
    private final Handler main = new Handler(Looper.getMainLooper());
    private PlexLibrary lib;
    private String libId;

    private PlexLink(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        String version = "?";
        try { version = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        plex = new Plex(prefs, version);
        state = new PlexState(prefs, new TokenStore(prefs));
    }

    /** The selected music library, or null if not signed in / no library chosen. */
    public synchronized PlexLibrary library() {
        if (!state.hasLibrary()) return null;
        String id = state.serverId + "|" + state.libraryKey + "|" + state.serverToken().hashCode();
        if (lib == null || !id.equals(libId)) {
            libId = id;
            String serverId = state.serverId, account = state.accountToken();
            lib = new PlexLibrary(plex, state.serverUri, state.serverToken(), state.libraryKey,
                    serverId, () -> reconnect(serverId, account));
        }
        return lib;
    }

    /** Background thread: re-race the server's connections after a network failure. */
    private String reconnect(String serverId, String account) {
        try {
            for (Plex.Server s : plex.servers(account)) {
                if (!s.machineId.equals(serverId)) continue;
                Plex.Conn c = plex.pick(s, io);
                if (c == null) return null;
                main.post(() -> state.setConnection(c));
                return c.uri;
            }
        } catch (IOException ignored) {}
        return null;
    }
}
