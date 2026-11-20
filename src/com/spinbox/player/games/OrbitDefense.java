package com.spinbox.player.games;

import com.spinbox.player.ui.Controller;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/**
 * Orbit Defense: your turret sits in the middle; invaders drift in from the edge. Spin the wheel
 * to aim (it follows your finger around the ring), Select fires, hold Select for a big piercing shot.
 * Waves add splitters, shielded and zig-zagging invaders; every fifth wave brings a boss.
 * World units: the arena radius is 100.
 */
public final class OrbitDefense extends GameScreen {
    private static final float R = 100, TURRET = 7, CELL = 1.3f;
    private static final int BASIC = 0, SPLITTER = 1, SHIELD = 2, ZIGZAG = 3, BOSS = 4, MINI = 5;
    private static final int[] COLORS = {0xFF7CFF9B, 0xFFFFB04D, 0xFF6FB6FF, 0xFFC77DFF, 0xFFFF4D6D, 0xFFFFE066};

    private static final class Foe {
        int kind, hp, maxHp;
        float a, r, speed, size, phase, spawnT, flash;
    }

    private static final class Shot {
        float x, y, vx, vy;
        boolean big;
        int pierce;
    }

    private static final class Wave { float x, y, t, max; int color; }

    private static final String[][] SPRITES = {
            {"..#..", ".###.", "#####", ".###.", "..#.."},          // basic
            {"#...#", ".#.#.", "..#..", ".#.#.", "#...#"},          // splitter
            {"#####", "#...#", "#.#.#", "#...#", "#####"},          // shielded
            {"..#..", "..#..", ".###.", ".#.#.", "#...#"},          // zig-zag
            {".#######.", "##.....##", "#..#.#..#", "#..#.#..#", "#.......#", "##.###.##", ".#.#.#.#.", ".#######.", "..#...#.."}, // boss
            {".#.", "###", ".#."},                                  // mini
    };

    private final Random rnd = new Random();
    private final ArrayList<Foe> foes = new ArrayList<>();
    private final ArrayList<Shot> shots = new ArrayList<>();
    private final ArrayList<Wave> waves = new ArrayList<>();
    private float aim = (float) (-Math.PI / 2);
    private int wave, lives, toSpawn;
    private float spawnT, spawnGap, fireCd, chargeCd, bannerT, recoil;
    private float cx = 160, cy = 110, k = 1;

    public OrbitDefense(Controller ctl) {
        super(ctl, "ORBIT DEFENSE", "orbitdefense");
    }

    @Override protected int accent() { return 0xFFC77DFF; }
    @Override protected int accent2() { return 0xFF36E2FF; }

    @Override
    protected String[] howTo() {
        return new String[]{"Spin to aim, Select fires", "Hold Select for a big piercing shot", "A boss every fifth wave"};
    }

    @Override
    protected void reset() {
        wave = 0;
        lives = 3;
        foes.clear();
        shots.clear();
        waves.clear();
        chargeCd = 0;
        nextWave();
    }

    private void nextWave() {
        wave++;
        toSpawn = 4 + 2 * wave;
        spawnGap = Math.max(0.35f, 1.4f - wave * 0.08f);
        spawnT = 1.2f;
        bannerT = 1.6f;
        if (wave % 5 == 0) {
            Foe b = new Foe();
            b.kind = BOSS;
            b.a = rnd.nextFloat() * 6.283f;
            b.r = R + 6;
            b.speed = 3.5f + wave * 0.15f;
            b.hp = b.maxHp = 10 + wave * 2;
            b.size = 9;
            foes.add(b);
        }
    }

    // ---- input ----

    @Override
    protected void gameRotate(float deg) { aim += (float) Math.toRadians(deg); }

    @Override
    protected boolean gameTick(int dir) { return true; }

    @Override
    protected void gameSelect() {
        if (fireCd > 0) return;
        fire(false);
        fireCd = 0.16f;
        sfx(1.7f);
    }

    @Override
    protected void gameSelectHold() {
        if (chargeCd > 0) return;
        fire(true);
        chargeCd = 3f;
        thump();
        shake(3);
        sfx(0.55f);
    }

