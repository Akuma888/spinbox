package com.spinbox.player.plex;

import android.content.SharedPreferences;

/** What we remember about your Plex sign-in: names in prefs, tokens in the TokenStore. */
public final class PlexState {
    private final SharedPreferences prefs;
    private final TokenStore tokens;
    private String accountToken, serverToken;
    private boolean loaded;

    public String username, serverId, serverName, serverUri, connKind, libraryKey, libraryTitle;

    public PlexState(SharedPreferences prefs, TokenStore tokens) {
        this.prefs = prefs;
        this.tokens = tokens;
        username = prefs.getString("plexUser", null);
        serverId = prefs.getString("plexServerId", null);
        serverName = prefs.getString("plexServerName", null);
        serverUri = prefs.getString("plexServerUri", null);
        connKind = prefs.getString("plexConnKind", null);
        libraryKey = prefs.getString("plexLibKey", null);
        libraryTitle = prefs.getString("plexLibTitle", null);
    }

    private synchronized void load() {
        if (loaded) return;
        accountToken = tokens.get("account");
        serverToken = tokens.get("server");
        loaded = true;
    }

    public boolean signedIn() { return accountToken() != null; }
    public boolean hasServer() { return serverUri != null && serverToken() != null; }
    public boolean hasLibrary() { return hasServer() && libraryKey != null; }
    public String accountToken() { load(); return accountToken; }
    public String serverToken() { load(); return serverToken; }

    public void setAccount(String token, String user) {
        load();
        accountToken = token;
        username = user;
        tokens.put("account", token);
        save();
    }

    public void setServer(Plex.Server s, Plex.Conn c) {
        load();
        serverId = s.machineId;
        serverName = s.name;
        serverUri = c.uri;
        connKind = c.kind();
        serverToken = s.accessToken;
        tokens.put("server", s.accessToken);
        libraryKey = null;
        libraryTitle = null;
        save();
    }

    public void setConnection(Plex.Conn c) {
        serverUri = c.uri;
        connKind = c.kind();
        save();
    }

    public void setLibrary(Plex.Library l) {
        libraryKey = l == null ? null : l.key;
        libraryTitle = l == null ? null : l.title;
        save();
    }

    public void signOut() {
        load();
        accountToken = serverToken = null;
        tokens.put("account", null);
        tokens.put("server", null);
        username = serverId = serverName = serverUri = connKind = libraryKey = libraryTitle = null;
        save();
    }

    private void save() {
        prefs.edit().putString("plexUser", username).putString("plexServerId", serverId)
                .putString("plexServerName", serverName).putString("plexServerUri", serverUri)
                .putString("plexConnKind", connKind).putString("plexLibKey", libraryKey)
                .putString("plexLibTitle", libraryTitle).apply();
    }
}
