package com.spinbox.player.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;

import java.text.Normalizer;
import java.util.HashMap;

/** Spinbox's own chunky 5x7 bitmap font (uppercase; lowercase is drawn as uppercase). */
public final class PixelFont {
    public static final int W = 5, H = 7, ADV = 6;

    private static final String CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.,:-'!?/&()<>+#\"_*=%[];$@|~{}\\^`";
    private static final int[][] DATA = {
            {0x0E, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11}, // A
            {0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E}, // B
            {0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E}, // C
            {0x1E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x1E}, // D
            {0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F}, // E
            {0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10}, // F
            {0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F}, // G
            {0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11}, // H
            {0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E}, // I
            {0x07, 0x02, 0x02, 0x02, 0x02, 0x12, 0x0C}, // J
            {0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11}, // K
            {0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F}, // L
            {0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11}, // M
            {0x11, 0x11, 0x19, 0x15, 0x13, 0x11, 0x11}, // N
            {0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E}, // O
            {0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10}, // P
            {0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D}, // Q
            {0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11}, // R
            {0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E}, // S
            {0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04}, // T
            {0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E}, // U
            {0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04}, // V
            {0x11, 0x11, 0x11, 0x15, 0x15, 0x15, 0x0A}, // W
            {0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11}, // X
            {0x11, 0x11, 0x11, 0x0A, 0x04, 0x04, 0x04}, // Y
            {0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F}, // Z
            {0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E}, // 0
            {0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E}, // 1
            {0x0E, 0x11, 0x01, 0x02, 0x04, 0x08, 0x1F}, // 2
            {0x1F, 0x02, 0x04, 0x02, 0x01, 0x11, 0x0E}, // 3
            {0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02}, // 4
            {0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E}, // 5
            {0x06, 0x08, 0x10, 0x1E, 0x11, 0x11, 0x0E}, // 6
            {0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08}, // 7
            {0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E}, // 8
            {0x0E, 0x11, 0x11, 0x0F, 0x01, 0x02, 0x0C}, // 9
            {0x00, 0x00, 0x00, 0x00, 0x00, 0x0C, 0x0C}, // .
            {0x00, 0x00, 0x00, 0x00, 0x0C, 0x04, 0x08}, // ,
            {0x00, 0x0C, 0x0C, 0x00, 0x0C, 0x0C, 0x00}, // :
            {0x00, 0x00, 0x00, 0x1F, 0x00, 0x00, 0x00}, // -
            {0x0C, 0x04, 0x08, 0x00, 0x00, 0x00, 0x00}, // '
            {0x04, 0x04, 0x04, 0x04, 0x04, 0x00, 0x04}, // !
            {0x0E, 0x11, 0x01, 0x02, 0x04, 0x00, 0x04}, // ?
            {0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x00}, // /
            {0x0C, 0x12, 0x14, 0x08, 0x15, 0x12, 0x0D}, // &
            {0x02, 0x04, 0x08, 0x08, 0x08, 0x04, 0x02}, // (
            {0x08, 0x04, 0x02, 0x02, 0x02, 0x04, 0x08}, // )
            {0x02, 0x04, 0x08, 0x10, 0x08, 0x04, 0x02}, // <
            {0x08, 0x04, 0x02, 0x01, 0x02, 0x04, 0x08}, // >
            {0x00, 0x04, 0x04, 0x1F, 0x04, 0x04, 0x00}, // +
            {0x0A, 0x0A, 0x1F, 0x0A, 0x1F, 0x0A, 0x0A}, // #
            {0x0A, 0x0A, 0x00, 0x00, 0x00, 0x00, 0x00}, // "
            {0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x1F}, // _
            {0x00, 0x04, 0x15, 0x0E, 0x15, 0x04, 0x00}, // *
            {0x00, 0x00, 0x1F, 0x00, 0x1F, 0x00, 0x00}, // =
            {0x18, 0x19, 0x02, 0x04, 0x08, 0x13, 0x03}, // %
            {0x0E, 0x08, 0x08, 0x08, 0x08, 0x08, 0x0E}, // [
            {0x0E, 0x02, 0x02, 0x02, 0x02, 0x02, 0x0E}, // ]
            {0x00, 0x0C, 0x0C, 0x00, 0x0C, 0x04, 0x08}, // ;
            {0x04, 0x0F, 0x14, 0x0E, 0x05, 0x1E, 0x04}, // $
            {0x0E, 0x11, 0x17, 0x15, 0x17, 0x10, 0x0F}, // @
            {0x04, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04}, // |
            {0x00, 0x00, 0x08, 0x15, 0x02, 0x00, 0x00}, // ~
            {0x02, 0x04, 0x04, 0x08, 0x04, 0x04, 0x02}, // {
            {0x08, 0x04, 0x04, 0x02, 0x04, 0x04, 0x08}, // }
            {0x00, 0x10, 0x08, 0x04, 0x02, 0x01, 0x00}, // backslash
            {0x04, 0x0A, 0x11, 0x00, 0x00, 0x00, 0x00}, // ^
            {0x08, 0x04, 0x02, 0x00, 0x00, 0x00, 0x00}, // `
    };

