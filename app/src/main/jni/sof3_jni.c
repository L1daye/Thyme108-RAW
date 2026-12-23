// Thyme108 M3E v0.9.5: adaptive per-tile canonical Huffman SOF3 predictor-1 encoder.
// Uses the reviewed v095 PC core directly. rawTmp stays read-only mmap; each worker
// owns one reusable BitWriter and one 256x256 uint16 scratch tile.
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <time.h>
#include <sys/stat.h>
#include <sys/mman.h>
#include <sys/system_properties.h>
#include "sof3_k2_core.h"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "THYME_SOF3", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "THYME_SOF3", __VA_ARGS__)
#define RAW_W 12032
#define RAW_H 9024
#define RAW_BYTES 217153536ULL
#define TS 256
#define MAXTHREADS 8
#define NTILES 1692

typedef struct {
    uint8_t *data;
    uint32_t len;
} TileOut;

typedef struct {
    BitWriter bw;
    uint16_t *tile;
    uint64_t pass1Ns;
    uint64_t pass2Ns;
    int maxCodeLen;
} Worker;

static TileOut results[NTILES];
static const uint16_t *rawmap;
static int nthr_static;
static volatile int nextTile;

static uint64_t mono_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
}

static int encode_tile_adaptive(Worker *w, int idx) {
    int tr = idx / 47, tc = idx % 47;
    w->bw.len = 0;
    w->bw.nbits = 0;
    w->bw.acc = 0;
    for (int y = 0; y < TS; y++) {
        int gy = tr * TS + y;
        int validY = gy < RAW_H;
        for (int x = 0; x < TS; x++) {
            int gx = tc * TS + x;
            w->tile[y * TS + x] = (validY && gx < RAW_W)
                    ? rawmap[(size_t)gy * RAW_W + gx] : 0;
        }
    }
    uint32_t freq[17];
    uint64_t t0 = mono_ns();
    sof3_count_tile(w->tile, TS, TS, freq);
    uint64_t t1 = mono_ns();
    int rc = sof3_encode_tile_with_freq(w->tile, TS, TS, freq, &w->bw);
    uint64_t t2 = mono_ns();
    w->pass1Ns += t1 - t0;
    w->pass2Ns += t2 - t1;
    if (rc || w->bw.len == 0) return -1;
    // DHT begins after SOI(2)+marker(2)+length(2)+TcTh(1): bits[1..16] at [7..22].
    for (int l = 16; l > w->maxCodeLen; l--) {
        if (w->bw.buf[6 + l] != 0) { w->maxCodeLen = l; break; }
    }
    return 0;
}

static void *worker(void *arg) {
    Worker *w = (Worker *)arg;
    w->tile = (uint16_t *)malloc((size_t)TS * TS * sizeof(uint16_t));
    if (!w->tile) __sync_fetch_and_add(&nextTile, NTILES);
    for (;;) {
        int idx = __sync_fetch_and_add(&nextTile, 1);
        if (idx >= NTILES) break;
        if (!w->tile || encode_tile_adaptive(w, idx)) {
            results[idx].data = NULL;
            results[idx].len = 0;
            continue;
        }
        uint32_t n = (uint32_t)w->bw.len;
        uint8_t *q = (uint8_t *)malloc(n);
        if (!q) {
            results[idx].data = NULL;
            results[idx].len = 0;
            continue;
        }
        memcpy(q, w->bw.buf, n);
        results[idx].data = q;
        results[idx].len = n;
        // Keep bw.cap and bw.buf allocated for the next tile assigned to this worker.
        w->bw.len = 0;
    }
    free(w->tile);
    w->tile = NULL;
    free(w->bw.buf);
    w->bw.buf = NULL;
    w->bw.cap = 0;
    return NULL;
}

static uint16_t rd16(const uint8_t *p) { return (uint16_t)(p[0] | (p[1] << 8)); }
static uint32_t rd32(const uint8_t *p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }
static void wr16(uint8_t *p, uint16_t v) { p[0] = (uint8_t)v; p[1] = (uint8_t)(v >> 8); }
static void wr32(uint8_t *p, uint32_t v) { p[0] = (uint8_t)v; p[1] = (uint8_t)(v >> 8); p[2] = (uint8_t)(v >> 16); p[3] = (uint8_t)(v >> 24); }

