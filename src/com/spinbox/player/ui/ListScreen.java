package com.spinbox.player.ui;

import android.os.SystemClock;

import java.util.ArrayList;
import java.util.function.Supplier;

/** A scrolling menu: highlighted row, chevrons, right-hand values, scrollbar and a marquee for long names. */
public class ListScreen extends Screen {
    public static final int ROW = 10;

    public static final class Item {
        public final String label;
        /** As given (mixed case), for the REFRESH style. */
        public final String raw;
        public final char letter;
        public boolean arrow;
        public Supplier<String> right;
        public Runnable select, hold;

        public Item(String label) {
            String l = PixelFont.clean(label);
            this.label = l.trim().isEmpty() ? "(UNTITLED)" : l;
            this.raw = label == null || label.trim().isEmpty() ? "(Untitled)" : label;
            String k = this.label.startsWith("THE ") ? this.label.substring(4) : this.label;
            char c = k.isEmpty() ? '#' : k.charAt(0);
            letter = Character.isLetter(c) ? c : '#';
        }

        public Item arrow() { arrow = true; return this; }
        public Item right(Supplier<String> s) { right = s; return this; }
        public Item onSelect(Runnable r) { select = r; return this; }
        public Item onHold(Runnable r) { hold = r; return this; }
    }

    protected final ArrayList<Item> items = new ArrayList<>();
    protected int sel, top;
    private long selAt;
    private boolean selOverflows;

    public ListScreen(Controller ctl, String title) {
        super(ctl, PixelFont.clean(title));
        hiTitle = title;
    }

    // ---- REFRESH style ----

    private int topHi;
    private boolean hiOverflow;

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        topHi = h.list(new Hi.Rows() {
            public int count() { return items.size(); }
            public String label(int i) { return items.get(i).raw; }
            public String right(int i) { return items.get(i).right == null ? null : items.get(i).right.get(); }
            public boolean arrow(int i) { return items.get(i).arrow; }
            public int icon(int i) {
                Item it = items.get(i);
                return it.arrow ? 1 : it.hold != null ? 0 : -1; // folder / audio
            }
        }, sel, topHi, now - selAt);
        hiOverflow = h.overflow;
    }

    public ListScreen add(Item it) {
        items.add(it);
        return this;
    }

    public int size() { return items.size(); }

    @Override
    public boolean onTick(int dir, int mult) {
        if (items.isEmpty()) return false;
        int m = items.size() > 40 ? mult : 1;
        int n = Math.max(0, Math.min(items.size() - 1, sel + dir * m));
        if (n == sel) return false;
        sel = n;
        selAt = SystemClock.uptimeMillis();
        return true;
    }

    @Override
    public void onSelect() {
        if (sel < items.size() && items.get(sel).select != null) items.get(sel).select.run();
    }

    @Override
    public void onSelectHold() {
        if (sel < items.size() && items.get(sel).hold != null) items.get(sel).hold.run();
    }

    @Override
    public char letter() {
        return items.size() > 40 && sel < items.size() ? items.get(sel).letter : 0;
    }

    @Override
    public boolean jumpLetter(int dir) {
        int n = items.size();
        if (n <= 40 || sel >= n) return false;
        char cur = items.get(sel).letter;
        int i = sel;
        if (dir > 0) {
            while (i < n && items.get(i).letter == cur) i++;
            if (i >= n) return false;
        } else {
            while (i > 0 && items.get(i - 1).letter == cur) i--;
            if (i == sel) { // already at the top of this letter: go to the top of the one before
                if (i == 0) return false;
                char p = items.get(--i).letter;
                while (i > 0 && items.get(i - 1).letter == p) i--;
            }
        }
        sel = i;
        selAt = SystemClock.uptimeMillis();
        return true;
    }

    @Override
    public boolean animating(long now) { return selOverflows || hiOverflow; }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        if (items.isEmpty()) {
            g.textCenter("EMPTY", g.h / 2 - 4, t.lcdDim);
            selOverflows = false;
            return;
        }
        int rows = Math.max(1, g.h / ROW);
        if (sel < top) top = sel;
        if (sel >= top + rows) top = sel - rows + 1;
        top = Math.max(0, Math.min(top, Math.max(0, items.size() - rows)));
        boolean bar = items.size() > rows;
        int rw = g.w - (bar ? 6 : 0);
        selOverflows = false;
        for (int i = 0; i < rows; i++) {
            int idx = top + i;
            if (idx >= items.size()) break;
            Item it = items.get(idx);
            int y = i * ROW;
            boolean s = idx == sel;
            int ink = s ? t.lcdHiInk : t.lcdInk;
            if (s) g.fill(0, y, rw, ROW, t.lcdHiBg);
            int x2 = rw - 3;
            if (it.arrow) {
                g.icon(Glyph.ARROW, x2 - 4, y + 2, ink);
                x2 -= 8;
            }
            if (it.right != null) {
                String r = PixelFont.clean(it.right.get());
                int tw = g.textW(r);
                g.text(r, x2 - tw, y + 2, s ? ink : t.lcdDim);
                x2 -= tw + 5;
            }
            int maxW = x2 - 3;
            int lw = g.textW(it.label);
            int sc = 0;
            if (s && lw > maxW) {
                selOverflows = true;
                sc = Gfx.marquee(lw, maxW, now - selAt);
            }
            g.textClip(it.label, 3, y + 2, maxW, ink, sc);
        }
        if (bar) {
            int bh = rows * ROW;
            g.rect(g.w - 5, 0, 5, bh, t.lcdInk);
            int th = Math.max(4, (bh - 2) * rows / items.size());
            int ty = 1 + (bh - 2 - th) * top / Math.max(1, items.size() - rows);
            g.fill(g.w - 4, ty, 3, th, t.lcdInk);
        }
    }

    /** Keep the highlight on the item with this label after a rebuild. */
    protected void reselect(String label) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).label.equals(label)) { sel = i; return; }
        sel = Math.min(sel, Math.max(0, items.size() - 1));
    }

    protected String selectedLabel() {
        return sel < items.size() ? items.get(sel).label : "";
    }
}
