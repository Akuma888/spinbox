package com.spinbox.player.ui;

/** One page on the LCD. The Controller keeps a stack of these. */
public abstract class Screen {
    protected final Controller ctl;
    public String title;

    protected Screen(Controller ctl, String title) {
        this.ctl = ctl;
        this.title = title;
    }

    /** Draw into the content area (g.w x g.h); below the title bar unless fullScreen(). */
    public abstract void draw(Gfx g, long now);

    /** One wheel step (+1 clockwise). mult > 1 while spinning fast. Return true if something changed (= haptic tick). */
    public boolean onTick(int dir, int mult) { return false; }

    /** Raw wheel motion in degrees (+ clockwise), for games that want smooth movement. */
    public void onRotate(float degrees) {}

    public void onSelect() {}
    public void onSelectHold() {}
    /** Menu button. Return true to consume it (otherwise the Controller goes back). */
    public boolean onMenu() { return false; }
    public void onShown() {}
    public void onHidden() {}

    /** True while the screen needs frames (marquees, games). */
    public boolean animating(long now) { return false; }
    /** While animating, how often to redraw (ms). 0 = every display refresh (games only: it costs CPU). */
    public int frameMs(long now) { return 33; }
    /** Letter for the fast-scroll overlay, or 0. */
    public char letter() { return 0; }
    /** Fast spin in a long A-Z list: move to the start of the next (dir 1) or previous letter. */
    public boolean jumpLetter(int dir) { return false; }
    /** Use the whole LCD, no title bar. */
    public boolean fullScreen() { return false; }

    /** Original-case title for the REFRESH style (null = derive from title). */
    public String hiTitle;

    /** True if this screen can draw itself in the full-resolution REFRESH style. */
    public boolean hasHi() { return false; }

    /** Draw in the REFRESH style into the area below the status bar (h.w x h.h units). */
    public void drawHi(Hi h, long now) {}

    /** True if this screen paints the whole LCD itself at full resolution (the games), in every theme. */
    public boolean drawsFull() { return false; }

    /** Paint the LCD: the canvas is translated and clipped to it; pw x ph are its size in pixels. */
    public void drawFull(android.graphics.Canvas c, float pw, float ph, long now) {}
}
