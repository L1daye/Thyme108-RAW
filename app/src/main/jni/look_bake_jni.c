/*
 * Thyme108 v1.1.0 Batch A - in-place NV21 look bake core; v1.3.0 adds film grain;
 * v1.4.0 Batch 2 adds optional red halation before the unchanged grain stage.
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
 *  - Stateless non-periodic three-layer rotated equilateral-triangle 2D Simplex noise. Each layer
 *    evaluates three triangular vertices through a radial kernel (R^2 = 0.5) and the pure-float
 *    two-round cross hash shared line-for-line with GRAIN_AGSL. There is no lattice table, no
 *    malloc and no per-call scratch: grain memory is O(1) / zero heap bytes, independent of
 *    frequency, frame size or seed.
 *  - Short-edge normalised frequencies: both ~1080p preview and 12032x9024 JPEG use cells as a
 *    fraction of min(width,height); three rotated layers avoid axis-aligned square cells.
 *  - Asymmetric BT.601 Y weight: smooth shadow rise, midtone plateau, fast highlight roll-off.
 *  - Symmetric zero-mean: the cross hash returns 2*fract(...)-1, an odd mapping around zero.
 *    Large seeds are reduced to 24 fractional bits, multiplied by 1021 and added to each layer's
 *    salt before fract(), so adjacent seeds such as 0 and 1 still produce distinct offsets in
 *    float32. Output is clamped only by the final 0..255 quantiser.
 *
 * v1.4.0 red halation (opt-in, independent of colour and grain):
 *  - After colour matrix/.cube grading, BT.601 Y above a soft knee at 0.72 produces a highlight
 *    excess map at 1/8 resolution. A 2-pass separable Gaussian (sigma 4px subtle / 6px strong at
 *    the low-resolution grid) is computed in one float buffer using per-worker row/column scratch.
 *  - The buffer is bilinearly upsampled and added in RGB as warm orange-red (1.0, 0.22, 0.03)
 *    BEFORE grain_delta(). It is freed before bake_run returns. The three-layer Simplex grain
 *    core, its zero heap allocation and grainStateless=1 remain unchanged.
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

#define GRAIN_LAYERS 3
#define GRAIN_SIMPLEX_F2 0.36602540378f
#define GRAIN_SIMPLEX_G2 0.21132486540f
#define GRAIN_SIMPLEX_GAIN 1.635f

#define HALATION_DOWNSCALE 8
#define HALATION_MAX_RADIUS 20
#define HALATION_THRESHOLD 0.72f
#define HALATION_KNEE_SPAN 0.28f
#define HALATION_WARM_R 1.0f
#define HALATION_WARM_G 0.22f
#define HALATION_WARM_B 0.03f

typedef struct {
    float freq;
    float ca, sa;
    float offx, offy;
    float weight;
    float salt;
    /* Per-layer seed offset: fract(seedf * 1021 + salt). O(1) per layer. */
    float s;
} GrainLayer;

typedef struct {
    int strength; /* 1 weak, 2 strong */
    int size;     /* 0 fine, 1 coarse */
    uint32_t seed;
    float seedf;
    float amp;
    int shortSide;
    float weightLut[256];
    GrainLayer layers[GRAIN_LAYERS];
} GrainField;

typedef struct {
    int strength; /* 1 subtle, 2 strong */
    int lowW, lowH, radius;
    float sigma, gain;
    float kernel[HALATION_MAX_RADIUS * 2 + 1];
    size_t bufferBytes, scratchPeakBytes, peakBytes;
} HalationField;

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
    int halationStrength;
    HalationField halation;
    float *halationMap;
    volatile int halationFailed;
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
 * Pure-float two-round cross hash (no uint and no sin: AGSL on API 33 rejects uint). Two rotated
 * coordinate projections seed a cross-coupled nonlinear fold, then a second a/b cross mix and
 * final fract() avalanche produce a symmetric value in [-1,1). The same operations and constants
 * are mirrored line-for-line in GRAIN_AGSL. The per-layer s is already reduced with
 * fract(seedf * 1021 + salt), keeping adjacent small seeds distinct in float32.
 */