    private void fire(boolean big) {
        Shot s = new Shot();
        float sp = big ? 110 : 150;
        s.x = (float) Math.cos(aim) * (TURRET + 2);
        s.y = (float) Math.sin(aim) * (TURRET + 2);
        s.vx = (float) Math.cos(aim) * sp;
        s.vy = (float) Math.sin(aim) * sp;
        s.big = big;
        s.pierce = big ? 6 : 1;
        shots.add(s);
        recoil = big ? 1 : 0.5f;
        parts.sparks(fx(s.x), fy(s.y), big ? 10 : 4, big ? 0xFFFF7AF0 : 0xFF9BF3FF, 70, 0.2f);
    }

    private float fx(float x) { return cx + x * k; }
    private float fy(float y) { return cy + y * k; }

    private void boom(float wx, float wy, int color, float scale) {
        float x = fx(wx), y = fy(wy);
        parts.burst(x, y, (int) (14 * scale), color, 70 * scale, 0.7f, 2.2f, 0);
        parts.sparks(x, y, (int) (6 * scale), 0xFFFFFFFF, 100 * scale, 0.3f);
        Wave w = new Wave();
        w.x = x; w.y = y; w.max = 16 * scale; w.color = color;
        waves.add(w);
    }

    // ---- simulation ----

    private Foe spawn(int kind, float a, float r) {
        Foe f = new Foe();
        f.kind = kind;
        f.a = a;
        f.r = r;
        f.speed = 9 + wave * 1.3f + (kind == ZIGZAG ? 4 : 0) + (kind == MINI ? 6 : 0);
        f.hp = f.maxHp = kind == SHIELD ? 3 : 1;
        f.size = kind == MINI ? 3 : 5;
        f.phase = rnd.nextFloat() * 6.283f;
        foes.add(f);
        return f;
    }

    private Foe mini(Foe from, float da, float speed) {
        Foe m = new Foe();
        m.kind = MINI; m.a = from.a + da; m.r = from.r; m.speed = speed; m.hp = m.maxHp = 1; m.size = 3;
        m.phase = rnd.nextFloat() * 6.283f;
        return m;
    }

    @Override
    protected void update(float dt) {
        for (Iterator<Wave> it = waves.iterator(); it.hasNext(); ) {
            Wave w = it.next();
            w.t += dt;
            if (w.t > 0.45f) it.remove();
        }
        recoil = Math.max(0, recoil - dt * 6);
        if (state != State.PLAYING) return;
        bannerT -= dt;
        fireCd -= dt;
        chargeCd = Math.max(0, chargeCd - dt);

        if (toSpawn > 0 && (spawnT -= dt) <= 0) {
            float r = rnd.nextFloat();
            int kind = wave >= 4 && r < 0.18f ? ZIGZAG : wave >= 3 && r < 0.36f ? SHIELD : wave >= 2 && r < 0.55f ? SPLITTER : BASIC;
            spawn(kind, rnd.nextFloat() * 6.283f, R + 4);
            toSpawn--;
            spawnT = spawnGap * (0.6f + rnd.nextFloat() * 0.8f);
        }

        ArrayList<Foe> born = new ArrayList<>();
        for (Iterator<Foe> it = foes.iterator(); it.hasNext(); ) {
            Foe f = it.next();
            f.flash = Math.max(0, f.flash - dt);
            f.r -= f.speed * dt;
            if (f.kind == ZIGZAG) { f.phase += dt * 4; f.a += (float) Math.sin(f.phase) * dt * 1.1f; }
            if (f.kind == BOSS && (f.spawnT -= dt) <= 0) {
                f.spawnT = 2.2f;
                born.add(mini(f, (rnd.nextFloat() - 0.5f) * 0.6f, 16 + wave));
            }
            if (f.r <= TURRET + f.size * 0.5f) {
                it.remove();
                lives--;
                thump();
                shake(7);
                flash(0xFFFF2D55);
                boom((float) Math.cos(f.a) * f.r, (float) Math.sin(f.a) * f.r, 0xFFFF4D6D, 1.4f);
                if (ctl.gameSounds) ctl.sound.boom();
                if (lives <= 0) { gameOver(); return; }
            }
        }
        foes.addAll(born);
        born.clear();

        for (Iterator<Shot> it = shots.iterator(); it.hasNext(); ) {
            Shot s = it.next();
            s.x += s.vx * dt;
            s.y += s.vy * dt;
            if (s.x * s.x + s.y * s.y > (R + 12) * (R + 12)) { it.remove(); continue; }
            for (Iterator<Foe> fi = foes.iterator(); fi.hasNext() && s.pierce > 0; ) {
                Foe f = fi.next();
                float fxw = (float) Math.cos(f.a) * f.r, fyw = (float) Math.sin(f.a) * f.r;
                float dx = s.x - fxw, dy = s.y - fyw, hit = f.size * 0.6f + (s.big ? 3 : 1.5f);
                if (dx * dx + dy * dy > hit * hit) continue;
                f.hp -= s.big ? 3 : 1;
                f.flash = 0.12f;
                s.pierce--;
                int col = COLORS[f.kind];
                if (f.hp <= 0) {
                    fi.remove();
                    int pts = f.kind == BOSS ? 500 : f.kind == SHIELD ? 40 : f.kind == MINI ? 10 : 20;
                    score += pts;
                    boom(fxw, fyw, col, f.kind == BOSS ? 3f : f.kind == MINI ? 0.7f : 1f);
                    pop("+" + pts, fx(fxw), fy(fyw) - 8, col, f.kind == BOSS ? 18 : 10);
                    sfx(f.kind == BOSS ? 0.5f : 1.3f);
                    tap();
                    if (f.kind == SPLITTER)
                        for (int d = -1; d <= 1; d += 2) born.add(mini(f, d * 0.18f, f.speed + 5));
                    if (f.kind == BOSS) { thump(); shake(8); flash(0xFFFFE066); }
                } else {
                    parts.sparks(fx(fxw), fy(fyw), 5, col, 60, 0.25f);
                    sfx(2f);
                }
            }
            if (s.pierce <= 0) it.remove();
        }
        foes.addAll(born);

        if (toSpawn == 0 && foes.isEmpty()) {
            int bonus = 50 * wave;
            score += bonus;
            pop("WAVE CLEAR  +" + bonus, cx, cy - 34, 0xFFFFE066, 14);
            nextWave();
        }
    }

