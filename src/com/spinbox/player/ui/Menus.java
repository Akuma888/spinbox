package com.spinbox.player.ui;

import com.spinbox.player.play.Player;
import com.spinbox.player.games.NameThatTrack;
import com.spinbox.player.games.OrbitDefense;
import com.spinbox.player.games.RingBreaker;
import com.spinbox.player.games.StackDrop;
import com.spinbox.player.model.Album;
import com.spinbox.player.model.Artist;
import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexLibrary;
import com.spinbox.player.ui.ListScreen.Item;

import java.util.List;

/** Builds the menu tree from your Plex music library. */
public final class Menus {
    private Menus() {}

    /** The root menu; rebuilt each time it's shown. */
    public static final class MainMenu extends ListScreen {
        public MainMenu(Controller ctl) {
            super(ctl, "SPINBOX");
        }

        @Override
        public void onShown() {
            String keep = selectedLabel();
            items.clear();
            if (!ctl.plexState.signedIn()) add(new Item("Sign In to Plex").arrow().onSelect(() -> ctl.push(new SignInScreen(ctl))));
            add(new Item("Music").arrow().onSelect(() -> ctl.push(music(ctl))));
            if (ctl.player.hasQueue()) add(new Item("Now Playing").arrow().onSelect(ctl::showNowPlaying));
            add(new Item("Shuffle Songs").onSelect(ctl::shuffleAll));
            add(new Item("Downloads").arrow().onSelect(() -> ctl.push(new DownloadsScreen(ctl))));
            add(new Item("Games").arrow().onSelect(() -> ctl.push(games(ctl))));
            add(new Item("Settings").arrow().onSelect(() -> ctl.push(settings(ctl))));
            add(new Item("About").arrow().onSelect(() -> ctl.push(about(ctl))));
            reselect(keep);
        }
    }

    static Screen needPlex(Controller ctl) {
        if (!ctl.plexState.signedIn())
            return new MessageScreen(ctl, "Music", "Sign in to Plex first:", "Main Menu > Sign In to Plex.");
        return new MessageScreen(ctl, "Music", "No music library chosen.", "", "Settings > Plex > Library.");
    }

    static Screen music(Controller ctl) {
        PlexLibrary lib = ctl.library();
        if (lib == null) return needPlex(ctl);
        return new ListScreen(ctl, "Music")
                .add(new Item("Playlists").arrow().onSelect(() -> ctl.push(playlists(ctl, lib))))
                .add(new Item("Artists").arrow().onSelect(() -> ctl.push(allArtists(ctl, lib))))
                .add(new Item("Albums").arrow().onSelect(() -> ctl.push(allAlbums(ctl, lib))))
                .add(new Item("Songs").arrow().onSelect(() -> ctl.push(allSongs(ctl, lib))))
                .add(new Item("Genres").arrow().onSelect(() -> ctl.push(genres(ctl, lib))))
                .add(new Item("Recently Added").arrow().onSelect(() -> ctl.push(new LoadingScreen(ctl, "Recently Added", "LOADING",
                        lib::recentAlbums, (List<Album> l) -> albumList(ctl, lib, "Recently Added", l)))))
                .add(new Item("Search").arrow().onSelect(() -> ctl.push(new SearchScreen(ctl, lib))));
    }

    // ---- big lists, paged from the server ----