typedef struct { uint16_t tag, typ; uint32_t cnt, val; uint8_t raw[4]; } Ent;
static int cmpEnt(const void *a, const void *b) { return (int)((const Ent *)a)->tag - (int)((const Ent *)b)->tag; }

// Returns long[7]: fileBytes,payloadBytes,pass1Ms,pass2Ms,encodeMs,threads,maxCodeLen.
// null means native encoding failed; Java retains the already-written uncompressed template.
JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeSof3_nativeCompress(
        JNIEnv *env, jclass cls, jstring jraw, jstring jtemplate, jstring jout, jint jthreads) {
    (void)cls;
    const char *raw = NULL, *tmpl = NULL, *out = NULL;
    uint8_t *head = NULL, *origHeader = NULL;
    FILE *fo = NULL;
    long total = -1;
    uint64_t payloadBytes = 0, pass1Ns = 0, pass2Ns = 0;
    int maxCodeLen = 0, launched = 0, tf = -1, rf = -1;
    pthread_t th[MAXTHREADS];
    Worker workers[MAXTHREADS];
    memset(workers, 0, sizeof(workers));
    memset(results, 0, sizeof(results));
    uint64_t totalStart = mono_ns(), encStart = 0, writeStart = 0, encNs = 0;

    raw = (*env)->GetStringUTFChars(env, jraw, NULL);
    tmpl = (*env)->GetStringUTFChars(env, jtemplate, NULL);
    out = (*env)->GetStringUTFChars(env, jout, NULL);
    if (!raw || !tmpl || !out) { LOGE("JNI string conversion failed"); goto done; }
    int nt = jthreads;
    if (nt < 1) nt = 1;
    if (nt > 6) nt = 6;

    rf = open(raw, O_RDONLY);
    if (rf < 0) { LOGE("open raw errno=%d", errno); goto done; }
    struct stat st;
    if (fstat(rf, &st) || st.st_size != (off_t)RAW_BYTES) {
        LOGE("raw size=%lld expected=%llu", (long long)st.st_size, (unsigned long long)RAW_BYTES);
        goto done;
    }
    rawmap = (const uint16_t *)mmap(NULL, RAW_BYTES, PROT_READ, MAP_SHARED, rf, 0);
    if (rawmap == MAP_FAILED) { rawmap = NULL; LOGE("mmap raw errno=%d", errno); goto done; }

    tf = open(tmpl, O_RDONLY);
    if (tf < 0) { LOGE("template open errno=%d", errno); goto done; }
    struct stat tst;
    if (fstat(tf, &tst) || tst.st_size < 512) { LOGE("template header short size=%lld", (long long)tst.st_size); goto done; }
    if (tst.st_size > 16 * 1024 * 1024) { LOGE("template header exceeds 16MB limit size=%lld", (long long)tst.st_size); goto done; }
    size_t headerSize = (size_t)tst.st_size;
    origHeader = (uint8_t *)malloc(headerSize);
    if (!origHeader) { LOGE("template header alloc failed size=%zu", headerSize); goto done; }
    if (read(tf, origHeader, headerSize) != (ssize_t)headerSize) { LOGE("template header short read=%zu", headerSize); goto done; }
    close(tf); tf = -1;
    const uint8_t *oldIfd = origHeader;
    if (oldIfd[0] != 'I' || oldIfd[1] != 'I' || rd16(oldIfd + 2) != 42) { LOGE("not little-endian TIFF"); goto done; }
    uint32_t ifd0 = rd32(oldIfd + 4);
    if (ifd0 != 8) { LOGE("unexpected template ifd %u", ifd0); goto done; }
    int ifd0n = rd16(oldIfd + ifd0);
    uint32_t rawIfdOff = ifd0;
    int dualIfd = 0;
    int previewIfdEntry = -1;
    uint32_t previewBytes = 0;
    for (int i = 0; i < ifd0n; i++) {
        int eoff = (int)ifd0 + 2 + i * 12;
        uint16_t tag = rd16(oldIfd + eoff);
        if (tag == 330 && rd32(oldIfd + eoff + 4) >= 1) {
            uint32_t cnt = rd32(oldIfd + eoff + 4);
            uint32_t val = rd32(oldIfd + eoff + 8);
            uint32_t sub0 = cnt == 1 ? val : (val + 4 > headerSize - 4 ? 0 : rd32(oldIfd + val));
            if (sub0 >= 8 && sub0 + 2 <= headerSize) { rawIfdOff = sub0; dualIfd = 1; previewIfdEntry = eoff; }
        }
        if (tag == 279 && rd16(oldIfd + eoff + 2) == 4) previewBytes = rd32(oldIfd + eoff + 8);
    }
    if (rawIfdOff + 2 > headerSize) { LOGE("raw IFD outside template header offset=%u size=%zu", rawIfdOff, headerSize); goto done; }
    int n = rd16(oldIfd + rawIfdOff);
    if (rawIfdOff + 2 + (uint32_t)n * 12 + 4 > headerSize) { LOGE("raw IFD entries outside header n=%d", n); goto done; }
    uint32_t oldRawOff = 0;
    Ent es[80];
    int ne = 0;
    for (int i = 0; i < n; i++) {
        const uint8_t *p = oldIfd + rawIfdOff + 2 + i * 12;
        uint16_t tag = rd16(p);
        uint32_t val = rd32(p + 8);
        if (tag == 273) oldRawOff = val;
        if (tag == 273 || tag == 278 || tag == 279 || tag == 322 || tag == 323 || tag == 324 || tag == 325) continue;
        Ent e;
        e.tag = tag; e.typ = rd16(p + 2); e.cnt = rd32(p + 4); e.val = val;
        memcpy(e.raw, p + 8, 4);
        if (tag == 259) { e.cnt = 1; e.typ = 3; e.val = 7; wr16(e.raw, 7); }
        es[ne++] = e;
    }
    if (!dualIfd && (oldRawOff < 64 || oldRawOff > 16384 || (off_t)oldRawOff > tst.st_size)) { LOGE("bad raw offset %u templateSize=%lld", oldRawOff, (long long)tst.st_size); goto done; }
    Ent e;
    e.tag = 322; e.typ = 4; e.cnt = 1; e.val = 256; wr32(e.raw, 256); es[ne++] = e;
    e.tag = 323; e.typ = 4; e.cnt = 1; e.val = 256; wr32(e.raw, 256); es[ne++] = e;
    e.tag = 324; e.typ = 4; e.cnt = NTILES; e.val = 0; memset(e.raw, 0, 4); es[ne++] = e;
    e.tag = 325; e.typ = 4; e.cnt = NTILES; e.val = 0; memset(e.raw, 0, 4); es[ne++] = e;
    qsort(es, ne, sizeof(Ent), cmpEnt);
    int idxOff = -1, idxCnt = -1;
    for (int i = 0; i < ne; i++) { if (es[i].tag == 324) idxOff = i; if (es[i].tag == 325) idxCnt = i; }
    if (idxOff < 0 || idxCnt < 0) { LOGE("tile tags missing"); goto done; }

    uint32_t newIfd = ((dualIfd ? (uint32_t)headerSize : oldRawOff) + 15) & ~15u;
    uint32_t afterIfd = newIfd + 2 + (uint32_t)ne * 12 + 4;
    uint32_t tableOff = (afterIfd + 3) & ~3u;
    uint32_t tableCnt = tableOff + NTILES * 4;
    uint32_t payloadStart = (tableCnt + NTILES * 4 + 15) & ~15u;
    head = (uint8_t *)calloc(1, payloadStart);
    if (!head) { LOGE("head alloc failed"); goto done; }
    if (dualIfd) {
        if (newIfd + 2 + (uint32_t)ne * 12 + 4 > payloadStart) { LOGE("dual raw IFD layout overflow"); goto done; }
        memcpy(head, origHeader, headerSize);
        if (previewIfdEntry < 0) { LOGE("dual SubIFDs entry missing"); goto done; }
        wr32(head + previewIfdEntry + 8, newIfd);
        if (previewBytes == 0) { LOGE("dual preview byte count missing"); goto done; }
        LOGI("SOF3_LAYOUT dualIfd=1 headerBytes=%zu previewBytes=%u rawIfd=%u payloadOffset=%u preserveIFD0=1", headerSize, previewBytes, newIfd, payloadStart);
    } else {
        memcpy(head, origHeader, oldRawOff);
        wr32(head + 4, newIfd);
        LOGI("SOF3_LAYOUT dualIfd=0 headerBytes=%zu rawIfd=%u payloadOffset=%u preserveIFD0=0", headerSize, newIfd, payloadStart);
    }

    encStart = mono_ns();
    nextTile = 0;
    nthr_static = nt;
    for (int t = 0; t < nt; t++) {
        if (pthread_create(&th[t], NULL, worker, &workers[t])) { LOGE("pthread_create t=%d", t); nt = t; break; }
        launched++;
    }
    if (launched <= 0) { LOGE("no encoder workers"); goto done; }
    for (int t = 0; t < launched; t++) pthread_join(th[t], NULL);
    encNs = mono_ns() - encStart;
    writeStart = mono_ns();
    for (int t = 0; t < launched; t++) {
        pass1Ns += workers[t].pass1Ns;
        pass2Ns += workers[t].pass2Ns;
        if (workers[t].maxCodeLen > maxCodeLen) maxCodeLen = workers[t].maxCodeLen;
    }
    uint64_t totalBytes = payloadStart;
    for (int i = 0; i < NTILES; i++) {
        if (!results[i].data || !results[i].len) { LOGE("tile %d encode failed", i); goto done; }
        totalBytes += results[i].len;
    }
    if (totalBytes > 0x7fffffffu || !maxCodeLen) { LOGE("invalid totals bytes=%llu maxCodeLen=%d", (unsigned long long)totalBytes, maxCodeLen); goto done; }

    es[idxOff].val = tableOff; es[idxCnt].val = tableCnt;
    wr32(es[idxOff].raw, tableOff); wr32(es[idxCnt].raw, tableCnt);
    uint64_t cur = payloadStart;
    for (int i = 0; i < NTILES; i++) {
        wr32(head + tableOff + i * 4, (uint32_t)cur);
        wr32(head + tableCnt + i * 4, results[i].len);
        cur += results[i].len;
    }
    wr16(head + newIfd, (uint16_t)ne);
    uint8_t *q = head + newIfd + 2;
    for (int i = 0; i < ne; i++) {
        wr16(q, es[i].tag); wr16(q + 2, es[i].typ); wr32(q + 4, es[i].cnt); memcpy(q + 8, es[i].raw, 4); q += 12;
    }
    wr32(q, 0);
    fo = fopen(out, "wb");
    if (!fo) { LOGE("open output errno=%d", errno); goto done; }
    if (fwrite(head, 1, payloadStart, fo) != payloadStart) { LOGE("write header"); goto done; }
    for (int i = 0; i < NTILES; i++) {
        if (fwrite(results[i].data, 1, results[i].len, fo) != results[i].len) { LOGE("write tile %d", i); goto done; }
    }
    if (fflush(fo) || fsync(fileno(fo))) { LOGE("flush/fsync"); goto done; }
    total = (long)totalBytes;
    payloadBytes = totalBytes - payloadStart;
done:
    if (fo) fclose(fo);
    if (total < 0 && out) unlink(out);
    if (head) free(head);
    if (origHeader) free(origHeader);
    for (int i = 0; i < NTILES; i++) { if (results[i].data) { free(results[i].data); results[i].data = NULL; } results[i].len = 0; }
    if (rawmap) munmap((void *)rawmap, RAW_BYTES);
    rawmap = NULL;
    if (tf >= 0) close(tf);
    if (rf >= 0) close(rf);
    if (raw) (*env)->ReleaseStringUTFChars(env, jraw, raw);
    if (tmpl) (*env)->ReleaseStringUTFChars(env, jtemplate, tmpl);
    if (out) (*env)->ReleaseStringUTFChars(env, jout, out);
    if (total < 0) return NULL;
    uint64_t writeNs = mono_ns() - writeStart;
    uint64_t totalNs = mono_ns() - totalStart;
    jlong values[9];
    values[0] = (jlong)total;
    values[1] = (jlong)payloadBytes;
    values[2] = (jlong)((pass1Ns + 500000ULL) / 1000000ULL);
    values[3] = (jlong)((pass2Ns + 500000ULL) / 1000000ULL);
    values[4] = (jlong)((encNs + 500000ULL) / 1000000ULL);
    values[5] = (jlong)launched;
    values[6] = (jlong)maxCodeLen;
    values[7] = (jlong)((writeNs + 500000ULL) / 1000000ULL);
    values[8] = (jlong)((totalNs + 500000ULL) / 1000000ULL);
    LOGI("SOF3_OK threads=%d tiles=%d payload=%llu file=%llu pass1Ms=%lld pass2Ms=%lld encodeMs=%lld writeMs=%lld nativeTotalMs=%lld maxCodeLen=%d predictor=1 precision=16",
         launched, NTILES, (unsigned long long)payloadBytes, (unsigned long long)total,
         (long long)values[2], (long long)values[3], (long long)values[4], (long long)values[7], (long long)values[8], maxCodeLen);
    jlongArray ja = (*env)->NewLongArray(env, 9);
    if (!ja) { LOGE("NewLongArray failed"); unlink(out); return NULL; }
    (*env)->SetLongArrayRegion(env, ja, 0, 9, values);
    return ja;
}

