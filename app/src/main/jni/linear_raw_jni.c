/*
 * Thyme108 M3E v0.9.23 · LinearRaw centroid-aligned binning, static averaging and HDR fusion.
 *
 * The same C core is compiled on the phone (JNI, below) and on the PC
 * (-DTHYME_LINEAR_RAW_PC) for the deterministic unit tests.  It never allocates
 * a full RAW16 frame on the Java heap and never copies a frame into the
 * accumulator: workers pread a bounded raw-row window including interpolation
 * halo, normalise each colour at the block centre and add the fixed-point
 * result into an interleaved uint16 RGB accumulator. Buffers are released
 * immediately and each output row is owned by exactly one worker.
 *
 * v0.9.22 kernels (GRBG is the empirically verified sensor phase):
 *   2x2: symmetric bilinear interpolation of all four phases (R/G1/G2/B) at
 *        the block centre. Each phase uses 9/16 primary + 3/16 horizontal
 *        neighbour + 3/16 vertical neighbour + 1/16 diagonal neighbour.
 *   3x3: one overlapping symmetric window around the block centre; symmetric
 *        weights are summed per colour and normalised by that colour's own
 *        weight sum. This removes the odd/even radius jump of a disjoint box.
 * Accumulator values are raw signal in 1/8 units (max 8184 per frame, five
 * frames = 40920 <= 65535), so memory remains pixels * 6 bytes.
 *
 * v0.9.23 HDR (opt-in hdr2/hdr3, three measured exposures):
 *   Each exposure is black-subtracted, normalised to the first (reference)
 *   exposure using measured e_i = actual ISO_i * actual exposureNs_i, and
 *   fused online as a weighted mean in a uint16 interleaved RGB accumulator.
 *   Values are stored in 1/16 reference-raw units: reference white (959 codes
 *   above pedestal) maps to 15344 and the 2 EV headroom white is 61376.  The
 *   DNG carries BaselineExposure=+2.0 EV, so normal mid-tones keep the same
 *   rendered brightness while under-exposed highlights above reference white
 *   survive up to 4x reference signal.  A per-pixel uint8 weight accumulator
 *   adds only pixels*1 byte (27.1 MiB for 2x2, 12.1 MiB for 3x3); the RGB
 *   accumulator keeps the v0.9.22 size (162.9 / 72.4 MB).  Any near-white
 *   raw sample in the kernel window removes that whole exposure for the pixel
 *   (shared R/G/B weight, no channel-dependent colour shift); if every frame
 *   is saturated the encoded pixel clamps to the reduced white level.
 */
#include <errno.h>
#include <fcntl.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "sof3_k2_core.h"

#ifndef THYME_LINEAR_RAW_PC
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>
#define LR_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "THYME_LINEAR", __VA_ARGS__)
#define LR_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "THYME_LINEAR", __VA_ARGS__)
#else
#define LR_LOGI(...) ((void)0)
#define LR_LOGE(...) ((void)0)
#endif

#define LR_RAW_W 12032
#define LR_RAW_H 9024
#define LR_RAW_BYTES 217153536ULL
#define LR_BAND_RAW_ROWS 12
#define LR_WINDOW_MAX_RAW_ROWS (LR_BAND_RAW_ROWS + 2)
#define LR_WINDOW_MAX_BYTES ((size_t)LR_RAW_W * LR_WINDOW_MAX_RAW_ROWS * 2)
#define LR_MAX_FRAMES 5
#define LR_MAX_THREADS 6
#define LR_OUT_CHUNK_ROWS 16
#define LR_MAGIC 0x4C523136u /* "LR16" */
#define LR_FIXED_SCALE 8
#define LR_HDR_FIXED_SCALE 16
#define LR_HDR_RAW_WHITE 1023
#define LR_HDR_SAT_MARGIN 16
#define LR_HDR_SAT_THRESHOLD (LR_HDR_RAW_WHITE - LR_HDR_SAT_MARGIN)
#define LR3_RADIUS 2
/* Radius-2 Gaussian (sigma 1.5 px) sampled by r^2 and quantised to integers:
 * 100 * exp(-r^2 / 4.5) -> 100, 80, 64, 41; the r^2=4 weight is 39 so the
 * G1 and G2 lattices have identical total weight at every output parity.
 * Each colour is normalised by its own total weight at runtime. */
#ifndef LR3_W_R0
#define LR3_W_R0 100
#endif
#ifndef LR3_W_R1
#define LR3_W_R1 80
#endif
#ifndef LR3_W_R2
#define LR3_W_R2 64
#endif
#ifndef LR3_W_R4
#define LR3_W_R4 39
#endif

typedef struct LinearRawHandle {
    uint32_t magic;
    int factor;
    int cfa;
    int frames;
    int outW;
    int outH;
    int framesAdded;
    uint16_t *acc; /* interleaved R,G,B uint16 sums in 1/LR_FIXED_SCALE raw units */
    uint8_t *weights; /* v0.9.23 HDR: per-pixel sum of accepted exposure weights, zero => all saturated */
    int hdr;
    int hdrBlR, hdrBlG, hdrBlB;
    uint64_t hdrScaleQ; /* round((e_ref/e_i) * 65536) */
    uint32_t hdrWeight; /* per-frame reliability weight derived from measured exposure */
    int hdrRefIso;
    uint64_t hdrRefExpNs;
    int hdrIso[LR_MAX_FRAMES];
    uint64_t hdrExpNs[LR_MAX_FRAMES];
    double hdrNorm[LR_MAX_FRAMES];
    uint32_t hdrWeightUsed[LR_MAX_FRAMES];
    uint64_t hdrActivePixels[LR_MAX_FRAMES];
    uint64_t hdrSatPixels[LR_MAX_FRAMES];
    uint64_t hdrAllSatPixels;
    uint64_t hdrWeightedPixels;
    uint32_t hdrMaxWeightSum;
    uint32_t hdrOutMul;       /* adaptive full-range output multiplier: 4/2/1 */
    uint32_t hdrMaxAcc;       /* largest fused value at fixed 1/16 reference-raw units */
    uint32_t hdrMaxStored;    /* per-channel reduced white ceiling used for planning */
    int hdrBaselineEv100;     /* DNG BaselineExposure in 1/100 EV: 0, +100 or +200 */
    uint64_t accumNs;
    uint64_t writeNs;
} LinearRawHandle;

#ifdef THYME_LINEAR_RAW_PC
static uint64_t lr_now_ns(void) {
    return (uint64_t)clock() * 1000000000ULL / (uint64_t)CLOCKS_PER_SEC;
}
#else
static uint64_t lr_now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
}
#endif

static int lr_color_at(int cfa, int x, int y) {
    const int px = x & 1, py = y & 1;
    switch (cfa) {
        case 0: /* RGGB */
            return py == 0 ? (px == 0 ? 0 : 1) : (px == 0 ? 1 : 2);
        case 1: /* GRBG */
            return py == 0 ? (px == 0 ? 1 : 0) : (px == 0 ? 2 : 1);
        case 2: /* GBRG */
            return py == 0 ? (px == 0 ? 1 : 2) : (px == 0 ? 0 : 1);
        case 3: /* BGGR */
            return py == 0 ? (px == 0 ? 2 : 1) : (px == 0 ? 1 : 0);
        default:
            return -1;
    }
}

static int lr_scale_k(int whiteLevel) {
    if (whiteLevel <= 0 || whiteLevel > 65535) return 0;
    int k = 65535 / whiteLevel;
    return k > 64 ? 64 : k;
}

static void lr_destroy(LinearRawHandle *h) {
    if (!h) return;
    if (h->magic == LR_MAGIC) {
        free(h->acc);
        h->acc = NULL;
        free(h->weights);
        h->weights = NULL;
        h->magic = 0;
    }
    free(h);
}

static LinearRawHandle *lr_create(int factor, int cfa, int frames, int *err) {
    if (err) *err = 0;
    if (!(factor == 2 || factor == 3) || cfa < 0 || cfa > 3 || frames < 1 || frames > LR_MAX_FRAMES) {
        if (err) *err = 1;
        return NULL;
    }
    const int outW = LR_RAW_W / factor;
    const int outH = LR_RAW_H / factor;
    const uint64_t pixels = (uint64_t)outW * (uint64_t)outH;
    if ((factor == 2 && (outW != 6016 || outH != 4512)) ||
        (factor == 3 && (outW != 4010 || outH != 3008)) ||
        pixels * 3ULL * 2ULL > (uint64_t)SIZE_MAX) {
        if (err) *err = 2;
        return NULL;
    }
    LinearRawHandle *h = (LinearRawHandle *)calloc(1, sizeof(*h));
    if (!h) { if (err) *err = 3; return NULL; }
    h->acc = (uint16_t *)calloc((size_t)(pixels * 3ULL), sizeof(uint16_t));
    if (!h->acc) { free(h); if (err) *err = 4; return NULL; }
    h->magic = LR_MAGIC;
    h->factor = factor;
    h->cfa = cfa;
    h->frames = frames;
    h->outW = outW;
    h->outH = outH;
    h->hdr = 0;
    LR_LOGI("create factor=%d cfa=%d frames=%d out=%dx%d kernel=%s accumulatorBytes=%llu fixedScale=%d",
            factor, cfa, frames, outW, outH,
            factor == 2 ? "symmetric_bilinear_4phase" : "overlap_symmetric_normalized",
            (unsigned long long)(pixels * 6ULL), LR_FIXED_SCALE);
    return h;
}

static LinearRawHandle *lr_create_hdr(int factor, int cfa, int frames, int *err) {
    if (err) *err = 0;
    if (!(factor == 2 || factor == 3) || cfa < 0 || cfa > 3 || frames < 1 || frames > LR_MAX_FRAMES) {
        if (err) *err = 1;
        return NULL;
    }
    const int outW = LR_RAW_W / factor;
    const int outH = LR_RAW_H / factor;
    const uint64_t pixels = (uint64_t)outW * (uint64_t)outH;
    if ((factor == 2 && (outW != 6016 || outH != 4512)) ||
        (factor == 3 && (outW != 4010 || outH != 3008)) ||
        pixels * 3ULL * 2ULL > (uint64_t)SIZE_MAX || pixels > (uint64_t)SIZE_MAX) {
        if (err) *err = 2;
        return NULL;
    }
    LinearRawHandle *h = (LinearRawHandle *)calloc(1, sizeof(*h));
    if (!h) { if (err) *err = 3; return NULL; }
    h->acc = (uint16_t *)calloc((size_t)(pixels * 3ULL), sizeof(uint16_t));
    h->weights = (uint8_t *)calloc((size_t)pixels, sizeof(uint8_t));
    if (!h->acc || !h->weights) {
        free(h->acc); free(h->weights); free(h);
        if (err) *err = 4;
        return NULL;
    }
    h->magic = LR_MAGIC;
    h->factor = factor;
    h->cfa = cfa;
    h->frames = frames;
    h->outW = outW;
    h->outH = outH;
    h->hdr = 1;
    h->hdrOutMul = 1;
    LR_LOGI("HDR create factor=%d cfa=%d frames=%d out=%dx%d kernel=%s accumulatorBytes=%llu weightsBytes=%llu totalNativeBytes=%llu fixedScale=%d headroomEV=2.0",
            factor, cfa, frames, outW, outH,
            factor == 2 ? "symmetric_bilinear_4phase" : "overlap_symmetric_normalized",
            (unsigned long long)(pixels * 6ULL), (unsigned long long)pixels,
            (unsigned long long)(pixels * 7ULL), LR_HDR_FIXED_SCALE);
    return h;
}