    private static final Glyph[] GLYPHS = new Glyph[128];
    private static final HashMap<Integer, ColorFilter> FILTERS = new HashMap<>();
    private static final RectF DST = new RectF();

    static {
        for (int i = 0; i < CHARS.length(); i++) GLYPHS[CHARS.charAt(i)] = Glyph.mask(5, DATA[i]);
    }

    private PixelFont() {}

    /** Latin letters and punctuation that have no accent-stripped ASCII form, mapped to pixel-font text. */
    private static final HashMap<Integer, String> LATIN = new HashMap<>();
    static {
        String[][] m = {{"ø", "O"}, {"Ø", "O"}, {"æ", "AE"}, {"Æ", "AE"}, {"œ", "OE"}, {"Œ", "OE"}, {"ß", "SS"},
                {"đ", "D"}, {"Đ", "D"}, {"ð", "D"}, {"Ð", "D"}, {"þ", "TH"}, {"Þ", "TH"}, {"ł", "L"}, {"Ł", "L"},
                {"ı", "I"}, {"‘", "'"}, {"’", "'"}, {"‚", ","}, {"“", "\""}, {"”", "\""}, {"„", "\""}, {"–", "-"},
                {"—", "-"}, {"‐", "-"}, {"…", "..."}, {"•", "*"}, {"·", "."}, {"×", "X"}, {"¡", "!"}, {"¿", "?"},
                {"★", "*"}, {"☆", "*"}, {"♪", "*"}, {"«", "<"}, {"»", ">"}, {"©", "(C)"}, {"®", "(R)"}, {"™", "TM"}};
        for (String[] e : m) LATIN.put(e[0].codePointAt(0), e[1]);
    }

