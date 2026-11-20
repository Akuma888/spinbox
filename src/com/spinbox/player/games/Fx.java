package com.spinbox.player.games;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * Full-resolution drawing for the games. Everything is in logical units: the LCD is 320 wide and
 * W x H tall (H depends on the screen's shape); u is pixels per unit. Text calls take a centre y.
 */
final class Fx {
    static final Typeface BLACK = Typeface.create("sans-serif-black", Typeface.NORMAL);
    static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface COND = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    Canvas c;
    float u = 1, W = 320, H = 240;

    private final Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint ip = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Paint.FontMetrics fm = new Paint.FontMetrics();
    private final Matrix m = new Matrix();
    private Bitmap shaderBmp;
    private BitmapShader shader;

    Fx() {
        f.setStyle(Paint.Style.FILL);
        s.setStyle(Paint.Style.STROKE);
    }

    float p(float v) { return v * u; }

    // ---- colour ----

    static int alpha(int color, float a) {
        a = Math.max(0, Math.min(1, a));
        return (color & 0xFFFFFF) | ((int) (((color >>> 24) & 255) * a) << 24);
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int aa = (a >>> 24) & 255, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = (b >>> 24) & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    private final float[] hsvTmp = new float[3];

    int hsv(float h, float sat, float val) {
        hsvTmp[0] = ((h % 360) + 360) % 360;
        hsvTmp[1] = sat;
        hsvTmp[2] = val;
        return Color.HSVToColor(hsvTmp);
    }

    // ---- shapes ----

    void rect(float x, float y, float w, float h, int color) {
        f.setColor(color);
        c.drawRect(p(x), p(y), p(x + w), p(y + h), f);
    }

    void vgrad(float x, float y, float w, float h, int top, int bottom) {
        f.setColor(0xFFFFFFFF); // shaders take the paint's alpha: keep it opaque
        f.setShader(new LinearGradient(0, p(y), 0, p(y + h), top, bottom, Shader.TileMode.CLAMP));
        c.drawRect(p(x), p(y), p(x + w), p(y + h), f);
        f.setShader(null);
    }

    void round(float x, float y, float w, float h, float rad, int color) {
        f.setColor(color);
        r.set(p(x), p(y), p(x + w), p(y + h));
        c.drawRoundRect(r, p(rad), p(rad), f);
    }

    void roundGrad(float x, float y, float w, float h, float rad, int top, int bottom) {
        f.setColor(0xFFFFFFFF); // shaders take the paint's alpha: keep it opaque
        f.setShader(new LinearGradient(0, p(y), 0, p(y + h), top, bottom, Shader.TileMode.CLAMP));
        r.set(p(x), p(y), p(x + w), p(y + h));
        c.drawRoundRect(r, p(rad), p(rad), f);
        f.setShader(null);
    }

    void roundHGrad(float x, float y, float w, float h, float rad, int left, int right) {
        f.setColor(0xFFFFFFFF); // shaders take the paint's alpha: keep it opaque
        f.setShader(new LinearGradient(p(x), 0, p(x + w), 0, left, right, Shader.TileMode.CLAMP));
        r.set(p(x), p(y), p(x + w), p(y + h));
        c.drawRoundRect(r, p(rad), p(rad), f);
        f.setShader(null);
    }

    void roundStroke(float x, float y, float w, float h, float rad, float width, int color) {
        s.setColor(color);
        s.setStrokeWidth(p(width));
        s.setStrokeCap(Paint.Cap.BUTT);
        r.set(p(x), p(y), p(x + w), p(y + h));
        c.drawRoundRect(r, p(rad), p(rad), s);
    }

    void circle(float x, float y, float rad, int color) {
        f.setColor(color);
        c.drawCircle(p(x), p(y), p(rad), f);
    }

    void ring(float x, float y, float rad, float width, int color) {
        s.setColor(color);
        s.setStrokeWidth(p(width));
        c.drawCircle(p(x), p(y), p(rad), s);
    }

    /** A soft light: colour at the centre fading to nothing at rad. */
    void glow(float x, float y, float rad, int color) {
        if (rad <= 0) return;
        f.setColor(0xFFFFFFFF); // shaders take the paint's alpha: keep it opaque
        f.setShader(new RadialGradient(p(x), p(y), p(rad), color, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(p(x), p(y), p(rad), f);
        f.setShader(null);
    }

    /** A ball with a highlight: lighter towards the top left. */
    void orb(float x, float y, float rad, int color) {
        int light = mix(color, 0xFFFFFFFF, 0.6f), dark = mix(color, 0xFF000000, 0.35f);
        f.setColor(0xFFFFFFFF); // shaders take the paint's alpha: keep it opaque
        f.setShader(new RadialGradient(p(x - rad * 0.35f), p(y - rad * 0.35f), p(rad * 1.4f), light, dark, Shader.TileMode.CLAMP));
        c.drawCircle(p(x), p(y), p(rad), f);
        f.setShader(null);
    }

    void line(float x1, float y1, float x2, float y2, float width, int color) {
        s.setColor(color);
        s.setStrokeWidth(p(width));
        s.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(p(x1), p(y1), p(x2), p(y2), s);
        s.setStrokeCap(Paint.Cap.BUTT);
    }

    /** A neon line: two soft halos under a bright core. */
    void glowLine(float x1, float y1, float x2, float y2, float width, int color) {
        line(x1, y1, x2, y2, width * 3.4f, alpha(color, 0.14f));
        line(x1, y1, x2, y2, width * 2f, alpha(color, 0.32f));
        line(x1, y1, x2, y2, width, color);
    }

    /** An arc of the circle (cx, cy, rad), angles in radians, clockwise from +x. */
    void arc(float cx, float cy, float rad, float start, float sweep, float width, int color, boolean roundCap) {
        s.setColor(color);
        s.setStrokeWidth(p(width));
        s.setStrokeCap(roundCap ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        r.set(p(cx - rad), p(cy - rad), p(cx + rad), p(cy + rad));
        c.drawArc(r, (float) Math.toDegrees(start), (float) Math.toDegrees(sweep), false, s);
        s.setStrokeCap(Paint.Cap.BUTT);
    }

    void glowArc(float cx, float cy, float rad, float start, float sweep, float width, int color) {
        arc(cx, cy, rad, start, sweep, width * 3f, alpha(color, 0.14f), true);
        arc(cx, cy, rad, start, sweep, width * 1.8f, alpha(color, 0.3f), true);
        arc(cx, cy, rad, start, sweep, width, color, true);
    }

    /** A square image with rounded corners (album art). */
    void image(Bitmap b, float x, float y, float w, float h, float rad) {
        if (b == null || b.isRecycled()) return;
        if (b != shaderBmp) {
            shaderBmp = b;
            shader = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        }
        m.setScale(p(w) / b.getWidth(), p(h) / b.getHeight());
        m.postTranslate(p(x), p(y));
        shader.setLocalMatrix(m);
        ip.setShader(shader);
        r.set(p(x), p(y), p(x + w), p(y + h));
        c.drawRoundRect(r, p(rad), p(rad), ip);
        ip.setShader(null);
    }

    // ---- text ----

    float textW(String t, float size, Typeface face) {
        tp.setTypeface(face);
        tp.setTextSize(p(size));
        return tp.measureText(t) / u;
    }

    /** Text with its middle at cy. align: -1 left of x, 0 centred on x, 1 right of x. */
    void text(String t, float x, float cy, float size, int color, Typeface face, int align) {
        if (t == null) return;
        tp.setTypeface(face);
        tp.setTextSize(p(size));
        tp.setColor(color);
        tp.setTextAlign(align < 0 ? Paint.Align.LEFT : align > 0 ? Paint.Align.RIGHT : Paint.Align.CENTER);
        tp.getFontMetrics(fm);
        c.drawText(t, p(x), p(cy) - (fm.ascent + fm.descent) / 2, tp);
    }

    /** Text that shrinks (to 75%) and then gets an ellipsis to fit maxW. */
    void textFit(String t, float x, float cy, float maxW, float size, int color, Typeface face, int align) {
        if (t == null) return;
        float w = textW(t, size, face);
        if (w > maxW) size = Math.max(size * 0.75f, size * maxW / w);
        if (textW(t, size, face) > maxW) {
            while (t.length() > 1 && textW(t + "…", size, face) > maxW) t = t.substring(0, t.length() - 1);
            t = t.trim() + "…";
        }
        text(t, x, cy, size, color, face, align);
    }

    /** Text with a soft drop shadow, for titles over busy backgrounds. */
    void textShadow(String t, float x, float cy, float size, int color, Typeface face, int align) {
        text(t, x + size * 0.04f, cy + size * 0.07f, size, 0x88000000, face, align);
        text(t, x, cy, size, color, face, align);
    }

    /** Text filled with a left-to-right gradient. */
    void textGrad(String t, float x, float cy, float size, int left, int right, Typeface face) {
        float w = textW(t, size, face);
        tp.setShader(new LinearGradient(p(x - w / 2), 0, p(x + w / 2), 0, left, right, Shader.TileMode.CLAMP));
        text(t, x, cy, size, 0xFFFFFFFF, face, 0);
        tp.setShader(null);
    }

    /** Marquee text clipped to (x, x + maxW). */
    void textScroll(String t, float x, float cy, float maxW, float size, int color, Typeface face, long since) {
        float w = textW(t, size, face);
        float off = com.spinbox.player.ui.Hi.marquee(w, maxW, since);
        c.save();
        c.clipRect(p(x), p(cy - size), p(x + maxW), p(cy + size));
        text(t, x - off, cy, size, color, face, -1);
        c.restore();
    }

    // ---- canvas ----

    void save() { c.save(); }
    void restore() { c.restore(); }
    void translate(float x, float y) { c.translate(p(x), p(y)); }
    void rotate(float rad, float x, float y) { c.rotate((float) Math.toDegrees(rad), p(x), p(y)); }
    void clip(float x, float y, float w, float h) { c.clipRect(p(x), p(y), p(x + w), p(y + h)); }
}
