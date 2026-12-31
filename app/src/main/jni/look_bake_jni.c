/*
 * Thyme108 v1.1.0 Batch A - in-place NV21 look bake core; v1.3.0 adds film grain.
 *
 * The Java caller owns a freshly copied full-size NV21 buffer from doCapture(). This core never
 * allocates a frame-sized scratch buffer: worker threads own disjoint 2x2 chroma blocks and rewrite
 * the same bytes. YUV -> RGB is full-range BT.601, matching Android YuvImage. Matrix mode receives
 * an already intensity-interpolated 4x5 ColorMatrix; cube mode evaluates the .cube trilinear
 * (red fastest, green, blue) and mixes graded RGB with original RGB by intensity. Output chroma is
 * the rounded average of the four graded pixels in each 2x2 block. No heap objects are created.
 *
 * v1.3.0 film grain:
 *  - mode 2 (grain_y): pure Y-plane fast path. Only luma bytes are rewritten; U/V are never read
 *    or written and no YUV<->RGB conversion happens.
 *  - mode 0/1 fused: grade_pixel computes oy, then adds the same luma delta before quantisation.
 *  - Non-periodic two-layer softened value noise: float lattice hash + smoothstep interpolation,
 *    each layer rotated by an irrational angle with coprime lattice offsets. No tile table.
 *  - Short-edge normalised frequencies: both ~1080p preview and 12032x9024 JPEG use cells as a
 *    fraction of min(width,height).
 *  - Asymmetric BT.601 Y weight: smooth shadow rise, midtone plateau, fast highlight roll-off.
 *  - Zero-mean: hash values are symmetric around zero and every layer's lattice table is DC
 *    centred at build time (mean removed), so the additive delta carries no exposure bias; the
 *    delta is clamped only by the final 0..255 quantiser.
 */
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <pthread.h>
#include <unistd.h>
#include <time.h>
#include <android/log.h>

#define BAKE_TAG "THYME_LOOK_BAKE"
#define BAKE_MAX_THREADS 8
#define BAKE_MAX_SIZE 33

#define GRAIN_LAYERS 2
#define GRAIN_LATTICE_BIAS 1024.0f

typedef struct {
    float freq;
    float ca, sa;
    float offx, offy;
    float weight;
    float salt;
    int ixMin, iyMin, tw, th;
    float *table;
} GrainLayer;

typedef struct {
    int strength; /* 1 weak, 2 strong */
    int size;     /* 0 fine, 1 coarse */
    uint32_t seed;
    float seedf;
    float amp;
    float mean;
    int shortSide;
    float weightLut[256];
    GrainLayer layers[GRAIN_LAYERS];
} GrainField;

typedef struct {
    uint8_t *nv;
    int w, h;
    int mode; /* 0 matrix, 1 cube, 2 grain_y */
    float matrix[20];
    const float *lut;
    int lutSize;
    float dmin[3], invSpan[3];
    float intensity;
    int grainStrength;
    int grainSize;
    uint32_t grainSeed;
    GrainField grain;
    volatile int nextRow;
} BakeJob;

static inline uint64_t bake_now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
}

static inline float clamp01(float v) {
    return v < 0.f ? 0.f : (v > 1.f ? 1.f : v);
}

static inline uint8_t to_u8(float v) {
    if (!(v > 0.f)) return 0;
    if (v >= 255.f) return 255;
    return (uint8_t)(v + 0.5f);
}

/* ---------------- v1.3.0 film grain: shared mathematical model ---------------- */

static inline float grain_fract(float v) {
    return v - floorf(v);
}

/*
 * Float-only hash (no uint: AGSL on API 33 rejects the uint type). The same arithmetic is
 * mirrored in GRAIN_AGSL; input coordinates are small positive lattice indices (<= ~4000), so
 * highp float keeps exact integer inputs and a stable fractional result on CPU and GPU.
 */
