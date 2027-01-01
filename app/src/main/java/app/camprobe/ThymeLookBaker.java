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

    /** v1.3.0 fused matrix grade + luminance grain (mode 0), one traversal; returns native ns or -1. */
    static native long nativeBakeMatrixGrain(byte[] nv21, int width, int height, float[] matrix,
                                             int grainStrength, int grainSize, long grainSeed);

    /** v1.3.0 fused .cube grade + luminance grain (mode 1); returns native ns or -1. */
    static native long nativeBakeCubeGrain(byte[] nv21, int width, int height, float[] values, int size,
                                           float[] domainMin, float[] domainMax, float intensity,
                                           int grainStrength, int grainSize, long grainSeed);

    /** v1.3.0 pure Y-plane luminance grain (mode 2): U/V bytes are never read or written. */
    static native long nativeBakeGrainY(byte[] nv21, int width, int height,
                                        int grainStrength, int grainSize, long grainSeed);

    /** v1.4.0 colour matrix -> red halation -> optional grain; halationStrength 1 subtle, 2 strong. */
    static native long nativeBakeMatrixHalation(byte[] nv21, int width, int height, float[] matrix,
                                                int halationStrength, int grainStrength, int grainSize, long grainSeed);

    /** v1.4.0 .cube -> red halation -> optional grain; halationStrength 1 subtle, 2 strong. */
    static native long nativeBakeCubeHalation(byte[] nv21, int width, int height, float[] values, int size,
                                              float[] domainMin, float[] domainMax, float intensity,
                                              int halationStrength, int grainStrength, int grainSize, long grainSeed);
}