static inline float grain_hash(float ix, float iy, float s) {
    float a = grain_fract(ix * 0.3183099f + iy * 0.3678794f + s * 0.2718282f);
    float b = grain_fract(ix * 0.1732051f - iy * 0.2236068f + s * 0.4142136f);
    float c = grain_fract((a + 1.618034f) * (b + 2.718282f) * 17.31f);
    float a2 = grain_fract(a + c * 7.13f + b * 3.71f);
    float b2 = grain_fract(b + c * 11.37f + a * 5.19f);
    return 2.0f * grain_fract((a2 * b2 + c) * 43.7585f) - 1.0f;
}

/* Radial simplex kernel: R^2 = 0.5, q = max(0, 0.5 - r^2), w = q^4 * 16. */
static inline float grain_kernel(float dx, float dy) {
    float q = 0.5f - (dx * dx + dy * dy);
    q = q > 0.0f ? q : 0.0f;
    return q * q * q * q * 16.0f;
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
    if (strength == 1) return size == 1 ? 5.2f : 5.0f;
    if (strength == 2) return size == 1 ? 12.0f : 11.5f;
    return 0.f;
}

static inline float grain_u(const GrainLayer *l, float x, float y, float invShort) {
    return ((x * l->ca - y * l->sa) * invShort * l->freq) + l->offx;
}

static inline float grain_v(const GrainLayer *l, float x, float y, float invShort) {
    return ((x * l->sa + y * l->ca) * invShort * l->freq) + l->offy;
}

/*
 * Validates the request and fills a small fixed-size stack descriptor. No heap allocation is
 * performed here or anywhere else in the grain path: vertex values are recomputed on demand by
 * grain_layer_sample()/grain_hash(), so the memory footprint is O(1) regardless of frequency.
 */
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
    float f0 = g->size == 0 ? 1400.0f : 750.0f;
    float f1 = g->size == 0 ? 2300.0f : 1250.0f;
    float f2 = g->size == 0 ? 3550.0f : 1950.0f;
    /* Three fixed rotations/offsets/salts; frequencies select fine or coarse. Mirrored in AGSL. */
    GrainLayer *l0 = &g->layers[0];
    l0->freq = f0; l0->ca = 0.94275467f; l0->sa = 0.33348709f;
    l0->offx = 11.3f; l0->offy = 47.9f; l0->weight = 0.50f; l0->salt = 0.0f;
    GrainLayer *l1 = &g->layers[1];
    l1->freq = f1; l1->ca = -0.30901699f; l1->sa = 0.95105652f;
    l1->offx = 73.7f; l1->offy = 19.1f; l1->weight = 0.38f; l1->salt = 0.61803399f;
    GrainLayer *l2 = &g->layers[2];
    l2->freq = f2; l2->ca = -0.80901699f; l2->sa = -0.58778525f;
    l2->offx = 37.1f; l2->offy = 91.7f; l2->weight = 0.28f; l2->salt = 0.38196601f;
    for (int k = 0; k < GRAIN_LAYERS; k++) {
        GrainLayer *l = &g->layers[k];
        l->s = grain_fract(g->seedf * 1021.0f + l->salt);
    }
    return 0;
}

/*
 * Stateless 2D Simplex sample at rotated/scaled layer coordinates (x,y). Skew to an equilateral
 * triangle lattice, locate the simplex and sum its three vertices with radial kernel weights:
 * (w0*h(i,j,s) + w1*h(i+i1,j+j1,s) + w2*h(i+1,j+1,s)). No square-grid corners, no tables, no
 * memory read other than the fixed GrainLayer descriptor and no per-pixel state.
 */
