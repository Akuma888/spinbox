package com.spinbox.player.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import com.spinbox.player.play.Player;
import com.spinbox.player.model.Track;
import com.spinbox.player.plex.Plex;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.plex.PlexState;
import com.spinbox.player.plex.TokenStore;

import java.util.HashSet;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** App state: the screen stack, button actions, settings, the Plex library and the real player. */
public final class Controller {
    public enum Btn { MENU, NEXT, PLAY, PREV, SELECT }

    static final int ANIM_MS = 150;

    final Activity act;
    final DeviceView view;
    private final SharedPreferences prefs;
    public final String versionName;
    public final Player player;
    public final com.spinbox.player.play.Downloads downloads;
    public int autoCacheGb;
    public final Haptics haptics;
    public final ClickSound sound;

    public final Handler main = new Handler(Looper.getMainLooper());
    public final ExecutorService io = Executors.newCachedThreadPool();
    public final Plex plex;
    public final PlexState plexState;

    public Theme theme;
    public boolean clickOn, accel, gameSounds, colorArt;
    public int ticksPerTurn;
    public int sleepOpt;

    private final ArrayList<Screen> stack = new ArrayList<>();
    Screen animFrom;
    int animDir;
    long animStart;
    private String toast;
    private long toastUntil;
    private char big;
    private long bigUntil;
    public int battery = -1;
    public boolean charging;

    Controller(Activity act, DeviceView view) {
        this.act = act;
        this.view = view;
        player = Player.get(act);
        player.setLibrarySource(this::library);
        downloads = com.spinbox.player.play.Downloads.get(act);
        downloads.setLibrarySource(this::library);
        haptics = new Haptics(act, view);
        sound = new ClickSound(act);
        String vn = "?";
        try { vn = act.getPackageManager().getPackageInfo(act.getPackageName(), 0).versionName; } catch (Exception ignored) {}
        versionName = vn;
        prefs = act.getSharedPreferences("spinbox", Context.MODE_PRIVATE);
        plex = new Plex(prefs, vn);
        plexState = new PlexState(prefs, new TokenStore(prefs));
        theme = Theme.ALL[Math.max(0, Math.min(Theme.ALL.length - 1, prefs.getInt("theme", 0)))];
        haptics.level = prefs.getInt("haptics", Haptics.STRONG);
        clickOn = prefs.getBoolean("click", !haptics.hasMotor());
        accel = prefs.getBoolean("accel", true);
        gameSounds = prefs.getBoolean("gameSounds", true);
        colorArt = prefs.getBoolean("colorArt", true);
        player.leveling = prefs.getBoolean("leveling", true);
        player.wifiKbps = prefs.getInt("wifiKbps", 0);
        player.cellKbps = prefs.getInt("cellKbps", 192);
        autoCacheGb = prefs.getInt("autoCacheGb", 0);
        downloads.autoCap = autoCacheGb * (1L << 30);
        downloads.cellularOk = prefs.getBoolean("dlCell", false);
        player.offlineOnly = prefs.getBoolean("offlineOnly", false);
        awakeMode = prefs.getInt("awakeMode2", 3);
        ticksPerTurn = prefs.getInt("tpt", 24);
        stack.add(new Menus.MainMenu(this));
        top().onShown();
    }

    public DeviceView view() { return view; }

    public void savePrefs() {
        prefs.edit().putInt("theme", Theme.indexOf(theme)).putInt("haptics", haptics.level)
                .putBoolean("click", clickOn).putBoolean("accel", accel).putBoolean("gameSounds", gameSounds).putBoolean("colorArt", colorArt).putInt("wifiKbps", player.wifiKbps).putInt("cellKbps", player.cellKbps)
                .putInt("autoCacheGb", autoCacheGb).putBoolean("dlCell", downloads.cellularOk)
                .putBoolean("offlineOnly", player.offlineOnly).putBoolean("leveling", player.leveling).putInt("awakeMode2", awakeMode)
                .putInt("tpt", ticksPerTurn).apply();
        downloads.autoCap = autoCacheGb * (1L << 30);
        downloads.trim();
    }

    public void cycleTheme() {
        theme = Theme.ALL[(Theme.indexOf(theme) + 1) % Theme.ALL.length];
        savePrefs();
        view.themeChanged();
    }

    // ---- navigation ----