static inline float grain_hashf(float x, float y, float s) {
    /* Seed only rotates fractional offsets before the Hoskins-style mix; keeping operands O(1)
     * avoids float precision collapse for large random seeds. */
    float px = grain_fract(x * 0.1031f + grain_fract(s * 12.9898f));
    float py = grain_fract(y * 0.1031f + grain_fract(s * 78.233f));
    float pz = grain_fract((x + y) * 0.1031f + grain_fract(s * 37.719f));
    float d = px * (py + 33.33f) + py * (pz + 33.33f) + pz * (px + 33.33f);
    px += d; py += d; pz += d;
    return grain_fract((px + py) * pz);
}

/* Symmetric value in [-1,1]. */
static inline float grain_lattice_value(int ix, int iy, float seedf) {
    return 2.0f * grain_hashf((float)ix, (float)iy, seedf) - 1.0f;
}

static inline float grain_fade(float t) {
    return t * t * (3.0f - 2.0f * t);
}

/* Asymmetric perceptual weight on BT.601 Y in [0,1]: zero at black, plateau 0.16..0.76, zero at >=0.90. */
static inline float grain_weight(float y) {
    if (!(y > 0.f) || y >= 1.f) return 0.f;
    float sh = y * (1.0f / 0.18f);
    if (sh > 1.f) sh = 1.f;
    sh = sh * sh * (3.0f - 2.0f * sh);
    float hi = (y - 0.74f) * (1.0f / 0.16f);
    if (hi < 0.f) hi = 0.f;
    if (hi > 1.f) hi = 1.f;
    hi = hi * hi * (3.0f - 2.0f * hi);
    return sh * (1.f - hi);
}

/* Strength x size amplitude in 8-bit luma levels at the midtone plateau. Mirrored in GRAIN_AGSL. */
static inline float grain_amp_for(int strength, int size) {
    if (strength == 1) return size == 1 ? 4.2f : 4.0f;
    if (strength == 2) return size == 1 ? 10.0f : 9.5f;
    return 0.f;
}

static inline float grain_u(const GrainLayer *l, float x, float y, float invShort) {
    return ((x * l->ca - y * l->sa) * invShort * l->freq) + l->offx + GRAIN_LATTICE_BIAS;
}

static inline float grain_v(const GrainLayer *l, float x, float y, float invShort) {
    return ((x * l->sa + y * l->ca) * invShort * l->freq) + l->offy + GRAIN_LATTICE_BIAS;
}

static void grain_free(GrainField *g) {
    for (int k = 0; k < GRAIN_LAYERS; k++) {
        if (g->layers[k].table) { free(g->layers[k].table); g->layers[k].table = NULL; }
    }
}

