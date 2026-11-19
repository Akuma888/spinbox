package com.spinbox.player.plex;

import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * plex.tv and Plex Media Server calls for M1: PIN sign-in (approved in your browser, so the app
 * never sees your password), account name, server discovery, connection racing, music libraries.
 */
public final class Plex {
    public static final String PRODUCT = "Spinbox";

    public static final class Pin {
        public final long id;
        public final String code;
        public final long expiresAt; // uptime ms
        Pin(long id, String code, long expiresAt) { this.id = id; this.code = code; this.expiresAt = expiresAt; }
    }

    public static final class Conn {
        public final String uri;
        public final boolean local, relay;
        public long latencyMs = -1;
        Conn(String uri, boolean local, boolean relay) { this.uri = uri; this.local = local; this.relay = relay; }
        public String kind() { return relay ? "RELAY" : local ? "LOCAL" : "REMOTE"; }
        int rank() { return relay ? 2 : local ? 0 : 1; }
    }

    public static final class Server {
        public final String name, machineId, accessToken;
        public final boolean owned;
        public final List<Conn> conns = new ArrayList<>();
        Server(String name, String machineId, String accessToken, boolean owned) {
            this.name = name; this.machineId = machineId; this.accessToken = accessToken; this.owned = owned;
        }
    }

    public static final class Library {
        public final String key, title;
        Library(String key, String title) { this.key = key; this.title = title; }
    }

    public final String clientId, version;

    public Plex(SharedPreferences prefs, String version) {
        String id = prefs.getString("plexClientId", null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("plexClientId", id).apply();
        }
        clientId = id;
        this.version = version;
    }