    /**
     * Uppercase. Accented Latin letters lose their accents (É -> E) and map onto the pixel font; other
     * scripts (Japanese, Korean, Cyrillic, ...) are kept as they are and drawn with the fallback font.
     */
    public static String clean(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 128) {
                char c = Character.toUpperCase((char) cp);
                if (c == ' ' || GLYPHS[c] != null) b.append(c);
                else if (Character.isWhitespace(c) || c < 32) b.append(' ');
                else b.append(c);
                continue;
            }
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) { b.append(' '); continue; }
            int type = Character.getType(cp);
            if (type == Character.FORMAT || type == Character.CONTROL) continue; // zero-width joiners, marks of direction
            String sub = LATIN.get(cp);
            if (sub != null) { b.append(sub); continue; }
            String one = new String(Character.toChars(cp));
            String d = Normalizer.normalize(one, Normalizer.Form.NFD);
            char base = d.charAt(0);
            if (base < 128 && Character.isLetter(base)) b.append(Character.toUpperCase(base));
            else b.append(one.toUpperCase(java.util.Locale.ROOT));
        }
        return b.toString();
    }

    /** True if every character has a pixel glyph (else the whole string uses the fallback font). */
    public static boolean pixelOnly(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ' && (c >= 128 || GLYPHS[Character.toUpperCase(c)] == null)) return false;
        }
        return true;
    }

    public static int width(String s) {
        if (s.isEmpty()) return 0;
        if (pixelOnly(s)) return s.length() * ADV - 1;
        return (int) Math.ceil(SYS.measureText(s));
    }

    // ---- fallback for scripts the 5x7 font can't show: the phone's font, painted at full screen resolution ----

    /** Fallback font measured in LCD pixels (9 = about the height of the 7-pixel caps, CJK fits the 10-pixel row). */
    private static final Paint SYS = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint SYS_DRAW = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    static {
        SYS.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        SYS.setTextSize(9f);
        SYS_DRAW.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    }

    /** A line of fallback text recorded while the low-res LCD is drawn, in absolute LCD-bitmap pixels. */
    static final class Overlay {
        String s;
        float x, y, scale;
        int color;
        final android.graphics.RectF clip = new android.graphics.RectF();
    }

    private static final java.util.ArrayList<Overlay> OVERLAYS = new java.util.ArrayList<>();
    private static final android.graphics.Matrix M = new android.graphics.Matrix();
    private static final float[] MV = new float[9];
    private static final android.graphics.Rect CR = new android.graphics.Rect();
    /** Set by DeviceView while it draws the low-res bitmap; fallback text is only collected then. */
    static boolean collecting;

    static void beginOverlays() { OVERLAYS.clear(); collecting = true; }
    static void endOverlays() { collecting = false; }

    @SuppressWarnings("deprecation")
    private static void record(Canvas c, String s, float x, float y, int color, int scale) {
        if (!collecting) return;
        c.getMatrix(M); // a software canvas over the LCD bitmap: translations only
        M.getValues(MV);
        float tx = MV[android.graphics.Matrix.MTRANS_X], ty = MV[android.graphics.Matrix.MTRANS_Y];
        if (!c.getClipBounds(CR)) return;
        Overlay o = new Overlay();
        o.s = s;
        o.x = x + tx;
        o.y = y + ty;
        o.scale = scale;
        o.color = color;
        o.clip.set(CR.left + tx, CR.top + ty, CR.right + tx, CR.bottom + ty);
        OVERLAYS.add(o);
    }

    /** Paint the collected fallback text onto the real screen canvas (LCD pixel -> screen = off + px * k). */
    static void paintOverlays(Canvas real, float offX, float offY, float k) {
        for (Overlay o : OVERLAYS) {
            real.save();
            real.clipRect(offX + o.clip.left * k, offY + o.clip.top * k, offX + o.clip.right * k, offY + o.clip.bottom * k);
            SYS_DRAW.setColor(o.color);
            SYS_DRAW.setTextSize(9f * o.scale * k);
            real.drawText(o.s, offX + o.x * k, offY + (o.y + 7.4f * o.scale) * k, SYS_DRAW);
            real.restore();
        }
    }

    static ColorFilter filter(int color) {
        ColorFilter f = FILTERS.get(color);
        if (f == null) {
            f = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
            FILTERS.put(color, f);
        }
        return f;
    }

    public static void draw(Canvas c, String s, float x, float y, int color, int scale, Paint p) {
        if (!pixelOnly(s)) { record(c, s, x, y, color, scale); return; }
        p.setColorFilter(filter(color));
        float cx = x;
        for (int i = 0; i < s.length(); i++) {
            char ch = Character.toUpperCase(s.charAt(i));
            if (ch != ' ') {
                Glyph g = ch < 128 ? GLYPHS[ch] : null;
                if (g == null) g = GLYPHS['?'];
                if (scale == 1) c.drawBitmap(g.bmp, cx, y, p);
                else {
                    DST.set(cx, y, cx + W * scale, y + H * scale);
                    c.drawBitmap(g.bmp, null, DST, p);
                }
            }
            cx += ADV * scale;
        }
        p.setColorFilter(null);
    }
}
