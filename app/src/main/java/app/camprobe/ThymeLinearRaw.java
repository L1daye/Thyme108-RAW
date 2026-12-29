package app.camprobe;

import java.io.IOException;

/**
 * v0.9.16 handle wrapper for the streaming native LinearRaw binning/stacking core.
 * v0.9.23 adds opt-in three-exposure HDR fusion on the same native handle/session.
 * RAW16 frames are read by the C core in 12-row bands; Java never holds a full RAW frame.
 */
final class ThymeLinearRaw {
    static { System.loadLibrary("thyme_sof3"); }
    private ThymeLinearRaw() {}

    static final String MODE_OFF = "off";
    static final String MODE_BIN2 = "bin2", MODE_BIN3 = "bin3";
    static final String MODE_STACK2 = "stack2", MODE_STACK3 = "stack3";
    static final String MODE_HDR2 = "hdr2", MODE_HDR3 = "hdr3";
    static final String MODE_MONO108 = "mono108";
    static final String[] MODES = {MODE_OFF, MODE_BIN2, MODE_BIN3, MODE_STACK2, MODE_STACK3, MODE_HDR2, MODE_HDR3, MODE_MONO108};
    static final int MONO_WIDTH = 12032, MONO_HEIGHT = 9024;
    static final long MONO_RAW_BYTES = 217153536L;
    static final int MONO_MAX_THREADS = 8;
    static final int DEFAULT_STACK_FRAMES = 3;
    static final int[] STACK_FRAMES = {3, 5};
    static final int HDR_FRAMES = 3;
    static final double HDR_BASELINE_EXPOSURE_EV = 2.0;
    static final double HDR_HEADROOM = 4.0;
    static final int HDR_REFERENCE_WHITE_FIXED = 15344;
    static final int HDR_SATURATION_MARGIN_RAW = 16;
    static final int CFA_RGGB = 0, CFA_GRBG = 1, CFA_GBRG = 2, CFA_BGGR = 3;
    static final String[] CFA_NAMES = {"RGGB", "GRBG", "GBRG", "BGGR"};

    private static native long nativeCreate(int factor, int cfaPattern, int frames);
    private static native long nativeCreateHdr(int factor, int cfaPattern, int frames);
    private static native long[] nativeAddRaw16File(long handle, String path, int threads);
    private static native long[] nativeAddHdrRaw16File(long handle, String path, int threads,
                                                       int iso, long expNs, int blR, int blG, int blB);
    private static native long[] nativeFinalizeToFile(long handle, String headerPath, String outPath,
                                                      int blR, int blG, int blB, int whiteLevel, int threads);
    private static native long[] nativeFinalizeHdrToFile(long handle, String headerPath, String outPath,
                                                         int blR, int blG, int blB, int whiteLevel, int threads);
    private static native long[] nativeFinalizeSof3ToFile(long handle, String outPath,
                                                          int blR, int blG, int blB, int whiteLevel, int threads);
    private static native long[] nativeMono108ToFile(String rawPath, String headerPath, String outPath,
                                                     int cfa, int blR, int blG, int blB, int whiteLevel, int scaledWhite,
                                                     double wR, double wG, double wB, double gR, double gG, double gB, int threads);
    private static native long[] nativeMono108Sof3ToFile(String rawPath, String outPath,
                                                         int cfa, int blR, int blG, int blB, int whiteLevel, int scaledWhite,
                                                         double wR, double wG, double wB, double gR, double gG, double gB, int threads);
    private static native long[] nativeGetAllSaturatedPixels(long handle);
    private static native long[] nativePlanHdrOutput(long handle);
    private static native void nativeDestroy(long handle);

    static boolean isKnownMode(String mode) {
        for (String m : MODES) if (m.equals(mode)) return true;
        return false;
    }

    static boolean isStackMode(String mode) { return MODE_STACK2.equals(mode) || MODE_STACK3.equals(mode); }
    static boolean isHdrMode(String mode) { return MODE_HDR2.equals(mode) || MODE_HDR3.equals(mode); }
    static boolean isMonoMode(String mode) { return MODE_MONO108.equals(mode); }
    static boolean isSequentialMode(String mode) { return isStackMode(mode) || isHdrMode(mode); }

