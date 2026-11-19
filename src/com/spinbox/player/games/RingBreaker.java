package com.spinbox.player.games;

import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.Gfx;
import com.spinbox.player.ui.Glyph;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/**
 * Ring Breaker: a circular arena with rings of bricks around a core. The paddle is an arc on the
 * outer edge that follows the wheel 1:1. Bounce the ball out through every brick.
 * World units: the arena radius is 100; everything is scaled to the LCD at draw time.
 */
public final class RingBreaker extends GameScreen {
    private static final float ARENA = 100, PADDLE_R = 93, CORE = 7, RING0 = 12, RING_STEP = 11, RING_T = 8;
    private static final int MAX_RINGS = 5;

    private static final class Ball { float x, y, vx, vy; }
    private static final class Drop { float x, y; char kind; }

    private final Random rnd = new Random();
    private final ArrayList<Ball> balls = new ArrayList<>();
    private final ArrayList<Drop> drops = new ArrayList<>();
    private int[][] hp = new int[MAX_RINGS][];
    private final float[] spin = new float[MAX_RINGS], offset = new float[MAX_RINGS];
    private int rings, level, lives, bricksLeft;
    private float paddleAng = (float) (Math.PI / 2), half, speed;
    private float wideT, slowT, bannerT;
    private boolean serving;

    public RingBreaker(Controller ctl) {
        super(ctl, "RING BREAKER", "ringbreaker");
    }

    @Override
    protected String[] howTo() {
        return new String[]{"SPIN TO MOVE THE PADDLE", "SELECT LAUNCHES THE BALL"};
    }

    @Override
    protected void reset() {
        level = 0;
        lives = 3;
        nextLevel();
    }

    private void nextLevel() {
        level++;
        rings = Math.min(MAX_RINGS, 1 + level);
        bricksLeft = 0;
        for (int k = 0; k < MAX_RINGS; k++) {
            int n = 6 + 3 * k;
            hp[k] = new int[n];
            offset[k] = rnd.nextFloat() * 6.283f;
            spin[k] = (k % 2 == 0 ? 1 : -1) * (0.12f + 0.05f * level) * (k < rings ? 1 : 0);
            if (k >= rings) continue;
            for (int s = 0; s < n; s++) {
                int h = (level >= 3 && k == rings - 1) || (level >= 5 && rnd.nextInt(4) == 0) ? 2 : 1;
                hp[k][s] = h;
                bricksLeft++;
            }
        }
        speed = 62 + 7 * level;
        wideT = slowT = 0;
        drops.clear();
        serve();
        bannerT = 1.4f;
    }

    private void serve() {
        balls.clear();
        balls.add(new Ball());
        serving = true;
    }

    // ---- input ----

    @Override
    protected void gameRotate(float deg) {
        paddleAng += (float) Math.toRadians(deg);
    }

    @Override
    protected boolean gameTick(int dir) {
        return true; // a haptic tick per wheel step as the paddle moves
    }

    @Override
    protected void gameSelect() {
        if (!serving) return;
        serving = false;
        Ball b = balls.get(0);
        float a = paddleAng + (float) Math.PI + (rnd.nextFloat() - 0.5f) * 0.6f;
        b.vx = (float) Math.cos(a) * curSpeed();
        b.vy = (float) Math.sin(a) * curSpeed();
        sfx(1.5f);
    }

    private float curSpeed() { return slowT > 0 ? speed * 0.65f : speed; }

    // ---- simulation ----

    @Override
    protected void update(float dt) {
        if (state != State.PLAYING) return;
        if (bannerT > 0) bannerT -= dt;
        wideT = Math.max(0, wideT - dt);
        slowT = Math.max(0, slowT - dt);
        half = wideT > 0 ? 0.52f : 0.32f;
        for (int k = 0; k < rings; k++) offset[k] += spin[k] * dt;

        if (serving) {
            Ball b = balls.get(0);
            b.x = (float) Math.cos(paddleAng) * (PADDLE_R - 4);
            b.y = (float) Math.sin(paddleAng) * (PADDLE_R - 4);
            return;
        }

        for (Iterator<Ball> it = balls.iterator(); it.hasNext(); ) {
            Ball b = it.next();
            // keep speed in step with slow-mo
            float sp = (float) Math.hypot(b.vx, b.vy), want = curSpeed();
            if (sp > 0 && Math.abs(sp - want) > 0.5f) { b.vx *= want / sp; b.vy *= want / sp; }
            int steps = Math.max(1, (int) Math.ceil(want * dt / 0.8f));
            float sdt = dt / steps;
            boolean lost = false;
            for (int i = 0; i < steps && !lost; i++) lost = step(b, sdt);
            if (lost) it.remove();
        }
        if (balls.isEmpty()) {
            lives--;
            thump();
            if (lives <= 0) { gameOver(); return; }
            serve();
        }

        for (Iterator<Drop> it = drops.iterator(); it.hasNext(); ) {
            Drop d = it.next();
            float r = (float) Math.hypot(d.x, d.y);
            float ux = d.x / Math.max(1, r), uy = d.y / Math.max(1, r);
            d.x += ux * 28 * dt;
            d.y += uy * 28 * dt;
            r = (float) Math.hypot(d.x, d.y);
            if (r >= PADDLE_R - 1 && Math.abs(angDiff((float) Math.atan2(d.y, d.x), paddleAng)) <= half + 0.05f) {
                collect(d.kind);
                it.remove();
            } else if (r > ARENA) it.remove();
        }

        if (bricksLeft <= 0) {
            score += 100 * level;
            sfx(2f);
            nextLevel();
        }
    }

