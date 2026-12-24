package app.camprobe;

import app.thyme108.compose.BuildConfig;

/** JNI bridge to experimental multithreaded adaptive predictor-1 SOF3 tiled encoder. */
final class ThymeSof3 {
    static { System.loadLibrary("thyme_sof3"); }
    private ThymeSof3() {}

    /**
     * Reads raw16 via read-only mmap; template supplies metadata/opcode header.
     * Returns null on failure, otherwise long[9]: fileBytes,payloadBytes,pass1Ms,
     * pass2Ms,encodeMs,threads,maxCodeLen,writeMs,nativeTotalMs.
     */
    static native long[] nativeCompress(String rawPath, String templateDngPath, String outDngPath, int threads);

    private static native String nativeDebugProp(String key);

    // adb-only, in-process one-shot latches. Value must return to 0 before it can arm again.
    private static boolean failHigh = false;
    private static boolean keepHigh = false;

    private static synchronized String prop(String key) {
        try {
            String v = nativeDebugProp(key);
            return v == null ? "" : v.trim();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Consume one debug.thyme.sof3_fail_once=1 activation; default and cleared values are false. */
    static synchronized boolean consumeFailOnce() {
        if (!BuildConfig.DEBUG) return false;
        String v = prop("debug.thyme.sof3_fail_once");
        if ("1".equals(v)) {
            if (failHigh) return false;
            failHigh = true;
            return true;
        }
        failHigh = false;
        return false;
    }

    /** Consume one debug.thyme.keep_raw_once=1 activation; default and cleared values are false. */
    static synchronized boolean consumeKeepRawOnce() {
        if (!BuildConfig.DEBUG) return false;
        String v = prop("debug.thyme.keep_raw_once");
        if ("1".equals(v)) {
            if (keepHigh) return false;
            keepHigh = true;
            return true;
        }
        keepHigh = false;
        return false;
    }
}
