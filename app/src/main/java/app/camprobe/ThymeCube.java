package app.camprobe;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Immutable parsed 3D .cube table plus the strict shared validator used by import and preview. */
final class ThymeCube {
    static final int MAX_BYTES = 4 * 1024 * 1024;
    static final int MAX_SIZE = 33;
    static final int TLUT_HEADER_BYTES = 16;
    static final int TLUT_VERSION = 1;
    private static final byte[] TLUT_MAGIC = {'T', 'H', 'Y', 'M', 'E', 'L', 'U', 'T'};
    final int size;
    final float[] domainMin;
    final float[] domainMax;
    final float[] values;

    private ThymeCube(int size, float[] domainMin, float[] domainMax, float[] values) {
        this.size = size;
        this.domainMin = domainMin;
        this.domainMax = domainMax;
        this.values = values;
    }

    private static double strictNumber(String token, String what) {
        if (token == null || token.isEmpty()) throw new IllegalArgumentException(what + " 非十进制有限数值");
        // Batch B hot path: a manual finite-decimal recogniser replaces 100k+ regex matches for
        // a 33^3 table. Grammar is identical to [+-]?(digits[.digits*] | .digits)([eE][+-]?digits)?.
        int i = 0, len = token.length();
        char first = token.charAt(0);
        if (first == '+' || first == '-') i++;
        int intStart = i;
        while (i < len && token.charAt(i) >= '0' && token.charAt(i) <= '9') i++;
        boolean digitsBefore = i > intStart;
        boolean digitsAfter = false;
        if (i < len && token.charAt(i) == '.') {
            i++;
            int fracStart = i;
            while (i < len && token.charAt(i) >= '0' && token.charAt(i) <= '9') i++;
            digitsAfter = i > fracStart;
        }
        if (!digitsBefore && !digitsAfter) throw new IllegalArgumentException(what + " 非十进制有限数值");
        if (i < len && (token.charAt(i) == 'e' || token.charAt(i) == 'E')) {
            i++;
            if (i < len && (token.charAt(i) == '+' || token.charAt(i) == '-')) i++;
            int expStart = i;
            while (i < len && token.charAt(i) >= '0' && token.charAt(i) <= '9') i++;
            if (i == expStart) throw new IllegalArgumentException(what + " 非十进制有限数值");
        }
        if (i != len) throw new IllegalArgumentException(what + " 非十进制有限数值");
        final double d;
        try { d = Double.parseDouble(token); } catch (Throwable t) { throw new IllegalArgumentException(what + " 非数值"); }
        if (!Double.isFinite(d)) throw new IllegalArgumentException(what + " 非有限值");
        return d;
    }