    /** Move one sub-step. Returns true if the ball left the arena. */
    private boolean step(Ball b, float dt) {
        float px = b.x, py = b.y;
        float pr = (float) Math.hypot(px, py);
        b.x += b.vx * dt;
        b.y += b.vy * dt;
        float r = (float) Math.hypot(b.x, b.y);
        float ux = b.x / Math.max(0.001f, r), uy = b.y / Math.max(0.001f, r);
        float vr = b.vx * ux + b.vy * uy;

        // paddle
        if (r >= PADDLE_R - 1.5f && pr < PADDLE_R - 1.5f + 0.001f + 2 && vr > 0) {
            float th = (float) Math.atan2(b.y, b.x);
            float d = angDiff(th, paddleAng);
            if (Math.abs(d) <= half + 0.04f) {
                float out = th + (float) Math.PI - (d / half) * 0.85f;
                float sp = curSpeed();
                b.vx = (float) Math.cos(out) * sp;
                b.vy = (float) Math.sin(out) * sp;
                b.x = ux * (PADDLE_R - 2);
                b.y = uy * (PADDLE_R - 2);
                tap();
                sfx(1f);
                return false;
            }
        }
        if (r > ARENA + 2) return true;

        // core
        if (r < CORE + 1 && vr < 0) {
            b.vx -= 2 * vr * ux;
            b.vy -= 2 * vr * uy;
            b.x = px;
            b.y = py;
            sfx(0.7f);
            return false;
        }

        // bricks
        int k = (int) Math.floor((r - RING0 + 1) / RING_STEP);
        if (k >= 0 && k < rings) {
            float rin = RING0 + k * RING_STEP, rout = rin + RING_T;
            if (r >= rin - 1 && r <= rout + 1) {
                int n = hp[k].length;
                float th = norm((float) Math.atan2(b.y, b.x) - offset[k]);
                float f = th / (6.2831855f / n);
                int s = Math.min(n - 1, (int) f);
                float frac = f - s;
                if (hp[k][s] > 0 && frac > 0.04f && frac < 0.96f) {
                    hp[k][s]--;
                    score += 10 + 5 * k;
                    if (hp[k][s] == 0) {
                        bricksLeft--;
                        score += 15;
                        if (rnd.nextInt(100) < 13) {
                            Drop d = new Drop();
                            d.x = b.x;
                            d.y = b.y;
                            d.kind = "WMS".charAt(rnd.nextInt(3));
                            drops.add(d);
                        }
                    }
                    boolean radial = pr < rin - 1 || pr > rout + 1;
                    if (radial) {
                        b.vx -= 2 * vr * ux;
                        b.vy -= 2 * vr * uy;
                    } else {
                        float tx = -uy, ty = ux, vt = b.vx * tx + b.vy * ty;
                        b.vx -= 2 * vt * tx;
                        b.vy -= 2 * vt * ty;
                    }
                    b.x = px;
                    b.y = py;
                    tap();
                    sfx(1.2f + 0.15f * k);
                }
            }
        }
        return false;
    }

    private void collect(char kind) {
        thump();
        sfx(1.8f);
        score += 25;
        if (kind == 'W') wideT = 12;
        else if (kind == 'S') slowT = 10;
        else if (kind == 'M' && !balls.isEmpty() && !serving) {
            Ball src = balls.get(0);
            for (int i = -1; i <= 1; i += 2) {
                Ball nb = new Ball();
                nb.x = src.x;
                nb.y = src.y;
                double a = Math.atan2(src.vy, src.vx) + i * 0.5;
                nb.vx = (float) Math.cos(a) * curSpeed();
                nb.vy = (float) Math.sin(a) * curSpeed();
                balls.add(nb);
            }
        }
    }

    private static float norm(float a) {
        float tw = 6.2831855f;
        a %= tw;
        return a < 0 ? a + tw : a;
    }