    // ---- drawing ----

    private void layout() {
        cx = fw / 2;
        cy = fh / 2 + 6;
        k = (Math.min(fw, fh - 14) / 2 - 4) / R;
    }

    private void sprite(Fx g, String[] rows, float x, float y, int color, float cell) {
        int h = rows.length, w = rows[0].length();
        float x0 = x - w * cell / 2, y0 = y - h * cell / 2, s = cell * 0.84f, rad = cell * 0.22f;
        for (int yy = 0; yy < h; yy++)
            for (int xx = 0; xx < w; xx++)
                if (rows[yy].charAt(xx) == '#') g.round(x0 + xx * cell, y0 + yy * cell, s, s, rad, color);
    }

    @Override
    protected void background(Fx g, long now) {
        layout();
        g.vgrad(0, 0, fw, fh, 0xFF04071A, 0xFF0E0726);
        float t = now / 1000f;
        g.glow(fw * 0.25f + (float) Math.sin(t * 0.07f) * 30, fh * 0.3f, 130, 0x3A7B3CFF);
        g.glow(fw * 0.8f, fh * 0.75f + (float) Math.cos(t * 0.05f) * 20, 120, 0x3020C8E0);
        stars(g, now, 3, 0.9f);
        float rr = R * k;
        g.ring(cx, cy, rr * 0.5f, 0.8f, 0x18FFFFFF);
        g.ring(cx, cy, rr, 0.8f, 0x22FFFFFF);
        if (state == State.TITLE) { // a few invaders orbiting behind the title
            for (int i = 0; i < 6; i++) {
                float a = t * 0.3f + i * 1.047f, r = rr * (0.6f + 0.35f * (i % 2));
                int col = COLORS[i % 4];
                float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
                g.glow(x, y, 12, Fx.alpha(col, 0.3f));
                sprite(g, SPRITES[i % 4], x, y, Fx.alpha(col, 0.7f), CELL * k * 1.1f);
            }
        }
    }

