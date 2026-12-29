package com.spinbox.player.ui;

import com.spinbox.player.play.Eq;

/** Equalizer: Select picks Preset, Bass or Treble, the wheel sets it, Select (or Menu) lets go. */
public final class EqScreen extends Screen {
    private static final String[] ROWS = {"Preset", "Bass", "Treble", "Reset"};
    private static final float[] SHOW_HZ = {60, 120, 230, 460, 910, 1800, 3600, 7000, 14000};
    private int sel;
    private boolean adjusting;

    public EqScreen(Controller ctl) {
        super(ctl, "EQUALIZER");
        hiTitle = "Equalizer";
    }

    @Override
    public boolean onTick(int dir, int mult) {
        if (!adjusting) {
            int n = Math.max(0, Math.min(ROWS.length - 1, sel + dir));
            if (n == sel) return false;
            sel = n;
            return true;
        }
        Eq e = ctl.player.eq;
        int p = e.preset, b = e.bass, t = e.treble;
        ctl.player.setEq(sel == 0 ? p + dir : p, sel == 1 ? b + dir : b, sel == 2 ? t + dir : t);
        return p != e.preset || b != e.bass || t != e.treble;
    }

    @Override
    public void onSelect() {
        if (sel == 3) ctl.player.setEq(0, 0, 0);
        else adjusting = !adjusting;
    }

    @Override
    public boolean onMenu() {
        if (!adjusting) return false;
        adjusting = false;
        return true;
    }

    private String value(int row) {
        Eq e = ctl.player.eq;
        if (row == 0) return Eq.PRESETS[e.preset];
        if (row == 3) return "";
        int v = row == 1 ? e.bass : e.treble;
        return (v > 0 ? "+" : "") + v + " dB";
    }

    private String hint() {
        return !ctl.player.eq.available() ? "Not available on this device"
                : adjusting ? "Spin to change, Select when done" : sel == 3 ? "Select to turn it all off" : "Select to change";
    }

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        float row = h.tape ? 20 : 30, fs = h.tape ? 12.5f : 17, m = h.tape ? 5 : 12;
        int accent = h.tape ? 0xFF30A1ED : Hi.BAR;
        for (int i = 0; i < ROWS.length; i++) {
            float y = 4 + i * row;
            boolean s = i == sel;
            if (s) h.round(m - 3, y, h.w - 2 * (m - 3), row - 3, h.tape ? 3 : 7, accent);
            int ink = s ? (h.tape ? 0xFF292929 : Hi.WHITE) : h.ink;
            float ty = y + (row - 3 - fs) / 2 - 1;
            h.text(ROWS[i], m + 3, ty, fs, ink, h.tape);
            String v = value(i);
            if (s && adjusting) v = "‹ " + v + " ›";
            h.textRight(v, h.w - m - 3, ty, fs, s ? ink : h.dim, s && adjusting);
        }
        // the curve: a bar up or down per frequency
        float top = 4 + ROWS.length * row + 6, bottom = h.h - (h.tape ? 18 : 28), mid = (top + bottom) / 2, half = (bottom - top) / 2;
        if (half > 8) {
            float slot = (h.w - 2 * m) / SHOW_HZ.length;
            h.rect(m, mid - 0.5f, h.w - 2 * m, 1, h.faint);
            for (int i = 0; i < SHOW_HZ.length; i++) {
                float len = ctl.player.eq.dbAt(SHOW_HZ[i]) / 15 * half;
                h.round(m + i * slot + slot * 0.2f, len >= 0 ? mid - len - 1 : mid - 1, slot * 0.6f, Math.abs(len) + 2, 1.5f, h.tape ? accent : Hi.WHITE);
            }
        }
        h.textCenter(hint(), h.h - (h.tape ? 14 : 22), h.tape ? 9 : 13, h.dim, false);
    }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        for (int i = 0; i < ROWS.length; i++) {
            int y = 1 + i * ListScreen.ROW;
            boolean s = i == sel;
            if (s) g.fill(0, y, g.w, ListScreen.ROW, t.lcdHiBg);
            int ink = s ? t.lcdHiInk : t.lcdInk;
            g.text(PixelFont.clean(ROWS[i]), 3, y + 2, ink);
            String v = PixelFont.clean(value(i));
            if (s && adjusting) v = "< " + v + " >";
            g.text(v, g.w - 3 - g.textW(v), y + 2, s ? ink : t.lcdDim);
        }
        int top = 1 + ROWS.length * ListScreen.ROW + 4, bottom = g.h - 12, mid = (top + bottom) / 2, half = (bottom - top) / 2;
        if (half > 4) {
            int slot = (g.w - 6) / SHOW_HZ.length, x0 = (g.w - slot * SHOW_HZ.length) / 2;
            g.fill(3, mid, g.w - 6, 1, t.lcdDim);
            for (int i = 0; i < SHOW_HZ.length; i++) {
                int len = Math.round(ctl.player.eq.dbAt(SHOW_HZ[i]) / 15 * half);
                g.fill(x0 + i * slot + 2, Math.min(mid, mid - len), slot - 4, Math.abs(len) + 1, t.lcdInk);
            }
        }
        String hint = PixelFont.clean(hint());
        if (g.textW(hint) > g.w) hint = adjusting ? "SPIN, THEN SELECT" : "SELECT TO CHANGE";
        g.textCenter(hint, g.h - 9, t.lcdDim);
    }
}
