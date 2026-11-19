package com.spinbox.player.ui;

import com.spinbox.player.plex.Plex;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexState;

import java.util.List;

/** Settings > Plex: account, server, connection, library, sign out. */
public final class PlexAccountScreen extends ListScreen {
    public PlexAccountScreen(Controller ctl) {
        super(ctl, "PLEX");
    }

    @Override
    public void onShown() {
        String keep = selectedLabel();
        items.clear();
        PlexState ps = ctl.plexState;
        if (!ps.signedIn()) {
            add(new Item("Sign In").arrow().onSelect(() -> ctl.push(new SignInScreen(ctl))));
            reselect(keep);
            return;
        }
        add(new Item("Account").right(() -> ps.username));
        add(new Item("Server").right(() -> ps.serverName == null ? "NONE" : ps.serverName).arrow()
                .onSelect(() -> ctl.push(serverPicker())));
        if (ps.hasServer()) {
            add(new Item("Connection").right(() -> ps.connKind).onSelect(this::retest));
            add(new Item("Library").right(() -> ps.libraryTitle == null ? "NONE" : ps.libraryTitle).arrow()
                    .onSelect(() -> ctl.push(libraryPicker())));
        }
        add(new Item("Sign Out").arrow().onSelect(() -> ctl.push(new ListScreen(ctl, "Sign Out?")
                .add(new Item("No").onSelect(ctl::pop))
                .add(new Item("Yes, Sign Out").onSelect(() -> {
                    ps.signOut();
                    ctl.pop();
                    ctl.toast("SIGNED OUT");
                })))));
        reselect(keep);
    }

    /** Re-race the current server's connections (e.g. after leaving home Wi-Fi). */
    private void retest() {
        PlexState ps = ctl.plexState;
        String token = ps.accountToken();
        String id = ps.serverId;
        ctl.toast("TESTING");
        ctl.async(() -> {
            for (Plex.Server s : ctl.plex.servers(token))
                if (s.machineId.equals(id)) return ctl.plex.pick(s, ctl.io);
            return null;
        }, c -> {
            if (c == null) ctl.toast("SERVER UNREACHABLE");
            else { ps.setConnection(c); ctl.toast(c.kind() + " " + c.latencyMs + "MS"); }
        }, e -> ctl.toast(PlexHttp.describe(e)));
    }

    private Screen serverPicker() {
        String token = ctl.plexState.accountToken();
        return new LoadingScreen(ctl, "Servers", "SEARCHING", () -> ctl.plex.servers(token), (List<Plex.Server> list) -> {
            ListScreen s = new ListScreen(ctl, "Servers");
            if (list.isEmpty()) return new MessageScreen(ctl, "Servers", "No servers on this account.");
            for (Plex.Server sv : list) {
                s.add(new Item(sv.name).right(() -> sv.owned ? "MINE" : "SHARED").onSelect(() -> ctl.push(
                        new LoadingScreen(ctl, sv.name, "CONNECTING", () -> {
                            Plex.Conn c = ctl.plex.pick(sv, ctl.io);
                            if (c == null) throw PlexHttp.fail("SERVER UNREACHABLE");
                            return new Object[]{c, ctl.plex.musicLibrariesRetry(c.uri, sv.accessToken)};
                        }, (Object[] r) -> {
                            Plex.Conn c = (Plex.Conn) r[0];
                            @SuppressWarnings("unchecked") List<Plex.Library> libs = (List<Plex.Library>) r[1];
                            ctl.plexState.setServer(sv, c);
                            if (!libs.isEmpty()) ctl.plexState.setLibrary(Plex.defaultLibrary(libs));
                            ctl.popTo(PlexAccountScreen.class);
                            ctl.toast(libs.isEmpty() ? "NO MUSIC LIBRARY" : "CONNECTED " + c.kind());
                            return null;
                        }))));
            }
            return s;
        });
    }

    private Screen libraryPicker() {
        PlexState ps = ctl.plexState;
        String uri = ps.serverUri, token = ps.serverToken();
        return new LoadingScreen(ctl, "Libraries", "LOADING", () -> ctl.plex.musicLibraries(uri, token), (List<Plex.Library> libs) -> {
            if (libs.isEmpty()) return new MessageScreen(ctl, "Libraries", "This server has no music libraries.");
            ListScreen s = new ListScreen(ctl, "Libraries");
            for (Plex.Library l : libs)
                s.add(new Item(l.title).right(() -> l.key.equals(ps.libraryKey) ? "*" : "").onSelect(() -> {
                    ps.setLibrary(l);
                    ctl.popTo(PlexAccountScreen.class);
                }));
            return s;
        });
    }
}