/* Builds two small lattice tables (bounded by the layer frequency, independent of frame size). */
static int grain_prepare(BakeJob *job) {
    GrainField *g = &job->grain;
    memset(g, 0, sizeof(*g));
    if (job->grainStrength <= 0) return 0;
    if (job->grainStrength < 1 || job->grainStrength > 2) return -1;
    if (job->grainSize < 0 || job->grainSize > 1) return -1;
    g->strength = job->grainStrength;
    g->size = job->grainSize;
    g->seed = job->grainSeed;
    g->seedf = (float)(g->seed & 0xFFFFFFu) * (1.0f / 16777216.0f);
    g->amp = grain_amp_for(g->strength, g->size);
    g->shortSide = job->w < job->h ? job->w : job->h;
    for (int i = 0; i < 256; i++) g->weightLut[i] = grain_weight((float)i * (1.f / 255.f));
    float f1 = g->size == 0 ? 340.0f : 170.0f;
    float f2 = g->size == 0 ? 590.0f : 295.0f;
    /* layer 0: +0.34 rad, layer 1: -0.62 rad. Angles/offsets/salts are fixed and mirrored in AGSL. */
    GrainLayer *l0 = &g->layers[0];
    l0->freq = f1; l0->ca = 0.94275467f; l0->sa = 0.33348709f;
    l0->offx = 11.3f; l0->offy = 47.9f; l0->weight = 0.78f; l0->salt = 0.0f;
    GrainLayer *l1 = &g->layers[1];
    l1->freq = f2; l1->ca = 0.81387846f; l1->sa = -0.58103516f;
    l1->offx = 73.7f; l1->offy = 19.1f; l1->weight = 0.30f; l1->salt = 0.61803399f;
    float invShort = 1.0f / (float)g->shortSide;
    float corners[4][2] = {{0.f, 0.f}, {(float)job->w, 0.f}, {0.f, (float)job->h}, {(float)job->w, (float)job->h}};
    for (int k = 0; k < GRAIN_LAYERS; k++) {
        GrainLayer *l = &g->layers[k];
        float umin = 1e30f, umax = -1e30f, vmin = 1e30f, vmax = -1e30f;
        for (int c = 0; c < 4; c++) {
            float u = grain_u(l, corners[c][0], corners[c][1], invShort);
            float v = grain_v(l, corners[c][0], corners[c][1], invShort);
            if (u < umin) umin = u; if (u > umax) umax = u;
            if (v < vmin) vmin = v; if (v > vmax) vmax = v;
        }
        l->ixMin = (int)floorf(umin) - 1;
        l->iyMin = (int)floorf(vmin) - 1;
        int ixMax = (int)floorf(umax) + 2;
        int iyMax = (int)floorf(vmax) + 2;
        l->tw = ixMax - l->ixMin + 1;
        l->th = iyMax - l->iyMin + 1;
        if (l->tw <= 2 || l->th <= 2 || l->tw > 8192 || l->th > 8192) { grain_free(g); return -1; }
        size_t count = (size_t)l->tw * (size_t)l->th;
        l->table = (float *)malloc(count * sizeof(float));
        if (!l->table) { grain_free(g); return -1; }
        float layerSeed = g->seedf + l->salt;
        for (int iy = l->iyMin; iy <= iyMax; iy++) {
            float *row = l->table + (size_t)(iy - l->iyMin) * (size_t)l->tw;
            for (int ix = l->ixMin; ix <= ixMax; ix++) {
                row[ix - l->ixMin] = grain_lattice_value(ix, iy, layerSeed);
            }
        }
        /* Remove lattice DC so each layer is exactly zero-mean by construction. */
        double sum = 0.0;
        for (size_t i = 0; i < count; i++) sum += (double)l->table[i];
        float dc = (float)(sum / (double)count);
        for (size_t i = 0; i < count; i++) l->table[i] -= dc;
    }
    return 0;
}

static inline float grain_noise(const BakeJob *job, int x, int y) {
    const GrainField *g = &job->grain;
    float px = (float)x + 0.5f, py = (float)y + 0.5f;
    float invShort = 1.0f / (float)g->shortSide;
    float sum = 0.f;
    for (int k = 0; k < GRAIN_LAYERS; k++) {
        const GrainLayer *l = &g->layers[k];
        float u = grain_u(l, px, py, invShort);
        float v = grain_v(l, px, py, invShort);
        /* u,v are strictly positive (lattice bias + offsets), so truncation equals floor. */
        int ix = (int)u, iy = (int)v;
        float fu = (float)ix, fv = (float)iy;
        float sx = grain_fade(u - fu), sy = grain_fade(v - fv);
        int ox = ix - l->ixMin, oy = iy - l->iyMin;
        if (ox < 0) ox = 0; if (ox > l->tw - 2) ox = l->tw - 2;
        if (oy < 0) oy = 0; if (oy > l->th - 2) oy = l->th - 2;
        const float *t = l->table + (size_t)oy * (size_t)l->tw + (size_t)ox;
        float a = t[0], b = t[1], c = t[l->tw], d = t[l->tw + 1];
        float top = a + (b - a) * sx;
        float bot = c + (d - c) * sx;
        sum += l->weight * (top + (bot - top) * sy);
    }
    return sum;
}

