/*
 * Thyme108 v1.1.0 Batch A - in-place NV21 look bake core.
 *
 * The Java caller owns a freshly copied full-size NV21 buffer from doCapture(). This core never
 * allocates a frame-sized scratch buffer: worker threads own disjoint 2x2 chroma blocks and rewrite
 * the same bytes. YUV -> RGB is full-range BT.601, matching Android YuvImage. Matrix mode receives
 * an already intensity-interpolated 4x5 ColorMatrix; cube mode evaluates the .cube trilinear
 * (red fastest, green, blue) and mixes graded RGB with original RGB by intensity. Output chroma is
 * the rounded average of the four graded pixels in each 2x2 block. No heap objects are created.
 */
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <math.h>
#include <pthread.h>
#include <unistd.h>
#include <time.h>
#include <android/log.h>

#define BAKE_TAG "THYME_LOOK_BAKE"
#define BAKE_MAX_THREADS 8
#define BAKE_MAX_SIZE 33

typedef struct {
    uint8_t *nv;
    int w, h;
    int mode; /* 0 matrix, 1 cube */
    float matrix[20];
    const float *lut;
    int lutSize;
    float dmin[3], invSpan[3];
    float intensity;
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

static inline void grade_pixel(const BakeJob *job, int y, int u, int v,
                               uint8_t *oy, uint8_t *ou, uint8_t *ov) {
    float r, g, b;
    yuv_to_rgb(y, u, v, &r, &g, &b);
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
            grade_pixel(job, y00, u, v, &oy00, &ou00, &ov00);
            grade_pixel(job, y01, u, v, &oy01, &ou01, &ov01);
            grade_pixel(job, y10, u, v, &oy10, &ou10, &ov10);
            grade_pixel(job, y11, u, v, &oy11, &ou11, &ov11);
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

static uint64_t bake_run(BakeJob *job) {
    uint64_t t0 = bake_now_ns();
    job->nextRow = 0;
    long cpus = sysconf(_SC_NPROCESSORS_ONLN);
    int nt = cpus > 0 ? (int)cpus : 1;
    if (nt > BAKE_MAX_THREADS) nt = BAKE_MAX_THREADS;
    int rows = job->h >> 1;
    if (nt > rows) nt = rows;
    if (nt < 1) nt = 1;
    pthread_t th[BAKE_MAX_THREADS];
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 256u * 1024u);
    int launched = 0;
    for (int i = 1; i < nt; i++) {
        if (pthread_create(&th[launched], &attr, bake_worker, job) != 0) break;
        launched++;
    }
    pthread_attr_destroy(&attr);
    bake_worker(job); /* the calling camera worker participates too */
    for (int i = 0; i < launched; i++) pthread_join(th[i], NULL);
    uint64_t dt = bake_now_ns() - t0;
    __android_log_print(ANDROID_LOG_INFO, BAKE_TAG, "native mode=%s width=%d height=%d threads=%d elapsedNs=%llu",
                        job->mode == 0 ? "matrix" : "cube", job->w, job->h, launched + 1, (unsigned long long)dt);
    return dt;
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeMatrix(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jmatrix) {
    (void)cls;
    if (!jnv || !jmatrix || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if ((*env)->GetArrayLength(env, jmatrix) < 20) return -1;
    jsize nvLen = (*env)->GetArrayLength(env, jnv);
    uint64_t need = (uint64_t)(uint32_t)width * (uint64_t)(uint32_t)height * 3ULL / 2ULL;
    if ((uint64_t)nvLen < need) return -1;
    BakeJob job;
    memset(&job, 0, sizeof(job));
    (*env)->GetFloatArrayRegion(env, jmatrix, 0, 20, job.matrix);
    for (int i = 0; i < 20; i++) if (!isfinite(job.matrix[i])) return -1;
    job.w = width; job.h = height; job.mode = 0;
    job.nv = (uint8_t *)(*env)->GetByteArrayElements(env, jnv, NULL);
    if (!job.nv) return -1;
    uint64_t ns = bake_run(&job);
    (*env)->ReleaseByteArrayElements(env, jnv, (jbyte *)job.nv, 0);
    return (jlong)ns;
}

JNIEXPORT jlong JNICALL Java_app_camprobe_ThymeLookBaker_nativeBakeCube(
        JNIEnv *env, jclass cls, jbyteArray jnv, jint width, jint height, jfloatArray jvalues,
        jint size, jfloatArray jdmin, jfloatArray jdmax, jfloat intensity) {
    (void)cls;
    if (!jnv || !jvalues || !jdmin || !jdmax || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return -1;
    if (size < 2 || size > BAKE_MAX_SIZE || !isfinite(intensity) || intensity < 0.f || intensity > 1.f) return -1;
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
    job.lut = (const float *)(*env)->GetFloatArrayElements(env, jvalues, NULL);
    if (!job.lut) return -1;
    job.nv = (uint8_t *)(*env)->GetByteArrayElements(env, jnv, NULL);
    if (!job.nv) { (*env)->ReleaseFloatArrayElements(env, jvalues, (jfloat *)job.lut, JNI_ABORT); return -1; }
    uint64_t ns = bake_run(&job);
    (*env)->ReleaseByteArrayElements(env, jnv, (jbyte *)job.nv, 0);
    (*env)->ReleaseFloatArrayElements(env, jvalues, (jfloat *)job.lut, JNI_ABORT);
    return (jlong)ns;
}