    static int factorForMode(String mode) {
        if (MODE_BIN2.equals(mode) || MODE_STACK2.equals(mode) || MODE_HDR2.equals(mode)) return 2;
        if (MODE_BIN3.equals(mode) || MODE_STACK3.equals(mode) || MODE_HDR3.equals(mode)) return 3;
        return 0;
    }

    static int framesForMode(String mode, int stackFrames) {
        if (isHdrMode(mode)) return HDR_FRAMES;
        if (!isStackMode(mode)) return 1;
        return stackFrames == 5 ? 5 : DEFAULT_STACK_FRAMES;
    }

    static int outputWidth(int factor) { return factor == 2 ? 6016 : factor == 3 ? 4010 : 0; }
    static int outputHeight(int factor) { return factor == 2 ? 4512 : factor == 3 ? 3008 : 0; }
    static long outputPayloadBytes(int factor) { return (long) outputWidth(factor) * outputHeight(factor) * 6L; }
    static long outputPixels(int factor) { return (long) outputWidth(factor) * outputHeight(factor); }
    static long hdrWeightsBytes(int factor) { return outputPixels(factor); }
    static long nativeAccumulatorBytes(String mode, int factor) {
        if (isMonoMode(mode)) return monoWorkingSetBytes();
        if (factor == 0) return 0L;
        return outputPayloadBytes(factor) + (isHdrMode(mode) ? hdrWeightsBytes(factor) : 0L);
    }
    /** One corrected float band + one mono uint16 band + one RAW row scratch; never a full-frame buffer. */
    static long monoWorkingSetBytes() {
        return (256L + 4L) * (MONO_WIDTH + 4L) * 4L + 256L * MONO_WIDTH * 2L + MONO_WIDTH * 2L;
    }

    /** Same rounding scale used by native encode: nominal k=64, automatically bounded by 16-bit white. */
    static int scaleK(int whiteLevel) {
        if (whiteLevel <= 0 || whiteLevel > 65535) throw new IllegalArgumentException("invalid white level " + whiteLevel);
        return Math.min(64, 65535 / whiteLevel);
    }

    /**
     * WhiteLevel for the pedestal-removed mono16 stream. Every channel is black-subtracted before
     * MHC, then gains/weights are normalised, so a saturated sensor pixel maps to
     * whiteLevel - weightedBlack. Multiplying by scaleK keeps that maximum exact in uint16.
     */
    static int scaledMonoWhite(int whiteLevel, int blR, int blG, int blB,
                               double wR, double wG, double wB, double gR, double gG, double gB) {
        int k = scaleK(whiteLevel);
        if (blR < 0 || blG < 0 || blB < 0 || blR > whiteLevel || blG > whiteLevel || blB > whiteLevel)
            throw new IllegalArgumentException("invalid mono black levels");
        double effR = wR * gR, effG = wG * gG, effB = wB * gB;
        double sum = effR + effG + effB;
        if (!(sum > 0.0) || !Double.isFinite(sum)) throw new IllegalArgumentException("invalid mono weights/gains");
        double weightedBlack = (effR * blR + effG * blG + effB * blB) / sum;
        double reducedWhite = whiteLevel - weightedBlack;
        if (!(reducedWhite > 0.0)) throw new IllegalArgumentException("empty mono white range");
        long scaled = Math.round(reducedWhite * k);
        return (int) Math.max(1L, Math.min(65535L, scaled));
    }

    static String cfaName(int cfa) { return (cfa >= 0 && cfa < CFA_NAMES.length) ? CFA_NAMES[cfa] : "unknown"; }

    static final class AddResult {
        final long accumulateNs;
        final int framesAdded;
        final long bytesRead;
        AddResult(long ns, int frames, long bytes) { accumulateNs = ns; framesAdded = frames; bytesRead = bytes; }
        double accumulateMs() { return accumulateNs / 1_000_000.0; }
    }

    static final class HdrAddResult {
        final long accumulateNs, bytesRead;
        final int framesAdded, weight;
        final double norm;
        final long activePixels, saturatedPixels;
        HdrAddResult(long ns, int frames, long bytes, int weight, long normMicro, long active, long sat) {
            accumulateNs = ns; framesAdded = frames; bytesRead = bytes; this.weight = weight;
            norm = normMicro / 1_000_000.0; activePixels = active; saturatedPixels = sat;
        }
        double accumulateMs() { return accumulateNs / 1_000_000.0; }
        double saturatedPercent() {
            long total = activePixels + saturatedPixels;
            return total <= 0 ? 0.0 : saturatedPixels * 100.0 / total;
        }
    }