/*
 * Choose the largest power-of-two output multiplier that keeps the actual
 * fused maximum inside the reduced white level.  This preserves all extended
 * highlights present in this capture while avoiding an unnecessary global
 * darkening when the scene did not exceed the reference white.  The matching
 * DNG BaselineExposure is 0 EV for x4, +1 EV for x2 and +2 EV for x1.
 */
static int lr_hdr_plan_output(LinearRawHandle *h) {
    if (!h || h->magic != LR_MAGIC || !h->hdr || !h->weights || !h->acc || h->framesAdded != h->frames) return -1;
    const uint64_t pixels = (uint64_t)h->outW * (uint64_t)h->outH;
    uint32_t mx = 0;
    for (uint64_t p = 0; p < pixels; p++) {
        if (h->weights[p] == 0u) continue;
        const uint16_t *a = h->acc + p * 3ULL;
        for (int c = 0; c < 3; c++) if (a[c] > mx) mx = a[c];
    }
    int black[3] = {h->hdrBlR, h->hdrBlG, h->hdrBlB};
    uint32_t ceiling = 0;
    for (int c = 0; c < 3; c++) {
        const uint32_t w = (uint32_t)(LR_HDR_RAW_WHITE - black[c]) * 64u;
        if (w > ceiling) ceiling = w;
    }
    uint32_t mul = 1;
    if ((uint64_t)mx * 4ULL <= (uint64_t)ceiling) mul = 4;
    else if ((uint64_t)mx * 2ULL <= (uint64_t)ceiling) mul = 2;
    h->hdrMaxAcc = mx;
    h->hdrMaxStored = ceiling;
    h->hdrOutMul = mul;
    h->hdrBaselineEv100 = mul == 4u ? 0 : (mul == 2u ? 100 : 200);
    LR_LOGI("HDR plan maxNormalizedAcc=%u outputMultiplier=%u baselineExposureEV=%+.2f maxStoredWhite=%u",
            mx, mul, h->hdrBaselineEv100 / 100.0, ceiling);
    return 0;
}

/* Configure one measured exposure.  Called before workers start on a frame. */
static int lr_hdr_prepare_frame(LinearRawHandle *h, int iso, uint64_t expNs,
                                int blR, int blG, int blB) {
    if (!h || h->magic != LR_MAGIC || !h->hdr || !h->weights || h->framesAdded >= h->frames) return -1;
    if (iso <= 0 || expNs == 0 || blR < 0 || blG < 0 || blB < 0 ||
        blR > LR_HDR_RAW_WHITE || blG > LR_HDR_RAW_WHITE || blB > LR_HDR_RAW_WHITE) return -2;
    const double ei = (double)iso * (double)expNs;
    if (!(ei > 0.0) || !isfinite(ei)) return -3;
    if (h->framesAdded == 0) {
        h->hdrRefIso = iso;
        h->hdrRefExpNs = expNs;
    }
    const double er = (double)h->hdrRefIso * (double)h->hdrRefExpNs;
    const double norm = er / ei; /* e_ref / e_i: under-exposure is lifted, over-exposure attenuated */
    if (!(norm > 0.0) || !isfinite(norm) || norm > 1.0e5) return -4;
    const double scaleQ = norm * 65536.0;
    if (!(scaleQ >= 1.0) || scaleQ > 1.0e12) return -5;
    /* Photon-limited SNR after normalisation grows with captured exposure. Reference gets 4,
     * -2 EV gets about 1 and +2 EV about 16.  Actual measured ratios are used, not requests. */
    double wd = 4.0 * (ei / er);
    if (!(wd >= 1.0)) wd = 1.0;
    if (wd > 32.0) wd = 32.0;
    const uint32_t w = (uint32_t)floor(wd + 0.5);
    h->hdrBlR = blR; h->hdrBlG = blG; h->hdrBlB = blB;
    h->hdrScaleQ = (uint64_t)floor(scaleQ + 0.5);
    h->hdrWeight = w < 1u ? 1u : (w > 32u ? 32u : w);
    h->hdrIso[h->framesAdded] = iso;
    h->hdrExpNs[h->framesAdded] = expNs;
    h->hdrNorm[h->framesAdded] = norm;
    h->hdrWeightUsed[h->framesAdded] = h->hdrWeight;
    h->hdrActivePixels[h->framesAdded] = 0;
    h->hdrSatPixels[h->framesAdded] = 0;
    return 0;
}

/* Returns 1 when this exposure contributed, 0 when it was saturated/out of range. */
static int lr_hdr_add_pixel(LinearRawHandle *h, size_t pix, const uint32_t outQ8[3], int sat) {
    if (sat) return 0;
    const int black[3] = {h->hdrBlR, h->hdrBlG, h->hdrBlB};
    uint32_t v[3];
    for (int c = 0; c < 3; c++) {
        const int64_t sigQ8 = (int64_t)outQ8[c] - (int64_t)black[c] * 8LL;
        if (sigQ8 <= 0) { v[c] = 0; continue; }
        /* outQ8 is raw*8; multiply by norm*2 gives raw-reference*16. */
        const uint64_t val = ((uint64_t)sigQ8 * h->hdrScaleQ + 16384ULL) >> 15;
        const uint64_t maxOut = (uint64_t)(LR_HDR_RAW_WHITE - black[c]) * 64ULL;
        if (val > maxOut) return 0; /* beyond the 2 EV headroom: use another exposure */
        v[c] = (uint32_t)val;
    }
    uint16_t *dst = h->acc + pix * 3ULL;
    const uint32_t oldW = h->weights[pix];
    const uint32_t w = h->hdrWeight;
    const uint32_t newW = oldW + w;
    if (newW > 255u) return -1;
    if (oldW == 0u) {
        dst[0] = (uint16_t)v[0]; dst[1] = (uint16_t)v[1]; dst[2] = (uint16_t)v[2];
    } else {
        for (int c = 0; c < 3; c++) {
            const uint64_t num = (uint64_t)dst[c] * oldW + (uint64_t)v[c] * w;
            dst[c] = (uint16_t)((num + newW / 2u) / newW);
        }
    }
    h->weights[pix] = (uint8_t)newW;
    return 1;
}

static int lr3_weight(int dx, int dy) {
    const int r2 = dx * dx + dy * dy;
    if (r2 == 0) return LR3_W_R0;
    if (r2 == 1) return LR3_W_R1;
    if (r2 == 2) return LR3_W_R2;
    if (r2 == 4) return LR3_W_R4;
    return 0;
}

/*
 * Add one disjoint output-row band. rawWindowStart is the global raw row of
 * raw[0]. The caller includes the kernel halo on both sides. Out-of-image
 * neighbours are replaced by the same-phase primary sample (2x2) or mirrored
 * across the edge (3x3), preserving Bayer parity and flat-field unity.
 */
static int lr_accumulate_band_count(LinearRawHandle *h, const uint16_t *raw,
                                    int rawWindowStart, int outRowStart, int outRows,
                                    uint64_t *activeOut, uint64_t *satOut) {
    if (!h || h->magic != LR_MAGIC || !raw || !h->acc) return -1;
    const int factor = h->factor, outW = h->outW;
    if (rawWindowStart < 0 || rawWindowStart >= LR_RAW_H ||
        outRowStart < 0 || outRows < 1 || outRowStart + outRows > h->outH) return -2;
    uint64_t bandActive = 0, bandSat = 0;
    for (int r = 0; r < outRows; r++) {
        const int oy = outRowStart + r;
        const int gy0 = oy * factor;
        uint16_t *dst = h->acc + ((size_t)(outRowStart + r) * (size_t)outW) * 3ULL;
        for (int bx = 0; bx < outW; bx++) {
            uint32_t out[3] = {0, 0, 0};
            int sat = 0;
            if (factor == 2) {
                /* Four phases, each bilinearly interpolated at (gy0+0.5, gx0+0.5). */
                uint32_t phaseSum[3] = {0, 0, 0};
                int phaseN[3] = {0, 0, 0};
                const int gx0 = bx * 2;
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        const int c = lr_color_at(h->cfa, gx0 + dx, gy0 + dy);
                        if (c < 0 || c > 2) return -4;
                        const int xp = gx0 + dx, yp = gy0 + dy;
                        int xs = xp + (dx == 0 ? 2 : -2);
                        int ys = yp + (dy == 0 ? 2 : -2);
                        if (xs < 0 || xs >= LR_RAW_W) xs = xp;
                        if (ys < 0 || ys >= LR_RAW_H) ys = yp;
                        const int ry = yp - rawWindowStart, rys = ys - rawWindowStart;
                        if (ry < 0 || rys < 0) return -5;
                        const uint16_t *row = raw + (size_t)ry * LR_RAW_W;
                        const uint16_t *rowS = raw + (size_t)rys * LR_RAW_W;
                        /* 9 + 3 + 3 + 1 = 16: exact bilinear weights around the centre. */
                        const uint32_t vp = row[xp], vx = row[xs], vy = rowS[xp], vd = rowS[xs];
                        if (h->hdr && (vp >= LR_HDR_SAT_THRESHOLD || vx >= LR_HDR_SAT_THRESHOLD ||
                                       vy >= LR_HDR_SAT_THRESHOLD || vd >= LR_HDR_SAT_THRESHOLD)) sat = 1;
                        phaseSum[c] += 9u * vp + 3u * vx + 3u * vy + vd;
                        phaseN[c]++;
                    }
                }
                for (int c = 0; c < 3; c++) {
                    if (phaseN[c] < 1) return -4;
                    /* phaseSum is raw*16 per phase; average phases and quantise to 1/8 raw. */
                    const uint32_t den = 2u * (uint32_t)phaseN[c];
                    out[c] = (phaseSum[c] + den / 2u) / den;
                }
            } else {
                /* 3x3: overlapping symmetric window, per-channel weight normalisation. */
                const int cx = bx * 3 + 1, cy = gy0 + 1;
                uint64_t wv[3] = {0, 0, 0};
                uint32_t sw[3] = {0, 0, 0};
                for (int dy = -LR3_RADIUS; dy <= LR3_RADIUS; dy++) {
                    for (int dx = -LR3_RADIUS; dx <= LR3_RADIUS; dx++) {
                        const int w = lr3_weight(dx, dy);
                        if (w == 0) continue;
                        int gx = cx + dx, gy = cy + dy;
                        if (gx < 0) gx = -gx;
                        else if (gx >= LR_RAW_W) gx = 2 * (LR_RAW_W - 1) - gx;
                        if (gy < 0) gy = -gy;
                        else if (gy >= LR_RAW_H) gy = 2 * (LR_RAW_H - 1) - gy;
                        const int c = lr_color_at(h->cfa, gx, gy);
                        if (c < 0 || c > 2) return -4;
                        const int ry = gy - rawWindowStart;
                        if (ry < 0) return -5;
                        const uint16_t v = raw[(size_t)ry * LR_RAW_W + gx];
                        if (h->hdr && v >= LR_HDR_SAT_THRESHOLD) sat = 1;
                        sw[c] += (uint32_t)w;
                        wv[c] += (uint64_t)w * (uint64_t)v;
                    }
                }
                for (int c = 0; c < 3; c++) {
                    if (sw[c] == 0) return -4;
                    out[c] = (uint32_t)((wv[c] * LR_FIXED_SCALE + sw[c] / 2u) / sw[c]);
                }
            }
            if (h->hdr) {
                const size_t pix = (size_t)(outRowStart + r) * (size_t)outW + (size_t)bx;
                const int added = lr_hdr_add_pixel(h, pix, out, sat);
                if (added < 0) return -6;
                if (added) bandActive++; else bandSat++;
            } else {
                uint16_t *p = dst + (size_t)bx * 3ULL;
                for (int c = 0; c < 3; c++) {
                    const uint32_t total = (uint32_t)p[c] + out[c];
                    if (total > 65535U) return -3; /* explicit uint16 accumulator guard */
                    p[c] = (uint16_t)total;
                }
            }
        }
    }
    if (activeOut) *activeOut += bandActive;
    if (satOut) *satOut += bandSat;
    return 0;
}