    public Screen top() { return stack.get(stack.size() - 1); }

    public void push(Screen s) {
        Screen from = top();
        from.onHidden();
        stack.add(s);
        startAnim(from, 1);
        s.onShown();
        view.invalidate();
    }

    public void pop() {
        if (stack.size() <= 1) return;
        Screen from = stack.remove(stack.size() - 1);
        from.onHidden();
        startAnim(from, -1);
        top().onShown();
        view.invalidate();
    }

    public void toRoot() {
        if (stack.size() <= 1) return;
        Screen from = top();
        ArrayList<Screen> gone = new ArrayList<>(stack.subList(1, stack.size()));
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        for (Screen s : gone) s.onHidden(); // after removal, so screens can tell they were closed
        startAnim(from, -1);
        top().onShown();
        view.invalidate();
    }

    /** System back. Returns false at the root so the activity can close. */
    public boolean back() {
        if (top().onMenu()) return true;
        if (stack.size() <= 1) return false;
        pop();
        return true;
    }

    /** Swap the top screen for another (slides forward). */
    public void replace(Screen s) {
        Screen from = stack.remove(stack.size() - 1);
        from.onHidden();
        stack.add(s); // (replace: the old screen is already off the stack when it hears onHidden)
        startAnim(from, 1);
        s.onShown();
        view.invalidate();
    }

    public boolean inStack(Screen s) { return stack.contains(s); }

    /** Pop back to the nearest screen of this type (or the root). */
    public void popTo(Class<? extends Screen> type) {
        if (stack.size() <= 1) return;
        Screen from = top();
        from.onHidden();
        while (stack.size() > 1 && !type.isInstance(top())) stack.remove(stack.size() - 1);
        startAnim(from, -1);
        top().onShown();
        view.invalidate();
    }

    private void startAnim(Screen from, int dir) {
        animFrom = from;
        animDir = dir;
        animStart = SystemClock.uptimeMillis();
    }

    // ---- input ----

    private long lastLetterJump;

    /** One wheel step. Returns true if the screen changed (the view then plays a tick). */
    boolean wheel(int dir, int mult, boolean fast) {
        Screen s = top();
        boolean moved;
        if (fast && accel && s.letter() != 0) {
            // a quick spin in a long A-Z list goes letter by letter (a few letters a second, so you can stop on one)
            long now = SystemClock.uptimeMillis();
            if (now - lastLetterJump < 120) return false;
            moved = s.jumpLetter(dir);
            if (moved) lastLetterJump = now;
            else moved = s.onTick(dir, mult);
        } else moved = s.onTick(dir, mult);
        if (moved && fast) {
            char ch = top().letter();
            if (ch != 0) {
                big = ch;
                bigUntil = SystemClock.uptimeMillis() + 650;
            }
        }
        return moved;
    }

    void rotate(float deg) { top().onRotate(deg); }

    void feedbackTick() {
        haptics.tick();
        if (clickOn) sound.tick();
    }

    public void press(Btn b) {
        haptics.click();
        if (clickOn) sound.click();
        switch (b) {
            case MENU:
                if (!top().onMenu()) pop();
                break;
            case SELECT:
                top().onSelect();
                break;
            case PLAY:
                if (!player.hasQueue()) toast("NOTHING QUEUED");
                else player.toggle();
                break;
            case NEXT:
                player.next();
                break;
            case PREV:
                player.prev();
                break;
        }
        view.invalidate();
    }

    void hold(Btn b) {
        haptics.heavy();
        switch (b) {
            case MENU:
                toRoot();
                break;
            case SELECT:
                top().onSelectHold();
                break;
            case PLAY:
                if (player.hasQueue()) {
                    player.stop();
                    toast("STOPPED");
                    if (top() instanceof NowPlayingScreen) pop();
                    else top().onShown();
                }
                break;
            case NEXT:
            case PREV:
                holdRepeat(b);
                break;
        }
        view.invalidate();
    }

    void holdRepeat(Btn b) {
        if (!player.hasQueue()) return;
        player.seek(b == Btn.NEXT ? 5000 : -5000);
        haptics.tick();
    }

    // ---- playback shortcuts ----

    public void showNowPlaying() {
        if (!(top() instanceof NowPlayingScreen)) push(new NowPlayingScreen(this));
    }

