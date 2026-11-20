package com.spinbox.player.games;

import java.util.Random;

/** Sparks, debris and confetti, in field units. A fixed pool: no allocation while playing. */
final class Particles {
    static final int DOT = 0, CONFETTI = 1, SPARK = 2;
    private static final int MAX = 500;

    private final float[] x = new float[MAX], y = new float[MAX], vx = new float[MAX], vy = new float[MAX];
    private final float[] life = new float[MAX], max = new float[MAX], size = new float[MAX], grav = new float[MAX];
    private final float[] rot = new float[MAX], vr = new float[MAX];
    private final int[] color = new int[MAX], kind = new int[MAX];
    private int n;
    private final Random rnd = new Random();

    void clear() { n = 0; }

    boolean isEmpty() { return n == 0; }

    void add(float px, float py, float pvx, float pvy, int col, float lifeS, float sz, float g, int k) {
        if (n >= MAX) return;
        x[n] = px; y[n] = py; vx[n] = pvx; vy[n] = pvy; color[n] = col;
        life[n] = max[n] = lifeS; size[n] = sz; grav[n] = g; kind[n] = k;
        rot[n] = rnd.nextFloat() * 6.28f;
        vr[n] = (rnd.nextFloat() - 0.5f) * 14;
        n++;
    }

    /** count pieces flying out from (px, py) in all directions. */
    void burst(float px, float py, int count, int col, float speed, float lifeS, float sz, float g) {
        for (int i = 0; i < count; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            float sp = speed * (0.35f + rnd.nextFloat() * 0.65f);
            add(px, py, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp, col,
                    lifeS * (0.6f + rnd.nextFloat() * 0.4f), sz * (0.6f + rnd.nextFloat() * 0.6f), g, DOT);
        }
    }

    /** Streaks flying out (drawn as short lines along their motion). */
    void sparks(float px, float py, int count, int col, float speed, float lifeS) {
        for (int i = 0; i < count; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            float sp = speed * (0.5f + rnd.nextFloat() * 0.5f);
            add(px, py, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp, col, lifeS * (0.5f + rnd.nextFloat() * 0.5f), 1.4f, 0, SPARK);
        }
    }

    /** Confetti raining from the top edge across width w. */
    void confetti(float w, int count, int[] cols) {
        for (int i = 0; i < count; i++)
            add(rnd.nextFloat() * w, -6 - rnd.nextFloat() * 30, (rnd.nextFloat() - 0.5f) * 60, 40 + rnd.nextFloat() * 70,
                    cols[rnd.nextInt(cols.length)], 2.2f + rnd.nextFloat(), 3 + rnd.nextFloat() * 2.5f, 90, CONFETTI);
    }

    void update(float dt) {
        for (int i = 0; i < n; i++) {
            life[i] -= dt;
            if (life[i] <= 0) { // swap the last one in
                n--;
                x[i] = x[n]; y[i] = y[n]; vx[i] = vx[n]; vy[i] = vy[n]; color[i] = color[n];
                life[i] = life[n]; max[i] = max[n]; size[i] = size[n]; grav[i] = grav[n]; kind[i] = kind[n];
                rot[i] = rot[n]; vr[i] = vr[n];
                i--;
                continue;
            }
            float drag = kind[i] == CONFETTI ? 0.985f : 0.97f;
            vx[i] *= drag;
            vy[i] = vy[i] * drag + grav[i] * dt;
            if (kind[i] == CONFETTI) vx[i] += (float) Math.sin(life[i] * 5 + i) * 30 * dt;
            x[i] += vx[i] * dt;
            y[i] += vy[i] * dt;
            rot[i] += vr[i] * dt;
        }
    }

    void draw(Fx g) {
        for (int i = 0; i < n; i++) {
            float a = Math.min(1, life[i] / max[i] * 1.6f);
            int col = Fx.alpha(color[i], a);
            switch (kind[i]) {
                case CONFETTI: {
                    float s = size[i];
                    g.save();
                    g.rotate(rot[i], x[i], y[i]);
                    g.rect(x[i] - s / 2, y[i] - s / 4, s, s / 2 * (0.4f + 0.6f * Math.abs((float) Math.cos(rot[i] * 1.7f))), col);
                    g.restore();
                    break;
                }
                case SPARK: {
                    float k = 0.045f;
                    g.line(x[i], y[i], x[i] - vx[i] * k, y[i] - vy[i] * k, size[i], col);
                    break;
                }
                default:
                    g.circle(x[i], y[i], size[i] * (0.4f + 0.6f * life[i] / max[i]), col);
            }
        }
    }
}
