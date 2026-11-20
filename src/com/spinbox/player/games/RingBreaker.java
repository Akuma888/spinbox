package com.spinbox.player.games;

import com.spinbox.player.ui.Controller;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/**
 * Ring Breaker: a circular arena with rings of bricks around a core. The paddle is an arc on the
 * outer edge that follows the wheel 1:1. Bounce the ball out through every brick.
 * World units: the arena radius is 100; the drawing maps it into the field each frame.
 */
public final class RingBreaker extends GameScreen {
    private static final float ARENA = 100, PADDLE_R = 93, CORE = 7, RING0 = 12, RING_STEP = 11, RING_T = 8;
    private static final int MAX_RINGS = 5, TRAIL = 9;
    private static final float[] RING_HUE = {330, 22, 48, 150, 192};

    private static final class Ball {
        float x, y, vx, vy;
        final float[] tx = new float[TRAIL], ty = new float[TRAIL];
        int tn;
        void trail() {
            System.arraycopy(tx, 0, tx, 1, TRAIL - 1);
            System.arraycopy(ty, 0, ty, 1, TRAIL - 1);
            tx[0] = x; ty[0] = y;
            tn = Math.min(TRAIL, tn + 1);
        }
    }
    private static final class Drop { float x, y; char kind; float t; }

    private final Random rnd = new Random();
    private final ArrayList<Ball> balls = new ArrayList<>();
    private final ArrayList<Drop> drops = new ArrayList<>();
    private int[][] hp = new int[MAX_RINGS][];
    private float[][] hitT = new float[MAX_RINGS][];
    private final float[] spin = new float[MAX_RINGS], offset = new float[MAX_RINGS];
    private int rings, level, lives, bricksLeft;
    private float paddleAng = (float) (Math.PI / 2), half = 0.32f, speed;
    private float wideT, slowT, bannerT, paddleHit;
    private boolean serving;
    // world -> field mapping, from the last frame
    private float cx = 160, cy = 110, k = 1;

    public RingBreaker(Controller ctl) {
        super(ctl, "RING BREAKER", "ringbreaker");
    }

    @Override protected int accent() { return 0xFF36E2FF; }
    @Override protected int accent2() { return 0xFFFF5AD9; }