static int lr_accumulate_band(LinearRawHandle *h, const uint16_t *raw,
                              int rawWindowStart, int outRowStart, int outRows) {
    return lr_accumulate_band_count(h, raw, rawWindowStart, outRowStart, outRows, NULL, NULL);
}

/*
 * Encode one RGB16 output row from the accumulator. Black pedestal is baked out:
 * output = round((sum - black*denom) * k / denom), clamped at zero, where
 * denom = frames * LR_FIXED_SCALE (the accumulator stores fixed-point means).
 * darktable 5.6.2 / RawSpeed ignores DNG BlackLevel when SamplesPerPixel != 1
 * (rawspeed issue #215), so the DNG records BlackLevel=0 and the reduced white.
 */
static int lr_encode_row(const LinearRawHandle *h, int y, int k,
                         int blR, int blG, int blB, uint8_t *dst) {
    if (!h || h->magic != LR_MAGIC || !h->acc || !dst || y < 0 || y >= h->outH || k <= 0) return -1;
    if (h->hdr) {
        if (!h->weights) return -1;
        const int black[3] = {h->hdrBlR, h->hdrBlG, h->hdrBlB};
        for (int x = 0; x < h->outW; x++) {
            const size_t pix = (size_t)y * (size_t)h->outW + (size_t)x;
            for (int c = 0; c < 3; c++) {
                uint32_t v;
                if (h->weights[pix] == 0u) v = (uint32_t)(LR_HDR_RAW_WHITE - black[c]) * 64u;
                else {
                    v = (uint32_t)h->acc[pix * 3u + (size_t)c] * h->hdrOutMul;
                    const uint32_t ceiling = (uint32_t)(LR_HDR_RAW_WHITE - black[c]) * 64u;
                    if (v > ceiling) v = ceiling;
                }
                dst[x * 6 + c * 2] = (uint8_t)v;
                dst[x * 6 + c * 2 + 1] = (uint8_t)(v >> 8);
            }
        }
        return 0;
    }
    const uint16_t *src = h->acc + ((size_t)y * (size_t)h->outW) * 3ULL;
    const int black[3] = {blR, blG, blB};
    for (int x = 0; x < h->outW; x++) {
        for (int c = 0; c < 3; c++) {
            const uint32_t denom = (uint32_t)LR_FIXED_SCALE * (uint32_t)h->frames;
            uint32_t v = 0;
            if (denom > 0) {
                const int64_t signal = (int64_t)src[x * 3 + c] - (int64_t)black[c] * (int64_t)denom;
                if (signal > 0) {
                    const uint64_t num = (uint64_t)signal * (uint64_t)k;
                    v = (uint32_t)((num + denom / 2ULL) / denom);
                    if (v > 65535U) v = 65535U;
                }
            }
            dst[x * 6 + c * 2] = (uint8_t)v;
            dst[x * 6 + c * 2 + 1] = (uint8_t)(v >> 8);
        }
    }
    return 0;
}

/* v0.9.27: one stored LinearRaw output value, mirroring lr_encode_row exactly. */
static uint16_t lr_encoded_value(const LinearRawHandle *h, int y, int x, int c, int k,
                                 int blR, int blG, int blB) {
    if (h->hdr) {
        const int black[3] = {h->hdrBlR, h->hdrBlG, h->hdrBlB};
        const size_t pix = (size_t)y * (size_t)h->outW + (size_t)x;
        uint32_t v;
        if (h->weights[pix] == 0u) v = (uint32_t)(LR_HDR_RAW_WHITE - black[c]) * 64u;
        else {
            v = (uint32_t)h->acc[pix * 3u + (size_t)c] * h->hdrOutMul;
            const uint32_t ceiling = (uint32_t)(LR_HDR_RAW_WHITE - black[c]) * 64u;
            if (v > ceiling) v = ceiling;
        }
        return (uint16_t)v;
    }
    const uint16_t *src = h->acc + ((size_t)y * (size_t)h->outW) * 3ULL;
    const int black[3] = {blR, blG, blB};
    const uint32_t denom = (uint32_t)LR_FIXED_SCALE * (uint32_t)h->frames;
    uint32_t v = 0;
    if (denom > 0) {
        const int64_t signal = (int64_t)src[x * 3 + c] - (int64_t)black[c] * (int64_t)denom;
        if (signal > 0) {
            const uint64_t num = (uint64_t)signal * (uint64_t)k;
            v = (uint32_t)((num + denom / 2ULL) / denom);
            if (v > 65535U) v = 65535U;
        }
    }
    return (uint16_t)v;
}

static void lr_sof3_count3(const uint16_t *tile, int w, int h, uint32_t freq[17]) {
    memset(freq, 0, 17 * sizeof(uint32_t));
    for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
            for (int c = 0; c < 3; c++) {
                uint16_t v = tile[((size_t)y * (size_t)w + (size_t)x) * 3u + (size_t)c];
                uint16_t pred = (x == 0) ? ((y == 0) ? 32768u : tile[((size_t)(y - 1) * (size_t)w + (size_t)x) * 3u + (size_t)c])
                                        : tile[((size_t)y * (size_t)w + (size_t)(x - 1)) * 3u + (size_t)c];
                int d = (int)(int16_t)((uint16_t)(v - pred));
                int s = (d == 0) ? 0 : (32 - __builtin_clz((unsigned)(d < 0 ? -d : d)));
                freq[s]++;
            }
        }
    }
}

/* v0.9.27: RGB16 3-component lossless JPEG SOF3 tile, Nf=3, P=16, predictor=1, SPP=3, PlanarConfig=1.
 * This is the exact layout validated by the PC probe against darktable 5.6.2. */
static int lr_sof3_encode_tile3(const uint16_t *tile, int w, int h, BitWriter *out, int *maxLenOut) {
    uint32_t freq[17];
    uint8_t bits[17], huffval[17], hlen[17];
    uint16_t hcode[17];
    int nsym = 0, maxLen = 0;
    lr_sof3_count3(tile, w, h, freq);
    build_huff_k2(freq, bits, huffval, &nsym, hcode, hlen);
    for (int i = 0; i < 17; i++) if (hlen[i] > maxLen) maxLen = hlen[i];
    if (maxLenOut) *maxLenOut = maxLen;
    if (bw_byte_raw(out, 0xFF) || bw_byte_raw(out, 0xD8)) return -1;
    uint16_t lh = (uint16_t)(2 + 1 + 16 + nsym);
    if (bw_byte_raw(out, 0xFF) || bw_byte_raw(out, 0xC4)) return -1;
    if (bw_byte_raw(out, (uint8_t)(lh >> 8)) || bw_byte_raw(out, (uint8_t)(lh & 0xFF))) return -1;
    if (bw_byte_raw(out, 0x00)) return -1;
    for (int i = 1; i <= 16; i++) if (bw_byte_raw(out, bits[i])) return -1;
    for (int i = 0; i < nsym; i++) if (bw_byte_raw(out, huffval[i])) return -1;
    uint8_t sof3[] = {0xFF, 0xC3, 0x00, 0x11, 16,
                      (uint8_t)(h >> 8), (uint8_t)(h & 0xFF),
                      (uint8_t)(w >> 8), (uint8_t)(w & 0xFF),
                      3, 1, 0x11, 0, 2, 0x11, 0, 3, 0x11, 0};
    for (size_t i = 0; i < sizeof(sof3); i++) if (bw_byte_raw(out, sof3[i])) return -1;
    uint8_t sos[] = {0xFF, 0xDA, 0x00, 0x0C, 3, 1, 0, 2, 0, 3, 0, 1, 0, 0};
    for (size_t i = 0; i < sizeof(sos); i++) if (bw_byte_raw(out, sos[i])) return -1;
    out->acc = 0; out->nbits = 0;
    for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
            for (int c = 0; c < 3; c++) {
                size_t i = ((size_t)y * (size_t)w + (size_t)x) * 3u + (size_t)c;
                uint16_t v = tile[i];
                uint16_t pred = (x == 0) ? ((y == 0) ? 32768u : tile[((size_t)(y - 1) * (size_t)w + (size_t)x) * 3u + (size_t)c])
                                        : tile[((size_t)y * (size_t)w + (size_t)(x - 1)) * 3u + (size_t)c];
                int d = (int)(int16_t)((uint16_t)(v - pred));
                int s = (d == 0) ? 0 : (32 - __builtin_clz((unsigned)(d < 0 ? -d : d)));
                if (bw_putbits(out, hcode[s], hlen[s])) return -1;
                if (s && s != 16) {
                    uint32_t amp = (d > 0) ? (uint32_t)d : (uint32_t)(d + (1 << s) - 1);
                    if (bw_putbits(out, amp, s)) return -1;
                }
            }
        }
    }
    if (bw_flush_ones(out)) return -1;
    if (bw_byte_raw(out, 0xFF) || bw_byte_raw(out, 0xD9)) return -1;
    return 0;
}

typedef struct {
    uint8_t *buf;
    size_t len;
    int maxLen;
} Sof3TileResult;

static int lr_sof3_encode_tile_at(LinearRawHandle *h, int TS, int cols, int idx, int k,
                                  int blR, int blG, int blB, uint16_t *tile,
                                  Sof3TileResult *out) {
    const int ty = idx / cols, tx = idx % cols;
    const int y0 = ty * TS, x0 = tx * TS;
    const int yh = (y0 + TS <= h->outH) ? TS : (h->outH - y0);
    const int xw = (x0 + TS <= h->outW) ? TS : (h->outW - x0);
    memset(tile, 0, (size_t)TS * TS * 3u * 2u);
    for (int yy = 0; yy < yh; yy++) for (int xx = 0; xx < xw; xx++) for (int c = 0; c < 3; c++)
        tile[((size_t)yy * TS + (size_t)xx) * 3u + (size_t)c] =
            lr_encoded_value(h, y0 + yy, x0 + xx, c, k, blR, blG, blB);
    BitWriter bw;
    memset(&bw, 0, sizeof(bw));
    int ml = 0;
    int rc = lr_sof3_encode_tile3(tile, TS, TS, &bw, &ml);
    if (rc) { free(bw.buf); return rc; }
    out->buf = bw.buf;
    out->len = bw.len;
    out->maxLen = ml;
    return 0;
}