static inline float grain_layer_sample(const GrainLayer *l, float x, float y) {
    float t = (x + y) * GRAIN_SIMPLEX_F2;
    float i = floorf(x + t);
    float j = floorf(y + t);
    float tt = (i + j) * GRAIN_SIMPLEX_G2;
    float x0 = x - (i - tt);
    float y0 = y - (j - tt);
    float i1 = x0 > y0 ? 1.0f : 0.0f;
    float j1 = x0 > y0 ? 0.0f : 1.0f;
    float x1 = x0 - i1 + GRAIN_SIMPLEX_G2;
    float y1 = y0 - j1 + GRAIN_SIMPLEX_G2;
    float x2 = x0 - 1.0f + 2.0f * GRAIN_SIMPLEX_G2;
    float y2 = y0 - 1.0f + 2.0f * GRAIN_SIMPLEX_G2;
    float w0 = grain_kernel(x0, y0);
    float w1 = grain_kernel(x1, y1);
    float w2 = grain_kernel(x2, y2);
    return w0 * grain_hash(i, j, l->s)
            + w1 * grain_hash(i + i1, j + j1, l->s)
            + w2 * grain_hash(i + 1.0f, j + 1.0f, l->s);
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
        sum += l->weight * grain_layer_sample(l, u, v);
    }
    return sum * GRAIN_SIMPLEX_GAIN;
}

