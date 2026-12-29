package app.camprobe;

/** JNI binding for the in-place, multithreaded NV21 look-bake core linked into libthyme_sof3.so. */
final class ThymeLookBaker {
    static { System.loadLibrary("thyme_sof3"); }
    private ThymeLookBaker() {}

    /** matrix is already interpolated identity -> look by intensity; returns native elapsed ns or -1. */
    static native long nativeBakeMatrix(byte[] nv21, int width, int height, float[] matrix);

    /** Trilinear .cube grade + intensity mix; returns native elapsed ns or -1. */
    static native long nativeBakeCube(byte[] nv21, int width, int height, float[] values, int size,
                                      float[] domainMin, float[] domainMax, float intensity);
}
