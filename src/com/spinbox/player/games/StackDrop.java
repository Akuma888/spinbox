package com.spinbox.player.games;

import com.spinbox.player.ui.Controller;

import java.util.ArrayList;
import java.util.Iterator;

/**
 * Stack Drop: a block slides back and forth above the tower. Spin the wheel to nudge it, press
 * Select to drop it. Overhang is sliced off; line it up perfectly for bonuses and a little regrowth.
 * Horizontal units: the field is 100 wide. Vertical: field units above the ground, with a camera
 * that follows the tower. The sky turns from sunset to night as it grows.
 */
public final class StackDrop extends GameScreen {
    private static final float BH = 13, HUD = 34, GROUND = 24;
    private static final float START_W = 52;

    private static final class Block { float x, w; long flashUntil; Block(float x, float w) { this.x = x; this.w = w; } }
    private static final class Bit { float x, w, y, vy, vx, rot, vr; int idx; }

    private final ArrayList<Block> tower = new ArrayList<>();
    private final ArrayList<Bit> debris = new ArrayList<>();
    private float moverX, moverW, moverDir, moverSpeed;
    private boolean falling;
    private float fallY, fallVy; // world y (bottom of block, units above ground)
    private float cam;
    private int streak;
    private float overT = -1, landT;

    public StackDrop(Controller ctl) {
        super(ctl, "STACK DROP", "stackdrop");
    }

    @Override protected int accent() { return 0xFFFFB04D; }
    @Override protected int accent2() { return 0xFFFF5A8A; }

    @Override
    protected String[] howTo() {
        return new String[]{"Spin to nudge the block", "Select drops it", "Line it up perfectly for bonuses"};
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
        return cam + fh - GROUND - HUD - BH; // just under the HUD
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
        if (falling || overT >= 0) return;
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
            b.vy += 900 * dt;
            b.y -= b.vy * dt;
            b.x += b.vx * dt;
            b.rot += b.vr * dt;
            if (b.y < cam - 120) it.remove();
        }
        landT = Math.max(0, landT - dt);
        if (state != State.PLAYING) return;
        if (overT >= 0) {
            overT -= dt;
            if (overT < 0) gameOver();
            return;
        }

        float target = Math.max(0, tower.size() * BH - (fh - GROUND - HUD - BH - 70));
        cam += (target - cam) * Math.min(1, dt * 6);

        if (!falling) {
            moverX += moverDir * moverSpeed * dt;
            if (moverX < -moverW * 0.5f) { moverX = -moverW * 0.5f; moverDir = 1; }
            if (moverX > 100 - moverW * 0.5f) { moverX = 100 - moverW * 0.5f; moverDir = -1; }
            return;
        }

        fallVy += 1150 * dt;
        fallY -= fallVy * dt;
        float landY = tower.size() * BH;
        if (fallY > landY) return;

        Block top = tower.get(tower.size() - 1);
        float l = Math.max(moverX, top.x), r = Math.min(moverX + moverW, top.x + top.w);
        if (r - l <= 0.5f) { // missed completely
            debris.add(bit(moverX, moverW, landY, 60, tower.size()));
            falling = false;
            moverW = 0;
            overT = 0.9f;
            shake(5);
            flash(0xFFFF2D55);
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        Block nb;
        float sy = sy(landY) - BH / 2;
        if (Math.abs(moverX - top.x) <= 1.2f) {
            streak++;
            float w = Math.min(START_W, top.w + (streak >= 3 ? 2.5f : 0));
            nb = new Block(top.x - (w - top.w) / 2, w);
            nb.flashUntil = now + 300;
            int pts = 25 + 5 * Math.min(streak, 10);
            score += pts;
            thump();
            sfx(1.6f + 0.05f * Math.min(streak, 8));
            float cxp = sx(nb.x + nb.w / 2);
            pop(streak >= 2 ? "PERFECT x" + streak : "PERFECT!", cxp, sy - 16, 0xFFFFE066, 15);
            pop("+" + pts, cxp, sy - 2, WHITE, 10);
            for (int i = 0; i < 18; i++)
                parts.add(sx(nb.x) + (sx(nb.x + nb.w) - sx(nb.x)) * i / 17f, sy, (i - 8.5f) * 6, -30 - (float) Math.random() * 40,
                        0xFFFFF3B0, 0.6f, 1.8f, 120, Particles.DOT);
        } else {
            streak = 0;
            nb = new Block(l, r - l);
            if (moverX < top.x) debris.add(bit(moverX, top.x - moverX, landY, 30, tower.size()));
            else debris.add(bit(r, moverX + moverW - r, landY, 30, tower.size()));
            score += 10;
            pop("+10", sx(nb.x + nb.w / 2), sy - 4, SOFT, 10);
            tap();
            sfx(1.1f);
        }
        landT = 0.15f;
        tower.add(nb);
        moverW = nb.w;
        moverSpeed = Math.min(140, moverSpeed * 1.045f);
        spawn();
    }

    private Bit bit(float x, float w, float y, float vy, int idx) {
        Bit b = new Bit();
        b.x = x; b.w = w; b.y = y; b.vy = vy; b.idx = idx;
        float mid = x + w / 2;
        b.vx = (mid < 50 ? -1 : 1) * (8 + (float) Math.random() * 10);
        b.vr = (mid < 50 ? -1 : 1) * (2 + (float) Math.random() * 3);
        return b;
    }

