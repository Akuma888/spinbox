package com.spinbox.player.games;

import com.spinbox.player.ui.Controller;
import com.spinbox.player.ui.Gfx;
import com.spinbox.player.ui.Glyph;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/**
 * Orbit Defense: your turret sits in the middle; pixel invaders drift in from the edge. Spin the wheel
 * to aim (it follows your finger around the ring), Select fires, hold Select for a big piercing shot.
 * Waves add splitters, shielded and zig-zagging invaders; every fifth wave brings a boss.
 * World units: the arena radius is 100.
 */
public final class OrbitDefense extends GameScreen {
    private static final float R = 100, TURRET = 7;
    private static final int BASIC = 0, SPLITTER = 1, SHIELD = 2, ZIGZAG = 3, BOSS = 4, MINI = 5;

    private static final class Foe {
        int kind, hp;
        float a, r, speed, size, phase, spawnT, flash;
    }

    private static final class Shot {
        float x, y, vx, vy;
        boolean big;
        int pierce;
    }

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
    private float aim = (float) (-Math.PI / 2);
    private int wave, lives, toSpawn;
    private float spawnT, spawnGap, fireCd, chargeCd, bannerT;

    public OrbitDefense(Controller ctl) {
        super(ctl, "ORBIT DEFENSE", "orbitdefense");
    }

    @Override
    protected String[] howTo() {
        return new String[]{"SPIN TO AIM, SELECT FIRES", "HOLD SELECT: BIG SHOT", "BOSS EVERY 5 WAVES"};
    }

    @Override
    protected void reset() {
        wave = 0;
        lives = 3;
        foes.clear();
        shots.clear();
        chargeCd = 0;
        nextWave();
    }

    private void nextWave() {
        wave++;
        toSpawn = 4 + 2 * wave;
        spawnGap = Math.max(0.35f, 1.4f - wave * 0.08f);
        spawnT = 1.2f;
        bannerT = 1.5f;
        if (wave % 5 == 0) {
            Foe b = new Foe();
            b.kind = BOSS;
            b.a = rnd.nextFloat() * 6.283f;
            b.r = R + 6;
            b.speed = 3.5f + wave * 0.15f;
            b.hp = 10 + wave * 2;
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
    }

    // ---- simulation ----

    private Foe spawn(int kind, float a, float r) {
        Foe f = new Foe();
        f.kind = kind;
        f.a = a;
        f.r = r;
        f.speed = 9 + wave * 1.3f + (kind == ZIGZAG ? 4 : 0) + (kind == MINI ? 6 : 0);
        f.hp = kind == SHIELD ? 3 : 1;
        f.size = kind == MINI ? 3 : 5;
        f.phase = rnd.nextFloat() * 6.283f;
        foes.add(f);
        return f;
    }

    @Override
    protected void update(float dt) {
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
                Foe m = new Foe();
                m.kind = MINI; m.a = f.a + (rnd.nextFloat() - 0.5f) * 0.6f; m.r = f.r; m.speed = 16 + wave; m.hp = 1; m.size = 3;
                born.add(m);
            }
            if (f.r <= TURRET + f.size * 0.5f) {
                it.remove();
                lives--;
                thump();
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
            if (s.x * s.x + s.y * s.y > (R + 8) * (R + 8)) { it.remove(); continue; }
            for (Iterator<Foe> fi = foes.iterator(); fi.hasNext() && s.pierce > 0; ) {
                Foe f = fi.next();
                float fx = (float) Math.cos(f.a) * f.r, fy = (float) Math.sin(f.a) * f.r;
                float dx = s.x - fx, dy = s.y - fy, hit = f.size * 0.6f + (s.big ? 3 : 1.5f);
                if (dx * dx + dy * dy > hit * hit) continue;
                f.hp -= s.big ? 3 : 1;
                f.flash = 0.12f;
                s.pierce--;
                if (f.hp <= 0) {
                    fi.remove();
                    score += f.kind == BOSS ? 500 : f.kind == SHIELD ? 40 : f.kind == MINI ? 10 : 20;
                    sfx(f.kind == BOSS ? 0.5f : 1.3f);
                    tap();
                    if (f.kind == SPLITTER)
                        for (int k = -1; k <= 1; k += 2) {
                            Foe m = new Foe();
                            m.kind = MINI; m.a = f.a + k * 0.18f; m.r = f.r; m.speed = f.speed + 5; m.hp = 1; m.size = 3;
                            born.add(m);
                        }
                    if (f.kind == BOSS) thump();
                } else sfx(2f);
            }
            if (s.pierce <= 0) it.remove();
        }
        foes.addAll(born);

        if (toSpawn == 0 && foes.isEmpty()) {
            score += 50 * wave;
            nextWave();
        }
    }

