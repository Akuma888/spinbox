# Builds Spinbox's launcher icon from art\icon_source.png (1254x1254, opaque, black corners):
#   1. cuts out the rounded-square bezel,
#   2. gives it a nostalgic look (faded warm grade, lifted blacks, soft glow, light leak, vignette, grain),
#   3. writes art\icon_master.png, the adaptive-icon foreground and the legacy icons into res\.
param([string]$Source = "$PSScriptRoot\..\art\icon_source.png")
$ErrorActionPreference = 'Stop'
$root = Resolve-Path "$PSScriptRoot\.."
Add-Type -AssemblyName System.Drawing
Add-Type -ReferencedAssemblies System.Drawing -TypeDefinition @'
using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;

public static class Nostalgia {
    static float Clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }
    static float Smooth(float a, float b, float x) { float t = Clamp((x - a) / (b - a)); return t * t * (3 - 2 * t); }

    // Separable box blur, run 3 times ~ gaussian.
    static float[] Blur(float[] src, int w, int h, int r) {
        float[] a = (float[])src.Clone(), b = new float[a.Length];
        for (int pass = 0; pass < 3; pass++) {
            for (int y = 0; y < h; y++) {
                float acc = 0; int n = 0;
                for (int x = -r; x < w; x++) {
                    int xa = x + r; if (xa < w) { acc += a[y * w + xa]; n++; }
                    int xr = x - r - 1; if (xr >= 0) { acc -= a[y * w + xr]; n--; }
                    if (x >= 0) b[y * w + x] = acc / n;
                }
            }
            for (int x = 0; x < w; x++) {
                float acc = 0; int n = 0;
                for (int y = -r; y < h; y++) {
                    int ya = y + r; if (ya < h) { acc += b[ya * w + x]; n++; }
                    int yr = y - r - 1; if (yr >= 0) { acc -= b[yr * w + x]; n--; }
                    if (y >= 0) a[y * w + x] = acc / n;
                }
            }
        }
        return a;
    }

    // Coverage of the rounded square (x0,y0)-(x1,y1) with corner radius R, antialiased over ~1.5px.
    static float Mask(float x, float y, float x0, float y0, float x1, float y1, float R) {
        float cx = Math.Max(x0 + R, Math.Min(x1 - R, x)), cy = Math.Max(y0 + R, Math.Min(y1 - R, y));
        float d = (float)Math.Sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy));
        float edge = (x < x0 + R || x > x1 - R) && (y < y0 + R || y > y1 - R) ? R - d
                   : Math.Min(Math.Min(x - x0, x1 - x), Math.Min(y - y0, y1 - y));
        return Clamp(edge / 1.5f + 0.5f);
    }

    public static Bitmap Make(Bitmap src) {
        int w = src.Width, h = src.Height, n = w * h;
        var rect = new Rectangle(0, 0, w, h);
        var bd = src.LockBits(rect, ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
        int[] px = new int[n]; Marshal.Copy(bd.Scan0, px, 0, n); src.UnlockBits(bd);
        float[] R = new float[n], G = new float[n], B = new float[n];
        for (int i = 0; i < n; i++) { R[i] = ((px[i] >> 16) & 255) / 255f; G[i] = ((px[i] >> 8) & 255) / 255f; B[i] = (px[i] & 255) / 255f; }

        // glow: blurred highlights added back (the bars, logo and wheel bloom a little, like an old screen)
        float[] hr = new float[n], hg = new float[n], hb = new float[n];
        for (int i = 0; i < n; i++) {
            float l = 0.299f * R[i] + 0.587f * G[i] + 0.114f * B[i], k = Smooth(0.45f, 0.95f, Math.Max(l, B[i] * 0.9f));
            hr[i] = R[i] * k; hg[i] = G[i] * k; hb[i] = B[i] * k;
        }
        int br = Math.Max(2, w / 70);
        hr = Blur(hr, w, h, br); hg = Blur(hg, w, h, br); hb = Blur(hb, w, h, br);

        var rnd = new Random(1985);
        float S = w / 1254f;
        int[] outPx = new int[n];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int i = y * w + x;
            float r = R[i] + 0.38f * hr[i], g = G[i] + 0.38f * hg[i], b = B[i] + 0.38f * hb[i];
            // faded, warm grade: a little less saturation, warmer highlights, lifted (brownish) blacks
            float l = 0.299f * r + 0.587f * g + 0.114f * b;
            r = l + (r - l) * 0.86f; g = l + (g - l) * 0.86f; b = l + (b - l) * 0.86f;
            r *= 1.06f; g *= 1.01f; b *= 0.94f;
            float sh = 1 - Clamp(l * 1.6f);
            r = 0.055f + r * 0.90f + 0.040f * sh; g = 0.045f + g * 0.90f + 0.028f * sh; b = 0.050f + b * 0.88f + 0.020f * sh;
            // warm light leak from the top-left corner
            float lx = x / (float)w - 0.08f, ly = y / (float)h - 0.04f;
            float leak = (1 - Smooth(0f, 0.62f, (float)Math.Sqrt(lx * lx + ly * ly))) * 0.30f;
            r = 1 - (1 - r) * (1 - leak * 1.00f); g = 1 - (1 - g) * (1 - leak * 0.58f); b = 1 - (1 - b) * (1 - leak * 0.26f);
            // soft vignette
            float vx = x / (float)w - 0.5f, vy = y / (float)h - 0.5f;
            float v = 1 - 0.30f * Smooth(0.30f, 0.75f, (float)Math.Sqrt(vx * vx + vy * vy));
            r *= v; g *= v; b *= v;
            // film grain
            float gr = ((float)rnd.NextDouble() + (float)rnd.NextDouble() - 1f) * 0.045f;
            r += gr; g += gr; b += gr;
            float a = Mask(x + 0.5f, y + 0.5f, 2 * S, 4 * S, 1251 * S, 1249 * S, 285 * S);
            outPx[i] = ((int)(a * 255 + 0.5f) << 24) | ((int)(Clamp(r) * 255 + 0.5f) << 16)
                     | ((int)(Clamp(g) * 255 + 0.5f) << 8) | (int)(Clamp(b) * 255 + 0.5f);
        }
        var dst = new Bitmap(w, h, PixelFormat.Format32bppArgb);
        var dd = dst.LockBits(rect, ImageLockMode.WriteOnly, PixelFormat.Format32bppArgb);
        Marshal.Copy(outPx, 0, dd.Scan0, n); dst.UnlockBits(dd);
        return dst;
    }

    // The art scaled to 'art' px, centred on a transparent 'size' px canvas.
    public static Bitmap Place(Bitmap m, int size, int art) {
        var b = new Bitmap(size, size, PixelFormat.Format32bppArgb);
        using (var g = Graphics.FromImage(b)) {
            g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
            g.PixelOffsetMode = System.Drawing.Drawing2D.PixelOffsetMode.HighQuality;
            g.CompositingQuality = System.Drawing.Drawing2D.CompositingQuality.HighQuality;
            int o = (size - art) / 2;
            using (var ia = new ImageAttributes()) {
                ia.SetWrapMode(System.Drawing.Drawing2D.WrapMode.TileFlipXY);
                g.DrawImage(m, new Rectangle(o, o, art, art), 0, 0, m.Width, m.Height, GraphicsUnit.Pixel, ia);
            }
        }
        return b;
    }
}
'@