    private static final java.util.concurrent.ConcurrentHashMap<String, Object[]> LIST_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The first page and the letter index of a big list, fetched at the same time, and remembered for
     * 10 minutes so reopening Artists/Albums/Songs is instant. Returns {page, letters}.
     */
    static Object[] firstAndLetters(Controller ctl, PlexLibrary lib, String what,
                                    java.util.concurrent.Callable<?> page,
                                    java.util.concurrent.Callable<List<Object[]>> letters) throws Exception {
        String key = lib.uri() + "|" + lib.section() + "|" + what;
        Object[] hit = LIST_CACHE.get(key);
        if (hit != null && System.currentTimeMillis() - (Long) hit[2] < 10 * 60 * 1000L) return hit;
        java.util.concurrent.Future<List<Object[]>> lf = ctl.io.submit(letters);
        Object p = page.call();
        List<Object[]> l = null;
        try { l = lf.get(20, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception ignored) {}
        Object[] r = {p, l, System.currentTimeMillis()};
        LIST_CACHE.put(key, r);
        return r;
    }

    static Screen allArtists(Controller ctl, PlexLibrary lib) {
        return artistsAt(ctl, lib, "Artists", null);
    }

    /** Artists, either the whole library (path null) or one genre's. */
    static Screen artistsAt(Controller ctl, PlexLibrary lib, String title, String path) {
        return new LoadingScreen(ctl, title, "LOADING", () -> path == null
                ? firstAndLetters(ctl, lib, "artists", () -> lib.artists(0, PagedListScreen.PAGE), () -> lib.letters(PlexLibrary.ARTIST))
                : new Object[]{lib.artistPage(path, 0, PagedListScreen.PAGE), null},
                (Object[] r) -> {
                    @SuppressWarnings("unchecked") PlexLibrary.Page<Artist> first = (PlexLibrary.Page<Artist>) r[0];
                    @SuppressWarnings("unchecked") List<Object[]> letters = (List<Object[]>) r[1];
                    return new PagedListScreen<Artist>(ctl, title, first, letters,
                            (s, n) -> path == null ? lib.artists(s, n) : lib.artistPage(path, s, n),
                            a -> a.title, true, (list, i, a) -> ctl.push(artist(ctl, lib, a)), null);
                });
    }

    static Screen allAlbums(Controller ctl, PlexLibrary lib) {
        return new LoadingScreen(ctl, "Albums", "LOADING", () -> firstAndLetters(ctl, lib, "albums",
                () -> lib.albums(0, PagedListScreen.PAGE), () -> lib.letters(PlexLibrary.ALBUM)),
                (Object[] r) -> {
                    @SuppressWarnings("unchecked") PlexLibrary.Page<Album> first = (PlexLibrary.Page<Album>) r[0];
                    @SuppressWarnings("unchecked") List<Object[]> letters = (List<Object[]>) r[1];
                    return new PagedListScreen<Album>(ctl, "Albums", first, letters, lib::albums,
                            a -> a.title, true, (list, i, a) -> ctl.push(album(ctl, lib, a)),
                            (list, i, a) -> ctl.push(albumOptions(ctl, lib, a)));
                });
    }

    static Screen allSongs(Controller ctl, PlexLibrary lib) {
        return new LoadingScreen(ctl, "Songs", "LOADING", () -> firstAndLetters(ctl, lib, "songs",
                () -> lib.tracks(0, PagedListScreen.PAGE), () -> lib.letters(PlexLibrary.TRACK)),
                (Object[] r) -> {
                    @SuppressWarnings("unchecked") PlexLibrary.Page<Track> first = (PlexLibrary.Page<Track>) r[0];
                    @SuppressWarnings("unchecked") List<Object[]> letters = (List<Object[]>) r[1];
                    return new PagedListScreen<Track>(ctl, "Songs", first, letters, lib::tracks, t -> t.title, false,
                            (list, i, t) -> ctl.playLibraryFrom(t),
                            (list, i, t) -> ctl.push(songOptions(ctl, lib, t)));
                });
    }

    // ---- small lists ----

    static Screen playlists(Controller ctl, PlexLibrary lib) {
        return new LoadingScreen(ctl, "Playlists", "LOADING", lib::playlists, (List<Artist> pls) -> {
            if (pls.isEmpty()) return new MessageScreen(ctl, "Playlists", "No music playlists on this server.");
            ListScreen s = new ListScreen(ctl, "Playlists");
            for (Artist p : pls)
                s.add(new Item(p.title).arrow().onSelect(() -> ctl.push(new LoadingScreen(ctl, p.title, "LOADING",
                        () -> lib.playlistTracks(p.ratingKey), (List<Track> l) -> songs(ctl, lib, p.title, l))))
                        .onHold(() -> ctl.push(playlistOptions(ctl, p.ratingKey, p.title, () -> lib.playlistTracks(p.ratingKey)))));
            return s;
        });
    }

    static Screen genres(Controller ctl, PlexLibrary lib) {
        return new LoadingScreen(ctl, "Genres", "LOADING", lib::genres, (List<String[]> gs) -> {
            if (gs.isEmpty()) return new MessageScreen(ctl, "Genres", "No genres in this library.");
            ListScreen s = new ListScreen(ctl, "Genres");
            for (String[] g : gs) s.add(new Item(g[0]).arrow().onSelect(() -> ctl.push(artistsAt(ctl, lib, g[0], g[1]))));
            return s;
        });
    }

    static Screen artist(Controller ctl, PlexLibrary lib, Artist a) {
        return new LoadingScreen(ctl, a.title, "LOADING", () -> lib.artistAlbums(a.ratingKey), (List<Album> albums) -> {
            ListScreen s = new ListScreen(ctl, a.title);
            s.add(new Item("All Songs").arrow().onSelect(() -> ctl.push(new LoadingScreen(ctl, a.title, "LOADING",
                    () -> lib.artistTracks(a.ratingKey), (List<Track> l) -> songs(ctl, lib, a.title, l)))));
            for (Album al : albums)
                s.add(new Item(al.title).right(() -> al.year > 0 ? String.valueOf(al.year) : "").arrow()
                        .onSelect(() -> ctl.push(album(ctl, lib, al)))
                        .onHold(() -> ctl.push(albumOptions(ctl, lib, al))));
            return s;
        });
    }

    static Screen albumList(Controller ctl, PlexLibrary lib, String title, List<Album> albums) {
        ListScreen s = new ListScreen(ctl, title);
        for (Album al : albums) s.add(new Item(al.title).arrow().onSelect(() -> ctl.push(album(ctl, lib, al)))
                .onHold(() -> ctl.push(albumOptions(ctl, lib, al))));
        return s;
    }

    static Screen album(Controller ctl, PlexLibrary lib, Album al) {
        return new LoadingScreen(ctl, al.title, "LOADING", () -> lib.albumTracks(al.ratingKey),
                (List<Track> l) -> songs(ctl, lib, al.title, l));
    }

    static Screen songs(Controller ctl, PlexLibrary lib, String title, List<Track> list) {
        if (list.isEmpty()) return new MessageScreen(ctl, title, "No songs here.");
        ListScreen s = new ListScreen(ctl, title);
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            Track t = list.get(i);
            s.add(new Item(t.title)
                    .onSelect(() -> ctl.playList(list, idx))
                    .onHold(() -> ctl.push(songOptions(ctl, lib, t))));
        }
        return s;
    }