    static final class HdrOutputPlan {
        final int outputMultiplier, baselineEvHundredths, maxNormalizedAcc, maxStoredWhite;
        HdrOutputPlan(int mul, int baseline100, int maxAcc, int maxStored) {
            outputMultiplier = mul; baselineEvHundredths = baseline100; maxNormalizedAcc = maxAcc; maxStoredWhite = maxStored;
        }
        double baselineEv() { return baselineEvHundredths / 100.0; }
        long referenceWhiteStored() { return (long) HDR_REFERENCE_WHITE_FIXED * outputMultiplier; }
    }

    static final class FinalizeResult {
        final long writeNs, fileBytes, accumulatorNs;
        final int outW, outH, k, frames;
        FinalizeResult(long writeNs, long fileBytes, int outW, int outH, int k, int frames, long accumulatorNs) {
            this.writeNs = writeNs; this.fileBytes = fileBytes; this.outW = outW; this.outH = outH;
            this.k = k; this.frames = frames; this.accumulatorNs = accumulatorNs;
        }
        double writeMs() { return writeNs / 1_000_000.0; }
        double totalComputeMs() { return (accumulatorNs + writeNs) / 1_000_000.0; }
    }

    /** v0.9.27 LinearRaw 3-channel SOF3 payload encode result; counts follow native tile order. */
    static final class Sof3Result {
        final long encodeNs, payloadBytes;
        final int tileCount, maxCodeLen, tileCols, threads;
        final long[] tileByteCounts;
        Sof3Result(long ns, long bytes, int count, int maxLen, int cols, long[] counts, int threadsUsed) {
            encodeNs = ns; payloadBytes = bytes; tileCount = count; maxCodeLen = maxLen; tileCols = cols; tileByteCounts = counts; threads = threadsUsed;
        }
        double encodeMs() { return encodeNs / 1_000_000.0; }
    }

    /** v1.2.0 mono108 uncompressed result: header already contains the IFD0 preview when present. */
    static final class MonoResult {
        final long elapsedNs, fileBytes;
        final int outW, outH, k, threads, scaledWhite;
        MonoResult(long ns, long bytes, int w, int h, int k, int threads, int scaledWhite) {
            elapsedNs = ns; fileBytes = bytes; outW = w; outH = h; this.k = k; this.threads = threads; this.scaledWhite = scaledWhite;
        }
        double elapsedMs() { return elapsedNs / 1_000_000.0; }
        long payloadBytes() { return (long) outW * outH * 2L; }
    }

    /** v1.2.0 mono108 single-channel 16-bit SOF3 payload; counts are row-major 256px tiles. */
    static final class MonoSof3Result {
        final long elapsedNs, synthNs, encodeNs, payloadBytes;
        final int tileCount, maxCodeLen, tileCols, threads;
        final long[] tileByteCounts;
        MonoSof3Result(long totalNs, long synthNs, long encodeNs, long payload, int count, int maxLen, int cols, int threads, long[] counts) {
            elapsedNs = totalNs; this.synthNs = synthNs; this.encodeNs = encodeNs; payloadBytes = payload;
            tileCount = count; maxCodeLen = maxLen; tileCols = cols; this.threads = threads; tileByteCounts = counts;
        }
        double elapsedMs() { return elapsedNs / 1_000_000.0; }
        double synthMs() { return synthNs / 1_000_000.0; }
        double encodeMs() { return encodeNs / 1_000_000.0; }
    }

    /** Streaming full-resolution mono synthesis directly from the RAW16 temp to a DNG with header. */
    static MonoResult mono108ToFile(String rawPath, String headerPath, String outPath,
                                    int cfa, int blR, int blG, int blB, int whiteLevel, int scaledWhite,
                                    double wR, double wG, double wB, double gR, double gG, double gB) throws IOException {
        int threads = Math.min(MONO_MAX_THREADS, Math.max(1, Runtime.getRuntime().availableProcessors()));
        long[] r = nativeMono108ToFile(rawPath, headerPath, outPath, cfa, blR, blG, blB, whiteLevel, scaledWhite,
                wR, wG, wB, gR, gG, gB, threads);
        if (r == null || r.length != 7) throw new IOException("native mono108 synthesis failed");
        return new MonoResult(r[0], r[1], (int) r[2], (int) r[3], (int) r[4], (int) r[5], (int) r[6]);
    }