// Read-only access to adb-prop debug hooks. No debug property is ever written by the app.
JNIEXPORT jstring JNICALL Java_app_camprobe_ThymeSof3_nativeDebugProp(
        JNIEnv *env, jclass cls, jstring jkey) {
    (void)cls;
    const char *key = (*env)->GetStringUTFChars(env, jkey, NULL);
    if (!key) return NULL;
    char value[PROP_VALUE_MAX] = {0};
    int n = __system_property_get(key, value);
    (*env)->ReleaseStringUTFChars(env, jkey, key);
    if (n < 0) n = 0;
    return (*env)->NewStringUTF(env, value);
}

/* ── Full-frame true 10-bit Bayer RAW statistics (v0.9.7) ───────────────────── */
#define RAW_STAT_BINS 64
#define RAW_STAT_THREADS 6
typedef struct {
    int startRow, endRow;
    uint64_t localSamples, clipped, zeros, belowBlack, sum, minVal, maxVal;
    uint64_t maxRun, prefixZeros, suffixZeros;
    uint32_t r[RAW_STAT_BINS], g[RAW_STAT_BINS], b[RAW_STAT_BINS], luma[RAW_STAT_BINS];
} RawStatWorker;

static void *raw_stats_worker(void *arg) {
    RawStatWorker *w = (RawStatWorker *)arg;
    w->minVal = 65535; w->maxVal = 0;
    uint64_t run = 0; int seenNonZero = 0;
    /*
     * Deterministic 1/16 block sampling: one in sixteen 2x2 GRBG blocks on a
     * checker-congruence grid. Every sampled block contributes all four
     * physical samples, so R/G/B channel proportions and 2x2 luma remain
     * representative. No raw data is copied; mmap pages are read-only.
     */
    const int blockCols = RAW_W / 2;
    for (int y = w->startRow; y < w->endRow; y += 2) {
        const uint16_t *row = rawmap + (size_t)y * RAW_W;
        const uint16_t *below = row + RAW_W;
        int by = y >> 1;
        int firstBlock = (16 - ((2 * by) & 15)) & 15;
        for (int bx = firstBlock; bx < blockCols; bx += 16) {
            int x = bx * 2;
            uint16_t vals[4] = {row[x], row[x + 1], below[x], below[x + 1]};
            for (int k = 0; k < 4; k++) {
                uint16_t v = vals[k];
                w->localSamples++; w->sum += v;
                if (v < w->minVal) w->minVal = v;
                if (v > w->maxVal) w->maxVal = v;
                if (v >= 1023) w->clipped++;
                if (v < 64) w->belowBlack++;
                if (v == 0) {
                    w->zeros++; run++;
                    if (run > w->maxRun) w->maxRun = run;
                    if (!seenNonZero) w->prefixZeros++;
                } else { seenNonZero = 1; run = 0; }
            }
            w->g[vals[0] > 1023 ? 63 : (vals[0] >> 4)]++;
            w->r[vals[1] > 1023 ? 63 : (vals[1] >> 4)]++;
            w->b[vals[2] > 1023 ? 63 : (vals[2] >> 4)]++;
            w->g[vals[3] > 1023 ? 63 : (vals[3] >> 4)]++;
            uint32_t yv = (2126u * vals[1] + 3576u * ((uint32_t)vals[0] + vals[3]) + 722u * vals[2]) / 10000u;
            w->luma[(yv > 1023 ? 1023 : yv) >> 4]++;
        }
    }
    w->suffixZeros = run;
    return NULL;
}