    static Screen songOptions(Controller ctl, PlexLibrary lib, Track t) {
        Player p = ctl.player;
        ListScreen s = new ListScreen(ctl, t.title)
                .add(new Item("Play Next").onSelect(() -> { p.playNext(t); ctl.pop(); ctl.toast("PLAYING NEXT"); }))
                .add(new Item("Add to Queue").onSelect(() -> { p.addToQueue(t); ctl.pop(); ctl.toast("ADDED TO QUEUE"); }));
        if (ctl.downloads.isPinned(t))
            s.add(new Item("Remove Download").onSelect(() -> { ctl.downloads.remove(t); ctl.pop(); ctl.toast("REMOVED"); }));
        else
            s.add(new Item("Download").onSelect(() -> {
                ctl.downloads.download(java.util.Collections.singletonList(t), true);
                ctl.pop();
                ctl.toast("DOWNLOADING");
            }));
        if (t.albumKey != null && lib != null) {
            Album al = new Album();
            al.ratingKey = t.albumKey;
            al.title = t.album;
            s.add(new Item("Go to Album").arrow().onSelect(() -> { ctl.pop(); ctl.push(album(ctl, lib, al)); }));
        }
        if (t.artistKey != null && lib != null) {
            Artist a = new Artist();
            a.ratingKey = t.artistKey;
            a.title = t.artist;
            s.add(new Item("Go to Artist").arrow().onSelect(() -> { ctl.pop(); ctl.push(artist(ctl, lib, a)); }));
        }
        return s.add(new Item("Cancel").onSelect(ctl::pop));
    }