$src = [Drawing.Bitmap]::FromFile((Resolve-Path $Source))
$master = [Nostalgia]::Make($src)
$src.Dispose()
New-Item -ItemType Directory -Force "$root\art" | Out-Null
$master.Save("$root\art\icon_master.png", [Drawing.Imaging.ImageFormat]::Png)

# Adaptive icon: 108dp foreground; the mask shows the middle ~72dp, so the art is 74dp (bezel just inside).
# Legacy icon (launchers without adaptive support): the art at 48dp.
$dens = [ordered]@{ 'mdpi' = 1.0; 'hdpi' = 1.5; 'xhdpi' = 2.0; 'xxhdpi' = 3.0; 'xxxhdpi' = 4.0 }
foreach ($d in $dens.Keys) {
    $k = $dens[$d]
    $dir = "$root\res\mipmap-$d"
    New-Item -ItemType Directory -Force $dir | Out-Null
    $fg = [Nostalgia]::Place($master, [int](108 * $k), [int](74 * $k))
    $fg.Save("$dir\ic_launcher_foreground.png", [Drawing.Imaging.ImageFormat]::Png); $fg.Dispose()
    $lg = [Nostalgia]::Place($master, [int](48 * $k), [int](46 * $k))
    $lg.Save("$dir\ic_launcher.png", [Drawing.Imaging.ImageFormat]::Png); $lg.Dispose()
}
$master.Dispose()
"icon written"