static inline float grain_delta(const BakeJob *job, int x, int y, float oyf) {
    if (job->grainStrength <= 0) return 0.f;
    float w = grain_weight(oyf * (1.f / 255.f));
    if (w <= 0.f) return 0.f;
    return job->grain.amp * w * grain_noise(job, x, y);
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

/* ---------------- v1.4.0 red halation: colour/LUT -> halation -> grain ---------------- */

static int bake_threads(int rows);

/* Same colour transform as grade_pixel, kept separate so the low-resolution pre-pass can read
 * the caller's original NV21 without mutating the frame before the main fused traversal. */
static inline void halation_grade_rgb(const BakeJob *job, float r, float g, float b,
                                      float *gr, float *gg, float *gb) {
    if (job->mode == 0) {
        const float *m = job->matrix;
        *gr = clamp01(m[0] * r + m[1] * g + m[2] * b + m[3] + m[4] * (1.f / 255.f));
        *gg = clamp01(m[5] * r + m[6] * g + m[7] * b + m[8] + m[9] * (1.f / 255.f));
        *gb = clamp01(m[10] * r + m[11] * g + m[12] * b + m[13] + m[14] * (1.f / 255.f));
    } else if (job->mode == 1) {
        float lr = clamp01(lut_channel(job, r, g, b, 0));
        float lg = clamp01(lut_channel(job, r, g, b, 1));
        float lb = clamp01(lut_channel(job, r, g, b, 2));
        float t = job->intensity;
        *gr = r + (lr - r) * t;
        *gg = g + (lg - g) * t;
        *gb = b + (lb - b) * t;
    } else {
        *gr = r; *gg = g; *gb = b;
    }
}

static int halation_prepare(BakeJob *job) {
    HalationField *h = &job->halation;
    memset(h, 0, sizeof(*h));
    job->halationMap = NULL;
    if (job->halationStrength <= 0) return 0;
    if (job->halationStrength < 1 || job->halationStrength > 2 || job->mode == 2) return -1;
    h->strength = job->halationStrength;
    h->sigma = h->strength == 1 ? 4.0f : 6.0f;
    h->gain = h->strength == 1 ? 0.22f : 0.42f;
    h->radius = (int)ceilf(h->sigma * 3.0f);
    if (h->radius < 1) h->radius = 1;
    if (h->radius > HALATION_MAX_RADIUS) h->radius = HALATION_MAX_RADIUS;
    float sum = 0.f;
    float inv2s2 = 1.f / (2.f * h->sigma * h->sigma);
    for (int k = -h->radius; k <= h->radius; k++) {
        float w = expf(-(float)(k * k) * inv2s2);
        h->kernel[k + h->radius] = w;
        sum += w;
    }
    for (int k = 0; k < h->radius * 2 + 1; k++) h->kernel[k] /= sum;
    h->lowW = (job->w + HALATION_DOWNSCALE - 1) / HALATION_DOWNSCALE;
    h->lowH = (job->h + HALATION_DOWNSCALE - 1) / HALATION_DOWNSCALE;
    if (h->lowW <= 0 || h->lowH <= 0) return -1;
    size_t count = (size_t)h->lowW * (size_t)h->lowH;
    if (count > (size_t)-1 / sizeof(float)) return -1;
    h->bufferBytes = count * sizeof(float);
    int ntH = bake_threads(h->lowH);
    int ntV = bake_threads(h->lowW);
    size_t scratchH = (size_t)ntH * (size_t)h->lowW * sizeof(float);
    size_t scratchV = (size_t)ntV * (size_t)h->lowH * sizeof(float);
    h->scratchPeakBytes = scratchH > scratchV ? scratchH : scratchV;
    h->peakBytes = h->bufferBytes + h->scratchPeakBytes;
    job->halationMap = (float *)calloc(count, sizeof(float));
    if (!job->halationMap) return -1;
    return 0;
}

static void halation_release(BakeJob *job) {
    if (job->halationMap) {
        free(job->halationMap);
        job->halationMap = NULL;
    }
}

static void *halation_extract_worker(void *arg) {
    BakeJob *job = (BakeJob *)arg;
    const HalationField *h = &job->halation;
    const int w = job->w, height = job->h;
    const size_t ySize = (size_t)w * (size_t)height;
    const uint8_t *nv = job->nv;
    for (;;) {
        int ly = __sync_fetch_and_add(&job->nextRow, 1);
        if (ly >= h->lowH) break;
        int y0 = ly * HALATION_DOWNSCALE;
        int bh = height - y0;
        if (bh > HALATION_DOWNSCALE) bh = HALATION_DOWNSCALE;
        for (int lx = 0; lx < h->lowW; lx++) {
            int x0 = lx * HALATION_DOWNSCALE;
            int bw = w - x0;
            if (bw > HALATION_DOWNSCALE) bw = HALATION_DOWNSCALE;
            unsigned sum = 0;
            for (int yy = 0; yy < bh; yy++) {
                const uint8_t *row = nv + (size_t)(y0 + yy) * (size_t)w + (size_t)x0;
                for (int xx = 0; xx < bw; xx++) sum += row[xx];
            }
            int count = bw * bh;
            int avgY = (int)((sum + (unsigned)(count >> 1)) / (unsigned)count);
            int sx = x0 + (bw >> 1);
            if (sx & 1) sx--;
            int sy = y0 + (bh >> 1);
            size_t ci = ySize + (size_t)(sy >> 1) * (size_t)w + (size_t)(sx & ~1);
            int v = nv[ci];
            int u = nv[ci + 1];
            float r, g, b, gr, gg, gb;
            yuv_to_rgb(avgY, u, v, &r, &g, &b);
            halation_grade_rgb(job, r, g, b, &gr, &gg, &gb);
            float y = 0.299f * gr + 0.587f * gg + 0.114f * gb;
            float t = clamp01((y - HALATION_THRESHOLD) / HALATION_KNEE_SPAN);
            /* Smoothstep soft knee: zero at/below 0.72, C1-continuous rise to full white. */
            job->halationMap[(size_t)ly * (size_t)h->lowW + (size_t)lx] = t * t * (3.0f - 2.0f * t);
        }
    }
    return NULL;
}

static void *halation_hblur_worker(void *arg) {
    BakeJob *job = (BakeJob *)arg;
    const HalationField *h = &job->halation;
    const int lw = h->lowW, lh = h->lowH, r = h->radius;
    float *line = (float *)malloc((size_t)lw * sizeof(float));
    if (!line) { job->halationFailed = 1; return NULL; }
    for (;;) {
        int y = __sync_fetch_and_add(&job->nextRow, 1);
        if (y >= lh) break;
        const float *src = job->halationMap + (size_t)y * (size_t)lw;
        for (int x = 0; x < lw; x++) {
            float sum = 0.f;
            for (int k = -r; k <= r; k++) {
                int sx = x + k;
                if (sx < 0) sx = 0;
                if (sx >= lw) sx = lw - 1;
                sum += src[sx] * h->kernel[k + r];
            }
            line[x] = sum;
        }
        memcpy(job->halationMap + (size_t)y * (size_t)lw, line, (size_t)lw * sizeof(float));
    }
    free(line);
    return NULL;
}

static void *halation_vblur_worker(void *arg) {
    BakeJob *job = (BakeJob *)arg;
    const HalationField *h = &job->halation;
    const int lw = h->lowW, lh = h->lowH, r = h->radius;
    float *col = (float *)malloc((size_t)lh * sizeof(float));
    if (!col) { job->halationFailed = 1; return NULL; }
    for (;;) {
        int x = __sync_fetch_and_add(&job->nextRow, 1);
        if (x >= lw) break;
        for (int y = 0; y < lh; y++) col[y] = job->halationMap[(size_t)y * (size_t)lw + (size_t)x];
        for (int y = 0; y < lh; y++) {
            float sum = 0.f;
            for (int k = -r; k <= r; k++) {
                int sy = y + k;
                if (sy < 0) sy = 0;
                if (sy >= lh) sy = lh - 1;
                sum += col[sy] * h->kernel[k + r];
            }
            job->halationMap[(size_t)y * (size_t)lw + (size_t)x] = sum;
        }
    }
    free(col);
    return NULL;
}

static void halation_run_workers(BakeJob *job, void *(*worker)(void *), int rows) {
    job->nextRow = 0;
    int nt = bake_threads(rows);
    pthread_t th[BAKE_MAX_THREADS];
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 256u * 1024u);
    int launched = 0;
    for (int i = 1; i < nt; i++) {
        if (pthread_create(&th[launched], &attr, worker, job) != 0) break;
        launched++;
    }
    pthread_attr_destroy(&attr);
    worker(job);
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
}

