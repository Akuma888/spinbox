package com.spinbox.player.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * The player itself (body, screen bezel and glass, wordmark, click wheel), drawn at the screen's full
 * resolution in the "polished" style: a lit body with a sheen (brushed on the steel themes, glossy
 * on the candy ones), a glass screen with a faint reflection, a dished wheel and a domed button.
 * Only the theme's colours are used. The LCD contents are drawn separately.
 * Sizes are in device pixels; s is pixels per logical LCD pixel (the old pixel grid).
 */
final class Chrome {
    private final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final RectF r = new RectF(), r2 = new RectF();
    private final Path path = new Path();
    private final Matrix m = new Matrix();

    private String key;
    private Shader bodySh, sheenSh, bezelSh, dishSh, btnSh, brushSh;
    private static Bitmap brushTile;

    Chrome() {
        st.setStyle(Paint.Style.STROKE);
        tp.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tp.setTextAlign(Paint.Align.CENTER);
    }

    static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    static int alpha(int c, float a) { return (c & 0xFFFFFF) | ((int) (255 * Math.max(0, Math.min(1, a))) << 24); }

    private static boolean neon(Theme t) { return t == Theme.NEON; }

    /** Shaders depend on the theme and the geometry: rebuild them only when either changes. */
    private void prepare(Theme t, int w, int h, RectF bezel, float cx, float cy, float R, float C, float s) {
        String k = t.name + w + "x" + h + "/" + bezel + "/" + cx + "," + cy + "," + R;
        if (k.equals(key)) return;
        key = k;
        bodySh = new LinearGradient(0, 0, w, h, new int[]{mix(t.body, t.bodyLight, 0.55f), t.body, mix(t.body, t.bodyShadow, 0.55f)},
                new float[]{0, 0.45f, 1}, Shader.TileMode.CLAMP);
        float sheen = t.texture == 2 ? 0.18f : 0.09f;
        sheenSh = new LinearGradient(0, 0, w * 0.5f, 0, new int[]{0x00FFFFFF, alpha(0xFFFFFFFF, sheen), 0x00FFFFFF},
                null, Shader.TileMode.CLAMP);
        bezelSh = new LinearGradient(0, bezel.top, 0, bezel.bottom, mix(t.bezel, 0xFF000000, 0.4f), mix(t.bezel, t.bodyLight, 0.25f),
                Shader.TileMode.CLAMP);
        int dTop = neon(t) ? t.wheel : mix(t.wheel, t.wheelShadow, 0.55f), dBot = neon(t) ? t.wheel : mix(t.wheel, t.wheelLight, 0.45f);
        dishSh = new LinearGradient(0, cy - R, 0, cy + R, dTop, dBot, Shader.TileMode.CLAMP);
        btnSh = new RadialGradient(cx - C * 0.24f, cy - C * 0.4f, C * 1.7f, mix(t.wheel, t.wheelLight, 0.55f),
                mix(t.wheel, t.wheelShadow, 0.25f), Shader.TileMode.CLAMP);
        if (t.texture == 1) {
            if (brushTile == null) brushTile = makeBrushTile();
            BitmapShader b = new BitmapShader(brushTile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
            m.setScale(Math.max(1, s / 3f), Math.max(1, s / 3f));
            b.setLocalMatrix(m);
            brushSh = b;
        } else brushSh = null;
    }

    /** Faint horizontal streaks for brushed steel (white, mostly transparent). */
    private static Bitmap makeBrushTile() {
        int w = 512, h = 96;
        int[] px = new int[w * h];
        java.util.Random rnd = new java.util.Random(7);
        for (int y = 0; y < h; y++) {
            int x = rnd.nextInt(w);
            for (int n = 0; n < 6; n++) {
                int len = 20 + rnd.nextInt(160), a = 8 + rnd.nextInt(22);
                boolean dark = rnd.nextInt(3) == 0;
                for (int i = 0; i < len; i++) px[y * w + (x + i) % w] = (a << 24) | (dark ? 0x000000 : 0xFFFFFF);
                x = (x + len + 10 + rnd.nextInt(120)) % w;
            }
        }
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        b.setPixels(px, 0, w, 0, 0, w, h);
        return b;
    }

    /** Body, bezel and (portrait) wordmark. markY < 0: no wordmark. */
    void body(Canvas c, Theme t, int w, int h, RectF bezel, float s, float markY, float cx, float cy, float R, float C) {
        prepare(t, w, h, bezel, cx, cy, R, C, s);
        f.setShader(bodySh);
        c.drawRect(0, 0, w, h, f);
        if (brushSh != null) { f.setShader(brushSh); c.drawRect(0, 0, w, h, f); }
        // sheen: a soft diagonal band of light from the top left
        path.reset();
        path.moveTo(w * 0.13f, 0);
        path.lineTo(w * 0.5f, 0);
        path.lineTo(0, h * 0.6f); // tapers off at the left edge: no hard end
        path.lineTo(0, h * 0.065f);
        path.close();
        f.setShader(sheenSh);
        c.drawPath(path, f);
        f.setShader(null);
        // (no outline: the body runs to the screen's edges, so the phone's own corners shape it)

        // bezel
        float br = s * 6;
        f.setColor(0x55000000);
        r.set(bezel);
        r.offset(0, s * 0.6f);
        c.drawRoundRect(r, br, br, f);
        f.setShader(bezelSh);
        c.drawRoundRect(bezel, br, br, f);
        f.setShader(null);
        st.setStrokeWidth(Math.max(1, s * 0.35f));
        st.setColor(0x1FFFFFFF);
        c.drawRoundRect(bezel, br, br, st);

        if (markY >= 0) {
            tp.setTextSize(R * 0.13f);
            tp.setLetterSpacing(0.3f);
            Paint.FontMetrics fm = tp.getFontMetrics();
            float base = markY - (fm.ascent + fm.descent) / 2;
            tp.setColor(0x2EFFFFFF);
            c.drawText("SPINBOX", w / 2f + R * 0.03f, base + s * 0.4f, tp);
            tp.setColor(t.wordmark);
            c.drawText("SPINBOX", w / 2f + R * 0.03f, base, tp);
            tp.setLetterSpacing(0);
        }
    }

    /** The glass: a faint reflection across the screen, drawn over its contents. */
    void glass(Canvas c, RectF screen, float rad) {
        c.save();
        path.reset();
        path.addRoundRect(screen, rad, rad, Path.Direction.CW);
        c.clipPath(path);
        float x = screen.left, y = screen.top, w = screen.width(), h = screen.height();
        path.reset();
        path.moveTo(x, y);
        path.lineTo(x + w * 0.62f, y);
        path.lineTo(x + w * 0.2f, y + h);
        path.lineTo(x, y + h);
        path.close();
        f.setColor(0x0EFFFFFF);
        c.drawPath(path, f);
        c.restore();
    }

    /** Start angle (degrees) of each wheel button's quarter. */
    private static float zoneStart(Controller.Btn b) {
        switch (b) {
            case MENU: return -135;
            case NEXT: return -45;
            case PLAY: return 45;
            default: return 135; // PREV
        }
    }

    /** The click wheel: R outer radius, inR inner edge of the ring, C the centre button's radius. */
    void wheel(Canvas c, Theme t, float cx, float cy, float R, float inR, float C, float s,
               Controller.Btn pressed, boolean dragging, double dragAng) {
        boolean neon = neon(t);
        // seat and shadow
        f.setColor(alpha(mix(t.body, t.bodyShadow, 0.4f), 0.6f));
        c.drawCircle(cx, cy, R + s * 1.2f, f);
        f.setColor(0x59000000);
        c.drawCircle(cx, cy + s * 1.5f, R + s * 0.3f, f);
        f.setColor(0x26000000);
        c.drawCircle(cx, cy + s * 2.4f, R + s * 0.8f, f);
        // the dished ring
        f.setShader(dishSh);
        c.drawCircle(cx, cy, R, f);
        f.setShader(null);
        if (pressed != null && pressed != Controller.Btn.SELECT) {
            float a0 = zoneStart(pressed);
            path.reset();
            r.set(cx - R, cy - R, cx + R, cy + R);
            r2.set(cx - inR, cy - inR, cx + inR, cy + inR);
            path.arcTo(r, a0, 90, true);
            path.arcTo(r2, a0 + 90, -90);
            path.close();
            f.setColor(alpha(t.wheelPressed, 0.85f));
            c.drawPath(path, f);
        }
        st.setStrokeWidth(neon ? s * 0.8f : Math.max(1, s * 0.4f));
        st.setColor(neon ? alpha(t.wheelLight, 0.9f) : 0x40FFFFFF);
        c.drawCircle(cx, cy, R - s * 0.4f, st);
        if (neon) {
            st.setStrokeWidth(s * 2);
            st.setColor(alpha(t.wheelLight, 0.25f));
            c.drawCircle(cx, cy, R + s * 0.8f, st);
        }

        // centre button in its well
        f.setColor(mix(t.wheel, t.wheelShadow, 0.6f));
        c.drawCircle(cx, cy, C + s * 0.8f, f);
        if (pressed == Controller.Btn.SELECT) f.setColor(t.wheelPressed);
        else f.setShader(btnSh);
        c.drawCircle(cx, cy, C, f);
        f.setShader(null);
        st.setStrokeWidth(Math.max(1, s * 0.35f));
        st.setColor(0x4DFFFFFF);
        c.drawCircle(cx, cy, C - s * 0.3f, st);

        // labels: engraved (a light copy just below), then the label colour
        float k = R / 118f;
        int shadow = neon ? 0x59000000 : alpha(mix(t.wheel, 0xFFFFFFFF, 0.5f), 0.35f);
        glyphs(c, cx, cy + k, R, k, shadow);
        glyphs(c, cx, cy, R, k, t.wheelLabel);

        if (dragging) {
            float mid = (R + inR) / 2;
            float dx = cx + (float) Math.cos(dragAng) * mid, dy = cy + (float) Math.sin(dragAng) * mid;
            f.setColor(alpha(t.dragDot, 0.3f));
            c.drawCircle(dx, dy, s * 2.6f, f);
            f.setColor(t.dragDot);
            c.drawCircle(dx, dy, s * 1.2f, f);
        }
    }

    /** MENU, previous, next and play/pause, as clean vector shapes (k = units per draft unit). */
    private void glyphs(Canvas c, float cx, float cy, float R, float k, int col) {
        float d = R * 0.68f, bar = 2.6f * k, gh = 6.5f * k;
        f.setColor(col);
        tp.setColor(col);
        tp.setTextSize(13 * k);
        tp.setLetterSpacing(0.12f);
        Paint.FontMetrics fm = tp.getFontMetrics();
        c.drawText("MENU", cx, cy - d - (fm.ascent + fm.descent) / 2, tp);
        tp.setLetterSpacing(0);
        // previous: bar + two triangles pointing left
        float x = cx - d;
        rect(c, x - 10 * k, cy - gh, bar, gh * 2, k);
        tri(c, x, cy - gh, x - 8 * k, cy, x, cy + gh);
        tri(c, x + 8 * k, cy - gh, x, cy, x + 8 * k, cy + gh);
        // next: mirrored
        x = cx + d;
        rect(c, x + 10 * k - bar, cy - gh, bar, gh * 2, k);
        tri(c, x, cy - gh, x + 8 * k, cy, x, cy + gh);
        tri(c, x - 8 * k, cy - gh, x, cy, x - 8 * k, cy + gh);
        // play/pause
        float y = cy + d;
        tri(c, cx - 10 * k, y - gh, cx - 1 * k, y, cx - 10 * k, y + gh);
        rect(c, cx + 2 * k, y - gh, bar, gh * 2, k);
        rect(c, cx + 4 * k + bar, y - gh, bar, gh * 2, k);
    }

    private void rect(Canvas c, float x, float y, float w, float h, float k) {
        r.set(x, y, x + w, y + h);
        c.drawRoundRect(r, k, k, f);
    }

    private void tri(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
        path.reset();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        c.drawPath(path, f);
    }
}
