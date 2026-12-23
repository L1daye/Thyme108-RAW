#include <stdint.h>
#include <string.h>
#include <stdlib.h>

typedef struct {
    uint8_t *buf;
    size_t len;
    size_t cap;
    uint64_t acc;
    int nbits;
} BitWriter;

static int bw_reserve(BitWriter *bw, size_t extra) {
    if (bw->len + extra <= bw->cap) return 0;
    size_t ncap = bw->cap ? bw->cap * 2 : 65536;
    while (ncap < bw->len + extra) ncap *= 2;
    uint8_t *nb = (uint8_t *)realloc(bw->buf, ncap);
    if (!nb) return -1;
    bw->buf = nb;
    bw->cap = ncap;
    return 0;
}

static int bw_byte_raw(BitWriter *bw, uint8_t b) {
    if (bw_reserve(bw, 2)) return -1;
    bw->buf[bw->len++] = b;
    return 0;
}

static int bw_byte_stuffed(BitWriter *bw, uint8_t b) {
    if (bw_reserve(bw, 2)) return -1;
    bw->buf[bw->len++] = b;
    if (b == 0xFF) bw->buf[bw->len++] = 0x00;
    return 0;
}

static int bw_putbits(BitWriter *bw, uint32_t code, int bits) {
    if (bits <= 0) return 0;
    bw->acc = (bw->acc << bits) | (code & ((1ULL << bits) - 1ULL));
    bw->nbits += bits;
    while (bw->nbits >= 8) {
        bw->nbits -= 8;
        uint8_t b = (uint8_t)((bw->acc >> bw->nbits) & 0xFFu);
        if (bw_byte_stuffed(bw, b)) return -1;
    }
    bw->acc &= (bw->nbits == 0) ? 0 : ((1ULL << bw->nbits) - 1ULL);
    return 0;
}

static int bw_flush_ones(BitWriter *bw) {
    if (bw->nbits > 0) {
        int pad = 8 - bw->nbits;
        if (bw_putbits(bw, (1u << pad) - 1u, pad)) return -1;
    }
    return 0;
}

static void build_huff_k2(const uint32_t freq17[17], uint8_t bits_out[17],
                          uint8_t huffval_out[17], int *num_sym_out,
                          uint16_t hcode[17], uint8_t hlen[17]) {
    int64_t f[18];
    int others[18];
    int codesize[18];
    for (int i = 0; i < 17; i++) {
        f[i] = (int64_t)freq17[i];
        others[i] = -1;
        codesize[i] = 0;
    }
    f[17] = 1; /* 哑符号：保留全 1 码字，不写入 DHT */
    others[17] = -1;
    codesize[17] = 0;

    for (;;) {
        int v1 = -1, v2 = -1;
        for (int i = 0; i < 18; i++)
            if (f[i] > 0 && (v1 < 0 || f[i] < f[v1])) v1 = i;
        for (int i = 0; i < 18; i++)
            if (f[i] > 0 && i != v1 && (v2 < 0 || f[i] < f[v2])) v2 = i;
        if (v2 < 0) break;
        f[v1] += f[v2];
        f[v2] = 0;
        codesize[v1]++;
        while (others[v1] >= 0) { v1 = others[v1]; codesize[v1]++; }
        int r2 = v2;
        others[v1] = r2;
        codesize[r2]++;
        while (others[r2] >= 0) { r2 = others[r2]; codesize[r2]++; }
    }

    int bits[33];
    memset(bits, 0, sizeof(bits));
    for (int i = 0; i < 18; i++) {
        if (codesize[i] > 0) {
            int l = codesize[i] > 32 ? 32 : codesize[i];
            bits[l]++;
        }
    }
    for (int i = 32; i > 16; i--) {
        while (bits[i] > 0) {
            int j = i - 2;
            while (bits[j] == 0) j--;
            bits[i] -= 2;
            bits[i - 1] += 1;
            bits[j + 1] += 2;
            bits[j] -= 1;
        }
    }
    int last = 16;
    while (last > 0 && bits[last] == 0) last--;
    bits[last]--;

    int nsym = 0;
    bits_out[0] = 0;
    for (int i = 1; i <= 16; i++) bits_out[i] = (uint8_t)bits[i];
    for (int l = 1; l <= 32; l++) {
        for (int s = 0; s < 17; s++) {
            if (freq17[s] > 0 && codesize[s] == l)
                huffval_out[nsym++] = (uint8_t)s;
        }
    }
    *num_sym_out = nsym;

    memset(hcode, 0, 17 * sizeof(uint16_t));
    memset(hlen, 0, 17 * sizeof(uint8_t));
    uint32_t code = 0;
    int idx = 0;
    for (int l = 1; l <= 16; l++) {
        for (int c = 0; c < bits[l]; c++) {
            uint8_t sym = huffval_out[idx++];
            hcode[sym] = (uint16_t)code;
            hlen[sym] = (uint8_t)l;
            code++;
        }
        code <<= 1;
    }
}