    @Override
    protected String[] howTo() {
        return new String[]{"Spin to move the paddle", "Select launches the ball", "Catch capsules for power-ups"};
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
        for (int r = 0; r < MAX_RINGS; r++) {
            int n = 6 + 3 * r;
            hp[r] = new int[n];
            hitT[r] = new float[n];
            offset[r] = rnd.nextFloat() * 6.283f;
            spin[r] = (r % 2 == 0 ? 1 : -1) * (0.12f + 0.05f * level) * (r < rings ? 1 : 0);
            if (r >= rings) continue;
            for (int s = 0; s < n; s++) {
                int h = (level >= 3 && r == rings - 1) || (level >= 5 && rnd.nextInt(4) == 0) ? 2 : 1;
                hp[r][s] = h;
                bricksLeft++;
            }
        }
        speed = 62 + 7 * level;
        wideT = slowT = 0;
        drops.clear();
        serve();
        bannerT = 1.6f;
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

    private float fx(float x) { return cx + x * k; }
    private float fy(float y) { return cy + y * k; }

    // ---- simulation ----

    @Override
    protected void update(float dt) {
        for (int r = 0; r < MAX_RINGS; r++)
            if (hitT[r] != null) for (int s = 0; s < hitT[r].length; s++) hitT[r][s] = Math.max(0, hitT[r][s] - dt);
        paddleHit = Math.max(0, paddleHit - dt);
        if (state != State.PLAYING) return;
        if (bannerT > 0) bannerT -= dt;
        wideT = Math.max(0, wideT - dt);
        slowT = Math.max(0, slowT - dt);
        float want = wideT > 0 ? 0.52f : 0.32f;
        half += (want - half) * Math.min(1, dt * 8);
        for (int r = 0; r < rings; r++) offset[r] += spin[r] * dt;

        if (serving) {
            Ball b = balls.get(0);
            b.x = (float) Math.cos(paddleAng) * (PADDLE_R - 5);
            b.y = (float) Math.sin(paddleAng) * (PADDLE_R - 5);
            b.tn = 0;
            return;
        }

        for (Iterator<Ball> it = balls.iterator(); it.hasNext(); ) {
            Ball b = it.next();
            // keep speed in step with slow-mo
            float sp = (float) Math.hypot(b.vx, b.vy), target = curSpeed();
            if (sp > 0 && Math.abs(sp - target) > 0.5f) { b.vx *= target / sp; b.vy *= target / sp; }
            int steps = Math.max(1, (int) Math.ceil(target * dt / 0.8f));
            float sdt = dt / steps;
            boolean lost = false;
            for (int i = 0; i < steps && !lost; i++) lost = step(b, sdt);
            b.trail();
            if (lost) {
                parts.burst(fx(b.x), fy(b.y), 18, 0xFFFF4D6D, 70, 0.6f, 2.2f, 0);
                it.remove();
            }
        }
        if (balls.isEmpty()) {
            lives--;
            thump();
            shake(6);
            flash(0xFFFF2D55);
            if (lives <= 0) { gameOver(); return; }
            serve();
        }

        for (Iterator<Drop> it = drops.iterator(); it.hasNext(); ) {
            Drop d = it.next();
            d.t += dt;
            float r = (float) Math.hypot(d.x, d.y);
            float ux = d.x / Math.max(1, r), uy = d.y / Math.max(1, r);
            d.x += ux * 28 * dt;
            d.y += uy * 28 * dt;
            r = (float) Math.hypot(d.x, d.y);
            if (r >= PADDLE_R - 1 && Math.abs(angDiff((float) Math.atan2(d.y, d.x), paddleAng)) <= half + 0.05f) {
                collect(d);
                it.remove();
            } else if (r > ARENA) it.remove();
        }

        if (bricksLeft <= 0) {
            int bonus = 100 * level;
            score += bonus;
            sfx(2f);
            pop("LEVEL CLEAR  +" + bonus, cx, cy, 0xFFFFE066, 16);
            parts.confetti(fw, 60, new int[]{0xFF36E2FF, 0xFFFF5AD9, 0xFFFFE066, 0xFF7CFF9B});
            nextLevel();
        }
    }

    /** Move one sub-step. Returns true if the ball left the arena. */
    private boolean step(Ball b, float dt) {
        float px = b.x, py = b.y;
        b.x += b.vx * dt;
        b.y += b.vy * dt;
        float r = (float) Math.hypot(b.x, b.y);
        float ux = b.x / Math.max(0.001f, r), uy = b.y / Math.max(0.001f, r);
        float vr = b.vx * ux + b.vy * uy;

        // paddle
        if (r >= PADDLE_R - 1.5f && vr > 0) {
            float th = (float) Math.atan2(b.y, b.x);
            float d = angDiff(th, paddleAng);
            if (Math.abs(d) <= half + 0.04f) {
                float out = th + (float) Math.PI - (d / half) * 0.85f;
                float sp = curSpeed();
                b.vx = (float) Math.cos(out) * sp;
                b.vy = (float) Math.sin(out) * sp;
                b.x = ux * (PADDLE_R - 2);
                b.y = uy * (PADDLE_R - 2);
                paddleHit = 0.18f;
                parts.sparks(fx(b.x), fy(b.y), 6, 0xFF9BF3FF, 60, 0.3f);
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
        int ring = (int) Math.floor((r - RING0 + 1) / RING_STEP);
        if (ring >= 0 && ring < rings) {
            float rin = RING0 + ring * RING_STEP, rout = rin + RING_T;
            if (r >= rin - 1 && r <= rout + 1) {
                int n = hp[ring].length;
                float th = norm((float) Math.atan2(b.y, b.x) - offset[ring]);
                float f = th / (6.2831855f / n);
                int s = Math.min(n - 1, (int) f);
                float frac = f - s;
                if (hp[ring][s] > 0 && frac > 0.04f && frac < 0.96f) {
                    hp[ring][s]--;
                    hitT[ring][s] = 0.2f;
                    int col = brickColor(ring, 1);
                    float mid = offset[ring] + (s + 0.5f) * 6.2831855f / n, mr = rin + RING_T / 2;
                    float bx = fx((float) Math.cos(mid) * mr), by = fy((float) Math.sin(mid) * mr);
                    score += 10 + 5 * ring;
                    if (hp[ring][s] == 0) {
                        bricksLeft--;
                        score += 15;
                        parts.burst(bx, by, 14, col, 75, 0.7f, 2f, 40);
                        parts.sparks(bx, by, 5, 0xFFFFFFFF, 90, 0.25f);
                        pop("+" + (25 + 5 * ring), bx, by - 6, col, 10);
                        if (rnd.nextInt(100) < 13) {
                            Drop d = new Drop();
                            d.x = (float) Math.cos(mid) * mr;
                            d.y = (float) Math.sin(mid) * mr;
                            d.kind = "WMS".charAt(rnd.nextInt(3));
                            drops.add(d);
                        }
                    } else {
                        parts.sparks(bx, by, 6, 0xFFFFFFFF, 70, 0.25f);
                    }
                    float pr = (float) Math.hypot(px, py);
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
                    sfx(1.2f + 0.15f * ring);
                }
            }
        }
        return false;
    }

    private static int dropColor(char kind) {
        return kind == 'W' ? 0xFF7CFF9B : kind == 'M' ? 0xFFFF5AD9 : 0xFF6FB6FF;
    }

    private void collect(Drop d) {
        thump();
        sfx(1.8f);
        score += 25;
        char kind = d.kind;
        float x = fx(d.x), y = fy(d.y);
        parts.burst(x, y, 16, dropColor(kind), 60, 0.6f, 2f, 0);
        pop(kind == 'W' ? "WIDE PADDLE" : kind == 'S' ? "SLOW-MO" : "MULTIBALL", cx, cy + 30, dropColor(kind), 13);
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

    private Fx g0;

    private int brickColor(int ring, int h) {
        if (g0 == null) return 0xFFFFFFFF;
        return g0.hsv(RING_HUE[ring], h >= 2 ? 0.45f : 0.78f, 1f);
    }

    private void layout(Fx g) {
        g0 = g;
        cx = fw / 2;
        cy = fh / 2 + 6;
        k = (Math.min(fw, fh - 14) / 2 - 4) / ARENA;
    }

    @Override
    protected void background(Fx g, long now) {
        layout(g);
        g.vgrad(0, 0, fw, fh, 0xFF0A0F26, 0xFF180A2C);
        stars(g, now, 4, 0.7f);
        float R = ARENA * k;
        g.glow(cx, cy, R * 1.15f, 0x3036E2FF);
        g.circle(cx, cy, R + 2, 0xCC070A1A);
        g.ring(cx, cy, R + 2, 1.2f, 0x5536E2FF);
        // slowly turning tick marks round the rim
        float a0 = now / 4000f;
        for (int i = 0; i < 48; i++) {
            float a = a0 + i * 6.2831855f / 48;
            float r1 = R + 5, r2 = R + (i % 4 == 0 ? 9 : 7);
            g.line(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, 0.8f, i % 4 == 0 ? 0x5536E2FF : 0x2236E2FF);
        }
        if (state == State.TITLE) { // a slow demo of the rings behind the title
            for (int r = 0; r < 4; r++) {
                int n = 6 + 3 * r;
                float mr = (RING0 + r * RING_STEP + RING_T / 2) * k, sw = 6.2831855f / n;
                float off = now / 1000f * (r % 2 == 0 ? 0.2f : -0.2f);
                for (int s = 0; s < n; s++)
                    g.arc(cx, cy, mr, off + s * sw + sw * 0.06f, sw * 0.88f, RING_T * k, Fx.alpha(g.hsv(RING_HUE[r], 0.78f, 1f), 0.5f), false);
            }
        }
    }

    @Override
    protected void render(Fx g, long now) {
        layout(g);
        // core: a pulsing light
        float pulse = 0.5f + 0.5f * (float) Math.sin(now / 300.0);
        g.glow(cx, cy, CORE * k * (2.6f + pulse * 0.6f), 0x88FF5AD9);
        g.orb(cx, cy, CORE * k * 0.8f, 0xFFFF5AD9);

        // bricks
        for (int r = 0; r < rings; r++) {
            int n = hp[r].length;
            float rin = RING0 + r * RING_STEP, mr = (rin + RING_T / 2) * k, sw = 6.2831855f / n, w = RING_T * k;
            for (int s = 0; s < n; s++) {
                int h = hp[r][s];
                if (h <= 0) continue;
                float a = offset[r] + s * sw + sw * 0.06f, sweep = sw * 0.88f;
                int col = brickColor(r, h);
                if (hitT[r][s] > 0) col = Fx.mix(col, 0xFFFFFFFF, hitT[r][s] / 0.2f);
                g.arc(cx, cy, mr, a, sweep, w * 1.5f, Fx.alpha(col, 0.16f), false);
                g.arc(cx, cy, mr, a, sweep, w, Fx.mix(col, 0xFF000000, 0.25f), false);
                g.arc(cx, cy, mr + w * 0.22f, a, sweep, w * 0.45f, col, false);
                g.arc(cx, cy, mr + w * 0.42f, a, sweep, w * 0.12f, Fx.mix(col, 0xFFFFFFFF, 0.6f), false);
                if (h >= 2) g.arc(cx, cy, mr - w * 0.2f, a + sweep * 0.2f, sweep * 0.6f, w * 0.14f, 0xCCFFFFFF, true);
            }
        }

        // power-up capsules
        for (Drop d : drops) {
            float x = fx(d.x), y = fy(d.y);
            int col = dropColor(d.kind);
            g.glow(x, y, 11, Fx.alpha(col, 0.5f));
            g.orb(x, y, 6.2f, col);
            g.text(String.valueOf(d.kind), x, y + 0.3f, 7.5f, 0xFF0A0D1C, Fx.BLACK, 0);
        }

        // paddle
        float pr = PADDLE_R * k;
        int pc = wideT > 0 ? 0xFF7CFF9B : 0xFF36E2FF;
        if (paddleHit > 0) pc = Fx.mix(pc, 0xFFFFFFFF, paddleHit / 0.18f);
        g.glowArc(cx, cy, pr, paddleAng - half, half * 2, 4.2f, pc);
        g.arc(cx, cy, pr - 0.9f, paddleAng - half * 0.85f, half * 1.7f, 1.1f, 0xBBFFFFFF, true);

        // balls with trails
        int bc = slowT > 0 ? 0xFF6FB6FF : 0xFFFFFFFF;
        for (Ball b : balls) {
            for (int i = b.tn - 1; i >= 1; i--) {
                float a = 1 - i / (float) TRAIL;
                g.circle(fx(b.tx[i]), fy(b.ty[i]), 2.6f * a + 0.4f, Fx.alpha(0xFF36E2FF, 0.45f * a));
            }
            g.glow(fx(b.x), fy(b.y), 9, Fx.alpha(bc, 0.45f));
            g.orb(fx(b.x), fy(b.y), 2.8f, bc);
        }

        // HUD
        g.textShadow(String.valueOf(score), 8, 12, 17, WHITE, Fx.BLACK, -1);
        for (int i = 0; i < 3; i++)
            g.text("♥", fw - 10 - i * 14, 12, 14, i < lives ? 0xFFFF5A7A : 0x33FFFFFF, Fx.BLACK, 1);
        float py = fh - 13;
        g.round(6, py - 8, 54, 16, 8, 0x22FFFFFF);
        g.text("LEVEL " + level, 33, py, 9, SOFT, Fx.BOLD, 0);
        float ex = fw - 6;
        if (slowT > 0) { ex = chip(g, ex, py, "SLOW " + (int) Math.ceil(slowT), 0xFF6FB6FF); }
        if (wideT > 0) { chip(g, ex, py, "WIDE " + (int) Math.ceil(wideT), 0xFF7CFF9B); }

        if (bannerT > 0 && state == State.PLAYING) {
            float t = 1.6f - bannerT, sc = t < 0.25f ? 0.6f + t / 0.25f * 0.4f : 1, a = bannerT < 0.4f ? bannerT / 0.4f : 1;
            g.textShadow("LEVEL " + level, cx, cy - 26, 26 * sc, Fx.alpha(0xFFFFE066, a), Fx.BLACK, 0);
        } else if (serving && state == State.PLAYING) {
            float a = 0.5f + 0.5f * (float) Math.sin(now / 220.0);
            g.text("Press Select", cx, cy + pr * 0.5f, 12, Fx.alpha(WHITE, a), Fx.BOLD, 0);
        }
    }

    private float chip(Fx g, float right, float cy, String s, int col) {
        float w = g.textW(s, 9, Fx.BOLD) + 14;
        g.round(right - w, cy - 8, w, 16, 8, Fx.alpha(col, 0.25f));
        g.text(s, right - w / 2, cy, 9, col, Fx.BOLD, 0);
        return right - w - 5;
    }
}