    private static float angDiff(float a, float b) {
        float d = norm(a - b);
        return d > Math.PI ? d - 6.2831855f : d;
    }

    // ---- drawing ----

    @Override
    protected void render(Gfx g, long now) {
        clear(t.lcdBg);
        float rpx = Math.min(bw, bh) / 2f - 2;
        float cx = bw / 2f, cy = bh / 2f + 1;
        float k2u = ARENA / rpx; // pixels -> units

        // arena edge (dotted)
        int steps = (int) (rpx * 6.283f);
        for (int i = 0; i < steps; i += 3) {
            double a = i / rpx;
            px(Math.round(cx + (float) Math.cos(a) * (rpx + 1)), Math.round(cy + (float) Math.sin(a) * (rpx + 1)), t.lcdShade);
        }

        // bricks and core, per pixel
        float maxU = RING0 + (rings - 1) * RING_STEP + RING_T + 1;
        int ext = (int) Math.ceil(maxU / k2u) + 1;
        for (int y = (int) cy - ext; y <= cy + ext; y++) {
            if (y < 0 || y >= bh) continue;
            for (int x = (int) cx - ext; x <= cx + ext; x++) {
                if (x < 0 || x >= bw) continue;
                float dx = (x + 0.5f - cx) * k2u, dy = (y + 0.5f - cy) * k2u;
                float r = (float) Math.sqrt(dx * dx + dy * dy);
                if (r < CORE) { buf[y * bw + x] = r < CORE - 3 ? t.lcdDim : t.lcdInk; continue; }
                int k = (int) Math.floor((r - RING0) / RING_STEP);
                if (k < 0 || k >= rings) continue;
                float rin = RING0 + k * RING_STEP;
                if (r < rin || r > rin + RING_T) continue;
                int n = hp[k].length;
                float f = norm((float) Math.atan2(dy, dx) - offset[k]) / (6.2831855f / n);
                int s = Math.min(n - 1, (int) f);
                float frac = f - s;
                if (frac < 0.06f || frac > 0.94f) continue;
                int h = hp[k][s];
                if (h <= 0) continue;
                boolean edge = r < rin + 1.6f * k2u || r > rin + RING_T - 1.6f * k2u;
                buf[y * bw + x] = h >= 2 ? t.lcdInk : edge ? t.lcdInk : t.lcdDim;
            }
        }

        // paddle (3px thick arc)
        float pr = PADDLE_R / k2u;
        float stepA = 0.5f / pr;
        for (float a = paddleAng - half; a <= paddleAng + half; a += stepA) {
            float c = (float) Math.cos(a), sn = (float) Math.sin(a);
            for (int dr = -1; dr <= 1; dr++)
                px(Math.round(cx + c * (pr + dr) - 0.5f), Math.round(cy + sn * (pr + dr) - 0.5f), t.lcdInk);
        }

        // balls
        for (Ball b : balls) {
            int bx = Math.round(cx + b.x / k2u - 1), by = Math.round(cy + b.y / k2u - 1);
            box(bx, by, 2, 2, t.lcdInk);
            px(bx - 1, by, t.lcdDim); px(bx + 2, by + 1, t.lcdDim);
        }
        blit(g);

        // power-ups
        for (Drop d : drops) {
            int dx = Math.round(cx + d.x / k2u), dy = Math.round(cy + d.y / k2u);
            g.fill(dx - 4, dy - 5, 9, 11, t.lcdHiBg);
            g.text(String.valueOf(d.kind), dx - 2, dy - 3, t.lcdHiInk);
        }

        // HUD
        g.text(String.valueOf(score), 2, 1, t.lcdInk);
        for (int i = 0; i < lives; i++) g.icon(Glyph.HEART, g.w - 9 - i * 9, 1, t.lcdInk);
        String lv = "L" + level;
        g.text(lv, 2, g.h - 8, t.lcdDim);
        String fx = (wideT > 0 ? "W" : "") + (slowT > 0 ? "S" : "");
        if (!fx.isEmpty()) g.text(fx, g.w - 2 - g.textW(fx), g.h - 8, t.lcdDim);
        if (bannerT > 0 && state == State.PLAYING) {
            String s = "LEVEL " + level;
            int w = g.textW(s) + 8, x = (g.w - w) / 2, y = (int) (cy - 6);
            g.fill(x, y, w, 12, t.lcdHiBg);
            g.text(s, x + 4, y + 3, t.lcdHiInk);
        } else if (serving && state == State.PLAYING && (now / 400) % 2 == 0) {
            g.textCenter("SELECT", (int) cy + (int) (pr * 0.55f), t.lcdDim);
        }
    }
}