static int lr_finalize_sof3_file_seq(LinearRawHandle *h, const char *outPath,
                                     int blR, int blG, int blB, int whiteLevel, int threads,
                                     uint64_t *encodeNs, uint64_t *payloadBytes, int *tileCount,
                                     int *maxCodeLen, int *tileCols, uint32_t **countsOut) {
    (void)threads;
    if (!h || h->magic != LR_MAGIC || !h->acc || !outPath || h->framesAdded != h->frames) return -1;
    const int k = lr_scale_k(whiteLevel);
    if (k <= 0) return -2;
    if (blR < 0 || blG < 0 || blB < 0 || blR > whiteLevel || blG > whiteLevel || blB > whiteLevel) return -20;
    if (h->hdr && !h->weights) return -21;
    const int TS = 256;
    const int cols = (h->outW + TS - 1) / TS, rows = (h->outH + TS - 1) / TS;
    const int n = cols * rows;
    uint32_t *counts = (uint32_t *)calloc((size_t)n, sizeof(uint32_t));
    uint16_t *tile = (uint16_t *)malloc((size_t)TS * (size_t)TS * 3u * sizeof(uint16_t));
    if (!counts || !tile) { free(counts); free(tile); return -5; }
    int fd = open(outPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd < 0) { free(counts); free(tile); return -7; }
    uint64_t t0 = lr_now_ns();
    uint64_t total = 0; int maxLen = 0; int rc = 0;
    for (int idx = 0; idx < n && !rc; idx++) {
        Sof3TileResult r = {0};
        rc = lr_sof3_encode_tile_at(h, TS, cols, idx, k, blR, blG, blB, tile, &r);
        if (rc) break;
        if (r.maxLen > maxLen) maxLen = r.maxLen;
        size_t done = 0;
        while (done < r.len) {
            ssize_t w = write(fd, r.buf + done, r.len - done);
            if (w < 0 && errno == EINTR) continue;
            if (w <= 0) { rc = -8; break; }
            done += (size_t)w;
        }
        counts[idx] = (uint32_t)r.len;
        total += r.len;
        free(r.buf);
    }
    if (!rc && fsync(fd)) rc = -10;
    if (close(fd) && !rc) rc = -11;
    if (rc) { unlink(outPath); free(counts); free(tile); return rc; }
    uint64_t dt = lr_now_ns() - t0;
    *encodeNs = dt; *payloadBytes = total; *tileCount = n; *maxCodeLen = maxLen; *tileCols = cols; *countsOut = counts;
    free(tile);
    LR_LOGI("SOF3_LINEAR_OK tiles=%d cols=%d rows=%d payload=%llu maxCodeLen=%d encodeMs=%.3f", n, cols, rows,
            (unsigned long long)total, maxLen, dt / 1000000.0);
    return 0;
}

#ifndef THYME_LINEAR_RAW_PC
typedef struct {
    LinearRawHandle *h;
    int TS, cols, n, k, blR, blG, blB, start, step;
    Sof3TileResult *res;
    volatile int err;
} Sof3EncodeCtx;

static void *lr_sof3_encode_worker(void *arg) {
    Sof3EncodeCtx *c = (Sof3EncodeCtx *)arg;
    uint16_t *tile = (uint16_t *)malloc((size_t)c->TS * (size_t)c->TS * 3u * sizeof(uint16_t));
    if (!tile) { c->err = -5; return NULL; }
    for (int idx = c->start; idx < c->n && !c->err; idx += c->step) {
        int rc = lr_sof3_encode_tile_at(c->h, c->TS, c->cols, idx, c->k, c->blR, c->blG, c->blB, tile, &c->res[idx]);
        if (rc) { c->err = rc; break; }
    }
    free(tile);
    return NULL;
}
#endif

/* v0.9.29: 432 independent 256x256 tiles are encoded by up to four pthread workers
 * into private memory buffers (no CPU affinity), then the main thread emits them
 * in tile order and builds the same offset/count table as the single-thread path. */
static int lr_finalize_sof3_file(LinearRawHandle *h, const char *outPath,
                                 int blR, int blG, int blB, int whiteLevel, int threads,
                                 uint64_t *encodeNs, uint64_t *payloadBytes, int *tileCount,
                                 int *maxCodeLen, int *tileCols, uint32_t **countsOut) {
    int nt = threads < 1 ? 1 : (threads > 4 ? 4 : threads);
#ifndef THYME_LINEAR_RAW_PC
    if (nt <= 1) return lr_finalize_sof3_file_seq(h, outPath, blR, blG, blB, whiteLevel, threads,
                                                   encodeNs, payloadBytes, tileCount, maxCodeLen, tileCols, countsOut);
    if (!h || h->magic != LR_MAGIC || !h->acc || !outPath || h->framesAdded != h->frames) return -1;
    const int k = lr_scale_k(whiteLevel);
    if (k <= 0) return -2;
    if (blR < 0 || blG < 0 || blB < 0 || blR > whiteLevel || blG > whiteLevel || blB > whiteLevel) return -20;
    if (h->hdr && !h->weights) return -21;
    const int TS = 256;
    const int cols = (h->outW + TS - 1) / TS, rows = (h->outH + TS - 1) / TS;
    const int n = cols * rows;
    uint32_t *counts = (uint32_t *)calloc((size_t)n, sizeof(uint32_t));
    Sof3TileResult *res = (Sof3TileResult *)calloc((size_t)n, sizeof(Sof3TileResult));
    if (!counts || !res) { free(counts); free(res); return -5; }
    int fd = open(outPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd < 0) { free(counts); free(res); return -7; }
    uint64_t t0 = lr_now_ns();
    pthread_t th[4]; Sof3EncodeCtx ctx[4]; int launched = 0;
    for (int i = 0; i < nt; i++) {
        ctx[i].h = h; ctx[i].TS = TS; ctx[i].cols = cols; ctx[i].n = n; ctx[i].k = k;
        ctx[i].blR = blR; ctx[i].blG = blG; ctx[i].blB = blB;
        ctx[i].start = i; ctx[i].step = nt; ctx[i].res = res; ctx[i].err = 0;
        if (pthread_create(&th[i], NULL, lr_sof3_encode_worker, &ctx[i]) == 0) launched++;
        else ctx[i].err = -30;
    }
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
    int rc = 0;
    for (int i = 0; i < nt; i++) if (ctx[i].err) { rc = ctx[i].err; break; }
    uint64_t total = 0; int maxLen = 0;
    if (!rc) {
        for (int i = 0; i < n; i++) {
            if (!res[i].buf || res[i].len == 0) { rc = -31; break; }
            if (res[i].maxLen > maxLen) maxLen = res[i].maxLen;
            size_t done = 0;
            while (done < res[i].len) {
                ssize_t w = write(fd, res[i].buf + done, res[i].len - done);
                if (w < 0 && errno == EINTR) continue;
                if (w <= 0) { rc = -8; break; }
                done += (size_t)w;
            }
            if (rc) break;
            counts[i] = (uint32_t)res[i].len;
            total += res[i].len;
        }
    }
    if (!rc && fsync(fd)) rc = -10;
    if (close(fd) && !rc) rc = -11;
    for (int i = 0; i < n; i++) free(res[i].buf);
    free(res);
    if (rc) { unlink(outPath); free(counts); return rc; }
    uint64_t dt = lr_now_ns() - t0;
    *encodeNs = dt; *payloadBytes = total; *tileCount = n; *maxCodeLen = maxLen; *tileCols = cols; *countsOut = counts;
    LR_LOGI("SOF3_LINEAR_OK tiles=%d cols=%d rows=%d payload=%llu maxCodeLen=%d encodeMs=%.3f threads=%d", n, cols, rows,
            (unsigned long long)total, maxLen, dt / 1000000.0, nt);
    return 0;
#else
    return lr_finalize_sof3_file_seq(h, outPath, blR, blG, blB, whiteLevel, threads,
                                     encodeNs, payloadBytes, tileCount, maxCodeLen, tileCols, countsOut);
#endif
}

#ifndef THYME_LINEAR_RAW_PC
typedef struct {
    LinearRawHandle *h;
    int fd;
    int *nextBand;
    volatile int *err;
    uint64_t ns;
    uint64_t active;
    uint64_t sat;
} AddWorker;

static void *lr_add_worker(void *arg) {
    AddWorker *w = (AddWorker *)arg;
    LinearRawHandle *h = w->h;
    uint8_t *buf = (uint8_t *)malloc(LR_WINDOW_MAX_BYTES);
    if (!buf) { __sync_lock_test_and_set(w->err, 11); return NULL; }
    const int bands = LR_RAW_H / LR_BAND_RAW_ROWS;
    const int rowsPerBand = LR_BAND_RAW_ROWS / h->factor;
    const uint64_t t0 = lr_now_ns();
    for (;;) {
        if (*w->err) break;
        const int band = __sync_fetch_and_add(w->nextBand, 1);
        if (band >= bands) break;
        const int baseRow = band * LR_BAND_RAW_ROWS;
        const int windowStart = baseRow > 0 ? baseRow - 1 : 0;
        int windowEnd = baseRow + LR_BAND_RAW_ROWS;
        if (windowEnd >= LR_RAW_H) windowEnd = LR_RAW_H - 1;
        const size_t windowBytes = (size_t)(windowEnd - windowStart + 1) * LR_RAW_W * 2ULL;
        if (windowBytes > LR_WINDOW_MAX_BYTES) { __sync_lock_test_and_set(w->err, 14); break; }
        size_t got = 0;
        const off_t base = (off_t)windowStart * (off_t)LR_RAW_W * 2;
        while (got < windowBytes) {
            ssize_t n = pread(w->fd, buf + got, windowBytes - got, base + (off_t)got);
            if (n < 0 && errno == EINTR) continue;
            if (n <= 0) { __sync_lock_test_and_set(w->err, 12); break; }
            got += (size_t)n;
        }
        if (*w->err) break;
        if (lr_accumulate_band_count(h, (const uint16_t *)buf, windowStart,
                                     band * rowsPerBand, rowsPerBand,
                                     h->hdr ? &w->active : NULL, h->hdr ? &w->sat : NULL)) {
            __sync_lock_test_and_set(w->err, 13);
            break;
        }
    }
    w->ns = lr_now_ns() - t0;
    free(buf);
    return NULL;
}

static int lr_add_raw16_file(LinearRawHandle *h, const char *path, int threads, uint64_t *accumNs) {
    if (!h || h->magic != LR_MAGIC || h->hdr || !path || h->framesAdded >= h->frames) return -1;
    if (threads < 1) threads = 1;
    if (threads > LR_MAX_THREADS) threads = LR_MAX_THREADS;
    const int fd = open(path, O_RDONLY);
    if (fd < 0) return -2;
    struct stat st;
    if (fstat(fd, &st) || st.st_size != (off_t)LR_RAW_BYTES) { close(fd); return -3; }
    int nextBand = 0;
    volatile int err = 0;
    pthread_t th[LR_MAX_THREADS];
    AddWorker workers[LR_MAX_THREADS];
    memset(workers, 0, sizeof(workers));
    int launched = 0;
    const uint64_t t0 = lr_now_ns();
    for (int i = 0; i < threads; i++) {
        workers[i].h = h; workers[i].fd = fd; workers[i].nextBand = &nextBand; workers[i].err = &err;
        if (pthread_create(&th[i], NULL, lr_add_worker, &workers[i]) == 0) launched++;
        else break;
    }
    if (launched == 0) { close(fd); return -4; }
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
    close(fd);
    if (err) { LR_LOGE("add failed err=%d", err); return -10 - err; }
    h->framesAdded++;
    const uint64_t dt = lr_now_ns() - t0;
    h->accumNs += dt;
    if (accumNs) *accumNs = dt;
    return 0;
}