static inline float grain_layer_sample(const GrainLayer *l, float u, float v) {
    int ix = (int)u, iy = (int)v;
    float sx = grain_fade(u - (float)ix), sy = grain_fade(v - (float)iy);
    int ox = ix - l->ixMin, oy = iy - l->iyMin;
    if (ox < 0) ox = 0; if (ox > l->tw - 2) ox = l->tw - 2;
    if (oy < 0) oy = 0; if (oy > l->th - 2) oy = l->th - 2;
    const float *t = l->table + (size_t)oy * (size_t)l->tw + (size_t)ox;
    float a = t[0], b = t[1], c = t[l->tw], d = t[l->tw + 1];
    float top = a + (b - a) * sx;
    float bot = c + (d - c) * sx;
    return top + (bot - top) * sy;
}

static inline float grain_delta(const BakeJob *job, int x, int y, float oyf) {
    if (job->grainStrength <= 0) return 0.f;
    float w = grain_weight(oyf * (1.f / 255.f));
    if (w <= 0.f) return 0.f;
    return job->grain.amp * w * (grain_noise(job, x, y) - job->grain.mean);
}

/* ---------------- existing colour grade + fused grain ---------------- */

static inline void yuv_to_rgb(int y, int u, int v, float *r, float *g, float *b) {
    float fy = (float)y;
    float fu = (float)(u - 128);
    float fv = (float)(v - 128);
    *r = clamp01((fy + 1.402f * fv) * (1.f / 255.f));
    *g = clamp01((fy - 0.344136f * fu - 0.714136f * fv) * (1.f / 255.f));
    *b = clamp01((fy + 1.772f * fu) * (1.f / 255.f));
}

static inline float lut_channel(const BakeJob *job, float r, float g, float b, int channel) {
    const int n = job->lutSize;
    float tr = clamp01((r - job->dmin[0]) * job->invSpan[0]);
    float tg = clamp01((g - job->dmin[1]) * job->invSpan[1]);
    float tb = clamp01((b - job->dmin[2]) * job->invSpan[2]);
    float pr = tr * (float)(n - 1), pg = tg * (float)(n - 1), pb = tb * (float)(n - 1);
    int r0 = (int)pr, g0 = (int)pg, b0 = (int)pb;
    int r1 = r0 + 1 < n ? r0 + 1 : n - 1;
    int g1 = g0 + 1 < n ? g0 + 1 : n - 1;
    int b1 = b0 + 1 < n ? b0 + 1 : n - 1;
    float fr = pr - (float)r0, fg = pg - (float)g0, fb = pb - (float)b0;
    const float *v = job->lut;
    size_t i000 = (((size_t)b0 * n + g0) * n + r0) * 3u + (size_t)channel;
    size_t i100 = (((size_t)b0 * n + g0) * n + r1) * 3u + (size_t)channel;
    size_t i010 = (((size_t)b0 * n + g1) * n + r0) * 3u + (size_t)channel;
    size_t i110 = (((size_t)b0 * n + g1) * n + r1) * 3u + (size_t)channel;
    size_t i001 = (((size_t)b1 * n + g0) * n + r0) * 3u + (size_t)channel;
    size_t i101 = (((size_t)b1 * n + g0) * n + r1) * 3u + (size_t)channel;
    size_t i011 = (((size_t)b1 * n + g1) * n + r0) * 3u + (size_t)channel;
    size_t i111 = (((size_t)b1 * n + g1) * n + r1) * 3u + (size_t)channel;
    float c00 = v[i000] + (v[i100] - v[i000]) * fr;
    float c10 = v[i010] + (v[i110] - v[i010]) * fr;
    float c01 = v[i001] + (v[i101] - v[i001]) * fr;
    float c11 = v[i011] + (v[i111] - v[i011]) * fr;
    float c0 = c00 + (c10 - c00) * fg;
    float c1 = c01 + (c11 - c01) * fg;
    return c0 + (c1 - c0) * fb;
}

