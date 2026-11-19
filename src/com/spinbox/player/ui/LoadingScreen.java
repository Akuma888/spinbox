package com.spinbox.player.ui;

import com.spinbox.player.plex.PlexHttp;

import java.util.concurrent.Callable;

/** Runs a network task off the main thread with animated dots, then hands its result on. */
public final class LoadingScreen extends Screen {
    public interface Then<T> {
        /** Return the screen to replace this one with, or null to just go back. */
        Screen apply(T result);
    }

    private final String msg;
    private final Runnable start;
    private boolean started;
    private String error;

    public <T> LoadingScreen(Controller ctl, String title, String msg, Callable<T> work, Then<T> then) {
        super(ctl, PixelFont.clean(title));
        this.msg = PixelFont.clean(msg);
        hiTitle = title;
        start = () -> ctl.async(work, r -> {
            if (ctl.top() != this) return;
            Screen next = then.apply(r);
            if (ctl.top() != this) return; // then() already navigated
            if (next == null) ctl.pop();
            else ctl.replace(next);
        }, e -> error = PlexHttp.describe(e));
    }

    @Override
    public void onShown() {
        if (!started) { started = true; start.run(); }
    }

    @Override public boolean animating(long now) { return error == null; }

    @Override public boolean hasHi() { return true; }

    @Override
    public void drawHi(Hi h, long now) {
        if (error != null) {
            h.textCenter(Hi.nice(error), h.h / 2 - 22, 18, Hi.WHITE, true);
            h.textCenter("Press Menu to go back", h.h / 2 + 4, 14, Hi.DIM, false);
            return;
        }
        h.textCenter(Hi.nice(msg), h.h / 2 - 24, 18, Hi.WHITE, true);
        h.dots(h.h / 2 + 12, now);
    }

    @Override
    public void draw(Gfx g, long now) {
        if (error != null) {
            g.textCenter(error, g.h / 2 - 10, g.t.lcdInk);
            g.textCenter("MENU TO GO BACK", g.h / 2 + 4, g.t.lcdDim);
            return;
        }
        g.textCenter(msg, g.h / 2 - 10, g.t.lcdInk);
        int dots = (int) ((now / 300) % 4);
        g.textCenter("....".substring(0, dots) + "    ".substring(dots), g.h / 2 + 4, g.t.lcdInk);
    }
}