static int lr_add_raw16_file_hdr(LinearRawHandle *h, const char *path, int threads,
                                 int iso, uint64_t expNs, int blR, int blG, int blB,
                                 uint64_t *accumNs) {
    if (!h || h->magic != LR_MAGIC || !h->hdr || !path || h->framesAdded >= h->frames) return -1;
    const int fi = h->framesAdded;
    int pr = lr_hdr_prepare_frame(h, iso, expNs, blR, blG, blB);
    if (pr) return -20 + pr;
    if (threads < 1) threads = 1;
    if (threads > LR_MAX_THREADS) threads = LR_MAX_THREADS;
    const int fd = open(path, O_RDONLY);
    if (fd < 0) return -2;
    struct stat st;
    if (fstat(fd, &st) || st.st_size != (off_t)LR_RAW_BYTES) { close(fd); return -3; }
    int nextBand = 0;
    volatile int err = 0;
    pthread_t th[LR_MAX_THREADS];
    AddWorker workers[LR_MAX_THREADS];
    memset(workers, 0, sizeof(workers));
    int launched = 0;
    const uint64_t t0 = lr_now_ns();
    for (int i = 0; i < threads; i++) {
        workers[i].h = h; workers[i].fd = fd; workers[i].nextBand = &nextBand; workers[i].err = &err;
        if (pthread_create(&th[i], NULL, lr_add_worker, &workers[i]) == 0) launched++;
        else break;
    }
    if (launched == 0) { close(fd); return -4; }
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
    close(fd);
    if (err) { LR_LOGE("HDR add failed err=%d", err); return -10 - err; }
    uint64_t active = 0, sat = 0;
    for (int i = 0; i < launched; i++) { active += workers[i].active; sat += workers[i].sat; }
    h->hdrActivePixels[fi] = active;
    h->hdrSatPixels[fi] = sat;
    h->framesAdded++;
    const uint64_t dt = lr_now_ns() - t0;
    h->accumNs += dt;
    if (accumNs) *accumNs = dt;
    LR_LOGI("HDR add frame=%d/%d iso=%d expNs=%llu e_ref/e_i=%.6f weight=%u active=%llu saturated=%llu accumMs=%.3f",
            h->framesAdded, h->frames, iso, (unsigned long long)expNs, h->hdrNorm[fi],
            h->hdrWeightUsed[fi], (unsigned long long)active, (unsigned long long)sat, dt / 1000000.0);
    return 0;
}

typedef struct {
    LinearRawHandle *h;
    int fd;
    int k;
    int blR, blG, blB;
    size_t headerBytes;
    size_t rowBytes;
    int *nextChunk;
    volatile int *err;
} OutWorker;

static void *lr_out_worker(void *arg) {
    OutWorker *w = (OutWorker *)arg;
    LinearRawHandle *h = w->h;
    uint8_t *buf = (uint8_t *)malloc((size_t)LR_OUT_CHUNK_ROWS * w->rowBytes);
    if (!buf) { __sync_lock_test_and_set(w->err, 21); return NULL; }
    const int chunks = (h->outH + LR_OUT_CHUNK_ROWS - 1) / LR_OUT_CHUNK_ROWS;
    for (;;) {
        if (*w->err) break;
        const int ch = __sync_fetch_and_add(w->nextChunk, 1);
        if (ch >= chunks) break;
        const int y0 = ch * LR_OUT_CHUNK_ROWS;
        const int rows = (y0 + LR_OUT_CHUNK_ROWS <= h->outH) ? LR_OUT_CHUNK_ROWS : (h->outH - y0);
        for (int r = 0; r < rows; r++) {
            if (lr_encode_row(h, y0 + r, w->k, w->blR, w->blG, w->blB, buf + (size_t)r * w->rowBytes)) {
                __sync_lock_test_and_set(w->err, 22);
                break;
            }
        }
        if (*w->err) break;
        const size_t bytes = (size_t)rows * w->rowBytes;
        const off_t base = (off_t)w->headerBytes + (off_t)y0 * (off_t)w->rowBytes;
        size_t done = 0;
        while (done < bytes) {
            ssize_t n = pwrite(w->fd, buf + done, bytes - done, base + (off_t)done);
            if (n < 0 && errno == EINTR) continue;
            if (n <= 0) { __sync_lock_test_and_set(w->err, 23); break; }
            done += (size_t)n;
        }
    }
    free(buf);
    return NULL;
}

static int lr_finalize_file(LinearRawHandle *h, const char *headerPath, const char *outPath,
                            int blR, int blG, int blB, int whiteLevel, int threads,
                            uint64_t *writeNs, uint64_t *outBytes, int *outK) {
    if (!h || h->magic != LR_MAGIC || !headerPath || !outPath || h->framesAdded != h->frames) return -1;
    const int k = lr_scale_k(whiteLevel);
    if (k <= 0) return -2;
    if (blR < 0 || blG < 0 || blB < 0 || blR > whiteLevel || blG > whiteLevel || blB > whiteLevel) return -20;
    if (threads < 1) threads = 1;
    if (threads > LR_MAX_THREADS) threads = LR_MAX_THREADS;
    if (h->hdr) {
        if (!h->weights) return -21;
        uint64_t allSat = 0, weighted = 0;
        uint32_t maxW = 0;
        const uint64_t pixels = (uint64_t)h->outW * (uint64_t)h->outH;
        for (uint64_t p = 0; p < pixels; p++) {
            const uint32_t w = h->weights[p];
            if (w == 0u) allSat++;
            else { weighted++; if (w > maxW) maxW = w; }
        }
        h->hdrAllSatPixels = allSat;
        h->hdrWeightedPixels = weighted;
        h->hdrMaxWeightSum = maxW;
    }
    const int hf = open(headerPath, O_RDONLY);
    if (hf < 0) return -3;
    struct stat hs;
    if (fstat(hf, &hs) || hs.st_size < 8 || hs.st_size > 16 * 1024 * 1024) { close(hf); return -4; }
    const size_t headerBytes = (size_t)hs.st_size;
    uint8_t *head = (uint8_t *)malloc(headerBytes);
    if (!head) { close(hf); return -5; }
    size_t got = 0;
    while (got < headerBytes) {
        ssize_t n = read(hf, head + got, headerBytes - got);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        got += (size_t)n;
    }
    close(hf);
    if (got != headerBytes || head[0] != 'I' || head[1] != 'I' || head[2] != 42) { free(head); return -6; }
    const int fd = open(outPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd < 0) { free(head); return -7; }
    const uint64_t t0 = lr_now_ns();
    int rc = 0;
    size_t written = 0;
    while (written < headerBytes) {
        ssize_t n = write(fd, head + written, headerBytes - written);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) { rc = -8; break; }
        written += (size_t)n;
    }
    free(head);
    const size_t rowBytes = (size_t)h->outW * 3ULL * 2ULL;
    const uint64_t payload = (uint64_t)rowBytes * (uint64_t)h->outH;
    if (!rc) {
        int nextChunk = 0;
        volatile int err = 0;
        pthread_t th[LR_MAX_THREADS];
        OutWorker workers[LR_MAX_THREADS];
        memset(workers, 0, sizeof(workers));
        int launched = 0;
        for (int i = 0; i < threads; i++) {
            workers[i].h = h; workers[i].fd = fd; workers[i].k = k; workers[i].blR = blR; workers[i].blG = blG; workers[i].blB = blB;
            workers[i].headerBytes = headerBytes;
            workers[i].rowBytes = rowBytes; workers[i].nextChunk = &nextChunk; workers[i].err = &err;
            if (pthread_create(&th[i], NULL, lr_out_worker, &workers[i]) == 0) launched++;
            else break;
        }
        if (launched == 0) rc = -9;
        for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
        if (!rc && err) rc = -100 - err;
    }
    if (!rc && fsync(fd)) rc = -10;
    if (close(fd) && !rc) rc = -11;
    const uint64_t dt = lr_now_ns() - t0;
    if (rc) {
        unlink(outPath);
        LR_LOGE("finalize failed rc=%d", rc);
        return rc;
    }
    h->writeNs = dt;
    if (writeNs) *writeNs = dt;
    if (outBytes) *outBytes = (uint64_t)headerBytes + payload;
    if (outK) *outK = k;
    LR_LOGI("finalize ok out=%dx%d k=%d bytes=%llu writeMs=%.3f frames=%d",
            h->outW, h->outH, k, (unsigned long long)((uint64_t)headerBytes + payload),
            dt / 1000000.0, h->framesAdded);
    if (h->hdr) {
        LR_LOGI("HDR finalize ok frames=%d refIso=%d refExpNs=%llu allSaturatedPixels=%llu weightedPixels=%llu maxWeightSum=%u weightsBytes=%llu totalNativeBytes=%llu outputMultiplier=%u maxNormalizedAcc=%u baselineExposureEV=%+.2f",
                h->framesAdded, h->hdrRefIso, (unsigned long long)h->hdrRefExpNs,
                (unsigned long long)h->hdrAllSatPixels, (unsigned long long)h->hdrWeightedPixels,
                h->hdrMaxWeightSum, (unsigned long long)((uint64_t)h->outW * (uint64_t)h->outH),
                (unsigned long long)((uint64_t)h->outW * (uint64_t)h->outH * 7ULL),
                h->hdrOutMul, h->hdrMaxAcc, h->hdrBaselineEv100 / 100.0);
    }
    return 0;
}

#ifndef THYME_LINEAR_RAW_PC
/*
 * v1.2.0 mono108: streaming 5x5 Malvar-He-Cutler CFA synthesis into a 16-bit
 * single-channel linear image. Only one 256-row band is resident at a time:
 *   corrected float band  (256 + 4) x (12032 + 4) x 4 = 12,517,440 B
 *   mono uint16 band       256 x 12032 x 2           =  6,160,384 B
 * No full-frame float or RGB accumulator is allocated. RAW rows are pread
 * with clamped two-row/two-column halo; every output row is owned by one
 * worker. CFA phase is always the runtime argument, never hard-coded.
 */
#define LR_MONO_MAX_THREADS 8
#define LR_MONO_TS 256
#define LR_MONO_STRIDE (LR_RAW_W + 4)

static int lr_mono_pread_full(int fd, void *buf, size_t n, off_t off) {
    uint8_t *p = (uint8_t *)buf;
    while (n > 0) {
        ssize_t r = pread(fd, p, n, off);
        if (r < 0 && errno == EINTR) continue;
        if (r <= 0) return -1;
        p += r;
        off += (off_t)r;
        n -= (size_t)r;
    }
    return 0;
}

static int lr_mono_write_full(int fd, const void *buf, size_t n) {
    const uint8_t *p = (const uint8_t *)buf;
    while (n > 0) {
        ssize_t w = write(fd, p, n);
        if (w < 0 && errno == EINTR) continue;
        if (w <= 0) return -1;
        p += w;
        n -= (size_t)w;
    }
    return 0;
}