    // ---- drawing ----

    private void sprite(String[] rows, int cx, int cy, int color) {
        int h = rows.length, w = rows[0].length();
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if (rows[y].charAt(x) == '#') px(cx - w / 2 + x, cy - h / 2 + y, color);
    }

    @Override
    protected void render(Gfx g, long now) {
        clear(t.lcdBg);
        float rpx = Math.min(bw, bh) / 2f - 2, k = rpx / R;
        float cx = bw / 2f, cy = bh / 2f + 1;

        // orbit rings
        for (int ring = 1; ring <= 2; ring++) {
            float rr = rpx * ring / 2f;
            int n = (int) (rr * 6.283f);
            for (int i = 0; i < n; i += ring == 2 ? 3 : 5) {
                double a = i / rr;
                px(Math.round(cx + (float) Math.cos(a) * rr), Math.round(cy + (float) Math.sin(a) * rr), t.lcdShade);
            }
        }
        // turret + barrel
        int tr = Math.max(3, Math.round(TURRET * k));
        for (int y = -tr; y <= tr; y++)
            for (int x = -tr; x <= tr; x++)
                if (x * x + y * y <= tr * tr) px(Math.round(cx) + x, Math.round(cy) + y, x * x + y * y >= (tr - 1) * (tr - 1) ? t.lcdInk : t.lcdDim);
        for (float d = 0; d < tr + 5; d += 0.5f) {
            int bx = Math.round(cx + (float) Math.cos(aim) * d), by = Math.round(cy + (float) Math.sin(aim) * d);
            px(bx, by, t.lcdInk);
            px(bx + 1, by, t.lcdInk);
        }
        // invaders
        for (Foe f : foes) {
            int fx = Math.round(cx + (float) Math.cos(f.a) * f.r * k), fy = Math.round(cy + (float) Math.sin(f.a) * f.r * k);
            int c = f.flash > 0 ? t.lcdShade : f.kind == SHIELD && f.hp < 3 ? t.lcdDim : t.lcdInk;
            sprite(SPRITES[Math.min(f.kind, SPRITES.length - 1)], fx, fy, c);
        }
        // shots
        for (Shot s : shots) {
            int sx = Math.round(cx + s.x * k), sy = Math.round(cy + s.y * k);
            int sz = s.big ? 4 : 2;
            box(sx - sz / 2, sy - sz / 2, sz, sz, t.lcdInk);
        }
        blit(g);

        // HUD
        g.text(String.valueOf(score), 2, 1, t.lcdInk);
        for (int i = 0; i < lives; i++) g.icon(Glyph.HEART, g.w - 9 - i * 9, 1, t.lcdInk);
        g.text("W" + wave, 2, g.h - 8, t.lcdDim);
        // big-shot charge meter
        int mw = 24, mx = g.w - mw - 2, my = g.h - 7;
        g.rect(mx, my, mw, 5, t.lcdDim);
        g.fill(mx + 1, my + 1, (int) ((mw - 2) * (1 - chargeCd / 3f)), 3, chargeCd <= 0 ? t.lcdInk : t.lcdDim);
        if (bannerT > 0 && state == State.PLAYING) {
            String s = wave % 5 == 0 ? "BOSS WAVE " + wave : "WAVE " + wave;
            int w = g.textW(s) + 8, x = (g.w - w) / 2, y = (int) cy - 20;
            g.fill(x, y, w, 12, t.lcdHiBg);
            g.text(s, x + 4, y + 3, t.lcdHiInk);
        }
    }
}
