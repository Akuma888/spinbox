package com.spinbox.player.ui;

import com.spinbox.player.play.Eq;
import com.spinbox.player.play.Output;

/**
 * Equalizer: Select picks a row, the wheel sets it, Select (or Menu) lets go. The first row chooses whose
 * settings these are (car, headphones or speaker); it opens on the one playing now. With a Bluetooth
 * device connected, a last row says which of the three it is.
 */
public final class EqScreen extends Screen {
    private static final int FOR = 0, PRESET = 1, BASS = 2, TREBLE = 3, RESET = 4, DEVICE = 5;
    private static final float[] SHOW_HZ = {60, 120, 230, 460, 910, 1800, 3600, 7000, 14000};
    private int sel, at, playing; // at = whose settings are shown, playing = where the music is
    private boolean adjusting;

    public EqScreen(Controller ctl) {
        super(ctl, "EQUALIZER");
        hiTitle = "Equalizer";
        at = playing = ctl.player.output.place();
    }

    private int rows() { return ctl.player.output.bluetooth() == null ? 5 : 6; }

    /** The selected row, after following the music if it just moved (headphones on or off, the car). */
    private int row() {
        int now = ctl.player.output.place();
        if (now != playing) {
            playing = at = now;
            adjusting = false; // so a spin meant for one doesn't change the other
        }
        if (sel >= rows()) { sel = rows() - 1; adjusting = false; }
        return sel;
    }

    @Override
    public boolean onTick(int dir, int mult) {
        int row = row();
        if (!adjusting) {
            int n = Math.max(0, Math.min(rows() - 1, row + dir));
            if (n == row) return false;
            sel = n;
            return true;
        }
        Output o = ctl.player.output;
        if (row == FOR) {
            int n = Math.max(0, Math.min(2, at + dir));
            if (n == at) return false;
            at = n;
            return true;
        }
        if (row == DEVICE) {
            int was = o.place();
            o.setBluetoothPlace(was + dir);
            at = playing = o.place();
            return at != was;
        }
        Eq e = ctl.player.eq;
        int p = e.preset(at), b = e.bass(at), t = e.treble(at);
        ctl.player.setEq(at, row == PRESET ? p + dir : p, row == BASS ? b + dir : b, row == TREBLE ? t + dir : t);
        return p != e.preset(at) || b != e.bass(at) || t != e.treble(at);
    }

    @Override
    public void onSelect() {
        if (row() == RESET) ctl.player.setEq(at, 0, 0, 0);
        else adjusting = !adjusting;
    }

    @Override
    public boolean onMenu() {
        if (!adjusting) return false;
        adjusting = false;
        return true;
    }

    private String name(int row) {
        switch (row) {
            case FOR: return "For";
            case PRESET: return "Preset";
            case BASS: return "Bass";
            case TREBLE: return "Treble";
            case RESET: return "Reset";
            default:
                String n = ctl.player.output.bluetooth();
                return n == null ? "" : n.length() > 13 ? n.substring(0, 12).trim() + "." : n;
        }
    }

    private static String db(int v) { return (v > 0 ? "+" : "") + v + " dB"; }

    private String value(int row) {
        Eq e = ctl.player.eq;
        switch (row) {
            case FOR: return Output.NAMES[at] + (at == ctl.player.output.place() ? " (now)" : "");
            case PRESET: return Eq.PRESETS[e.preset(at)];
            case BASS: return db(e.bass(at));
            case TREBLE: return db(e.treble(at));
            case DEVICE: return Output.NAMES[ctl.player.output.place()];
            default: return "";
        }
    }

    private String hint(int row) {
        return !ctl.player.eq.available() ? "Not available on this device"
                : adjusting ? "Spin, then Select" : row == RESET ? "Select to turn off"
                : row == DEVICE ? "What is this device?" : "Select to change";
    }

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        int cur = row(), n = rows();
        float rh = h.tape ? 18 : Math.min(30, (h.h - 70) / n), fs = h.tape ? 11.5f : 16, m = h.tape ? 5 : 12;
        int accent = h.tape ? 0xFF30A1ED : Hi.BAR;
        for (int i = 0; i < n; i++) {
            float y = 3 + i * rh;
            boolean s = i == cur;
            if (s) h.round(m - 3, y, h.w - 2 * (m - 3), rh - 2, h.tape ? 3 : 7, accent);
            int ink = s ? (h.tape ? 0xFF292929 : Hi.WHITE) : h.ink;
            float ty = y + (rh - 2 - fs) / 2 - 1;
            h.text(name(i), m + 3, ty, fs, ink, h.tape);
            String v = value(i);
            if (s && adjusting) v = "‹ " + v + " ›";
            h.textRight(v, h.w - m - 3, ty, fs, s ? ink : h.dim, s && adjusting);
        }
        // the curve: a bar up or down per frequency
        float top = 3 + n * rh + 4, bottom = h.h - (h.tape ? 16 : 24), mid = (top + bottom) / 2, half = (bottom - top) / 2;
        if (half > 6) {
            float slot = (h.w - 2 * m) / SHOW_HZ.length;
            h.rect(m, mid - 0.5f, h.w - 2 * m, 1, h.faint);
            for (int i = 0; i < SHOW_HZ.length; i++) {
                float len = ctl.player.eq.dbAt(at, SHOW_HZ[i]) / 15 * half;
                h.round(m + i * slot + slot * 0.2f, len >= 0 ? mid - len - 1 : mid - 1, slot * 0.6f, Math.abs(len) + 2, 1.5f, h.tape ? accent : Hi.WHITE);
            }
        }
        h.textCenter(hint(cur), h.h - (h.tape ? 13 : 20), h.tape ? 9 : 13, h.dim, false);
    }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        int cur = row(), n = rows();
        for (int i = 0; i < n; i++) {
            int y = 1 + i * ListScreen.ROW;
            boolean s = i == cur;
            if (s) g.fill(0, y, g.w, ListScreen.ROW, t.lcdHiBg);
            int ink = s ? t.lcdHiInk : t.lcdInk;
            String v = PixelFont.clean(value(i));
            if (s && adjusting) v = "< " + v + " >";
            g.textClip(PixelFont.clean(name(i)), 3, y + 2, g.w - 12 - g.textW(v), ink, 0);
            g.text(v, g.w - 3 - g.textW(v), y + 2, s ? ink : t.lcdDim);
        }
        int top = 1 + n * ListScreen.ROW + 4, bottom = g.h - 12, mid = (top + bottom) / 2, half = (bottom - top) / 2;
        if (half > 4) {
            int slot = (g.w - 6) / SHOW_HZ.length, x0 = (g.w - slot * SHOW_HZ.length) / 2;
            g.fill(3, mid, g.w - 6, 1, t.lcdDim);
            for (int i = 0; i < SHOW_HZ.length; i++) {
                int len = Math.round(ctl.player.eq.dbAt(at, SHOW_HZ[i]) / 15 * half);
                g.fill(x0 + i * slot + 2, Math.min(mid, mid - len), slot - 4, Math.abs(len) + 1, t.lcdInk);
            }
        }
        g.textCenter(PixelFont.clean(hint(cur)), g.h - 9, t.lcdDim);
    }
}