    @Override
    protected void render(Fx g, long now) {
        layout();
        float rr = R * k, cell = CELL * k;

        // aim guide
        float ax = (float) Math.cos(aim), ay = (float) Math.sin(aim);
        for (float d = (TURRET + 8) * k; d < rr; d += 7) {
            float a = 0.28f * (1 - d / rr);
            g.circle(cx + ax * d, cy + ay * d, 0.8f, Fx.alpha(0xFF36E2FF, a));
        }

        // invaders
        for (Foe f : foes) {
            float x = fx((float) Math.cos(f.a) * f.r), y = fy((float) Math.sin(f.a) * f.r);
            int col = COLORS[f.kind];
            float bob = (float) Math.sin(now / 180.0 + f.phase) * 0.8f;
            g.glow(x, y, f.size * k * 1.6f, Fx.alpha(col, 0.32f));
            sprite(g, SPRITES[f.kind], x, y + bob, f.flash > 0 ? 0xFFFFFFFF : col, cell);
            if (f.kind == SHIELD && f.hp > 0) // shield pips
                for (int i = 0; i < f.hp; i++)
                    g.arc(x, y + bob, f.size * k * 0.95f, -1.57f - 1.0f + i * 0.75f, 0.55f, 1.3f, 0xCC9DD0FF, true);
            if (f.kind == BOSS) {
                float hr = f.size * k * 0.85f;
                g.arc(x, y + bob, hr, -1.57f, 6.283f, 1.6f, 0x33FFFFFF, false);
                g.arc(x, y + bob, hr, -1.57f, 6.283f * f.hp / Math.max(1, f.maxHp), 1.6f, 0xFFFF4D6D, false);
            }
        }

        // shots
        for (Shot s : shots) {
            float x = fx(s.x), y = fy(s.y);
            if (s.big) {
                g.glow(x, y, 14, 0x99FF7AF0);
                g.orb(x, y, 4.2f, 0xFFFF7AF0);
            } else {
                float len = 0.06f;
                g.glowLine(x, y, x - s.vx * k * len, y - s.vy * k * len, 1.6f, 0xFF9BF3FF);
            }
        }

        // shockwaves
        for (Wave w : waves) {
            float p = w.t / 0.45f;
            g.ring(w.x, w.y, w.max * (0.3f + 0.7f * p), 2.2f * (1 - p) + 0.3f, Fx.alpha(w.color, 1 - p));
        }

        // turret
        float tr = TURRET * k;
        boolean ready = chargeCd <= 0;
        float pulse = 0.5f + 0.5f * (float) Math.sin(now / 200.0);
        g.glow(cx, cy, tr * 3, ready ? Fx.alpha(0xFFFF7AF0, 0.25f + 0.2f * pulse) : 0x2236E2FF);
        g.arc(cx, cy, tr + 4, -1.57f, 6.283f, 1.6f, 0x22FFFFFF, false);
        g.arc(cx, cy, tr + 4, -1.57f, 6.283f * (1 - chargeCd / 3f), 1.6f, ready ? 0xFFFF7AF0 : 0xFF6FB6FF, false);
        float bl = tr + 6 - recoil * 2.5f;
        g.line(cx, cy, cx + ax * bl, cy + ay * bl, 4.6f, 0xFF2A3156);
        g.glowLine(cx + ax * tr * 0.5f, cy + ay * tr * 0.5f, cx + ax * bl, cy + ay * bl, 2.2f, 0xFF36E2FF);
        g.orb(cx, cy, tr, 0xFF3A4372);
        g.circle(cx, cy, tr * 0.38f, ready ? Fx.mix(0xFF36E2FF, 0xFFFF7AF0, pulse) : 0xFF36E2FF);

        // HUD
        g.textShadow(String.valueOf(score), 8, 12, 17, WHITE, Fx.BLACK, -1);
        for (int i = 0; i < 3; i++)
            g.text("♥", fw - 10 - i * 14, 12, 14, i < lives ? 0xFFFF5A7A : 0x33FFFFFF, Fx.BLACK, 1);
        float py = fh - 13;
        g.round(6, py - 8, 54, 16, 8, 0x22FFFFFF);
        g.text("WAVE " + wave, 33, py, 9, SOFT, Fx.BOLD, 0);
        if (ready) {
            float w = 84;
            g.round(fw - 6 - w, py - 8, w, 16, 8, Fx.alpha(0xFFFF7AF0, 0.2f + 0.15f * pulse));
            g.text("BIG SHOT READY", fw - 6 - w / 2, py, 8, 0xFFFF9BF3, Fx.BOLD, 0);
        }
        if (bannerT > 0 && state == State.PLAYING) {
            float t = 1.6f - bannerT, sc = t < 0.25f ? 0.6f + t / 0.25f * 0.4f : 1, a = bannerT < 0.4f ? bannerT / 0.4f : 1;
            boolean boss = wave % 5 == 0;
            g.textShadow(boss ? "BOSS WAVE" : "WAVE " + wave, cx, cy - 38, 24 * sc,
                    Fx.alpha(boss ? 0xFFFF4D6D : 0xFFFFE066, a), Fx.BLACK, 0);
        }
    }
}