JNIEXPORT jlongArray JNICALL Java_app_camprobe_ThymeRawStats_nativeAnalyze(
        JNIEnv *env, jclass cls, jstring jrawPath) {
    (void)cls;
    const char *path = NULL; int fd = -1; const uint16_t *map = NULL;
    pthread_t th[RAW_STAT_THREADS]; RawStatWorker ws[RAW_STAT_THREADS];
    memset(ws, 0, sizeof(ws));
    jlong out[265]; memset(out, 0, sizeof(out));
    path = (*env)->GetStringUTFChars(env, jrawPath, NULL);
    if (!path) return NULL;
    fd = open(path, O_RDONLY);
    if (fd < 0) { LOGE("raw stats open errno=%d", errno); goto finish; }
    struct stat st;
    if (fstat(fd, &st) || st.st_size != (off_t)RAW_BYTES) { LOGE("raw stats size=%lld", (long long)st.st_size); goto finish; }
    map = (const uint16_t *)mmap(NULL, RAW_BYTES, PROT_READ, MAP_SHARED, fd, 0);
    if (map == MAP_FAILED) { map = NULL; LOGE("raw stats mmap errno=%d", errno); goto finish; }
    uint64_t t0 = mono_ns();
    rawmap = map;
    int rowsPer = RAW_H / RAW_STAT_THREADS;
    int launched = 0;
    for (int t = 0; t < RAW_STAT_THREADS; t++) {
        ws[t].startRow = t * rowsPer;
        ws[t].endRow = t == RAW_STAT_THREADS - 1 ? RAW_H : (t + 1) * rowsPer;
        if (pthread_create(&th[t], NULL, raw_stats_worker, &ws[t])) break;
        launched++;
    }
    if (launched != RAW_STAT_THREADS) { LOGE("raw stats threads launched=%d", launched); goto finish; }
    for (int t = 0; t < launched; t++) pthread_join(th[t], NULL);
    uint64_t elapsedNs = mono_ns() - t0;
    RawStatWorker total; memset(&total, 0, sizeof(total));
    total.minVal = 65535;
    uint64_t prevSuffix = 0;
    for (int t = 0; t < launched; t++) {
        RawStatWorker *w = &ws[t];
        total.localSamples += w->localSamples; total.clipped += w->clipped; total.zeros += w->zeros;
        total.belowBlack += w->belowBlack; total.sum += w->sum;
        if (w->minVal < total.minVal) total.minVal = w->minVal;
        if (w->maxVal > total.maxVal) total.maxVal = w->maxVal;
        if (w->maxRun > total.maxRun) total.maxRun = w->maxRun;
        if (prevSuffix + w->prefixZeros > total.maxRun) total.maxRun = prevSuffix + w->prefixZeros;
        if (w->zeros == w->localSamples) prevSuffix += w->zeros; else prevSuffix = w->suffixZeros;
        for (int i = 0; i < RAW_STAT_BINS; i++) {
            total.r[i] += w->r[i]; total.g[i] += w->g[i]; total.b[i] += w->b[i]; total.luma[i] += w->luma[i];
        }
    }
    out[0] = (jlong)total.localSamples; out[1] = (jlong)total.clipped; out[2] = (jlong)total.zeros;
    out[3] = (jlong)total.maxRun; out[4] = (jlong)total.belowBlack; out[5] = (jlong)((elapsedNs + 500) / 1000);
    out[6] = (jlong)total.minVal; out[7] = (jlong)total.maxVal; out[8] = (jlong)total.sum;
    for (int i = 0; i < RAW_STAT_BINS; i++) {
        out[9 + i] = (jlong)total.r[i]; out[73 + i] = (jlong)total.g[i];
        out[137 + i] = (jlong)total.b[i]; out[201 + i] = (jlong)total.luma[i];
    }
    LOGI("RAW_STATS_NATIVE threads=%d sampling=block_checker_1of16 samples=%llu statsUs=%llu min=%llu max=%llu", launched,
         (unsigned long long)total.localSamples, (unsigned long long)((elapsedNs + 500) / 1000),
         (unsigned long long)total.minVal, (unsigned long long)total.maxVal);
finish:
    if (map) munmap((void *)map, RAW_BYTES);
    rawmap = NULL;
    if (fd >= 0) close(fd);
    if (path) (*env)->ReleaseStringUTFChars(env, jrawPath, path);
    if (!ws[0].localSamples) return NULL;
    jlongArray ja = (*env)->NewLongArray(env, 265);
    if (!ja) return NULL;
    (*env)->SetLongArrayRegion(env, ja, 0, 265, out);
    return ja;
}