/* Clamped CFA sample, black already subtracted per site colour. */
static int lr_mono_fill_band(int rawFd, float *corr, uint16_t *rowScratch,
                             int yStart, int outRows, int cfa, const int black[3]) {
    for (int cr = 0; cr < outRows + 4; cr++) {
        int gy = yStart + cr - 2;
        if (gy < 0) gy = 0;
        if (gy >= LR_RAW_H) gy = LR_RAW_H - 1;
        if (lr_mono_pread_full(rawFd, rowScratch, (size_t)LR_RAW_W * 2u,
                               (off_t)gy * (off_t)LR_RAW_W * 2) != 0) return -8;
        float *dst = corr + (size_t)cr * LR_MONO_STRIDE;
        for (int x = 0; x < LR_RAW_W; x++) {
            int c = lr_color_at(cfa, x, gy);
            dst[x + 2] = (float)((int)rowScratch[x] - black[c]);
        }
        /* Clamp the two halo columns at each edge (no out-of-range reads). */
        dst[0] = dst[2];
        dst[1] = dst[2];
        dst[LR_RAW_W + 2] = dst[LR_RAW_W + 1];
        dst[LR_RAW_W + 3] = dst[LR_RAW_W + 1];
    }
    return 0;
}

/* Malvar-He-Cutler 2004 gradient-corrected 5x5 kernels, exact 1/8 coefficients. */
static inline float lr_mhc_g(float c, float u1, float d1, float l1, float r1,
                             float u2, float d2, float l2, float r2) {
    return (4.f * c + 2.f * (u1 + d1 + l1 + r1) - (u2 + d2 + l2 + r2)) * 0.125f;
}

static inline float lr_mhc_rb_opp(float c, float u2, float d2, float l2, float r2,
                                  float ul, float ur, float dl, float dr) {
    return (6.f * c + 2.f * (ul + ur + dl + dr) - 1.5f * (u2 + d2 + l2 + r2)) * 0.125f;
}

/* Missing R/B at G with same-colour neighbours horizontal (left/right). */
static inline float lr_mhc_rb_h(float c, float l1, float r1, float l2, float r2,
                                float u2, float d2, float ul, float ur, float dl, float dr) {
    return (5.f * c + 4.f * (l1 + r1) - (l2 + r2) - (ul + ur + dl + dr)
            + 0.5f * (u2 + d2)) * 0.125f;
}

/* Transpose of lr_mhc_rb_h: same-colour neighbours vertical (up/down). */
static inline float lr_mhc_rb_v(float c, float u1, float d1, float l2, float r2,
                                float u2, float d2, float ul, float ur, float dl, float dr) {
    return (5.f * c + 4.f * (u1 + d1) - (u2 + d2) - (ul + ur + dl + dr)
            + 0.5f * (l2 + r2)) * 0.125f;
}

typedef struct {
    const float *corr;
    uint16_t *dst;
    int outRows, yStart, cfa, scaledWhite;
    float effR, effG, effB, invSum, k, maxMono;
    volatile int nextRow;
    volatile int threadsUsed;
} MonoBandJob;

static inline uint16_t lr_mono_pixel(const float *center, int x, int gy, int cfa,
                                     float effR, float effG, float effB, float invSum,
                                     float k, float maxMono, int scaledWhite) {
    const float *p = center + x + 2;
    const float c = p[0];
    const float l1 = p[-1], r1 = p[1], l2 = p[-2], r2 = p[2];
    const float u1 = p[-LR_MONO_STRIDE], d1 = p[LR_MONO_STRIDE];
    const float u2 = p[-2 * LR_MONO_STRIDE], d2 = p[2 * LR_MONO_STRIDE];
    const float ul = p[-LR_MONO_STRIDE - 1], ur = p[-LR_MONO_STRIDE + 1];
    const float dl = p[LR_MONO_STRIDE - 1], dr = p[LR_MONO_STRIDE + 1];
    const int cc = lr_color_at(cfa, x, gy);
    float R, G, B;
    if (cc == 0) {
        R = c;
        G = lr_mhc_g(c, u1, d1, l1, r1, u2, d2, l2, r2);
        B = lr_mhc_rb_opp(c, u2, d2, l2, r2, ul, ur, dl, dr);
    } else if (cc == 2) {
        B = c;
        G = lr_mhc_g(c, u1, d1, l1, r1, u2, d2, l2, r2);
        R = lr_mhc_rb_opp(c, u2, d2, l2, r2, ul, ur, dl, dr);
    } else {
        G = c;
        const int horizontal = lr_color_at(cfa, x ^ 1, gy);
        if (horizontal == 0) {
            R = lr_mhc_rb_h(c, l1, r1, l2, r2, u2, d2, ul, ur, dl, dr);
            B = lr_mhc_rb_v(c, u1, d1, l2, r2, u2, d2, ul, ur, dl, dr);
        } else {
            R = lr_mhc_rb_v(c, u1, d1, l2, r2, u2, d2, ul, ur, dl, dr);
            B = lr_mhc_rb_h(c, l1, r1, l2, r2, u2, d2, ul, ur, dl, dr);
        }
    }
    float mono = (effR * R + effG * G + effB * B) * invSum;
    if (!(mono > 0.f)) mono = 0.f;
    if (mono > maxMono) mono = maxMono;
    int v = (int)(mono * k + 0.5f);
    if (v < 0) v = 0;
    if (v > scaledWhite) v = scaledWhite;
    return (uint16_t)v;
}

static void *lr_mono_synth_worker(void *arg) {
    MonoBandJob *job = (MonoBandJob *)arg;
    for (;;) {
        int r = __sync_fetch_and_add(&job->nextRow, 1);
        if (r >= job->outRows) break;
        const int gy = job->yStart + r;
        const float *center = job->corr + (size_t)(r + 2) * LR_MONO_STRIDE;
        uint16_t *dst = job->dst + (size_t)r * LR_RAW_W;
        for (int x = 0; x < LR_RAW_W; x++) {
            dst[x] = lr_mono_pixel(center, x, gy, job->cfa, job->effR, job->effG, job->effB,
                                   job->invSum, job->k, job->maxMono, job->scaledWhite);
        }
    }
    return NULL;
}

static int lr_mono_synth_band(MonoBandJob *job, int threads) {
    int nt = threads < 1 ? 1 : (threads > LR_MONO_MAX_THREADS ? LR_MONO_MAX_THREADS : threads);
    if (nt > job->outRows) nt = job->outRows;
    job->nextRow = 0;
    pthread_t th[LR_MONO_MAX_THREADS];
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 256u * 1024u);
    int launched = 0;
    for (int i = 1; i < nt; i++) {
        if (pthread_create(&th[launched], &attr, lr_mono_synth_worker, job) == 0) launched++;
        else break;
    }
    pthread_attr_destroy(&attr);
    lr_mono_synth_worker(job);
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
    job->threadsUsed = launched + 1;
    return 0;
}

static int lr_mono_validate_params(int cfa, int blR, int blG, int blB, int whiteLevel,
                                   int scaledWhite, double wR, double wG, double wB,
                                   double gR, double gG, double gB, int threads) {
    if (cfa < 0 || cfa > 3) return -1;
    if (whiteLevel <= 0 || whiteLevel > 65535) return -2;
    if (blR < 0 || blG < 0 || blB < 0 || blR > whiteLevel || blG > whiteLevel || blB > whiteLevel) return -3;
    if (scaledWhite <= 0 || scaledWhite > 65535) return -4;
    if (!isfinite(wR) || !isfinite(wG) || !isfinite(wB) || wR < 0.0 || wG < 0.0 || wB < 0.0) return -5;
    if (!isfinite(gR) || !isfinite(gG) || !isfinite(gB) || !(gR > 0.0) || !(gG > 0.0) || !(gB > 0.0)) return -6;
    if (!(wR * gR + wG * gG + wB * gB > 0.0)) return -7;
    if (threads < 1 || threads > LR_MONO_MAX_THREADS) return -9;
    return lr_scale_k(whiteLevel);
}

static void lr_mono_setup_job(MonoBandJob *job, const float *corr, uint16_t *dst,
                              int yStart, int outRows, int cfa, int whiteLevel, int scaledWhite,
                              double wR, double wG, double wB, double gR, double gG, double gB, int k) {
    memset(job, 0, sizeof(*job));
    const double effR = wR * gR, effG = wG * gG, effB = wB * gB;
    const double sum = effR + effG + effB;
    job->corr = corr; job->dst = dst; job->outRows = outRows; job->yStart = yStart; job->cfa = cfa;
    job->effR = (float)effR; job->effG = (float)effG; job->effB = (float)effB;
    job->invSum = (float)(1.0 / sum);
    job->k = (float)k;
    job->scaledWhite = scaledWhite;
    job->maxMono = (float)((double)scaledWhite / (double)k);
}

static int lr_mono_open_raw(const char *rawPath, int *rawFdOut) {
    int fd = open(rawPath, O_RDONLY);
    if (fd < 0) return -10;
    struct stat st;
    if (fstat(fd, &st) != 0 || st.st_size != (off_t)LR_RAW_BYTES) { close(fd); return -11; }
    *rawFdOut = fd;
    return 0;
}

static int lr_mono108_to_file(const char *rawPath, const char *headerPath, const char *outPath,
                              int cfa, int blR, int blG, int blB, int whiteLevel, int scaledWhite,
                              double wR, double wG, double wB, double gR, double gG, double gB,
                              int threads, uint64_t *elapsedNs, uint64_t *fileBytes,
                              int *threadsUsedOut) {
    int k = lr_mono_validate_params(cfa, blR, blG, blB, whiteLevel, scaledWhite,
                                    wR, wG, wB, gR, gG, gB, threads);
    if (k <= 0) return k;
    int rawFd = -1;
    int rc = lr_mono_open_raw(rawPath, &rawFd);
    if (rc) return rc;
    int hfd = open(headerPath, O_RDONLY);
    if (hfd < 0) { close(rawFd); return -12; }
    struct stat hs;
    if (fstat(hfd, &hs) != 0 || hs.st_size <= 0 || hs.st_size > (off_t)(16 * 1024 * 1024)) {
        close(hfd); close(rawFd); return -13;
    }
    size_t headerBytes = (size_t)hs.st_size;
    uint8_t *header = (uint8_t *)malloc(headerBytes);
    if (!header) { close(hfd); close(rawFd); return -5; }
    if (lr_mono_pread_full(hfd, header, headerBytes, 0) != 0) {
        free(header); close(hfd); close(rawFd); return -14;
    }
    close(hfd);
    int fd = open(outPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd < 0) { free(header); close(rawFd); return -7; }
    float *corr = (float *)malloc((size_t)(LR_MONO_TS + 4) * LR_MONO_STRIDE * sizeof(float));
    uint16_t *dst = (uint16_t *)malloc((size_t)LR_MONO_TS * LR_RAW_W * sizeof(uint16_t));
    uint16_t *rowScratch = (uint16_t *)malloc((size_t)LR_RAW_W * sizeof(uint16_t));
    if (!corr || !dst || !rowScratch) rc = -5;
    const int black[3] = {blR, blG, blB};
    uint64_t t0 = lr_now_ns();
    int usedThreads = 1;
    if (!rc && lr_mono_write_full(fd, header, headerBytes) != 0) rc = -8;
    for (int yStart = 0; !rc && yStart < LR_RAW_H; yStart += LR_MONO_TS) {
        int outRows = (yStart + LR_MONO_TS <= LR_RAW_H) ? LR_MONO_TS : (LR_RAW_H - yStart);
        rc = lr_mono_fill_band(rawFd, corr, rowScratch, yStart, outRows, cfa, black);
        if (rc) break;
        MonoBandJob job;
        lr_mono_setup_job(&job, corr, dst, yStart, outRows, cfa, whiteLevel, scaledWhite,
                          wR, wG, wB, gR, gG, gB, k);
        lr_mono_synth_band(&job, threads);
        if (job.threadsUsed > usedThreads) usedThreads = job.threadsUsed;
        if (lr_mono_write_full(fd, dst, (size_t)outRows * LR_RAW_W * 2u) != 0) { rc = -8; break; }
    }
    if (!rc && fsync(fd) != 0) rc = -10;
    if (close(fd) != 0 && !rc) rc = -11;
    uint64_t dt = lr_now_ns() - t0;
    free(header); free(corr); free(dst); free(rowScratch); close(rawFd);
    if (rc) { unlink(outPath); return rc; }
    uint64_t total = (uint64_t)headerBytes + (uint64_t)LR_RAW_W * (uint64_t)LR_RAW_H * 2ULL;
    *elapsedNs = dt; *fileBytes = total; *threadsUsedOut = usedThreads;
    LR_LOGI("MONO108_OK compressed=false out=%dx%d bytes=%llu elapsedMs=%.3f threads=%d k=%d scaledWhite=%d bandBytes=%llu",
            LR_RAW_W, LR_RAW_H, (unsigned long long)total, dt / 1000000.0, usedThreads, k, scaledWhite,
            (unsigned long long)((size_t)(LR_MONO_TS + 4) * LR_MONO_STRIDE * sizeof(float)
                               + (size_t)LR_MONO_TS * LR_RAW_W * sizeof(uint16_t)));
    return 0;
}

