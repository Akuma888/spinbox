package com.spinbox.player.games;

import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.Gfx;

import java.util.ArrayList;
import java.util.Iterator;

/**
 * Stack Drop: a block slides back and forth above the tower. Spin the wheel to nudge it, press
 * Select to drop it. Overhang is sliced off; line it up perfectly for bonuses and a little regrowth.
 * Horizontal units: the field is 100 wide. Vertical: pixels, with a camera that follows the tower.
 */
public final class StackDrop extends GameScreen {
    private static final int BH = 6;
    private static final float START_W = 52;

    private static final class Block { float x, w; long flashUntil; Block(float x, float w) { this.x = x; this.w = w; } }
    private static final class Bit { float x, w, y, vy; }

    private final ArrayList<Block> tower = new ArrayList<>();
    private final ArrayList<Bit> debris = new ArrayList<>();
    private float moverX, moverW, moverDir, moverSpeed;
    private boolean falling;
    private float fallY, fallVy; // world y (bottom of block, px above ground)
    private float cam;
    private int streak;
    private float overT = -1;

    public StackDrop(Controller ctl) {
        super(ctl, "STACK DROP", "stackdrop");
    }

    @Override
    protected String[] howTo() {
        return new String[]{"SPIN TO NUDGE THE BLOCK", "SELECT DROPS IT", "LINE UP FOR BONUSES"};
    }

    @Override
    protected void reset() {
        tower.clear();
        debris.clear();
        tower.add(new Block((100 - START_W) / 2, START_W));
        moverW = START_W;
        moverSpeed = 32;
        streak = 0;
        cam = 0;
        overT = -1;
        spawn();
    }

    private void spawn() {
        falling = false;
        moverDir = tower.size() % 2 == 0 ? 1 : -1;
        moverX = moverDir > 0 ? 0 : 100 - moverW;
    }

    private float moverWorldY() {
        return cam + bh - 2 - 14 - BH; // just under the HUD
    }

    // ---- input ----

    @Override
    protected void gameRotate(float deg) {
        if (falling) return;
        moverX = Math.max(-moverW * 0.5f, Math.min(100 - moverW * 0.5f, moverX + deg * 0.22f));
    }

    @Override
    protected boolean gameTick(int dir) {
        return !falling;
    }

    @Override
    protected void gameSelect() {
        if (falling) return;
        falling = true;
        fallY = moverWorldY();
        fallVy = 0;
        sfx(0.8f);
    }

    // ---- simulation ----

    @Override
    protected void update(float dt) {
        // debris always falls, even after game over
        for (Iterator<Bit> it = debris.iterator(); it.hasNext(); ) {
            Bit b = it.next();
            b.vy += 420 * dt;
            b.y -= b.vy * dt;
            if (b.y < cam - 60) it.remove();
        }
        if (state != State.PLAYING) return;
        if (overT >= 0) {
            overT -= dt;
            if (overT < 0) gameOver();
            return;
        }

        float target = Math.max(0, tower.size() * BH - (bh - 2 - 14 - BH - 30));
        cam += (target - cam) * Math.min(1, dt * 6);

        if (!falling) {
            moverX += moverDir * moverSpeed * dt;
            if (moverX < -moverW * 0.5f) { moverX = -moverW * 0.5f; moverDir = 1; }
            if (moverX > 100 - moverW * 0.5f) { moverX = 100 - moverW * 0.5f; moverDir = -1; }
            return;
        }

        fallVy += 520 * dt;
        fallY -= fallVy * dt;
        float landY = tower.size() * BH;
        if (fallY > landY) return;

        Block top = tower.get(tower.size() - 1);
        float l = Math.max(moverX, top.x), r = Math.min(moverX + moverW, top.x + top.w);
        if (r - l <= 0.5f) { // missed completely
            Bit b = new Bit();
            b.x = moverX; b.w = moverW; b.y = landY; b.vy = 40;
            debris.add(b);
            falling = false;
            moverW = 0;
            overT = 0.7f;
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        Block nb;
        if (Math.abs(moverX - top.x) <= 1.2f) {
            streak++;
            float w = Math.min(START_W, top.w + (streak >= 3 ? 2.5f : 0));
            nb = new Block(top.x - (w - top.w) / 2, w);
            nb.flashUntil = now + 250;
            score += 25 + 5 * Math.min(streak, 10);
            thump();
            sfx(1.6f + 0.05f * Math.min(streak, 8));
        } else {
            streak = 0;
            nb = new Block(l, r - l);
            Bit b = new Bit();
            if (moverX < top.x) { b.x = moverX; b.w = top.x - moverX; }
            else { b.x = r; b.w = moverX + moverW - r; }
            b.y = landY; b.vy = 20;
            debris.add(b);
            score += 10;
            tap();
            sfx(1.1f);
        }
        tower.add(nb);
        moverW = nb.w;
        moverSpeed = Math.min(140, moverSpeed * 1.045f);
        spawn();
    }

    // ---- drawing ----

    private int sx(float x) { return Math.round(x * bw / 100f); }
    private int sy(float worldY) { return Math.round(bh - 2 - (worldY - cam)); } // screen y of a world height

    private void drawBlock(float x, float w, float worldBottom, int idx, boolean flash) {
        int x0 = sx(x), x1 = sx(x + w), y1 = sy(worldBottom), y0 = y1 - BH;
        if (x1 <= x0 || y1 < 0 || y0 >= bh) return;
        int fillC = flash ? t.lcdHiBg : t.lcdDim;
        box(x0, y0, x1 - x0, BH, fillC);
        if (!flash && idx % 2 == 1)
            for (int y = y0 + 1; y < y1 - 1; y++)
                for (int xx = x0 + 1; xx < x1 - 1; xx++)
                    if (((xx + y) & 1) == 0) px(xx, y, t.lcdShade);
        box(x0, y0, x1 - x0, 1, t.lcdInk);
        box(x0, y0, 1, BH, t.lcdInk);
        box(x1 - 1, y0, 1, BH, t.lcdInk);
        box(x0, y1 - 1, x1 - x0, 1, t.lcdInk);
    }

    @Override
    protected void render(Gfx g, long now) {
        clear(t.lcdBg);
        for (int i = 0; i < tower.size(); i++) {
            Block b = tower.get(i);
            drawBlock(b.x, b.w, i * BH, i, now < b.flashUntil);
        }
        for (Bit b : debris) drawBlock(b.x, b.w, b.y, 1, false);
        // ground, drawn last so falling pieces disappear into it
        int gy = sy(0);
        if (gy < bh) {
            box(0, gy, bw, bh - gy, t.lcdDim);
            for (int x = 0; x < bw; x += 3) px(x, gy, t.lcdInk);
        }
        if (moverW > 0 && state == State.PLAYING && overT < 0) {
            float wy = falling ? fallY : moverWorldY();
            drawBlock(moverX, moverW, wy, tower.size(), false);
            if (!falling) { // guide line down to the tower
                int gx = sx(moverX + moverW / 2), from = sy(wy) + 1, to = sy(tower.size() * BH) - 1;
                for (int y = from; y < to; y += 3) px(gx, y, t.lcdShade);
            }
        }
        blit(g);
        g.text(String.valueOf(score), 2, 1, t.lcdInk);
        String h = (tower.size() - 1) + "F";
        g.text(h, g.w - 2 - g.textW(h), 1, t.lcdInk);
        if (streak >= 2 && state == State.PLAYING) g.textCenter("PERFECT X" + streak, 1, t.lcdDim);
    }
}
