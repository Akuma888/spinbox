package com.spinbox.player.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;

import com.spinbox.player.plex.Plex;
import com.spinbox.player.plex.PlexHttp;

/**
 * Plex sign-in with a PIN. You approve Spinbox in your own browser (or enter a 4-character code at
 * plex.tv/link); the app only polls plex.tv for the result and never asks for your password.
 */
public final class SignInScreen extends Screen {
    private enum St { STARTING, WAITING, LINKCODE, CONNECTING, DONE, ERROR }

    private St st;
    private Plex.Pin pin;
    private int gen, sel;
    private String error;
    private Controller.Setup result;

    public SignInScreen(Controller ctl) {
        super(ctl, "PLEX SIGN-IN");
    }

    @Override
    public void onShown() {
        if (st == null) start(true);
    }

    private void start(boolean browser) {
        st = St.STARTING;
        sel = 0;
        final int g = ++gen;
        ctl.async(() -> ctl.plex.createPin(browser), p -> {
            if (g != gen) return;
            pin = p;
            st = browser ? St.WAITING : St.LINKCODE;
            if (browser) openBrowser();
            poll(g);
        }, e -> fail(g, PlexHttp.describe(e)));
    }

    private void openBrowser() {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(ctl.plex.authUrl(pin)));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctl.act.startActivity(i);
        } catch (ActivityNotFoundException e) {
            ctl.toast("NO BROWSER FOUND");
        }
    }

    private void poll(int g) {
        ctl.main.postDelayed(() -> {
            if (g != gen || !ctl.inStack(this)) return;
            if (SystemClock.uptimeMillis() > pin.expiresAt) { fail(g, "CODE EXPIRED"); return; }
            ctl.async(() -> ctl.plex.checkPin(pin), token -> {
                if (g != gen) return;
                if (token == null) poll(g);
                else connect(g, token);
            }, e -> { if (g == gen) poll(g); });
        }, 2000);
    }

    private void connect(int g, String token) {
        st = St.CONNECTING;
        ctl.haptics.heavy();
        ctl.async(() -> ctl.discover(token), r -> {
            if (g != gen) return;
            ctl.applySetup(token, r);
            result = r;
            st = St.DONE;
        }, e -> fail(g, PlexHttp.describe(e)));
    }

    private void fail(int g, String msg) {
        if (g != gen) return;
        error = msg;
        st = St.ERROR;
    }

    @Override
    public void onHidden() {
        // Opening the browser pauses us; polling keeps going while this screen is on the stack.
    }

    @Override
    public boolean onTick(int dir, int mult) {
        if (st != St.WAITING && st != St.LINKCODE) return false;
        int n = Math.max(0, Math.min(1, sel + dir));
        if (n == sel) return false;
        sel = n;
        return true;
    }

    @Override
    public void onSelect() {
        switch (st) {
            case WAITING:
                if (sel == 0) openBrowser();
                else start(false);
                break;
            case LINKCODE:
                if (sel == 0) start(true);
                else start(false);
                break;
            case ERROR:
                start(true);
                break;
            case DONE:
                ctl.pop();
                break;
            default:
        }
    }

    @Override
    public boolean onMenu() {
        gen++; // stop polling
        return false;
    }

    @Override public boolean animating(long now) { return st == St.STARTING || st == St.WAITING || st == St.LINKCODE || st == St.CONNECTING; }

    @Override
    public void draw(Gfx g, long now) {
        Theme t = g.t;
        int dots = (int) ((now / 300) % 4);
        String anim = "....".substring(0, dots) + "    ".substring(dots);
        int y = 6;
        switch (st) {
            case STARTING:
                g.textCenter("CONTACTING PLEX", g.h / 2 - 10, t.lcdInk);
                g.textCenter(anim, g.h / 2 + 4, t.lcdInk);
                break;
            case WAITING:
                g.textCenter("APPROVE SPINBOX", y, t.lcdInk);
                g.textCenter("IN YOUR BROWSER", y + 10, t.lcdInk);
                g.textCenter("WAITING" + anim, y + 26, t.lcdDim);
                g.textCenter("NO PASSWORD IS ENTERED", y + 42, t.lcdDim);
                g.textCenter("IN THIS APP", y + 52, t.lcdDim);
                options(g, y + 68, "OPEN BROWSER AGAIN", "USE A CODE INSTEAD");
                break;
            case LINKCODE: {
                g.textCenter("ON ANY DEVICE GO TO", y, t.lcdInk);
                g.textCenter("PLEX.TV/LINK", y + 10, t.lcdInk);
                g.textCenter("AND ENTER:", y + 20, t.lcdInk);
                String code = PixelFont.clean(pin.code);
                int sc = g.textW(code) * 3 <= g.w - 8 ? 3 : 2;
                g.textBig(code, (g.w - g.textW(code) * sc) / 2, y + 32, t.lcdInk, sc);
                g.textCenter("WAITING" + anim, y + 32 + 7 * sc + 6, t.lcdDim);
                options(g, y + 32 + 7 * sc + 20, "USE BROWSER INSTEAD", "NEW CODE");
                break;
            }
            case CONNECTING:
                g.textCenter("SIGNED IN!", g.h / 2 - 16, t.lcdInk);
                g.textCenter("FINDING YOUR SERVER", g.h / 2 - 2, t.lcdInk);
                g.textCenter(anim, g.h / 2 + 10, t.lcdInk);
                break;
            case DONE: {
                Controller.Setup r = result;
                g.textCenter("SIGNED IN AS", y, t.lcdDim);
                g.textCenter(PixelFont.clean(r.user), y + 10, t.lcdInk);
                if (r.server != null) {
                    g.textCenter("SERVER", y + 26, t.lcdDim);
                    g.textCenter(PixelFont.clean(r.server.name), y + 36, t.lcdInk);
                    g.textCenter("(" + r.conn.kind() + ")", y + 46, t.lcdInk);
                }
                if (ctl.plexState.libraryTitle != null) {
                    g.textCenter("MUSIC LIBRARY", y + 62, t.lcdDim);
                    g.textCenter(PixelFont.clean(ctl.plexState.libraryTitle), y + 72, t.lcdInk);
                }
                if (r.problem != null) g.textCenter(PixelFont.clean(r.problem), y + 62, t.lcdInk);
                g.textCenter("SELECT TO CONTINUE", g.h - 10, t.lcdDim);
                break;
            }
            case ERROR:
                g.textCenter(PixelFont.clean(error), g.h / 2 - 10, t.lcdInk);
                g.textCenter("SELECT TO TRY AGAIN", g.h / 2 + 4, t.lcdDim);
                break;
        }
    }

    private void options(Gfx g, int y, String a, String b) {
        String[] o = {a, b};
        for (int i = 0; i < 2; i++) {
            int ry = y + i * ListScreen.ROW;
            boolean s = i == sel;
            if (s) g.fill(0, ry, g.w, ListScreen.ROW, g.t.lcdHiBg);
            g.textCenter(o[i], ry + 2, s ? g.t.lcdHiInk : g.t.lcdInk);
        }
    }
}
