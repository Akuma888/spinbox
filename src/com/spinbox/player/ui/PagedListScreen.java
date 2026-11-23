package com.spinbox.player.ui;

import android.os.SystemClock;

import com.spinbox.player.plex.PlexHttp;
import com.spinbox.player.plex.PlexLibrary;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A long sorted list (all artists / albums / songs) that loads pages of 200 from the server as you
 * scroll. Rows not loaded yet show dots; the fast-scroll letter comes from the server's letter index.
 */
public final class PagedListScreen<T> extends Screen {
    public interface Fetch<T> { PlexLibrary.Page<T> fetch(int start, int n) throws IOException; }
    public interface Label<T> { String of(T t); }
    public interface Pick<T> { void pick(PagedListScreen<T> list, int index, T item); }

    static final int PAGE = 200;

    private final Object[] items;
    private final String[] labels;
    private final boolean[] requested;
    private final int total;
    private final Fetch<T> fetch;
    private final Label<T> label;
    private final Pick<T> onSelect, onHold;
    private final boolean arrow;
    private final List<Object[]> letters;
    private int sel, top;
    private long selAt;
    private boolean selOverflows, warned;

    public PagedListScreen(Controller ctl, String title, PlexLibrary.Page<T> first, List<Object[]> letters,
                           Fetch<T> fetch, Label<T> label, boolean arrow, Pick<T> onSelect, Pick<T> onHold) {
        super(ctl, PixelFont.clean(title));
        total = Math.max(first.total, first.items.size());
        items = new Object[total];
        labels = new String[total];
        raws = new String[total];
        hiTitle = title;
        requested = new boolean[(total + PAGE - 1) / PAGE + 1];
        this.fetch = fetch;
        this.label = label;
        this.arrow = arrow;
        this.onSelect = onSelect;
        this.onHold = onHold;
        this.letters = letters == null ? new ArrayList<>() : letters;
        store(0, first.items);
        requested[0] = true;
    }

    private void store(int start, List<T> page) {
        for (int i = 0; i < page.size() && start + i < total; i++) {
            items[start + i] = page.get(i);
            String rawL = label.of(page.get(i));
            String l = PixelFont.clean(rawL);
            labels[start + i] = l.trim().isEmpty() ? "(UNTITLED)" : l;
            raws[start + i] = rawL == null || rawL.trim().isEmpty() ? "(Untitled)" : rawL;
        }
    }

    // ---- REFRESH style ----