    /** Streaming mono synthesis + one-channel 16-bit SOF3 tiles into a payload-only temp file. */
    static MonoSof3Result mono108Sof3ToFile(String rawPath, String outPath,
                                            int cfa, int blR, int blG, int blB, int whiteLevel, int scaledWhite,
                                            double wR, double wG, double wB, double gR, double gG, double gB) throws IOException {
        int threads = Math.min(MONO_MAX_THREADS, Math.max(1, Runtime.getRuntime().availableProcessors()));
        long[] r = nativeMono108Sof3ToFile(rawPath, outPath, cfa, blR, blG, blB, whiteLevel, scaledWhite,
                wR, wG, wB, gR, gG, gB, threads);
        if (r == null || r.length < 8) throw new IOException("native mono108 SOF3 failed");
        int n = (int) r[4];
        if (n < 1 || r.length != 8 + n) throw new IOException("native mono108 SOF3 tile count mismatch " + n);
        long[] counts = new long[n];
        System.arraycopy(r, 8, counts, 0, n);
        return new MonoSof3Result(r[0], r[1], r[2], r[3], n, (int) r[5], (int) r[6], (int) r[7], counts);
    }

    static final class Session implements AutoCloseable {
        private long handle;
        final int factor, cfaPattern, frames, outW, outH;
        final boolean hdr;
        int framesAdded = 0;
        long accumulateNs = 0L;
        double writeMs = 0.0, totalComputeMs = 0.0;
        long fileBytes = 0L;
        int k = 0;
        long hdrAllSatPixels = 0L, hdrWeightedPixels = 0L;
        int hdrMaxWeightSum = 0;
        HdrOutputPlan hdrPlan = null;

        Session(int factor, int cfaPattern, int frames) throws IOException { this(factor, cfaPattern, frames, false); }

        Session(int factor, int cfaPattern, int frames, boolean hdr) throws IOException {
            if (!(factor == 2 || factor == 3) || cfaPattern < 0 || cfaPattern > 3 || frames < 1 || frames > 5)
                throw new IOException("invalid LinearRaw session parameters factor=" + factor + " cfa=" + cfaPattern + " frames=" + frames);
            if (hdr && frames != HDR_FRAMES) throw new IOException("HDR requires exactly " + HDR_FRAMES + " exposures");
            this.factor = factor; this.cfaPattern = cfaPattern; this.frames = frames; this.hdr = hdr;
            this.outW = outputWidth(factor); this.outH = outputHeight(factor);
            this.handle = hdr ? nativeCreateHdr(factor, cfaPattern, frames) : nativeCreate(factor, cfaPattern, frames);
            if (handle == 0L) throw new IOException("native LinearRaw accumulator allocation failed");
        }

        synchronized boolean isOpen() { return handle != 0L; }

        synchronized AddResult addRaw16File(String path) throws IOException {
            if (handle == 0L) throw new IOException("LinearRaw session closed");
            if (hdr) throw new IOException("HDR session requires measured exposure metadata");
            if (framesAdded >= frames) throw new IOException("LinearRaw frame budget already complete " + framesAdded + "/" + frames);
            int threads = Math.min(6, Math.max(1, Runtime.getRuntime().availableProcessors()));
            long[] r = nativeAddRaw16File(handle, path, threads);
            if (r == null || r.length != 3) throw new IOException("native LinearRaw accumulate failed");
            framesAdded = (int) r[1];
            accumulateNs += r[0];
            return new AddResult(r[0], framesAdded, r[2]);
        }

        synchronized HdrAddResult addHdrRaw16File(String path, int iso, long expNs, int blR, int blG, int blB) throws IOException {
            if (handle == 0L) throw new IOException("LinearRaw session closed");
            if (!hdr) throw new IOException("not an HDR session");
            if (framesAdded >= frames) throw new IOException("LinearRaw frame budget already complete " + framesAdded + "/" + frames);
            if (iso <= 0 || expNs <= 0L) throw new IOException("invalid measured exposure iso=" + iso + " expNs=" + expNs);
            int threads = Math.min(6, Math.max(1, Runtime.getRuntime().availableProcessors()));
            long[] r = nativeAddHdrRaw16File(handle, path, threads, iso, expNs, blR, blG, blB);
            if (r == null || r.length != 7) throw new IOException("native LinearRaw HDR accumulate failed");
            framesAdded = (int) r[1];
            accumulateNs += r[0];
            return new HdrAddResult(r[0], framesAdded, r[2], (int) r[3], r[4], r[5], r[6]);
        }