typedef struct {
    uint8_t *buf;
    size_t len;
    int maxLen;
} MonoTileResult;

typedef struct {
    const uint16_t *band;
    int cols, outRows, start, step;
    MonoTileResult *res;
    volatile int err;
} MonoSof3Ctx;

static void *lr_mono_sof3_worker(void *arg) {
    MonoSof3Ctx *c = (MonoSof3Ctx *)arg;
    uint16_t *tile = (uint16_t *)malloc((size_t)LR_MONO_TS * LR_MONO_TS * sizeof(uint16_t));
    if (!tile) { c->err = -5; return NULL; }
    BitWriter bw;
    memset(&bw, 0, sizeof(bw));
    for (int tx = c->start; tx < c->cols && !c->err; tx += c->step) {
        memset(tile, 0, (size_t)LR_MONO_TS * LR_MONO_TS * sizeof(uint16_t));
        const int x0 = tx * LR_MONO_TS;
        const int xw = (x0 + LR_MONO_TS <= LR_RAW_W) ? LR_MONO_TS : (LR_RAW_W - x0);
        for (int yy = 0; yy < c->outRows; yy++) {
            memcpy(tile + (size_t)yy * LR_MONO_TS,
                   c->band + (size_t)yy * LR_RAW_W + x0, (size_t)xw * sizeof(uint16_t));
        }
        bw.len = 0; bw.nbits = 0; bw.acc = 0;
        uint32_t freq[17];
        sof3_count_tile(tile, LR_MONO_TS, LR_MONO_TS, freq);
        if (sof3_encode_tile_with_freq(tile, LR_MONO_TS, LR_MONO_TS, freq, &bw) != 0 || bw.len == 0) {
            c->err = -15; break;
        }
        int ml = 0;
        for (int l = 16; l > 0; l--) if (bw.buf[6 + l] != 0) { ml = l; break; }
        uint8_t *q = (uint8_t *)malloc(bw.len);
        if (!q) { c->err = -5; break; }
        memcpy(q, bw.buf, bw.len);
        c->res[tx].buf = q;
        c->res[tx].len = bw.len;
        c->res[tx].maxLen = ml;
    }
    free(bw.buf);
    free(tile);
    return NULL;
}

static void lr_mono_free_results(MonoTileResult *res, int n) {
    if (!res) return;
    for (int i = 0; i < n; i++) { free(res[i].buf); res[i].buf = NULL; res[i].len = 0; res[i].maxLen = 0; }
}