static inline void grade_pixel(const BakeJob *job, int x, int y, int yin, int u, int v,
                               uint8_t *oy, uint8_t *ou, uint8_t *ov) {
    float r, g, b;
    yuv_to_rgb(yin, u, v, &r, &g, &b);
    float gr, gg, gb;
    if (job->mode == 0) {
        const float *m = job->matrix;
        gr = clamp01(m[0] * r + m[1] * g + m[2] * b + m[3] + m[4] * (1.f / 255.f));
        gg = clamp01(m[5] * r + m[6] * g + m[7] * b + m[8] + m[9] * (1.f / 255.f));
        gb = clamp01(m[10] * r + m[11] * g + m[12] * b + m[13] + m[14] * (1.f / 255.f));
    } else {
        float lr = clamp01(lut_channel(job, r, g, b, 0));
        float lg = clamp01(lut_channel(job, r, g, b, 1));
        float lb = clamp01(lut_channel(job, r, g, b, 2));
        float t = job->intensity;
        gr = r + (lr - r) * t;
        gg = g + (lg - g) * t;
        gb = b + (lb - b) * t;
    }
    /* Grade outputs are normalized [0,1]; RGB->YUV coefficients below are in 8-bit units. */
    float r8 = gr * 255.f, g8 = gg * 255.f, b8 = gb * 255.f;
    float oyf = 0.299f * r8 + 0.587f * g8 + 0.114f * b8;
    float ouf = -0.168736f * r8 - 0.331264f * g8 + 0.5f * b8 + 128.f;
    float ovf = 0.5f * r8 - 0.418688f * g8 - 0.081312f * b8 + 128.f;
    /* v1.3.0: fused luminance grain after the colour grade, one traversal, no extra frame buffer. */
    oyf += grain_delta(job, x, y, oyf);
    *oy = to_u8(oyf);
    *ou = to_u8(ouf);
    *ov = to_u8(ovf);
}

static void *bake_worker(void *arg) {
    BakeJob *job = (BakeJob *)arg;
    const int w = job->w, h = job->h, cw = w >> 1, ch = h >> 1;
    uint8_t *nv = job->nv;
    const size_t ySize = (size_t)w * (size_t)h;
    for (;;) {
        int cy = __sync_fetch_and_add(&job->nextRow, 1);
        if (cy >= ch) break;
        size_t row0 = (size_t)(cy * 2) * (size_t)w;
        size_t row1 = row0 + (size_t)w;
        size_t crow = ySize + (size_t)cy * (size_t)w;
        for (int cx = 0; cx < cw; cx++) {
            size_t x0 = (size_t)(cx * 2);
            int v = nv[crow + x0];
            int u = nv[crow + x0 + 1];
            int y00 = nv[row0 + x0], y01 = nv[row0 + x0 + 1];
            int y10 = nv[row1 + x0], y11 = nv[row1 + x0 + 1];
            uint8_t oy00, ou00, ov00, oy01, ou01, ov01, oy10, ou10, ov10, oy11, ou11, ov11;
            grade_pixel(job, cx * 2, cy * 2, y00, u, v, &oy00, &ou00, &ov00);
            grade_pixel(job, cx * 2 + 1, cy * 2, y01, u, v, &oy01, &ou01, &ov01);
            grade_pixel(job, cx * 2, cy * 2 + 1, y10, u, v, &oy10, &ou10, &ov10);
            grade_pixel(job, cx * 2 + 1, cy * 2 + 1, y11, u, v, &oy11, &ou11, &ov11);
            nv[row0 + x0] = oy00; nv[row0 + x0 + 1] = oy01;
            nv[row1 + x0] = oy10; nv[row1 + x0 + 1] = oy11;
            int su = (int)ou00 + ou01 + ou10 + ou11;
            int sv = (int)ov00 + ov01 + ov10 + ov11;
            nv[crow + x0] = (uint8_t)((sv + 2) >> 2);
            nv[crow + x0 + 1] = (uint8_t)((su + 2) >> 2);
        }
    }
    return NULL;
}