    private static boolean asciiWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
    }

    /** Equivalent to trim().split("\\s+") for one already-trimmed line, without regex overhead. */
    private static String[] whitespaceTokens(String s) {
        int n = s.length(), i = 0, count = 0;
        while (i < n) {
            while (i < n && asciiWhitespace(s.charAt(i))) i++;
            if (i >= n) break;
            count++;
            while (i < n && !asciiWhitespace(s.charAt(i))) i++;
        }
        String[] out = new String[count];
        i = 0;
        for (int k = 0; k < count; k++) {
            while (i < n && asciiWhitespace(s.charAt(i))) i++;
            int start = i;
            while (i < n && !asciiWhitespace(s.charAt(i))) i++;
            out[k] = s.substring(start, i);
        }
        return out;
    }

    /**
     * Strict Adobe .cube 3D parser: strict UTF-8, exact byte cap, size 2..33, optional finite
     * DOMAIN_MIN/MAX within [0,1] and strictly ordered, exactly n^3 finite RGB triples in [0,1].
     * NaN, Infinity, hexadecimal/suffixed numbers, missing/extra rows and unsupported directives fail.
     */
    static ThymeCube parse(byte[] bytes, String name) {
        if (bytes == null || bytes.length == 0) throw new IllegalArgumentException("空文件");
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException(".cube 超过 4 MB 上限");
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("不是合法 UTF-8 文本");
        } catch (Throwable t) {
            throw new IllegalArgumentException("不是合法 UTF-8 文本");
        }
        int n = -1, triples = 0;
        float[] min = {0f, 0f, 0f}, max = {1f, 1f, 1f};
        boolean gotMin = false, gotMax = false, dataSeen = false;
        float[] vals = new float[MAX_SIZE * MAX_SIZE * MAX_SIZE * 3];
        int pos = 0, lineNo = 0, textLen = text.length();
        while (pos <= textLen) {
            int nl = text.indexOf('\n', pos);
            int end = nl < 0 ? textLen : nl;
            lineNo++;
            String s = text.substring(pos, end).trim();
            pos = nl < 0 ? textLen + 1 : nl + 1;
            if (s.isEmpty() || s.startsWith("#")) continue;
            String[] tok = whitespaceTokens(s);
            String k = tok[0];
            if ("TITLE".equals(k)) continue;
            if ("LUT_3D_SIZE".equals(k)) {
                if (tok.length != 2 || n >= 0 || dataSeen) throw new IllegalArgumentException("LUT_3D_SIZE 格式/位置非法");
                if (!tok[1].matches("\\d{1,3}")) throw new IllegalArgumentException("LUT_3D_SIZE 非整数");
                try { n = Integer.parseInt(tok[1]); } catch (Throwable t) { throw new IllegalArgumentException("LUT_3D_SIZE 非整数"); }
                if (n < 2 || n > MAX_SIZE) throw new IllegalArgumentException("LUT_3D_SIZE 必须在 2..33");
                continue;
            }
            if ("DOMAIN_MIN".equals(k) || "DOMAIN_MAX".equals(k)) {
                if (tok.length != 4 || dataSeen) throw new IllegalArgumentException(k + " 需要 3 个数值且位于数据之前");
                boolean isMin = "DOMAIN_MIN".equals(k);
                if (isMin ? gotMin : gotMax) throw new IllegalArgumentException(k + " 重复");
                float[] dst = isMin ? min : max;
                for (int i = 0; i < 3; i++) {
                    double d = strictNumber(tok[i + 1], k);
                    if (d < 0.0 || d > 1.0) throw new IllegalArgumentException(k + " 超出 [0,1]");
                    dst[i] = (float) d;
                }
                if (isMin) gotMin = true; else gotMax = true;
                continue;
            }
            if (Character.isLetter(k.charAt(0))) throw new IllegalArgumentException("不支持的指令或 1D LUT: " + k);
            if (n < 0) throw new IllegalArgumentException("数据出现在 LUT_3D_SIZE 之前");
            if (tok.length != 3) throw new IllegalArgumentException("第 " + lineNo + " 行不是 RGB 三元组");
            dataSeen = true;
            int maxTriples = n * n * n;
            if (triples >= maxTriples) throw new IllegalArgumentException("数据行多于 LUT_3D_SIZE³");
            for (int i = 0; i < 3; i++) {
                double d = strictNumber(tok[i], "LUT 输出");
                if (d < 0.0 || d > 1.0) throw new IllegalArgumentException("LUT 输出超出 [0,1]");
                vals[triples * 3 + i] = (float) d;
            }
            triples++;
        }
        if (n < 0) throw new IllegalArgumentException("缺少 LUT_3D_SIZE");
        int want = n * n * n;
        if (triples != want) throw new IllegalArgumentException("数据行数 " + triples + " != " + want);
        for (int i = 0; i < 3; i++) {
            if (!Float.isFinite(min[i]) || !Float.isFinite(max[i]) || !(max[i] > min[i]) || max[i] - min[i] < 1e-4f)
                throw new IllegalArgumentException("DOMAIN_MIN/MAX 非法");
        }
        return new ThymeCube(n, min, max, Arrays.copyOf(vals, want * 3));
    }

    /**
     * Strict THYMELUT v1 reader for the read-only built-in library. Fixed little-endian header:
     * 8-byte magic "THYMELUT", uint16 version=1, uint16 grid size 2..33, uint16 flags=0,
     * uint16 reserved=0; then size^3 RGB triples of uint16 normalized [0,65535] -> [0,1],
     * R fastest, then G, then B. Domain is implicitly [0,0,0]..[1,1,1]. The decoded table is
     * the same immutable ThymeCube consumed by AGSL, CPU strip previews and native bake.
     */
    static ThymeCube parseTlut(byte[] bytes, String name) {
        if (bytes == null || bytes.length < TLUT_HEADER_BYTES) throw new IllegalArgumentException("THYMELUT 文件过短");
        for (int i = 0; i < TLUT_MAGIC.length; i++) {
            if (bytes[i] != TLUT_MAGIC[i]) throw new IllegalArgumentException("THYMELUT magic 非法");
        }
        int version = (bytes[8] & 0xff) | ((bytes[9] & 0xff) << 8);
        int n = (bytes[10] & 0xff) | ((bytes[11] & 0xff) << 8);
        int flags = (bytes[12] & 0xff) | ((bytes[13] & 0xff) << 8);
        int reserved = (bytes[14] & 0xff) | ((bytes[15] & 0xff) << 8);
        if (version != TLUT_VERSION) throw new IllegalArgumentException("THYMELUT version 不支持: " + version);
        if (n < 2 || n > MAX_SIZE) throw new IllegalArgumentException("THYMELUT size 必须在 2..33");
        if (flags != 0) throw new IllegalArgumentException("THYMELUT flags 必须为 0");
        if (reserved != 0) throw new IllegalArgumentException("THYMELUT reserved 必须为 0");
        int channels = n * n * n * 3;
        long expected = (long) TLUT_HEADER_BYTES + (long) channels * 2L;
        if (bytes.length != expected) throw new IllegalArgumentException("THYMELUT 长度 " + bytes.length + " != " + expected);
        float[] vals = new float[channels];
        int p = TLUT_HEADER_BYTES;
        for (int i = 0; i < channels; i++, p += 2) {
            int q = (bytes[p] & 0xff) | ((bytes[p + 1] & 0xff) << 8);
            vals[i] = q / 65535.0f;
        }
        return new ThymeCube(n, new float[]{0f, 0f, 0f}, new float[]{1f, 1f, 1f}, vals);
    }
}