    public void playList(List<Track> list, int idx) {
        if (list.isEmpty()) return;
        player.play(list, idx);
        showNowPlaying();
    }

    /** Shuffle Songs: the whole library as a shuffled server play queue. */
    public void shuffleAll() {
        if (player.offlineOnly) { // offline: shuffle what's on the phone
            List<Track> all = downloads.tracks(false);
            if (all.isEmpty()) { push(new MessageScreen(this, "Shuffle Songs", "Nothing downloaded yet.")); return; }
            Collections.shuffle(all);
            player.play(all, 0);
            showNowPlaying();
            return;
        }
        PlexLibrary lib = library();
        if (lib == null) { push(Menus.needPlex(this)); return; }
        push(new LoadingScreen(this, "Shuffle Songs", "SHUFFLING", () -> lib.libraryQueue(true, null), (PlexLibrary.Queue q) -> {
            if (q.items.isEmpty()) return new MessageScreen(this, "Shuffle Songs", "No songs in this library.");
            player.playQueue(q);
            return new NowPlayingScreen(this);
        }));
    }

    /** Play the whole library A-Z as a server play queue, starting at one song (the Songs list). */
    public void playLibraryFrom(Track start) {
        PlexLibrary lib = library();
        if (lib == null) return;
        push(new LoadingScreen(this, "Songs", "STARTING", () -> lib.libraryQueue(false, start.ratingKey), (PlexLibrary.Queue q) -> {
            if (q.items.isEmpty()) return new MessageScreen(this, "Songs", "Couldn't start that song.");
            player.playQueue(q);
            return new NowPlayingScreen(this);
        }));
    }

    // ---- the Plex library ----

    private PlexLibrary lib;
    private String libId;

    /** The selected music library, or null if not signed in / no library chosen. */
    public PlexLibrary library() {
        if (!plexState.hasLibrary()) return null;
        String id = plexState.serverId + "|" + plexState.libraryKey + "|" + plexState.serverToken().hashCode();
        if (lib == null || !id.equals(libId)) {
            libId = id;
            String serverId = plexState.serverId, account = plexState.accountToken();
            lib = new PlexLibrary(plex, plexState.serverUri, plexState.serverToken(), plexState.libraryKey,
                    serverId, () -> reconnectBlocking(serverId, account));
        }
        return lib;
    }

    /** Background thread: re-race the server's connections after a network failure. */
    private String reconnectBlocking(String serverId, String account) {
        try {
            for (Plex.Server s : plex.servers(account)) {
                if (!s.machineId.equals(serverId)) continue;
                Plex.Conn c = plex.pick(s, io);
                if (c == null) return null;
                main.post(() -> plexState.setConnection(c));
                return c.uri;
            }
        } catch (IOException ignored) {}
        return null;
    }

    // ---- album art ----

    private final LruCache<String, Bitmap> art = new LruCache<>(40);
    private final HashSet<String> artLoading = new HashSet<>();

    /** Cached art for a thumb at ~px, or null (and starts loading it). */
    public Bitmap art(String thumb, int px) {
        if (thumb == null) return null;
        String k = thumb + "@" + px;
        Bitmap b = art.get(k);
        if (b != null || artLoading.contains(k)) return b;
        PlexLibrary l = library();
        if (l == null) return null;
        artLoading.add(k);
        async(() -> l.art(thumb, px), bmp -> {
            artLoading.remove(k);
            if (bmp != null) art.put(k, bmp);
        }, e -> artLoading.remove(k));
        return null;
    }

    // ---- background work ----

    /** Run work off the main thread; deliver the result (or error) back on the main thread. */
    public <T> void async(Callable<T> work, Consumer<T> ok, Consumer<Exception> fail) {
        io.execute(() -> {
            try {
                T r = work.call();
                main.post(() -> { ok.accept(r); view.invalidate(); });
            } catch (Exception e) {
                main.post(() -> { fail.accept(e); view.invalidate(); });
            }
        });
    }

    // ---- Plex setup ----

    /** What first-time discovery found. */
    public static final class Setup {
        public String user, problem;
        public Plex.Server server;
        public Plex.Conn conn;
        public List<Plex.Library> libs = new ArrayList<>();
    }