/*
 * mode 2: only the first w*h bytes (Y) are touched; U/V are never read or written.
 * Coordinates advance incrementally along each row and the asymmetric weight is a 256-entry
 * LUT, keeping the pure-luma path well below the colour-matrix grade cost.
 */
static void *grain_y_worker(void *arg) {
    BakeJob *job = (BakeJob *)arg;
    const int w = job->w, h = job->h;
    uint8_t *nv = job->nv;
    const GrainField *g = &job->grain;
    const float invShort = 1.0f / (float)g->shortSide;
    const GrainLayer *l0 = &g->layers[0], *l1 = &g->layers[1];
    const float du0 = l0->ca * invShort * l0->freq, dv0 = l0->sa * invShort * l0->freq;
    const float du1 = l1->ca * invShort * l1->freq, dv1 = l1->sa * invShort * l1->freq;
    const float amp = g->amp, mean = g->mean;
    for (;;) {
        int y = __sync_fetch_and_add(&job->nextRow, 1);
        if (y >= h) break;
        uint8_t *row = nv + (size_t)y * (size_t)w;
        const float py = (float)y + 0.5f;
        const float px0 = 0.5f;
        float u0 = (px0 * l0->ca - py * l0->sa) * invShort * l0->freq + l0->offx + GRAIN_LATTICE_BIAS;
        float v0 = (px0 * l0->sa + py * l0->ca) * invShort * l0->freq + l0->offy + GRAIN_LATTICE_BIAS;
        float u1 = (px0 * l1->ca - py * l1->sa) * invShort * l1->freq + l1->offx + GRAIN_LATTICE_BIAS;
        float v1 = (px0 * l1->sa + py * l1->ca) * invShort * l1->freq + l1->offy + GRAIN_LATTICE_BIAS;
        for (int x = 0; x < w; x++) {
            float wgt = g->weightLut[row[x]];
            if (wgt > 0.f) {
                float n0 = grain_layer_sample(l0, u0, v0);
                float n1 = grain_layer_sample(l1, u1, v1);
                float delta = amp * wgt * (l0->weight * n0 + l1->weight * n1 - mean);
                row[x] = to_u8((float)row[x] + delta);
            }
            u0 += du0; v0 += dv0; u1 += du1; v1 += dv1;
            if ((x & 127) == 127) {
                /* Re-anchor every 128 pixels so float accumulation cannot drift along a row. */
                float nx = (float)(x + 1) + 0.5f;
                u0 = (nx * l0->ca - py * l0->sa) * invShort * l0->freq + l0->offx + GRAIN_LATTICE_BIAS;
                v0 = (nx * l0->sa + py * l0->ca) * invShort * l0->freq + l0->offy + GRAIN_LATTICE_BIAS;
                u1 = (nx * l1->ca - py * l1->sa) * invShort * l1->freq + l1->offx + GRAIN_LATTICE_BIAS;
                v1 = (nx * l1->sa + py * l1->ca) * invShort * l1->freq + l1->offy + GRAIN_LATTICE_BIAS;
            }
        }
    }
    return NULL;
}

static int bake_threads(int rows) {
    long cpus = sysconf(_SC_NPROCESSORS_ONLN);
    int nt = cpus > 0 ? (int)cpus : 1;
    if (nt > BAKE_MAX_THREADS) nt = BAKE_MAX_THREADS;
    if (nt > rows) nt = rows;
    if (nt < 1) nt = 1;
    return nt;
}