    public Map<String, String> headers(String token) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Accept", "application/json");
        h.put("X-Plex-Product", PRODUCT);
        h.put("X-Plex-Version", version);
        h.put("X-Plex-Client-Identifier", clientId);
        h.put("X-Plex-Platform", "Android");
        h.put("X-Plex-Platform-Version", Build.VERSION.RELEASE);
        h.put("X-Plex-Device", Build.MODEL);
        h.put("X-Plex-Device-Name", PRODUCT + " (" + Build.MODEL + ")");
        if (token != null) h.put("X-Plex-Token", token);
        return h;
    }

    // ---------------------------------------------------------------- sign-in

    /** strong = long code for the browser approval page; weak = 4 characters for plex.tv/link. */
    public Pin createPin(boolean strong) throws IOException {
        String body = PlexHttp.post("https://plex.tv/api/v2/pins?strong=" + strong, headers(null), 15000);
        try {
            JSONObject o = new JSONObject(body);
            long expires = o.optLong("expiresIn", 900);
            return new Pin(o.getLong("id"), o.getString("code"), SystemClock.uptimeMillis() + expires * 1000);
        } catch (JSONException e) {
            throw PlexHttp.fail("BAD REPLY FROM PLEX");
        }
    }

    /** The page where you approve Spinbox in your own browser. */
    public String authUrl(Pin pin) {
        return "https://app.plex.tv/auth#?clientID=" + Uri.encode(clientId)
                + "&code=" + Uri.encode(pin.code)
                + "&" + Uri.encode("context[device][product]") + "=" + Uri.encode(PRODUCT);
    }

    /** The account token once you've approved, else null. */
    public String checkPin(Pin pin) throws IOException {
        String body = PlexHttp.get("https://plex.tv/api/v2/pins/" + pin.id, headers(null), 15000);
        try {
            JSONObject o = new JSONObject(body);
            if (o.isNull("authToken")) return null;
            String t = o.getString("authToken");
            return t.isEmpty() ? null : t;
        } catch (JSONException e) {
            return null;
        }
    }

    public String username(String token) throws IOException {
        String body = PlexHttp.get("https://plex.tv/api/v2/user", headers(token), 15000);
        try {
            JSONObject o = new JSONObject(body);
            String u = o.optString("username", "");
            return u.isEmpty() ? o.optString("title", "PLEX USER") : u;
        } catch (JSONException e) {
            return "PLEX USER";
        }
    }

    // ---------------------------------------------------------------- servers

    /** Your servers (owned first), with their HTTPS connections. */
    public List<Server> servers(String token) throws IOException {
        String body = PlexHttp.get("https://clients.plex.tv/api/v2/resources?includeHttps=1&includeRelay=1",
                headers(token), 20000);
        List<Server> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject r = arr.getJSONObject(i);
                if (!r.optString("provides", "").contains("server")) continue;
                Server s = new Server(r.optString("name", "PLEX SERVER"), r.optString("clientIdentifier", ""),
                        r.optString("accessToken", token), r.optBoolean("owned", false));
                JSONArray cs = r.optJSONArray("connections");
                if (cs != null) {
                    for (int j = 0; j < cs.length(); j++) {
                        JSONObject c = cs.getJSONObject(j);
                        String uri = c.optString("uri", "");
                        if (!uri.startsWith("https://")) continue; // plex.direct HTTPS only; no cleartext
                        s.conns.add(new Conn(uri, c.optBoolean("local", false), c.optBoolean("relay", false)));
                    }
                }
                out.add(s);
            }
        } catch (JSONException e) {
            throw PlexHttp.fail("BAD REPLY FROM PLEX");
        }
        Collections.sort(out, (a, b) -> Boolean.compare(b.owned, a.owned));
        return out;
    }

    /**
     * Race every connection's /identity at once; keep the ones that answer as this server, and prefer
     * local, then remote, then relay (fastest within each). Returns null if none answer.
     */
    public Conn pick(Server s, ExecutorService io) {
        List<Future<Conn>> fs = new ArrayList<>();
        for (Conn c : s.conns) {
            fs.add(io.submit(() -> {
                long t0 = SystemClock.uptimeMillis();
                String body = PlexHttp.get(c.uri + "/identity", headers(s.accessToken), c.relay ? 8000 : 4000);
                JSONObject mc = new JSONObject(body).optJSONObject("MediaContainer");
                String id = mc == null ? "" : mc.optString("machineIdentifier", "");
                if (!s.machineId.isEmpty() && !s.machineId.equals(id)) return null; // a different server lives there now
                c.latencyMs = SystemClock.uptimeMillis() - t0;
                return c;
            }));
        }
        long deadline = SystemClock.uptimeMillis() + 9000;
        Conn best = null;
        for (Future<Conn> f : fs) {
            try {
                long left = Math.max(1, deadline - SystemClock.uptimeMillis());
                Conn c = f.get(left, TimeUnit.MILLISECONDS);
                if (c == null) continue;
                if (best == null || c.rank() < best.rank() || (c.rank() == best.rank() && c.latencyMs < best.latencyMs))
                    best = c;
            } catch (Exception ignored) {
                f.cancel(true);
            }
        }
        return best;
    }

    /** The library to use by default: one named "Music" if there is one, else the first. */
    public static Library defaultLibrary(List<Library> libs) {
        if (libs.isEmpty()) return null;
        for (Library l : libs) if (l.title.trim().equalsIgnoreCase("music")) return l;
        for (Library l : libs) if (l.title.toLowerCase().contains("music")) return l;
        return libs.get(0);
    }

    /** musicLibraries with one retry (the first call can fail while the app is in the background). */
    public List<Library> musicLibrariesRetry(String uri, String token) throws IOException {
        try {
            return musicLibraries(uri, token);
        } catch (IOException first) {
            try { Thread.sleep(1200); } catch (InterruptedException ignored) {}
            return musicLibraries(uri, token);
        }
    }

    /** Music libraries on a server (sections of type "artist"). */
    public List<Library> musicLibraries(String uri, String token) throws IOException {
        String body = PlexHttp.get(uri + "/library/sections", headers(token), 12000);
        List<Library> out = new ArrayList<>();
        try {
            JSONObject mc = new JSONObject(body).getJSONObject("MediaContainer");
            JSONArray dirs = mc.optJSONArray("Directory");
            if (dirs != null) {
                for (int i = 0; i < dirs.length(); i++) {
                    JSONObject d = dirs.getJSONObject(i);
                    if ("artist".equals(d.optString("type"))) out.add(new Library(d.optString("key"), d.optString("title", "MUSIC")));
                }
            }
        } catch (JSONException e) {
            throw PlexHttp.fail("BAD REPLY FROM SERVER");
        }
        return out;
    }
}