    /** Background: account name, then the first reachable server (owned first) that has a music library. */
    Setup discover(String token) throws IOException {
        Setup r = new Setup();
        r.user = plex.username(token);
        List<Plex.Server> servers = plex.servers(token);
        if (servers.isEmpty()) { r.problem = "NO SERVERS ON THIS ACCOUNT"; return r; }
        for (Plex.Server s : servers) {
            Plex.Conn c = plex.pick(s, io);
            if (c == null) continue;
            List<Plex.Library> libs;
            String libError = null;
            try { libs = plex.musicLibrariesRetry(c.uri, s.accessToken); }
            catch (IOException e) { libs = new ArrayList<>(); libError = PlexHttp.describe(e); }
            if (r.server == null || !libs.isEmpty()) {
                r.server = s; r.conn = c; r.libs = libs;
                r.problem = libError == null ? null : "LIBRARIES: " + libError;
            }
            if (!libs.isEmpty()) { r.problem = null; return r; }
        }
        if (r.server == null) r.problem = "NO SERVER REACHABLE";
        else if (r.problem == null) r.problem = "NO MUSIC LIBRARY FOUND";
        return r;
    }

    /** Main thread: remember what discover() found. */
    void applySetup(String token, Setup r) {
        plexState.setAccount(token, r.user);
        if (r.server != null) plexState.setServer(r.server, r.conn);
        if (!r.libs.isEmpty()) plexState.setLibrary(Plex.defaultLibrary(r.libs));
    }

    private boolean fetchingLibrary;

    /** If we have a server but no library yet (e.g. the first fetch failed), quietly pick one. */
    /** Screen stays on while Spinbox is open: 0 off, 1 on a wireless charger, 2 on any charger, 3 always. */
    public int awakeMode;
    /** BatteryManager.EXTRA_PLUGGED from the last battery update (0 = unplugged). */
    public int plugged;

    /** Keep the screen on (and show over the lock screen) while charging, per Awake on Charger. */
    public void updateAwake(int pluggedNow) {
        plugged = pluggedNow;
        boolean wireless = plugged == android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS;
        boolean charging = awakeMode == 2 ? plugged != 0 : awakeMode == 1 && wireless;
        boolean keep = awakeMode == 3 || charging;
        android.view.Window w = act.getWindow();
        if (keep) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // On the charger it also shows over the lock screen, like a dock.
        if (Build.VERSION.SDK_INT >= 27) act.setShowWhenLocked(charging || (awakeMode == 3 && wireless));
    }

    private long lastRace;

    /**
     * When the app comes back to the front, re-race the server's connections (at most every 2 minutes) so
     * a phone that came home switches from the remote route back to the faster local one.
     */
    void refreshConnection() {
        long now = SystemClock.uptimeMillis();
        if (!plexState.hasServer() || plexState.accountToken() == null || now - lastRace < 120000) return;
        lastRace = now;
        String serverId = plexState.serverId, account = plexState.accountToken();
        async(() -> {
            for (Plex.Server s : plex.servers(account)) if (s.machineId.equals(serverId)) return plex.pick(s, io);
            return null;
        }, (Plex.Conn c) -> {
            if (c == null || c.uri.equals(plexState.serverUri)) return;
            plexState.setConnection(c);
            PlexLibrary l = library();
            if (l != null) l.setUri(c.uri);
        }, e -> {});
    }

    void ensureLibrary() {
        if (fetchingLibrary || !plexState.hasServer() || plexState.libraryKey != null) return;
        fetchingLibrary = true;
        String uri = plexState.serverUri, token = plexState.serverToken();
        async(() -> plex.musicLibrariesRetry(uri, token), libs -> {
            fetchingLibrary = false;
            Plex.Library l = Plex.defaultLibrary(libs);
            if (l != null && plexState.libraryKey == null) {
                plexState.setLibrary(l);
                toast("LIBRARY: " + l.title);
                top().onShown();
            }
        }, e -> fetchingLibrary = false);
    }

    // ---- overlays ----

    public void toast(String s) {
        toast = PixelFont.clean(s);
        toastUntil = SystemClock.uptimeMillis() + 1300;
        view.invalidate();
    }

    String toastText(long now) { return now < toastUntil ? toast : null; }
    char bigLetter(long now) { return now < bigUntil ? big : 0; }

    boolean needsFrame(long now) {
        return animFrom != null || now < toastUntil || now < bigUntil || top().animating(now);
    }
}