static long bake_run(BakeJob *job) {
    if (job->grainStrength > 0) {
        if (grain_prepare(job) != 0) return -1;
        job->grain.mean = 0.f;
    }
    uint64_t t0 = bake_now_ns();
    job->nextRow = 0;
    int rows = job->mode == 2 ? job->h : (job->h >> 1);
    int nt = bake_threads(rows);
    pthread_t th[BAKE_MAX_THREADS];
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 256u * 1024u);
    int launched = 0;
    for (int i = 1; i < nt; i++) {
        if (pthread_create(&th[launched], &attr, job->mode == 2 ? grain_y_worker : bake_worker, job) != 0) break;
        launched++;
    }
    pthread_attr_destroy(&attr);
    if (job->mode == 2) grain_y_worker(job); else bake_worker(job); /* calling worker participates too */
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
    uint64_t dt = bake_now_ns() - t0;
    const char *modeName = job->mode == 2 ? "grain_y" : (job->mode == 0 ? (job->grainStrength > 0 ? "matrix+grain" : "matrix") : (job->grainStrength > 0 ? "cube+grain" : "cube"));
    __android_log_print(ANDROID_LOG_INFO, BAKE_TAG,
                        "native mode=%s width=%d height=%d threads=%d elapsedNs=%llu grainStrength=%d grainSize=%d grainSeed=%u grainMean=%.7f uvUntouched=%s",
                        modeName, job->w, job->h, launched + 1, (unsigned long long)dt,
                        job->grainStrength, job->grainSize, (unsigned)job->grainSeed,
                        (double)(job->grainStrength > 0 ? job->grain.mean : 0.f),
                        job->mode == 2 ? "true" : "false");
    if (job->grainStrength > 0) grain_free(&job->grain);
    return (long)dt;
}

/* ---------------- JNI entry points ---------------- */