    // ---- downloads ----

    static Screen albumOptions(Controller ctl, PlexLibrary lib, Album al) {
        return downloadOptions(ctl, al.title, () -> lib.albumTracks(al.ratingKey));
    }

    /** Hold-Select options for a playlist: keep it on the phone and in step, or download it once. */
    static Screen playlistOptions(Controller ctl, String key, String title, java.util.concurrent.Callable<List<Track>> tracks) {
        com.spinbox.player.play.Keeper k = com.spinbox.player.play.Keeper.get(ctl.act);
        ListScreen s = new ListScreen(ctl, title);
        if (k.keeps(key)) s.add(new Item("Stop Keeping").onSelect(() -> {
            k.drop(key);
            ctl.pop();
            ctl.toast("REMOVED FROM PHONE");
        }));
        else s.add(new Item("Keep on Phone").onSelect(() -> {
            k.keep(key, title);
            ctl.pop();
            ctl.toast(k.status().startsWith("WAITING") ? "WILL START ON WI-FI" : "DOWNLOADING");
        }));
        return s.add(new Item("Download Once").onSelect(() -> ctl.replace(new LoadingScreen(ctl, title, "LOADING", tracks, (List<Track> l) -> {
                    int n = ctl.downloads.download(l, true);
                    ctl.toast(n == 0 ? "ALREADY DOWNLOADED" : "DOWNLOADING " + n + " SONGS");
                    return null;
                }))))
                .add(new Item("Cancel").onSelect(ctl::pop));
    }

    /** Hold-Select options for an album or playlist: download it (kept until removed) or remove it. */
    static Screen downloadOptions(Controller ctl, String title, java.util.concurrent.Callable<List<Track>> tracks) {
        return new ListScreen(ctl, title)
                .add(new Item("Download").onSelect(() -> ctl.replace(new LoadingScreen(ctl, title, "LOADING", tracks, (List<Track> l) -> {
                    int n = ctl.downloads.download(l, true);
                    ctl.toast(n == 0 ? "ALREADY DOWNLOADED" : "DOWNLOADING " + n + " SONGS");
                    return null;
                }))))
                .add(new Item("Remove Download").onSelect(() -> ctl.replace(new LoadingScreen(ctl, title, "LOADING", tracks, (List<Track> l) -> {
                    for (Track t : l) ctl.downloads.remove(t);
                    ctl.toast("REMOVED");
                    return null;
                }))))
                .add(new Item("Cancel").onSelect(ctl::pop));
    }

    /** Main Menu > Downloads: what's on the phone, plus storage and the download queue. */
    public static final class DownloadsScreen extends ListScreen {
        public DownloadsScreen(Controller ctl) { super(ctl, "Downloads"); }

