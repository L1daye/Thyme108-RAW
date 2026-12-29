package app.camprobe;

/**
 * Single source for the built-in look matrices. The original five matrices are byte-for-byte
 * the legacy values; the four v1.1.0 additions are deliberately restrained linear grades so
 * preview (ColorMatrix/RuntimeShader) and JPEG baking share exactly the same coefficients.
 */
final class ThymeLooks {
    private ThymeLooks() {}

    /** Android ColorMatrix 4x5 identity, also used as the intensity=0 interpolation endpoint. */
    static final float[] IDENTITY = {
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
    };

    /** Returns null for off/custom/unknown; the legacy four definitions are unchanged. */
    static float[] lookColorMatrix(String look) {
        if (ThymeSettings.LOOK_BW_HC.equals(look)) {
            float c = 1.32f, lr = 0.2126f, lg = 0.7152f, lb = 0.0722f;
            float off = 255f * (0.5f * (1f - c) + 0.008f);
            return new float[]{
                    c * lr, c * lg, c * lb, 0f, off,
                    c * lr, c * lg, c * lb, 0f, off,
                    c * lr, c * lg, c * lb, 0f, off,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_FILM_WARM.equals(look)) {
            return new float[]{
                    1.055f, 0.025f, -0.005f, 0f, 3.0f,
                    0.005f, 0.985f, 0.015f, 0f, 1.0f,
                    -0.010f, 0.020f, 0.875f, 0f, -1.5f,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_FILM_COOL.equals(look)) {
            return new float[]{
                    0.895f, 0.010f, 0.015f, 0f, -0.5f,
                    0.015f, 0.985f, 0.035f, 0f, 1.0f,
                    0.0f, 0.035f, 1.075f, 0f, 3.0f,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_FADE_MATTE.equals(look)) {
            float sat = 0.82f, c = 0.82f, lr = 0.2126f, lg = 0.7152f, lb = 0.0722f;
            float off = 255f * (0.5f * (1f - c) + 0.065f);
            return new float[]{
                    c * (sat + (1f - sat) * lr), c * ((1f - sat) * lg), c * ((1f - sat) * lb), 0f, off,
                    c * ((1f - sat) * lr), c * (sat + (1f - sat) * lg), c * ((1f - sat) * lb), 0f, off,
                    c * ((1f - sat) * lr), c * ((1f - sat) * lg), c * (sat + (1f - sat) * lb), 0f, off,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_VIVID.equals(look)) {
            // Rec.709 luma-preserving saturation 1.10: neutral greys/whites are untouched.
            return new float[]{
                    1.078740f, -0.071520f, -0.007220f, 0f, 0f,
                    -0.021260f, 1.028480f, -0.007220f, 0f, 0f,
                    -0.021260f, -0.071520f, 1.092780f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_BW_GOLD.equals(look)) {
            // Monochrome warm-gold mix. All coefficients and offsets are non-negative; white
            // peaks at R=252.9/G=238.2/B=193.8, so no channel clips.
            return new float[]{
                    0.294000f, 0.607600f, 0.078400f, 0f, 3.0f,
                    0.282000f, 0.582800f, 0.075200f, 0f, 1.5f,
                    0.234000f, 0.483600f, 0.062400f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_JP_FRESH.equals(look)) {
            // Airy Japanese print: lifted shadows, gentle highlight compression and cool-neutral whites.
            return new float[]{
                    0.890000f, 0.035000f, 0.015000f, 0f, 12.0f,
                    0.025000f, 0.900000f, 0.025000f, 0f, 11.0f,
                    0.010000f, 0.050000f, 0.890000f, 0f, 12.0f,
                    0f, 0f, 0f, 1f, 0f};
        }
        if (ThymeSettings.LOOK_CINEMATIC.equals(look)) {
            // Teal-leaning shadows and restrained warm highlights. Positive row sums stay <=1.01
            // with a -2 R offset, so highlights cap at 253/255; low-end clipping is limited to blue.
            return new float[]{
                    0.970000f, 0.025000f, -0.020000f, 0f, -2.0f,
                    -0.020000f, 0.925000f, 0.040000f, 0f, 2.0f,
                    -0.025000f, 0.085000f, 0.890000f, 0f, 2.0f,
                    0f, 0f, 0f, 1f, 0f};
        }
        return null;
    }

    static boolean isBuiltin(String look) {
        return lookColorMatrix(look) != null;
    }

    /**
     * v1.2.0 mono108 GPU preview / paired JPEG grayscale matrix. Uses the same five optical
     * filter weights as the RAW synthesis; no previewLook or LUT is folded into this matrix.
     */
    static float[] monoColorMatrix(String filter) {
        double[] w = ThymeSettings.rawMonoWeights(filter);
        float r = (float) w[0], g = (float) w[1], b = (float) w[2];
        return new float[]{
                r, g, b, 0f, 0f,
                r, g, b, 0f, 0f,
                r, g, b, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
        };
    }

    /** Linear interpolation identity -> look by intensity/100; 0 is exactly identity, 100 is the look. */
    static float[] interpolateMatrix(float[] matrix, int intensity) {
        if (matrix == null) return null;
        float t = ThymeSettings.normalizeLookIntensity(intensity) / 100f;
        float[] out = new float[matrix.length];
        for (int i = 0; i < matrix.length; i++) {
            float identity = i < IDENTITY.length ? IDENTITY[i] : 0f;
            out[i] = identity + (matrix[i] - identity) * t;
        }
        return out;
    }

    /** Scale DNG ProfileLookTable intent toward identity by the same 0..100 intensity. */
    static float[] scaleLookMetadata(float[] data, int intensity) {
        if (data == null) return null;
        int t = ThymeSettings.normalizeLookIntensity(intensity);
        if (t == 100) return data;
        float k = t / 100f;
        float[] out = new float[data.length];
        for (int i = 0; i + 2 < data.length; i += 3) {
            out[i] = data[i] * k;
            out[i + 1] = 1f + (data[i + 1] - 1f) * k;
            out[i + 2] = 1f + (data[i + 2] - 1f) * k;
        }
        return out;
    }
}
