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
    /** Letter for the fast-scroll overlay, or 0. */
    public char letter() { return 0; }
    /** Use the whole LCD, no title bar. */
    public boolean fullScreen() { return false; }
}