        @Override
        public void onShown() {
            String keep = selectedLabel();
            items.clear();
            com.spinbox.player.play.Downloads d = ctl.downloads;
            List<Track> mine = d.tracks(true), all = d.tracks(false);
            com.spinbox.player.play.Keeper k = com.spinbox.player.play.Keeper.get(ctl.act);
            for (com.spinbox.player.play.Keeper.Kept p : k.lists())
                add(new Item(p.title).right(() -> p.songs.isEmpty() ? "..." : p.have + "/" + p.songs.size()).arrow()
                        .onSelect(() -> ctl.push(songs(ctl, ctl.library(), p.title, k.ready(p.key))))
                        .onHold(() -> ctl.push(playlistOptions(ctl, p.key, p.title, () -> ctl.library().playlistTracks(p.key)))));
            if (!k.lists().isEmpty()) add(new Item("Playlist Sync").right(k::status).onSelect(k::start));
            add(new Item("Playlist Space").right(() -> k.limitGb() + " GB").onSelect(k::nextLimit));
            add(new Item("Songs").right(() -> String.valueOf(d.count(true))).arrow()
                    .onSelect(() -> ctl.push(songs(ctl, ctl.library(), "Downloads", mine))));
            add(new Item("Albums").right(() -> String.valueOf(albumsOf(mine).size())).arrow()
                    .onSelect(() -> ctl.push(downloadedAlbums(ctl, "Albums", mine))));
            if (d.count(false) > 0)
                add(new Item("Auto-Cached").right(() -> String.valueOf(d.count(false))).arrow()
                        .onSelect(() -> ctl.push(songs(ctl, ctl.library(), "Auto-Cached", cachedOnly(d)))));
            add(new Item("Shuffle Downloads").onSelect(() -> {
                List<Track> l = new java.util.ArrayList<>(all);
                if (l.isEmpty()) { ctl.toast("NOTHING DOWNLOADED"); return; }
                java.util.Collections.shuffle(l);
                ctl.playList(l, 0);
            }));
            add(new Item("Queue").right(() -> d.queued() == 0 ? "DONE" : d.queued() + " LEFT"));
            add(new Item("Storage").right(() -> com.spinbox.player.play.Downloads.size(d.totalBytes())));
            add(new Item("Delete All").arrow().onSelect(() -> ctl.push(new ListScreen(ctl, "Delete All?")
                    .add(new Item("No").onSelect(ctl::pop))
                    .add(new Item("Yes, Delete All").onSelect(() -> { k.clear(); d.removeAll(); ctl.pop(); ctl.toast("DELETED"); })))));
            reselect(keep);
        }

        @Override public boolean animating(long now) { return ctl.downloads.queued() > 0 || com.spinbox.player.play.Keeper.get(ctl.act).working() || super.animating(now); }
    }

    private static List<Track> cachedOnly(com.spinbox.player.play.Downloads d) {
        List<Track> out = new java.util.ArrayList<>();
        for (Track t : d.tracks(false)) if (d.isCached(t)) out.add(t);
        return out;
    }

    private static java.util.LinkedHashMap<String, List<Track>> albumsOf(List<Track> tracks) {
        java.util.LinkedHashMap<String, List<Track>> m = new java.util.LinkedHashMap<>();
        for (Track t : tracks) {
            String k = t.album + " - " + t.artist;
            List<Track> l = m.get(k);
            if (l == null) m.put(k, l = new java.util.ArrayList<>());
            l.add(t);
        }
        return m;
    }

    static Screen downloadedAlbums(Controller ctl, String title, List<Track> tracks) {
        ListScreen s = new ListScreen(ctl, title);
        for (java.util.Map.Entry<String, List<Track>> e : albumsOf(tracks).entrySet())
            s.add(new Item(e.getKey()).arrow().onSelect(() -> ctl.push(songs(ctl, ctl.library(), e.getKey(), e.getValue()))));
        if (s.size() == 0) return new MessageScreen(ctl, title, "Nothing downloaded yet.", "",
                "Hold Select on an album, playlist or song to download it.");
        return s;
    }

    static Screen upNext(Controller ctl) {
        ListScreen s = new ListScreen(ctl, "Up Next");
        Player p = ctl.player;
        for (int i = p.index(); i < p.size(); i++) {
            final int idx = i;
            Track t = p.at(i);
            s.add(new Item((i == p.index() ? "> " : "") + t.title).onSelect(() -> { p.jumpTo(idx); ctl.pop(); }));
        }
        return s;
    }