        synchronized HdrOutputPlan planHdrOutput() throws IOException {
            if (handle == 0L || !hdr) throw new IOException("not an open HDR session");
            if (framesAdded != frames) throw new IOException("LinearRaw HDR frames incomplete " + framesAdded + "/" + frames);
            long[] r = nativePlanHdrOutput(handle);
            if (r == null || r.length != 4) throw new IOException("native LinearRaw HDR output planning failed");
            hdrPlan = new HdrOutputPlan((int) r[0], (int) r[1], (int) r[2], (int) r[3]);
            return hdrPlan;
        }

        synchronized FinalizeResult finalizeToFile(String headerPath, String outPath, int blR, int blG, int blB, int whiteLevel) throws IOException {
            if (handle == 0L) throw new IOException("LinearRaw session closed");
            if (framesAdded != frames) throw new IOException("LinearRaw frames incomplete " + framesAdded + "/" + frames);
            int threads = Math.min(6, Math.max(1, Runtime.getRuntime().availableProcessors()));
            long[] r;
            if (hdr) {
                r = nativeFinalizeHdrToFile(handle, headerPath, outPath, blR, blG, blB, whiteLevel, threads);
                if (r == null || r.length != 10) throw new IOException("native LinearRaw HDR finalize failed");
                hdrAllSatPixels = r[7]; hdrWeightedPixels = r[8]; hdrMaxWeightSum = (int) r[9];
            } else {
                r = nativeFinalizeToFile(handle, headerPath, outPath, blR, blG, blB, whiteLevel, threads);
                if (r == null || r.length != 7) throw new IOException("native LinearRaw finalize failed");
            }
            writeMs = r[0] / 1_000_000.0;
            fileBytes = r[1];
            k = (int) r[4];
            totalComputeMs = (accumulateNs + r[0]) / 1_000_000.0;
            return new FinalizeResult(r[0], r[1], (int) r[2], (int) r[3], (int) r[4], (int) r[5], r[6]);
        }

        /** v0.9.27: write only the RGB16 3-component SOF3 tile payload. Header was built after counts known. */
        synchronized Sof3Result finalizeSof3ToFile(String outPath, int blR, int blG, int blB, int whiteLevel) throws IOException {
            if (handle == 0L) throw new IOException("LinearRaw session closed");
            if (framesAdded != frames) throw new IOException("LinearRaw frames incomplete " + framesAdded + "/" + frames);
            int threads = Math.min(4, Math.max(1, Runtime.getRuntime().availableProcessors()));
            long[] r = nativeFinalizeSof3ToFile(handle, outPath, blR, blG, blB, whiteLevel, threads);
            if (r == null || r.length < 5) throw new IOException("native LinearRaw SOF3 finalize failed");
            int n = (int) r[2];
            if (n < 1 || r.length != 5 + n) throw new IOException("native LinearRaw SOF3 tile count mismatch " + n);
            long[] counts = new long[n];
            System.arraycopy(r, 5, counts, 0, n);
            writeMs = r[0] / 1_000_000.0;
            fileBytes = r[1];
            k = scaleK(whiteLevel);
            return new Sof3Result(r[0], r[1], n, (int) r[3], (int) r[4], counts, threads);
        }

        /** v0.9.27: HDR all-exposure-saturated coordinates as flattened [row,col] pairs. */
        synchronized int[] getAllSaturatedPixels() throws IOException {
            if (handle == 0L || !hdr) return new int[0];
            long[] r = nativeGetAllSaturatedPixels(handle);
            if (r == null) throw new IOException("native LinearRaw saturated pixel query failed");
            int[] out = new int[r.length];
            for (int i = 0; i < r.length; i++) out[i] = (int) r[i];
            hdrAllSatPixels = out.length / 2;
            hdrWeightedPixels = outputPixels(factor) - hdrAllSatPixels;
            return out;
        }

        @Override public synchronized void close() {
            if (handle != 0L) {
                nativeDestroy(handle);
                handle = 0L;
            }
        }
    }
}
