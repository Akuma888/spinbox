package com.spinbox.player.ui;

import android.os.SystemClock;

import com.spinbox.player.model.Album;
import com.spinbox.player.model.Artist;
import com.spinbox.player.model.Track;
import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;

import java.util.ArrayList;
import java.util.List;

/**
 * Wheel search: spin through letters, Select adds one, Menu deletes one. Results update as you type;
 * pick GO (or spin past the end) to move into the results, Menu to come back to the letters.
 */
public final class SearchScreen extends Screen {
    private static final String[] KEYS;
    static {
        List<String> k = new ArrayList<>();
        for (char c = 'A'; c <= 'Z'; c++) k.add(String.valueOf(c));
        for (char c = '0'; c <= '9'; c++) k.add(String.valueOf(c));
        k.add("SPC");
        k.add("DEL");
        k.add("GO");
        KEYS = k.toArray(new String[0]);
    }

    private final PlexLibrary lib;
    private final StringBuilder query = new StringBuilder();
    private int key, sel, top, gen;
    private boolean inResults, searching;
    private String error;
    private List<PlexLibrary.Hit> hits = new ArrayList<>();

    public SearchScreen(Controller ctl, PlexLibrary lib) {
        super(ctl, "SEARCH");
        this.lib = lib;
    }

    @Override
    public boolean onTick(int dir, int mult) {
        if (inResults) {
            int n = Math.max(0, Math.min(hits.size() - 1, sel + dir * (hits.size() > 40 ? mult : 1)));
            if (n == sel) return false;
            sel = n;
            return true;
        }
        key = (key + dir + KEYS.length) % KEYS.length;
        return true;
    }

    @Override
    public void onSelect() {
        if (inResults) { open(); return; }
        String k = KEYS[key];
        if (k.equals("GO")) {
            if (!hits.isEmpty()) { inResults = true; sel = 0; top = 0; }
            return;
        }
        if (k.equals("DEL")) { if (query.length() > 0) query.setLength(query.length() - 1); }
        else if (k.equals("SPC")) { if (query.length() > 0) query.append(' '); }
        else query.append(k);
        changed();
    }

    @Override
    public boolean onMenu() {
        if (inResults) { inResults = false; return true; }
        if (query.length() > 0) { query.setLength(query.length() - 1); changed(); return true; }
        return false;
    }

    private void changed() {
        final int g = ++gen;
        final String q = query.toString().trim();
        error = null;
        if (q.isEmpty()) { hits = new ArrayList<>(); searching = false; return; }
        searching = true;
        ctl.main.postDelayed(() -> {
            if (g != gen) return;
            ctl.async(() -> lib.search(q), r -> {
                if (g != gen) return;
                hits = r;
                searching = false;
            }, e -> {
                if (g != gen) return;
                searching = false;
                error = PlexHttp.describe(e);
            });
        }, 450);
    }

    private void open() {
        if (sel >= hits.size()) return;
        PlexLibrary.Hit h = hits.get(sel);
        if (h.item instanceof Artist) ctl.push(Menus.artist(ctl, lib, (Artist) h.item));
        else if (h.item instanceof Album) ctl.push(Menus.album(ctl, lib, (Album) h.item));
        else {
            List<Track> tracks = new ArrayList<>();
            int at = 0;
            for (PlexLibrary.Hit x : hits) {
                if (!(x.item instanceof Track)) continue;
                if (x == h) at = tracks.size();
                tracks.add((Track) x.item);
            }
            ctl.playList(tracks, at);
        }
    }

    @Override
    public void onSelectHold() {
        if (inResults && sel < hits.size() && hits.get(sel).item instanceof Track)
            ctl.push(Menus.songOptions(ctl, lib, (Track) hits.get(sel).item));
    }

    @Override public boolean animating(long now) { return searching; }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        // query line with a blinking cursor
        String q = PixelFont.clean(query.toString());
        int maxChars = (g.w - 8) / PixelFont.ADV;
        if (q.length() > maxChars - 1) q = q.substring(q.length() - (maxChars - 1));
        g.text(q, 3, 2, t.lcdInk);
        if (!inResults && (now / 400) % 2 == 0) g.fill(3 + g.textW(q) + 2, 2, 5, 7, t.lcdInk);
        g.fill(0, 11, g.w, 1, t.lcdDim);

        // key strip: current key centered
        int stripY = 14, cw = 14;
        int n = g.w / cw;
        for (int i = -n / 2; i <= n / 2; i++) {
            int k = ((key + i) % KEYS.length + KEYS.length) % KEYS.length;
            String s = KEYS[k];
            int cx = g.w / 2 + i * cw;
            if (s.length() > 1 && i != 0) s = s.substring(0, 1).equals("S") ? "_" : s.equals("DEL") ? "<" : ">";
            int w = g.textW(s);
            boolean cur = i == 0 && !inResults;
            if (cur) g.fill(cx - w / 2 - 3, stripY - 2, w + 6, 11, t.lcdHiBg);
            g.text(s, cx - w / 2, stripY, cur ? t.lcdHiInk : i == 0 ? t.lcdInk : t.lcdDim);
        }
        g.fill(0, stripY + 11, g.w, 1, t.lcdDim);

        // results
        int y0 = stripY + 14;
        int rows = Math.max(1, (g.h - y0 - (inResults ? 0 : 11)) / ListScreen.ROW);
        if (error != null) { g.textCenter(error, y0 + 10, t.lcdInk); return; }
        if (hits.isEmpty()) {
            String msg = searching ? "SEARCHING" + "....".substring(0, (int) ((now / 300) % 4)) : query.length() == 0 ? "SPIN + SELECT TO TYPE" : "NO MATCHES";
            g.textCenter(msg, y0 + 10, t.lcdDim);
            return;
        }
        if (sel < top) top = sel;
        if (sel >= top + rows) top = sel - rows + 1;
        for (int i = 0; i < rows && top + i < hits.size(); i++) {
            PlexLibrary.Hit h = hits.get(top + i);
            int y = y0 + i * ListScreen.ROW;
            boolean s = inResults && top + i == sel;
            int ink = s ? t.lcdHiInk : inResults ? t.lcdInk : t.lcdDim;
            if (s) g.fill(0, y, g.w, ListScreen.ROW, t.lcdHiBg);
            String tag = h.kind.equals("artist") ? "ART" : h.kind.equals("album") ? "ALB" : "SONG";
            String name = PixelFont.clean(h.item instanceof Artist ? ((Artist) h.item).title
                    : h.item instanceof Album ? ((Album) h.item).title : ((Track) h.item).title);
            int tw = g.textW(tag);
            g.text(tag, g.w - 3 - tw, y + 2, s ? ink : t.lcdDim);
            g.textClip(name, 3, y + 2, g.w - 10 - tw, ink, 0);
        }
        if (!inResults) g.textCenter("PICK > TO BROWSE", g.h - 9, t.lcdDim);
    }
}