    static Screen games(Controller ctl) {
        return new ListScreen(ctl, "Games")
                .add(new Item("Ring Breaker").arrow().onSelect(() -> ctl.push(new RingBreaker(ctl))))
                .add(new Item("Stack Drop").arrow().onSelect(() -> ctl.push(new StackDrop(ctl))))
                .add(new Item("Name That Track").arrow().onSelect(() -> ctl.push(new NameThatTrack(ctl))))
                .add(new Item("Orbit Defense").arrow().onSelect(() -> ctl.push(new OrbitDefense(ctl))));
    }

    private static final int[] KBPS = {0, 320, 192, 128};

    static String kbpsLabel(int k) { return k == 0 ? "ORIGINAL" : k + "K"; }

    static int nextKbps(int k) {
        for (int i = 0; i < KBPS.length; i++) if (KBPS[i] == k) return KBPS[(i + 1) % KBPS.length];
        return 0;
    }

    static Screen settings(Controller ctl) {
        final String[] haptic = {"OFF", "LIGHT", "STRONG"};
        final int[] tpt = {12, 18, 24, 30, 36};
        return new ListScreen(ctl, "Settings")
                .add(new Item("Plex").arrow().right(() -> ctl.plexState.signedIn() ? ctl.plexState.username : "SIGNED OUT")
                        .onSelect(() -> ctl.push(new PlexAccountScreen(ctl))))
                .add(new Item("Sleep Timer").right(() -> ctl.player.sleepLabel().isEmpty() ? "OFF" : ctl.player.sleepLabel()).onSelect(() -> {
                    final int[] opts = {0, 15, 30, 45, 60, -1};
                    ctl.sleepOpt = (ctl.sleepOpt + 1) % opts.length;
                    ctl.player.setSleep(opts[ctl.sleepOpt]);
                }))
                .add(new Item("Shuffle").right(() -> ctl.player.shuffle ? "ON" : "OFF").onSelect(() -> {
                    ctl.player.setShuffle(!ctl.player.shuffle);
                    ctl.player.save();
                }))
                .add(new Item("Repeat").right(() -> ctl.player.repeat == 0 ? "OFF" : ctl.player.repeat == 1 ? "ALL" : "ONE").onSelect(() -> {
                    ctl.player.setRepeat((ctl.player.repeat + 1) % 3);
                    ctl.player.save();
                }))
                .add(new Item("Equalizer").arrow().right(() -> ctl.player.eq.label()).onSelect(() -> ctl.push(new EqScreen(ctl))))
                .add(new Item("Online Lyrics").right(() -> ctl.onlineLyrics ? "ON" : "OFF").onSelect(ctl::toggleOnlineLyrics))
                .add(new Item("Volume Leveling").right(() -> ctl.player.levelingLabel()).onSelect(() -> {
                    ctl.player.setLeveling(!ctl.player.leveling);
                    ctl.savePrefs();
                }))
                .add(new Item("Stay Awake").right(() -> new String[]{"OFF", "WIRELESS", "CHARGING", "ALWAYS"}[ctl.awakeMode]).onSelect(() -> {
                    ctl.awakeMode = (ctl.awakeMode + 1) % 4;
                    ctl.savePrefs();
                    ctl.updateAwake(ctl.plugged);
                }))
                .add(new Item("Offline Only").right(() -> ctl.player.offlineOnly ? "ON" : "OFF").onSelect(() -> {
                    ctl.player.offlineOnly = !ctl.player.offlineOnly;
                    ctl.savePrefs();
                }))
                .add(new Item("Auto-Cache").right(() -> ctl.autoCacheGb == 0 ? "OFF" : ctl.autoCacheGb + " GB").onSelect(() -> {
                    final int[] gb = {0, 2, 5, 10};
                    int i = 0;
                    while (i < gb.length && gb[i] != ctl.autoCacheGb) i++;
                    ctl.autoCacheGb = gb[(i + 1) % gb.length];
                    ctl.savePrefs();
                }))
                .add(new Item("Download on Cell").right(() -> ctl.downloads.cellularOk ? "ON" : "OFF").onSelect(() -> {
                    ctl.downloads.cellularOk = !ctl.downloads.cellularOk;
                    ctl.savePrefs();
                }))
                .add(new Item("Wi-Fi Quality").right(() -> kbpsLabel(ctl.player.wifiKbps)).onSelect(() -> {
                    ctl.player.wifiKbps = nextKbps(ctl.player.wifiKbps);
                    ctl.savePrefs();
                }))
                .add(new Item("Cell Quality").right(() -> kbpsLabel(ctl.player.cellKbps)).onSelect(() -> {
                    ctl.player.cellKbps = nextKbps(ctl.player.cellKbps);
                    ctl.savePrefs();
                }))
                .add(new Item("Theme").right(() -> ctl.theme.name).onSelect(ctl::cycleTheme))
                .add(new Item("Album Art").right(() -> ctl.colorArt ? "COLOR" : "LCD").onSelect(() -> {
                    ctl.colorArt = !ctl.colorArt;
                    ctl.savePrefs();
                }))
                .add(new Item("Haptics").right(() -> haptic[ctl.haptics.level]).onSelect(() -> {
                    ctl.haptics.level = (ctl.haptics.level + 1) % 3;
                    ctl.savePrefs();
                }))
                .add(new Item("Click Sound").right(() -> ctl.clickOn ? "ON" : "OFF").onSelect(() -> {
                    ctl.clickOn = !ctl.clickOn;
                    ctl.savePrefs();
                }))
                .add(new Item("Ticks/Turn").right(() -> String.valueOf(ctl.ticksPerTurn)).onSelect(() -> {
                    int i = 0;
                    while (i < tpt.length && tpt[i] != ctl.ticksPerTurn) i++;
                    ctl.ticksPerTurn = tpt[(i + 1) % tpt.length];
                    ctl.savePrefs();
                }))
                .add(new Item("Acceleration").right(() -> ctl.accel ? "ON" : "OFF").onSelect(() -> {
                    ctl.accel = !ctl.accel;
                    ctl.savePrefs();
                }))
                .add(new Item("Game Sounds").right(() -> ctl.gameSounds ? "ON" : "OFF").onSelect(() -> {
                    ctl.gameSounds = !ctl.gameSounds;
                    ctl.savePrefs();
                }));
    }

    static Screen about(Controller ctl) {
        return new MessageScreen(ctl, "About",
                "SPINBOX " + ctl.versionName,
                "Made by Brandon",
                "",
                "REFRESH theme: adapted from the Rockbox theme iPod reFresh Four by Ciprian Dragu, CC BY-SA 3.0.",
                "Online lyrics: LRCLIB (lrclib.net).",
                "TAPE theme: Modified/Derived from retroTape theme for iPod Video (CC-BY-SA 3.0) by Humberto Santana.",
                "M5: polish",
                "",
                "Plex: " + (ctl.plexState.signedIn() ? ctl.plexState.username : "signed out"),
                "Server: " + (ctl.plexState.serverName == null ? "none" : ctl.plexState.serverName
                        + " (" + ctl.plexState.connKind + ")"),
                "Library: " + (ctl.plexState.libraryTitle == null ? "none" : ctl.plexState.libraryTitle),
                "",
                "Plex reports: " + ctl.player.reportStatus,
                "Plays counted this session: " + ctl.player.scrobbleCount,
                "Streaming: " + ctl.player.qualityNow(),
                "",
                "Haptics: " + ctl.haptics.describe());
    }
}