static jlong bake_matrix_impl(JNIEnv *env, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix,
                              jint grainStrength, jint grainSize, jlong grainSeed) {
    if (!jnv || !jmatrix || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if (grainStrength < 0 || grainStrength > 2 || grainSize < 0 || grainSize > 1) return -1;
    if ((*env)->GetArrayLength(env, jmatrix) < 20) return -1;
    jsize nvLen = (*env)->GetArrayLength(env, jnv);
    uint64_t need = (uint64_t)(uint32_t)width * (uint64_t)(uint32_t)height * 3ULL / 2ULL;
    if ((uint64_t)nvLen < need) return -1;
    BakeJob job;
    memset(&job, 0, sizeof(job));
    (*env)->GetFloatArrayRegion(env, jmatrix, 0, 20, job.matrix);
    for (int i = 0; i < 20; i++) if (!isfinite(job.matrix[i])) return -1;
    job.w = width; job.h = height; job.mode = 0;
    job.grainStrength = grainStrength; job.grainSize = grainSize; job.grainSeed = (uint32_t)grainSeed;
    job.nv = (uint8_t *)(*env)->GetByteArrayElements(env, jnv, NULL);
    if (!job.nv) return -1;
    jlong ns = (jlong)bake_run(&job);
    (*env)->ReleaseByteArrayElements(env, jnv, (jbyte *)job.nv, ns < 0 ? JNI_ABORT : 0);
    return ns;
}

static jlong bake_cube_impl(JNIEnv *env, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
                            jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity,
                            jint grainStrength, jint grainSize, jlong grainSeed) {
    if (!jnv || !jvalues || !jdmin || !jdmax || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if (size < 2 || size > BAKE_MAX_SIZE || !isfinite(intensity) || intensity < 0.f || intensity > 1.f) return -1;
    if (grainStrength < 0 || grainStrength > 2 || grainSize < 0 || grainSize > 1) return -1;
    if ((*env)->GetArrayLength(env, jvalues) != size * size * size * 3) return -1;
    if ((*env)->GetArrayLength(env, jdmin) < 3 || (*env)->GetArrayLength(env, jdmax) < 3) return -1;
    jsize nvLen = (*env)->GetArrayLength(env, jnv);
    uint64_t need = (uint64_t)(uint32_t)width * (uint64_t)(uint32_t)height * 3ULL / 2ULL;
    if ((uint64_t)nvLen < need) return -1;
    BakeJob job;
    memset(&job, 0, sizeof(job));
    float mn[3], mx[3];
    (*env)->GetFloatArrayRegion(env, jdmin, 0, 3, mn);
    (*env)->GetFloatArrayRegion(env, jdmax, 0, 3, mx);
    for (int i = 0; i < 3; i++) {
        if (!isfinite(mn[i]) || !isfinite(mx[i]) || mn[i] < 0.f || mx[i] > 1.f || !(mx[i] > mn[i])) return -1;
        job.dmin[i] = mn[i];
        job.invSpan[i] = 1.f / (mx[i] - mn[i]);
    }
    job.w = width; job.h = height; job.mode = 1; job.lutSize = size; job.intensity = intensity;
    job.grainStrength = grainStrength; job.grainSize = grainSize; job.grainSeed = (uint32_t)grainSeed;
    job.lut = (const float *)(*env)->GetFloatArrayElements(env, jvalues, NULL);
    if (!job.lut) return -1;
    job.nv = (uint8_t *)(*env)->GetByteArrayElements(env, jnv, NULL);
    if (!job.nv) { (*env)->ReleaseFloatArrayElements(env, jvalues, (jfloat *)job.lut, JNI_ABORT); return -1; }
    jlong ns = (jlong)bake_run(&job);
    (*env)->ReleaseByteArrayElements(env, jnv, (jbyte *)job.nv, ns < 0 ? JNI_ABORT : 0);
    (*env)->ReleaseFloatArrayElements(env, jvalues, (jfloat *)job.lut, JNI_ABORT);
    return ns;
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeMatrix(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix) {
    (void)cls;
    return bake_matrix_impl(env, jnv, width, height, jmatrix, 0, 0, 0L);
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeCube(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
        jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity) {
    (void)cls;
    return bake_cube_impl(env, jnv, width, height, jvalues, size, jdmin, jdmax, intensity, 0, 0, 0L);
}

/* v1.3.0 fused matrix + grain (mode 0), fused cube + grain (mode 1), and Y-only grain (mode 2). */
JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeMatrixGrain(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix,
        jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (grainStrength < 1 || grainStrength > 2) return -1;
    return bake_matrix_impl(env, jnv, width, height, jmatrix, grainStrength, grainSize, grainSeed);
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeCubeGrain(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
        jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity,
        jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (grainStrength < 1 || grainStrength > 2) return -1;
    return bake_cube_impl(env, jnv, width, height, jvalues, size, jdmin, jdmax, intensity, grainStrength, grainSize, grainSeed);
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeGrainY(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height,
        jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (!jnv || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if (grainStrength < 1 || grainStrength > 2 || grainSize < 0 || grainSize > 1) return -1;
    jsize nvLen = (*env)->GetArrayLength(env, jnv);
    uint64_t need = (uint64_t)(uint32_t)width * (uint64_t)(uint32_t)height * 3ULL / 2ULL;
    if ((uint64_t)nvLen < need) return -1;
    BakeJob job;
    memset(&job, 0, sizeof(job));
    job.w = width; job.h = height; job.mode = 2;
    job.grainStrength = grainStrength; job.grainSize = grainSize; job.grainSeed = (uint32_t)grainSeed;
    job.nv = (uint8_t *)(*env)->GetByteArrayElements(env, jnv, NULL);
    if (!job.nv) return -1;
    jlong ns = (jlong)bake_run(&job);
    (*env)->ReleaseByteArrayElements(env, jnv, (jbyte *)job.nv, ns < 0 ? JNI_ABORT : 0);
    return ns;
}