static void sof3_count_tile(const uint16_t *tile, int w, int h, uint32_t freq[17]) {
    memset(freq, 0, 17 * sizeof(uint32_t));
    for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
            uint16_t v = tile[y * w + x];
            uint16_t pred = (x == 0) ? ((y == 0) ? 32768u : tile[(y - 1) * w]) : tile[y * w + x - 1];
            int d = (int)(int16_t)((uint16_t)(v - pred));
            int s = (d == 0) ? 0 : (32 - __builtin_clz((unsigned)(d < 0 ? -d : d)));
            freq[s]++;
        }
    }
}

static int sof3_encode_tile_with_freq(const uint16_t *tile, int w, int h,
                                      const uint32_t freq[17], BitWriter *out) {
    uint8_t bits[17], huffval[17], hlen[17];
    uint16_t hcode[17];
    int nsym = 0;
    build_huff_k2(freq, bits, huffval, &nsym, hcode, hlen);

    if (bw_byte_raw(out, 0xFF) || bw_byte_raw(out, 0xD8)) return -1;
    uint16_t lh = (uint16_t)(2 + 1 + 16 + nsym);
    if (bw_byte_raw(out, 0xFF) || bw_byte_raw(out, 0xC4)) return -1;
    if (bw_byte_raw(out, (uint8_t)(lh >> 8)) || bw_byte_raw(out, (uint8_t)(lh & 0xFF))) return -1;
    if (bw_byte_raw(out, 0x00)) return -1;
    for (int i = 1; i <= 16; i++) if (bw_byte_raw(out, bits[i])) return -1;
    for (int i = 0; i < nsym; i++) if (bw_byte_raw(out, huffval[i])) return -1;
    uint8_t sof3[] = {0xFF, 0xC3, 0x00, 0x0B, 16,
                      (uint8_t)(h >> 8), (uint8_t)(h & 0xFF),
                      (uint8_t)(w >> 8), (uint8_t)(w & 0xFF),
                      1, 1, 0x11, 0};
    for (size_t i = 0; i < sizeof(sof3); i++) if (bw_byte_raw(out, sof3[i])) return -1;
    uint8_t sos[] = {0xFF, 0xDA, 0x00, 0x08, 1, 1, 0x00, 1, 0, 0};
    for (size_t i = 0; i < sizeof(sos); i++) if (bw_byte_raw(out, sos[i])) return -1;

    out->acc = 0;
    out->nbits = 0;
    for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
            uint16_t v = tile[y * w + x];
            uint16_t pred = (x == 0) ? ((y == 0) ? 32768u : tile[(y - 1) * w]) : tile[y * w + x - 1];
            int d = (int)(int16_t)((uint16_t)(v - pred));
            int s = (d == 0) ? 0 : (32 - __builtin_clz((unsigned)(d < 0 ? -d : d)));
            if (bw_putbits(out, hcode[s], hlen[s])) return -1;
            if (s && s != 16) {
                uint32_t amp = (d > 0) ? (uint32_t)d : (uint32_t)(d + (1 << s) - 1);
                if (bw_putbits(out, amp, s)) return -1;
            }
        }
    }
    if (bw_flush_ones(out)) return -1;
    if (bw_byte_raw(out, 0xFF) || bw_byte_raw(out, 0xD9)) return -1;
    return 0;
}

static int encode_tile_sof3_p1(const uint16_t *tile, int w, int h, BitWriter *out) {
    uint32_t freq[17];
    sof3_count_tile(tile, w, h, freq);
    return sof3_encode_tile_with_freq(tile, w, h, freq, out);
}