    // ---- drawing ----

    private float sx(float x) { return x * fw / 100f; }
    private float sy(float worldY) { return fh - GROUND - (worldY - cam); } // field y of a world height

    private Fx g0;

    private int blockColor(int idx) {
        return g0 == null ? 0xFFFFB04D : g0.hsv(28 + idx * 11, 0.62f, 1f);
    }

    /** A glossy slab: gradient body, light top edge, dark underside. */
    private void slab(Fx g, float x, float w, float bottomY, int idx, float flash) {
        float x0 = sx(x), x1 = sx(x + w), y1 = sy(bottomY), y0 = y1 - BH;
        if (x1 <= x0 || y1 < -BH || y0 > fh) return;
        int col = blockColor(idx);
        if (flash > 0) col = Fx.mix(col, 0xFFFFFFFF, flash);
        g.round(x0, y0 + 1.5f, x1 - x0, BH, 3, 0x55000000);
        g.roundGrad(x0, y0, x1 - x0, BH - 0.6f, 3, Fx.mix(col, 0xFFFFFFFF, 0.25f), Fx.mix(col, 0xFF000000, 0.3f));
        g.round(x0 + 1.5f, y0 + 1.2f, x1 - x0 - 3, 1.6f, 0.8f, 0x88FFFFFF);
    }

    private static final float[] CITY = new float[60];
    static {
        java.util.Random r = new java.util.Random(11);
        for (int i = 0; i < CITY.length; i += 2) { CITY[i] = 10 + r.nextFloat() * 18; CITY[i + 1] = 18 + r.nextFloat() * 50; }
    }

    @Override
    protected void background(Fx g, long now) {
        g0 = g;
        float t = Math.min(1, tower.size() / 40f);
        g.vgrad(0, 0, fw, fh, Fx.mix(0xFF3A2A7C, 0xFF04061A, t), Fx.mix(0xFFFF8A5C, 0xFF22184A, t));
        if (t > 0.05f || state == State.TITLE) stars(g, now, 2, state == State.TITLE ? 0.4f : t);
        // a sun that sinks as you climb
        float sunY = fh * 0.62f + cam * 0.35f;
        g.glow(fw * 0.72f, sunY, 70, Fx.alpha(0xFFFFC46B, 0.55f * (1 - t)));
        g.circle(fw * 0.72f, sunY, 20, Fx.alpha(0xFFFFE3A3, 0.9f * (1 - t)));
        // skyline (parallax: it slides down slower than the tower)
        float base = sy(0) - cam * 0.45f;
        float x = -4;
        for (int i = 0; i < CITY.length && x < fw; i += 2) {
            float w = CITY[i], h = CITY[i + 1];
            g.rect(x, base - h, w - 1.5f, h + 200, 0xFF140F2E);
            for (float wy = base - h + 5; wy < base - 3; wy += 7)
                for (float wx = x + 3; wx < x + w - 4; wx += 5)
                    if (((int) (wx * 7 + wy * 3 + i)) % 5 == 0) g.rect(wx, wy, 1.6f, 2.4f, 0x99FFD27A);
            x += w;
        }
        // ground
        float gy = sy(0);
        if (gy < fh) {
            g.vgrad(0, gy, fw, fh - gy + 2, 0xFF2B2346, 0xFF120E24);
            g.rect(0, gy, fw, 1.5f, 0xFFFFB04D);
        }
    }

    @Override
    protected void render(Fx g, long now) {
        g0 = g;
        for (int i = 0; i < tower.size(); i++) {
            Block b = tower.get(i);
            float flash = now < b.flashUntil ? (b.flashUntil - now) / 300f : 0;
            slab(g, b.x, b.w, i * BH, i, flash);
        }
        for (Bit b : debris) {
            float cx = sx(b.x + b.w / 2), cy = sy(b.y) - BH / 2;
            g.save();
            g.rotate(b.rot, cx, cy);
            slab(g, b.x, b.w, b.y, b.idx, 0);
            g.restore();
        }
        if (moverW > 0 && state == State.PLAYING && overT < 0) {
            float wy = falling ? fallY : moverWorldY();
            if (!falling) { // guide line down to the tower
                float gx = sx(moverX + moverW / 2), from = sy(wy) + 2, to = sy(tower.size() * BH) - 2;
                for (float y = from; y < to; y += 6) g.line(gx, y, gx, Math.min(to, y + 3), 1, 0x66FFFFFF);
            }
            float x0 = sx(moverX), x1 = sx(moverX + moverW), y1 = sy(wy);
            g.glow((x0 + x1) / 2, y1 - BH / 2, (x1 - x0) * 0.6f, Fx.alpha(blockColor(tower.size()), 0.35f));
            slab(g, moverX, moverW, wy, tower.size(), 0);
        }

        // HUD
        g.textShadow(String.valueOf(score), 8, 13, 18, WHITE, Fx.BLACK, -1);
        String h = (tower.size() - 1) + "";
        g.textShadow(h, fw - 8, 13, 18, 0xFFFFE066, Fx.BLACK, 1);
        g.text("FLOORS", fw - 8, 27, 7.5f, SOFT, Fx.BOLD, 1);
        if (streak >= 2 && state == State.PLAYING)
            g.text("STREAK x" + streak, 8, 27, 8, 0xFFFFE066, Fx.BOLD, -1);
    }
}