static int halation_build_map(BakeJob *job) {
    job->halationFailed = 0;
    halation_run_workers(job, halation_extract_worker, job->halation.lowH);
    if (job->halationFailed) return -1;
    halation_run_workers(job, halation_hblur_worker, job->halation.lowH);
    if (job->halationFailed) return -1;
    halation_run_workers(job, halation_vblur_worker, job->halation.lowW);
    return job->halationFailed ? -1 : 0;
}

static inline float halation_sample(const BakeJob *job, int x, int y) {
    const HalationField *h = &job->halation;
    if (h->strength <= 0 || !job->halationMap) return 0.f;
    float fx = ((float)x + 0.5f) * (1.0f / (float)HALATION_DOWNSCALE) - 0.5f;
    float fy = ((float)y + 0.5f) * (1.0f / (float)HALATION_DOWNSCALE) - 0.5f;
    if (fx < 0.f) fx = 0.f;
    if (fy < 0.f) fy = 0.f;
    float maxX = (float)(h->lowW - 1), maxY = (float)(h->lowH - 1);
    if (fx > maxX) fx = maxX;
    if (fy > maxY) fy = maxY;
    int x0 = (int)fx, y0 = (int)fy;
    int x1 = x0 + 1 < h->lowW ? x0 + 1 : x0;
    int y1 = y0 + 1 < h->lowH ? y0 + 1 : y0;
    float ax = fx - (float)x0, ay = fy - (float)y0;
    const float *m = job->halationMap;
    const int lw = h->lowW;
    float v00 = m[(size_t)y0 * (size_t)lw + (size_t)x0];
    float v10 = m[(size_t)y0 * (size_t)lw + (size_t)x1];
    float v01 = m[(size_t)y1 * (size_t)lw + (size_t)x0];
    float v11 = m[(size_t)y1 * (size_t)lw + (size_t)x1];
    float top = v00 + (v10 - v00) * ax;
    float bottom = v01 + (v11 - v01) * ax;
    return (top + (bottom - top) * ay) * h->gain;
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
    if (job->halationStrength > 0) {
        /* v1.4.0: additive warm orange-red halation strictly after colour/LUT, before grain_delta. */
        float glow = halation_sample(job, x, y);
        gr = clamp01(gr + glow * HALATION_WARM_R);
        gg = clamp01(gg + glow * HALATION_WARM_G);
        gb = clamp01(gb + glow * HALATION_WARM_B);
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
 * Coordinates advance incrementally along each row (all three Simplex layers) and the asymmetric
 * weight is a 256-entry LUT, keeping the pure-luma path well below the colour-matrix grade cost.
 */
static void *grain_y_worker(void *arg) {
    BakeJob *job = (BakeJob *)arg;
    const int w = job->w, h = job->h;
    uint8_t *nv = job->nv;
    const GrainField *g = &job->grain;
    const float invShort = 1.0f / (float)g->shortSide;
    const GrainLayer *layers = g->layers;
    float du[GRAIN_LAYERS], dv[GRAIN_LAYERS];
    for (int k = 0; k < GRAIN_LAYERS; k++) {
        du[k] = layers[k].ca * invShort * layers[k].freq;
        dv[k] = layers[k].sa * invShort * layers[k].freq;
    }
    const float amp = g->amp;
    for (;;) {
        int y = __sync_fetch_and_add(&job->nextRow, 1);
        if (y >= h) break;
        uint8_t *row = nv + (size_t)y * (size_t)w;
        const float py = (float)y + 0.5f;
        const float px0 = 0.5f;
        float u[GRAIN_LAYERS], v[GRAIN_LAYERS];
        for (int k = 0; k < GRAIN_LAYERS; k++) {
            const GrainLayer *l = &layers[k];
            u[k] = (px0 * l->ca - py * l->sa) * invShort * l->freq + l->offx;
            v[k] = (px0 * l->sa + py * l->ca) * invShort * l->freq + l->offy;
        }
        for (int x = 0; x < w; x++) {
            float wgt = g->weightLut[row[x]];
            if (wgt > 0.f) {
                float sum = 0.f;
                for (int k = 0; k < GRAIN_LAYERS; k++)
                    sum += layers[k].weight * grain_layer_sample(&layers[k], u[k], v[k]);
                float delta = amp * wgt * (sum * GRAIN_SIMPLEX_GAIN);
                row[x] = to_u8((float)row[x] + delta);
            }
            for (int k = 0; k < GRAIN_LAYERS; k++) { u[k] += du[k]; v[k] += dv[k]; }
            if ((x & 127) == 127) {
                /* Re-anchor every 128 pixels so float accumulation cannot drift along a row. */
                float nx = (float)(x + 1) + 0.5f;
                for (int k = 0; k < GRAIN_LAYERS; k++) {
                    const GrainLayer *l = &layers[k];
                    u[k] = (nx * l->ca - py * l->sa) * invShort * l->freq + l->offx;
                    v[k] = (nx * l->sa + py * l->ca) * invShort * l->freq + l->offy;
                }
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
    }
    job->halationMap = NULL;
    if (job->halationStrength > 0) {
        if (halation_prepare(job) != 0 || halation_build_map(job) != 0) {
            halation_release(job);
            return -1;
        }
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
    halation_release(job);
    char modeName[64];
    if (job->mode == 2) {
        snprintf(modeName, sizeof(modeName), "grain_y");
    } else {
        const char *base = job->mode == 0 ? "matrix" : "cube";
        if (job->halationStrength > 0 && job->grainStrength > 0) snprintf(modeName, sizeof(modeName), "%s+halation+grain", base);
        else if (job->halationStrength > 0) snprintf(modeName, sizeof(modeName), "%s+halation", base);
        else if (job->grainStrength > 0) snprintf(modeName, sizeof(modeName), "%s+grain", base);
        else snprintf(modeName, sizeof(modeName), "%s", base);
    }
    __android_log_print(ANDROID_LOG_INFO, BAKE_TAG,
                        "native mode=%s width=%d height=%d threads=%d elapsedNs=%llu grainStrength=%d grainSize=%d grainSeed=%u grainMean=%.7f uvUntouched=%s grainStateless=1 grainAllocBytes=0 halationStrength=%d halationApplied=%s halationLowW=%d halationLowH=%d halationSigma=%.3f halationGain=%.3f halationBufferBytes=%llu halationScratchPeakBytes=%llu halationPeakBytes=%llu halationFreed=true",
                        modeName, job->w, job->h, launched + 1, (unsigned long long)dt,
                        job->grainStrength, job->grainSize, (unsigned)job->grainSeed,
                        0.0,
                        job->mode == 2 ? "true" : "false",
                        job->halation.strength, job->halation.strength > 0 ? "true" : "false",
                        job->halation.lowW, job->halation.lowH, job->halation.sigma, job->halation.gain,
                        (unsigned long long)job->halation.bufferBytes,
                        (unsigned long long)job->halation.scratchPeakBytes,
                        (unsigned long long)job->halation.peakBytes);
    return (long)dt;
}

/* ---------------- JNI entry points ---------------- */

static jlong bake_matrix_impl(JNIEnv *env, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix,
                              jint halationStrength, jint grainStrength, jint grainSize, jlong grainSeed) {
    if (!jnv || !jmatrix || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if (halationStrength < 0 || halationStrength > 2) return -1;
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
    job.halationStrength = halationStrength;
    job.grainStrength = grainStrength; job.grainSize = grainSize; job.grainSeed = (uint32_t)grainSeed;
    job.nv = (uint8_t *)(*env)->GetByteArrayElements(env, jnv, NULL);
    if (!job.nv) return -1;
    jlong ns = (jlong)bake_run(&job);
    (*env)->ReleaseByteArrayElements(env, jnv, (jbyte *)job.nv, ns < 0 ? JNI_ABORT : 0);
    return ns;
}

static jlong bake_cube_impl(JNIEnv *env, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
                            jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity,
                            jint halationStrength, jint grainStrength, jint grainSize, jlong grainSeed) {
    if (!jnv || !jvalues || !jdmin || !jdmax || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if (size < 2 || size > BAKE_MAX_SIZE || !isfinite(intensity) || intensity < 0.f || intensity > 1.f) return -1;
    if (halationStrength < 0 || halationStrength > 2) return -1;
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
    job.halationStrength = halationStrength;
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
    return bake_matrix_impl(env, jnv, width, height, jmatrix, 0, 0, 0, 0L);
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeCube(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
        jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity) {
    (void)cls;
    return bake_cube_impl(env, jnv, width, height, jvalues, size, jdmin, jdmax, intensity, 0, 0, 0, 0L);
}

/* v1.3.0 fused matrix + grain (mode 0), fused cube + grain (mode 1), and Y-only grain (mode 2). */
JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeMatrixGrain(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix,
        jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (grainStrength < 1 || grainStrength > 2) return -1;
    return bake_matrix_impl(env, jnv, width, height, jmatrix, 0, grainStrength, grainSize, grainSeed);
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeCubeGrain(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
        jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity,
        jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (grainStrength < 1 || grainStrength > 2) return -1;
    return bake_cube_impl(env, jnv, width, height, jvalues, size, jdmin, jdmax, intensity, 0, grainStrength, grainSize, grainSeed);
}

/* v1.4.0: colour matrix/.cube + red halation + optional grain in one native call. */
JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeMatrixHalation(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix,
        jint halationStrength, jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (halationStrength < 1 || halationStrength > 2) return -1;
    return bake_matrix_impl(env, jnv, width, height, jmatrix, halationStrength, grainStrength, grainSize, grainSeed);
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeCubeHalation(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
        jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity,
        jint halationStrength, jint grainStrength, jint grainSize, jlong grainSeed) {
    (void)cls;
    if (halationStrength < 1 || halationStrength > 2) return -1;
    return bake_cube_impl(env, jnv, width, height, jvalues, size, jdmin, jdmax, intensity,
                          halationStrength, grainStrength, grainSize, grainSeed);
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
