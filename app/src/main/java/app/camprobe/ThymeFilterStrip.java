package app.camprobe;

import android.graphics.Bitmap;

/**
 * Reusable CPU helpers for the on-demand filter strip: one 144px centre-cropped ungraded
 * thumbnail and small preview renders that reuse the exact built-in matrices and .cube
 * trilinear interpolation used by GPU preview / JPEG baking. No camera or sampling work here.
 */
final class ThymeFilterStrip {
    static final int THUMB_SIZE = 144;

    private ThymeFilterStrip() {}

    private static int clamp8(float v) {
        if (!(v > 0f)) return 0;
        if (v >= 255f) return 255;
        return (int) (v + 0.5f);
    }

    private static int clamp255(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

    /** Box-filtered centre square downsample into a caller-owned 144x144 ARGB buffer. */
    static void downsampleCenterSquare(int[] src, int srcW, int srcH, int[] dst) {
        if (src == null || dst == null || dst.length < THUMB_SIZE * THUMB_SIZE || srcW <= 0 || srcH <= 0 || src.length < srcW * srcH)
            throw new IllegalArgumentException("thumbnail buffers invalid");
        int crop = Math.min(srcW, srcH);
        int cropX = (srcW - crop) / 2, cropY = (srcH - crop) / 2;
        int o = 0;
        for (int dy = 0; dy < THUMB_SIZE; dy++) {
            int y0 = cropY + dy * crop / THUMB_SIZE;
            int y1 = Math.max(y0 + 1, cropY + (dy + 1) * crop / THUMB_SIZE);
            if (y1 > cropY + crop) y1 = cropY + crop;
            for (int dx = 0; dx < THUMB_SIZE; dx++) {
                int x0 = cropX + dx * crop / THUMB_SIZE;
                int x1 = Math.max(x0 + 1, cropX + (dx + 1) * crop / THUMB_SIZE);
                if (x1 > cropX + crop) x1 = cropX + crop;
                int rr = 0, gg = 0, bb = 0, nn = 0;
                for (int y = y0; y < y1; y++) {
                    int row = y * srcW;
                    for (int x = x0; x < x1; x++) {
                        int c = src[row + x];
                        rr += (c >> 16) & 255; gg += (c >> 8) & 255; bb += c & 255; nn++;
                    }
                }
                if (nn == 0) nn = 1;
                dst[o++] = 0xFF000000 | ((rr / nn) << 16) | ((gg / nn) << 8) | (bb / nn);
            }
        }
    }

    static float[] finalMatrix(String look, int intensity) {
        float[] base = ThymeLooks.lookColorMatrix(look);
        return base == null ? null : ThymeLooks.interpolateMatrix(base, intensity);
    }

    private static void applyMatrixPixel(int[] base, int[] out, float[] m) {
        for (int i = 0; i < base.length; i++) {
            int c = base[i];
            float r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            float nr = m[0] * r + m[1] * g + m[2] * b + m[3] * 255f + m[4];
            float ng = m[5] * r + m[6] * g + m[7] * b + m[8] * 255f + m[9];
            float nb = m[10] * r + m[11] * g + m[12] * b + m[13] * 255f + m[14];
            out[i] = (c & 0xFF000000) | (clamp8(nr) << 16) | (clamp8(ng) << 8) | clamp8(nb);
        }
    }

    private static float trilinear(ThymeCube cube, float rr, float gg, float bb, int channel) {
        int n = cube.size;
        float tr = (rr / 255f - cube.domainMin[0]) / (cube.domainMax[0] - cube.domainMin[0]);
        float tg = (gg / 255f - cube.domainMin[1]) / (cube.domainMax[1] - cube.domainMin[1]);
        float tb = (bb / 255f - cube.domainMin[2]) / (cube.domainMax[2] - cube.domainMin[2]);
        tr = Math.max(0f, Math.min(1f, tr)); tg = Math.max(0f, Math.min(1f, tg)); tb = Math.max(0f, Math.min(1f, tb));
        float pr = tr * (n - 1), pg = tg * (n - 1), pb = tb * (n - 1);
        int r0 = (int) pr, g0 = (int) pg, b0 = (int) pb;
        int r1 = Math.min(r0 + 1, n - 1), g1 = Math.min(g0 + 1, n - 1), b1 = Math.min(b0 + 1, n - 1);
        float fr = pr - r0, fg = pg - g0, fb = pb - b0;
        float[] v = cube.values;
        int i000 = ((b0 * n + g0) * n + r0) * 3 + channel;
        int i100 = ((b0 * n + g0) * n + r1) * 3 + channel;
        int i010 = ((b0 * n + g1) * n + r0) * 3 + channel;
        int i110 = ((b0 * n + g1) * n + r1) * 3 + channel;
        int i001 = ((b1 * n + g0) * n + r0) * 3 + channel;
        int i101 = ((b1 * n + g0) * n + r1) * 3 + channel;
        int i011 = ((b1 * n + g1) * n + r0) * 3 + channel;
        int i111 = ((b1 * n + g1) * n + r1) * 3 + channel;
        float c00 = v[i000] + (v[i100] - v[i000]) * fr;
        float c10 = v[i010] + (v[i110] - v[i010]) * fr;
        float c01 = v[i001] + (v[i101] - v[i001]) * fr;
        float c11 = v[i011] + (v[i111] - v[i011]) * fr;
        return (c00 + (c10 - c00) * fg) + ((c01 + (c11 - c01) * fg) - (c00 + (c10 - c00) * fg)) * fb;
    }

    private static void applyCubePixel(int[] base, int[] out, ThymeCube cube, int intensity) {
        float t = ThymeSettings.normalizeLookIntensity(intensity) / 100f;
        for (int i = 0; i < base.length; i++) {
            int c = base[i];
            float r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
            float gr = clamp8(trilinear(cube, r, g, b, 0) * 255f);
            float gg = clamp8(trilinear(cube, r, g, b, 1) * 255f);
            float gb = clamp8(trilinear(cube, r, g, b, 2) * 255f);
            out[i] = (c & 0xFF000000) | (clamp8(r + (gr - r) * t) << 16) | (clamp8(g + (gg - g) * t) << 8) | clamp8(b + (gb - b) * t);
        }
    }

    /** Renders one ungraded base into caller-owned output; never mutates the base pixels. */
    static void applyLook(int[] base, int[] out, String look, int intensity, ThymeCube cube) {
        if (base == null || out == null || out.length < base.length) throw new IllegalArgumentException("preview buffers invalid");
        int t = ThymeSettings.normalizeLookIntensity(intensity);
        if (t == 0 || ThymeSettings.LOOK_OFF.equals(look)) { System.arraycopy(base, 0, out, 0, base.length); return; }
        if (ThymeSettings.LOOK_CUSTOM.equals(look)) {
            if (cube == null) { System.arraycopy(base, 0, out, 0, base.length); return; }
            applyCubePixel(base, out, cube, t); return;
        }
        float[] m = finalMatrix(look, t);
        if (m == null) { System.arraycopy(base, 0, out, 0, base.length); return; }
        applyMatrixPixel(base, out, m);
    }

    /** Copies one immutable small-base pixel snapshot; caller may render off-lock from this array. */
    static int[] snapshotPixels(Bitmap base) {
        if (base == null || base.isRecycled()) return null;
        int w = base.getWidth(), h = base.getHeight();
        if (w <= 0 || h <= 0 || w * h > 512 * 512) throw new IllegalArgumentException("preview base must be a small thumbnail");
        int[] in = new int[w * h];
        base.getPixels(in, 0, w, 0, 0, w, h);
        return in;
    }

    /** Renders a previously snapshotted ungraded base into a new small bitmap. Thread-safe. */
    static Bitmap renderPreviewPixels(int[] in, int w, int h, String look, int intensity, ThymeCube cube) {
        if (in == null || w <= 0 || h <= 0 || in.length < w * h || w * h > 512 * 512)
            throw new IllegalArgumentException("preview pixels invalid");
        int[] out = new int[w * h];
        applyLook(in, out, look, intensity, cube);
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bm.setPixels(out, 0, w, 0, 0, w, h);
        return bm;
    }

    /** Batch B helper: returns a new small ARGB bitmap with the requested look/intensity; base is not recycled. */
    static Bitmap renderPreview(Bitmap base, String look, int intensity, ThymeCube cube) {
        int w = base == null ? 0 : base.getWidth(), h = base == null ? 0 : base.getHeight();
        int[] in = snapshotPixels(base);
        if (in == null) return null;
        return renderPreviewPixels(in, w, h, look, intensity, cube);
    }
}