static int lr_mono108_sof3_to_file(const char *rawPath, const char *payloadPath,
                                   int cfa, int blR, int blG, int blB, int whiteLevel, int scaledWhite,
                                   double wR, double wG, double wB, double gR, double gG, double gB,
                                   int threads, uint64_t *elapsedNs, uint64_t *synthNs, uint64_t *encodeNs,
                                   uint64_t *payloadBytes, int *tileCountOut, int *maxCodeLenOut,
                                   int *tileColsOut, int *threadsUsedOut, uint32_t **countsOut) {
    int k = lr_mono_validate_params(cfa, blR, blG, blB, whiteLevel, scaledWhite,
                                    wR, wG, wB, gR, gG, gB, threads);
    if (k <= 0) return k;
    int rawFd = -1;
    int rc = lr_mono_open_raw(rawPath, &rawFd);
    if (rc) return rc;
    const int cols = (LR_RAW_W + LR_MONO_TS - 1) / LR_MONO_TS;
    const int rows = (LR_RAW_H + LR_MONO_TS - 1) / LR_MONO_TS;
    const int n = cols * rows;
    uint32_t *counts = (uint32_t *)calloc((size_t)n, sizeof(uint32_t));
    MonoTileResult *results = (MonoTileResult *)calloc((size_t)cols, sizeof(MonoTileResult));
    float *corr = (float *)malloc((size_t)(LR_MONO_TS + 4) * LR_MONO_STRIDE * sizeof(float));
    uint16_t *dst = (uint16_t *)malloc((size_t)LR_MONO_TS * LR_RAW_W * sizeof(uint16_t));
    uint16_t *rowScratch = (uint16_t *)malloc((size_t)LR_RAW_W * sizeof(uint16_t));
    if (!counts || !results || !corr || !dst || !rowScratch) rc = -5;
    int fd = -1;
    if (!rc) { fd = open(payloadPath, O_WRONLY | O_CREAT | O_TRUNC, 0600); if (fd < 0) rc = -7; }
    const int black[3] = {blR, blG, blB};
    uint64_t t0 = lr_now_ns(), synthTotal = 0, encodeTotal = 0, totalPayload = 0;
    int maxLen = 0, usedThreads = 1;
    for (int ty = 0; !rc && ty < rows; ty++) {
        const int yStart = ty * LR_MONO_TS;
        const int outRows = (yStart + LR_MONO_TS <= LR_RAW_H) ? LR_MONO_TS : (LR_RAW_H - yStart);
        uint64_t ts = lr_now_ns();
        rc = lr_mono_fill_band(rawFd, corr, rowScratch, yStart, outRows, cfa, black);
        if (rc) break;
        MonoBandJob job;
        lr_mono_setup_job(&job, corr, dst, yStart, outRows, cfa, whiteLevel, scaledWhite,
                          wR, wG, wB, gR, gG, gB, k);
        lr_mono_synth_band(&job, threads);
        if (job.threadsUsed > usedThreads) usedThreads = job.threadsUsed;
        synthTotal += lr_now_ns() - ts;
        uint64_t te = lr_now_ns();
        memset(results, 0, (size_t)cols * sizeof(MonoTileResult));
        int encThreads = threads > LR_MONO_MAX_THREADS ? LR_MONO_MAX_THREADS : threads;
        if (encThreads > cols) encThreads = cols;
        pthread_t eth[LR_MONO_MAX_THREADS];
        MonoSof3Ctx ctx[LR_MONO_MAX_THREADS];
        pthread_attr_t attr;
        pthread_attr_init(&attr);
        pthread_attr_setstacksize(&attr, 256u * 1024u);
        int launched = 0;
        for (int i = 0; i < encThreads; i++) {
            ctx[i].band = dst; ctx[i].cols = cols; ctx[i].outRows = outRows;
            ctx[i].start = i; ctx[i].step = encThreads; ctx[i].res = results; ctx[i].err = 0;
            if (pthread_create(&eth[launched], &attr, lr_mono_sof3_worker, &ctx[i]) == 0) launched++;
            else ctx[i].err = -30;
        }
        pthread_attr_destroy(&attr);
        for (int i = 0; i < launched; i++) pthread_join(eth[i], NULL);
        for (int i = 0; i < encThreads; i++) if (ctx[i].err && !rc) rc = ctx[i].err;
        if (!rc) {
            for (int tx = 0; tx < cols; tx++) {
                if (!results[tx].buf || results[tx].len == 0 || results[tx].len > 0xffffffffULL) { rc = -31; break; }
                if (lr_mono_write_full(fd, results[tx].buf, results[tx].len) != 0) { rc = -8; break; }
                counts[ty * cols + tx] = (uint32_t)results[tx].len;
                totalPayload += results[tx].len;
                if (results[tx].maxLen > maxLen) maxLen = results[tx].maxLen;
            }
        }
        lr_mono_free_results(results, cols);
        encodeTotal += lr_now_ns() - te;
    }
    if (!rc && fsync(fd) != 0) rc = -10;
    if (fd >= 0 && close(fd) != 0 && !rc) rc = -11;
    uint64_t dt = lr_now_ns() - t0;
    free(results); free(corr); free(dst); free(rowScratch); close(rawFd);
    if (rc) { if (fd >= 0) unlink(payloadPath); free(counts); return rc; }
    *elapsedNs = dt; *synthNs = synthTotal; *encodeNs = encodeTotal; *payloadBytes = totalPayload;
    *tileCountOut = n; *maxCodeLenOut = maxLen; *tileColsOut = cols; *threadsUsedOut = usedThreads;
    *countsOut = counts;
    LR_LOGI("MONO108_SOF3_OK tiles=%d cols=%d rows=%d payload=%llu elapsedMs=%.3f synthMs=%.3f encodeMs=%.3f threads=%d maxCodeLen=%d",
            n, cols, rows, (unsigned long long)totalPayload, dt / 1000000.0, synthTotal / 1000000.0,
            encodeTotal / 1000000.0, usedThreads, maxLen);
    return 0;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeMono108ToFile(
        JNIEnv *env, jclass cls, jstring jraw, jstring jheader, jstring jout,
        jint cfa, jint blR, jint blG, jint blB, jint whiteLevel, jint scaledWhite,
        jdouble wR, jdouble wG, jdouble wB, jdouble gR, jdouble gG, jdouble gB, jint threads) {
    (void)cls;
    const char *raw = (*env)->GetStringUTFChars(env, jraw, NULL);
    const char *header = (*env)->GetStringUTFChars(env, jheader, NULL);
    const char *outp = (*env)->GetStringUTFChars(env, jout, NULL);
    if (!raw || !header || !outp) {
        if (raw) (*env)->ReleaseStringUTFChars(env, jraw, raw);
        if (header) (*env)->ReleaseStringUTFChars(env, jheader, header);
        if (outp) (*env)->ReleaseStringUTFChars(env, jout, outp);
        return NULL;
    }
    uint64_t elapsed = 0, bytes = 0;
    int used = 0;
    int rc = lr_mono108_to_file(raw, header, outp, cfa, blR, blG, blB, whiteLevel, scaledWhite,
                                wR, wG, wB, gR, gG, gB, threads, &elapsed, &bytes, &used);
    (*env)->ReleaseStringUTFChars(env, jraw, raw);
    (*env)->ReleaseStringUTFChars(env, jheader, header);
    (*env)->ReleaseStringUTFChars(env, jout, outp);
    if (rc) { LR_LOGE("MONO108_FAIL rc=%d", rc); return NULL; }
    jlongArray out = (*env)->NewLongArray(env, 7);
    if (!out) return NULL;
    jlong v[7] = {(jlong)elapsed, (jlong)bytes, (jlong)LR_RAW_W, (jlong)LR_RAW_H,
                  (jlong)lr_scale_k(whiteLevel), (jlong)used, (jlong)scaledWhite};
    (*env)->SetLongArrayRegion(env, out, 0, 7, v);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeMono108Sof3ToFile(
        JNIEnv *env, jclass cls, jstring jraw, jstring jout,
        jint cfa, jint blR, jint blG, jint blB, jint whiteLevel, jint scaledWhite,
        jdouble wR, jdouble wG, jdouble wB, jdouble gR, jdouble gG, jdouble gB, jint threads) {
    (void)cls;
    const char *raw = (*env)->GetStringUTFChars(env, jraw, NULL);
    const char *outp = (*env)->GetStringUTFChars(env, jout, NULL);
    if (!raw || !outp) {
        if (raw) (*env)->ReleaseStringUTFChars(env, jraw, raw);
        if (outp) (*env)->ReleaseStringUTFChars(env, jout, outp);
        return NULL;
    }
    uint64_t elapsed = 0, synth = 0, encode = 0, payload = 0;
    int n = 0, maxLen = 0, cols = 0, used = 0;
    uint32_t *counts = NULL;
    int rc = lr_mono108_sof3_to_file(raw, outp, cfa, blR, blG, blB, whiteLevel, scaledWhite,
                                     wR, wG, wB, gR, gG, gB, threads, &elapsed, &synth, &encode,
                                     &payload, &n, &maxLen, &cols, &used, &counts);
    (*env)->ReleaseStringUTFChars(env, jraw, raw);
    (*env)->ReleaseStringUTFChars(env, jout, outp);
    if (rc) { LR_LOGE("MONO108_SOF3_FAIL rc=%d", rc); free(counts); return NULL; }
    jlongArray out = (*env)->NewLongArray(env, 8 + n);
    if (!out) { free(counts); return NULL; }
    jlong *v = (jlong *)malloc((size_t)(8 + n) * sizeof(jlong));
    if (!v) { free(counts); return NULL; }
    v[0] = (jlong)elapsed; v[1] = (jlong)synth; v[2] = (jlong)encode; v[3] = (jlong)payload;
    v[4] = (jlong)n; v[5] = (jlong)maxLen; v[6] = (jlong)cols; v[7] = (jlong)used;
    for (int i = 0; i < n; i++) v[8 + i] = (jlong)counts[i];
    (*env)->SetLongArrayRegion(env, out, 0, 8 + n, v);
    free(v); free(counts);
    return out;
}
#endif /* !THYME_LINEAR_RAW_PC */

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLinearRaw_nativeCreate(
        JNIEnv *env, jclass cls, jint factor, jint cfa, jint frames) {
    (void)env; (void)cls;
    int err = 0;
    LinearRawHandle *h = lr_create((int)factor, (int)cfa, (int)frames, &err);
    return (jlong)(uintptr_t)h;
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLinearRaw_nativeCreateHdr(
        JNIEnv *env, jclass cls, jint factor, jint cfa, jint frames) {
    (void)env; (void)cls;
    int err = 0;
    LinearRawHandle *h = lr_create_hdr((int)factor, (int)cfa, (int)frames, &err);
    return (jlong)(uintptr_t)h;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeAddRaw16File(
        JNIEnv *env, jclass cls, jlong handle, jstring jpath, jint threads) {
    (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC || h->hdr) return NULL;
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (!path) return NULL;
    uint64_t ns = 0;
    int rc = lr_add_raw16_file(h, path, (int)threads, &ns);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (rc) return NULL;
    jlongArray out = (*env)->NewLongArray(env, 3);
    if (!out) return NULL;
    jlong v[3] = {(jlong)ns, (jlong)h->framesAdded, (jlong)LR_RAW_BYTES};
    (*env)->SetLongArrayRegion(env, out, 0, 3, v);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeAddHdrRaw16File(
        JNIEnv *env, jclass cls, jlong handle, jstring jpath, jint threads,
        jint iso, jlong expNs, jint blR, jint blG, jint blB) {
    (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC || !h->hdr) return NULL;
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    if (!path) return NULL;
    uint64_t ns = 0;
    int rc = lr_add_raw16_file_hdr(h, path, (int)threads, (int)iso, (uint64_t)expNs,
                                   (int)blR, (int)blG, (int)blB, &ns);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (rc) return NULL;
    const int fi = h->framesAdded - 1;
    jlongArray out = (*env)->NewLongArray(env, 7);
    if (!out) return NULL;
    jlong v[7] = {(jlong)ns, (jlong)h->framesAdded, (jlong)LR_RAW_BYTES,
                  (jlong)h->hdrWeightUsed[fi], (jlong)llround(h->hdrNorm[fi] * 1000000.0),
                  (jlong)h->hdrActivePixels[fi], (jlong)h->hdrSatPixels[fi]};
    (*env)->SetLongArrayRegion(env, out, 0, 7, v);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeFinalizeToFile(
        JNIEnv *env, jclass cls, jlong handle, jstring jheader, jstring jout,
        jint blR, jint blG, jint blB, jint whiteLevel, jint threads) {
    (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC || h->hdr) return NULL;
    const char *header = (*env)->GetStringUTFChars(env, jheader, NULL);
    const char *outp = (*env)->GetStringUTFChars(env, jout, NULL);
    if (!header || !outp) {
        if (header) (*env)->ReleaseStringUTFChars(env, jheader, header);
        if (outp) (*env)->ReleaseStringUTFChars(env, jout, outp);
        return NULL;
    }
    uint64_t ns = 0, bytes = 0;
    int k = 0;
    int rc = lr_finalize_file(h, header, outp, (int)blR, (int)blG, (int)blB, (int)whiteLevel,
                              (int)threads, &ns, &bytes, &k);
    (*env)->ReleaseStringUTFChars(env, jheader, header);
    (*env)->ReleaseStringUTFChars(env, jout, outp);
    if (rc) return NULL;
    jlongArray out = (*env)->NewLongArray(env, 7);
    if (!out) return NULL;
    jlong v[7] = {(jlong)ns, (jlong)bytes, (jlong)h->outW, (jlong)h->outH, (jlong)k,
                  (jlong)h->framesAdded, (jlong)h->accumNs};
    (*env)->SetLongArrayRegion(env, out, 0, 7, v);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativePlanHdrOutput(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC || !h->hdr) return NULL;
    int rc = lr_hdr_plan_output(h);
    if (rc) return NULL;
    jlongArray out = (*env)->NewLongArray(env, 4);
    if (!out) return NULL;
    jlong v[4] = {(jlong)h->hdrOutMul, (jlong)h->hdrBaselineEv100, (jlong)h->hdrMaxAcc, (jlong)h->hdrMaxStored};
    (*env)->SetLongArrayRegion(env, out, 0, 4, v);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeFinalizeHdrToFile(
        JNIEnv *env, jclass cls, jlong handle, jstring jheader, jstring jout,
        jint blR, jint blG, jint blB, jint whiteLevel, jint threads) {
    (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC || !h->hdr) return NULL;
    const char *header = (*env)->GetStringUTFChars(env, jheader, NULL);
    const char *outp = (*env)->GetStringUTFChars(env, jout, NULL);
    if (!header || !outp) {
        if (header) (*env)->ReleaseStringUTFChars(env, jheader, header);
        if (outp) (*env)->ReleaseStringUTFChars(env, jout, outp);
        return NULL;
    }
    uint64_t ns = 0, bytes = 0;
    int k = 0;
    int rc = lr_finalize_file(h, header, outp, (int)blR, (int)blG, (int)blB, (int)whiteLevel,
                              (int)threads, &ns, &bytes, &k);
    (*env)->ReleaseStringUTFChars(env, jheader, header);
    (*env)->ReleaseStringUTFChars(env, jout, outp);
    if (rc) return NULL;
    jlongArray out = (*env)->NewLongArray(env, 10);
    if (!out) return NULL;
    jlong v[10] = {(jlong)ns, (jlong)bytes, (jlong)h->outW, (jlong)h->outH, (jlong)k,
                   (jlong)h->framesAdded, (jlong)h->accumNs,
                   (jlong)h->hdrAllSatPixels, (jlong)h->hdrWeightedPixels, (jlong)h->hdrMaxWeightSum};
    (*env)->SetLongArrayRegion(env, out, 0, 10, v);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeFinalizeSof3ToFile(
        JNIEnv *env, jclass cls, jlong handle, jstring jout,
        jint blR, jint blG, jint blB, jint whiteLevel, jint threads) {
    (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC) return NULL;
    const char *outp = (*env)->GetStringUTFChars(env, jout, NULL);
    if (!outp) return NULL;
    uint64_t ns = 0, bytes = 0; int n = 0, maxLen = 0, cols = 0; uint32_t *counts = NULL;
    int rc = lr_finalize_sof3_file(h, outp, (int)blR, (int)blG, (int)blB, (int)whiteLevel, (int)threads,
                                   &ns, &bytes, &n, &maxLen, &cols, &counts);
    (*env)->ReleaseStringUTFChars(env, jout, outp);
    if (rc) { free(counts); return NULL; }
    jlongArray out = (*env)->NewLongArray(env, 5 + n);
    if (!out) { free(counts); return NULL; }
    jlong *v = (jlong *)malloc((size_t)(5 + n) * sizeof(jlong));
    if (!v) { free(counts); return NULL; }
    v[0] = (jlong)ns; v[1] = (jlong)bytes; v[2] = (jlong)n; v[3] = (jlong)maxLen; v[4] = (jlong)cols;
    for (int i = 0; i < n; i++) v[5 + i] = (jlong)counts[i];
    (*env)->SetLongArrayRegion(env, out, 0, 5 + n, v);
    free(v); free(counts);
    return out;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeLinearRaw_nativeGetAllSaturatedPixels(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    LinearRawHandle *h = (LinearRawHandle *)(uintptr_t)handle;
    if (!h || h->magic != LR_MAGIC || !h->hdr || !h->weights) return NULL;
    const uint64_t pixels = (uint64_t)h->outW * (uint64_t)h->outH;
    uint64_t count = 0; uint32_t maxW = 0;
    for (uint64_t p = 0; p < pixels; p++) { uint32_t w = h->weights[p]; if (w == 0u) count++; else if (w > maxW) maxW = w; }
    h->hdrAllSatPixels = count;
    h->hdrWeightedPixels = pixels - count;
    h->hdrMaxWeightSum = maxW;
    jlongArray out = (*env)->NewLongArray(env, (jsize)(count * 2));
    if (!out) return NULL;
    if (count) {
        jlong *v = (jlong *)malloc((size_t)count * 2 * sizeof(jlong));
        if (!v) return NULL;
        uint64_t k = 0;
        for (uint64_t p = 0; p < pixels; p++) if (h->weights[p] == 0u) {
            v[k++] = (jlong)(p / (uint64_t)h->outW);
            v[k++] = (jlong)(p % (uint64_t)h->outW);
        }
        (*env)->SetLongArrayRegion(env, out, 0, (jsize)(count * 2), v);
        free(v);
    }
    return out;
}

JNIEXPORT void JNICALL Java_app_camprobe_ThymeLinearRaw_nativeDestroy(
        JNIEnv *env, jclass cls, jlong handle) {
    (void)env; (void)cls;
    lr_destroy((LinearRawHandle *)(uintptr_t)handle);
}
#endif