    private String[] raws;
    private int topHi;
    private boolean hiOverflow;

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        if (total == 0) { h.textCenter("Empty", h.h / 2 - 10, 17, h.dim, false); return; }
        topHi = h.list(new Hi.Rows() {
            public int count() { return total; }
            public String label(int i) { return raws[i]; }
            public String right(int i) { return null; }
            public boolean arrow(int i) { return arrow; }
            public int icon(int i) { return arrow ? 1 : 0; }
        }, sel, topHi, now - selAt);
        hiOverflow = h.overflow;
        int rows = Math.max(1, (int) ((h.h - 6) / Hi.ROW));
        ensure(topHi);
        ensure(topHi + rows);
    }

    private void ensure(int index) {
        if (index < 0 || index >= total) return;
        final int p = index / PAGE;
        if (requested[p]) return;
        requested[p] = true;
        ctl.async(() -> fetch.fetch(p * PAGE, PAGE), page -> store(p * PAGE, page.items), e -> {
            requested[p] = false;
            if (!warned) { warned = true; ctl.toast(PlexHttp.describe(e)); }
        });
    }

    @SuppressWarnings("unchecked")
    public T at(int i) { return i >= 0 && i < total ? (T) items[i] : null; }
    public int size() { return total; }

    /** Loaded items from start onward (stops at the first gap), at most max. */
    public List<T> run(int start, int max) {
        List<T> out = new ArrayList<>();
        for (int i = start; i < total && out.size() < max; i++) {
            T t = at(i);
            if (t == null) break;
            out.add(t);
        }
        return out;
    }

    @Override
    public boolean onTick(int dir, int mult) {
        if (total == 0) return false;
        int m = total > 40 ? mult : 1;
        int n = Math.max(0, Math.min(total - 1, sel + dir * m));
        if (n == sel) return false;
        sel = n;
        selAt = SystemClock.uptimeMillis();
        ensure(sel);
        ensure(sel + dir * PAGE / 2);
        return true;
    }

    @Override
    public void onSelect() {
        T t = at(sel);
        if (t != null && onSelect != null) onSelect.pick(this, sel, t);
    }

    @Override
    public void onSelectHold() {
        T t = at(sel);
        if (t != null && onHold != null) onHold.pick(this, sel, t);
    }

    @Override
    public char letter() {
        if (total <= 40) return 0;
        String l = labels[sel];
        if (l != null && !l.isEmpty()) {
            String k = l.startsWith("THE ") ? l.substring(4) : l;
            char c = k.isEmpty() ? '#' : k.charAt(0);
            return Character.isLetter(c) ? c : '#';
        }
        char c = '#';
        for (Object[] e : letters) if ((Integer) e[1] <= sel) c = (Character) e[0];
        return Character.isLetter(c) ? c : '#';
    }

    @Override
    public boolean jumpLetter(int dir) {
        if (total <= 40) return false;
        int target = -1;
        if (!letters.isEmpty()) { // the server's index: {letter, first row}
            // sorted by first row: find the group we're in, the one before and the one after
            int cur = 0, prev = -1, next = -1;
            for (Object[] e : letters) {
                int s = (Integer) e[1];
                if (s > sel) { next = s; break; }
                if (s > cur) { prev = cur; cur = s; }
            }
            target = dir > 0 ? next : sel > cur ? cur : prev;
        } else { // no index: walk the rows we have
            char c = letter();
            int i = sel;
            if (dir > 0) { while (i < total - 1 && labels[i] != null && letterAt(i) == c) i++; }
            else {
                while (i > 0 && labels[i - 1] != null && letterAt(i - 1) == c) i--;
                if (i == sel && i > 0) { char p = letterAt(--i); while (i > 0 && labels[i - 1] != null && letterAt(i - 1) == p) i--; }
            }
            target = i;
        }
        if (target < 0 || target >= total || target == sel) return false;
        sel = target;
        selAt = SystemClock.uptimeMillis();
        ensure(sel);
        ensure(sel + PAGE / 2);
        return true;
    }

    private char letterAt(int i) {
        String l = labels[i];
        if (l == null || l.isEmpty()) return '#';
        String k = l.startsWith("THE ") ? l.substring(4) : l;
        char c = k.isEmpty() ? '#' : k.charAt(0);
        return Character.isLetter(c) ? c : '#';
    }

    @Override public boolean animating(long now) { return selOverflows || hiOverflow; }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        if (total == 0) {
            g.textCenter("EMPTY", g.h / 2 - 4, t.lcdDim);
            return;
        }
        int rows = Math.max(1, g.h / ListScreen.ROW);
        if (sel < top) top = sel;
        if (sel >= top + rows) top = sel - rows + 1;
        top = Math.max(0, Math.min(top, Math.max(0, total - rows)));
        ensure(top);
        ensure(top + rows);
        boolean bar = total > rows;
        int rw = g.w - (bar ? 6 : 0);
        selOverflows = false;
        for (int i = 0; i < rows; i++) {
            int idx = top + i;
            if (idx >= total) break;
            int y = i * ListScreen.ROW;
            boolean s = idx == sel;
            int ink = s ? t.lcdHiInk : t.lcdInk;
            if (s) g.fill(0, y, rw, ListScreen.ROW, t.lcdHiBg);
            int x2 = rw - 3;
            if (arrow) { g.icon(Glyph.ARROW, x2 - 4, y + 2, ink); x2 -= 8; }
            int maxW = x2 - 3;
            String l = labels[idx];
            if (l == null) {
                g.text("...", 3, y + 2, s ? ink : t.lcdDim);
                continue;
            }
            int lw = g.textW(l), sc = 0;
            if (s && lw > maxW) { selOverflows = true; sc = Gfx.marquee(lw, maxW, now - selAt); }
            g.textClip(l, 3, y + 2, maxW, ink, sc);
        }
        if (bar) {
            int bh = rows * ListScreen.ROW;
            g.rect(g.w - 5, 0, 5, bh, t.lcdInk);
            int th = Math.max(4, (int) ((bh - 2) * (long) rows / total));
            int ty = 1 + (int) ((bh - 2 - th) * (long) top / Math.max(1, total - rows));
            g.fill(g.w - 4, ty, 3, th, t.lcdInk);
        }
    }
}
