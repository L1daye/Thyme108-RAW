package app.camprobe;

import android.content.SharedPreferences;

/** Shared, persistent camera-option contract used by MainActivity and SettingsActivity. */
final class ThymeSettings {
    private ThymeSettings() {}

    static final String PREFS_NAME = "thyme108_prefs";
    static final String PREF_RAW_MODE = "raw_mode";
    static final String PREF_GRID_TYPE = "grid_type";
    static final String PREF_METERING_MODE = "metering_mode";
    static final String PREF_KEEP_STATE = "keep_camera_state";
    static final String PREF_SKIP_JPEG_ON_DNG = "skip_jpeg_on_dng";
    /** v0.5.9: dng_only | dng_jpeg | jpeg_only. Legacy skip_jpeg_on_dng remains a mirrored compatibility key. */
    static final String PREF_OUTPUT_MODE = "output_mode";
    static final String OUTPUT_DNG_ONLY = "dng_only";
    static final String OUTPUT_DNG_JPEG = "dng_jpeg";
    static final String OUTPUT_JPEG_ONLY = "jpeg_only";
    static final String[] OUTPUT_MODES = {OUTPUT_DNG_ONLY, OUTPUT_DNG_JPEG, OUTPUT_JPEG_ONLY};
    static final String[] OUTPUT_MODE_LABELS = {"仅DNG", "双存", "仅JPEG"};
    static final String PREF_PEAKING = "peaking_enabled";
    /** v0.9.8: off (default) | mf | always. Replaces the legacy boolean for active behaviour. */
    static final String PREF_FOCUS_PEAKING = "focus_peaking";
    static final String PREF_ZEBRA = "zebra_enabled";
    /** v0.9.8: preview 8-bit Y' saturation threshold, one of 90 / 95 / 98, default 95. */
    static final String PREF_ZEBRA_THRESHOLD = "zebra_threshold";
    static final String PREF_PEAKING_COLOR = "peaking_color";
    static final String PREF_PEAKING_SENSITIVITY = "peaking_sensitivity";
    static final String PREF_HIST_MODE = "hist_mode";
    /** v0.9.12 batch 1: independent exposure-monitor controls; both default OFF. */
    static final String PREF_FALSE_COLOR = "false_color_enabled";
    static final String PREF_WAVEFORM_MODE = "waveform_mode";
    static final String PREF_CROP_ASPECT = "crop_aspect";
    /** v0.9.13 batch 2: conservative exposure/WB closed-loop controls. */
    static final String PREF_MIN_SHUTTER = "min_shutter";
    static final String PREF_ETTR_ENABLED = "ettr_enabled";
    static final String PREF_HANDSHAKE_WARNING = "handshake_warning";
    /** v0.9.26: tripod stability trigger; default false. */
    static final String PREF_TRIPOD_STABILITY_TRIGGER = "tripod_stability_trigger";
    static final String PREF_GRAY_FRAMES = "gray_frames";
    static final String PREF_GRAY_ZONE_PCT = "gray_zone_pct";
    /** v0.9.14 batch 3: preview-only Looks, opt-in DNG look metadata, and post-capture quick review. */
    static final String PREF_PREVIEW_LOOK = "preview_look";
    /** v1.1.0 Batch A: look strength 0..100 (default 100 preserves the old look), JPEG-only bake and selected library LUT. */
    static final String PREF_LOOK_INTENSITY = "look_intensity";
    static final String PREF_LOOK_BAKE_JPEG = "look_bake_jpeg";
    static final String PREF_ACTIVE_LUT_ID = "active_lut_id";
    /** v1.4.0: JSON array of favorite read-only built-in ids; assets and user manifest stay untouched. */
    static final String PREF_FAVORITE_BUILTIN_LUT_IDS = "favorite_builtin_lut_ids";
    static final int DEFAULT_LOOK_INTENSITY = 100;
    static final String PREF_DNG_LOOK_METADATA_ENABLED = "dng_look_metadata_enabled";
    /** v1.3.0 organic film grain: pure-luma, midtone-weighted, zero chroma noise. */
    static final String PREF_GRAIN_STRENGTH = "grain_strength";
    static final String PREF_GRAIN_SIZE = "grain_size";
    static final String PREF_GRAIN_BAKE_JPEG = "grain_bake_jpeg";
    static final String GRAIN_OFF = "off", GRAIN_WEAK = "weak", GRAIN_STRONG = "strong";
    static final String GRAIN_FINE = "fine", GRAIN_COARSE = "coarse";
    static final String[] GRAIN_STRENGTHS = {GRAIN_OFF, GRAIN_WEAK, GRAIN_STRONG};
    static final String[] GRAIN_SIZES = {GRAIN_FINE, GRAIN_COARSE};
    /** v1.4.0 Batch 2: CineStill-800T-style warm red halation; independent of look/grain baking. */
    static final String PREF_HALATION_STRENGTH = "halation_strength";
    static final String PREF_HALATION_BAKE_JPEG = "halation_bake_jpeg";
    static final String HALATION_OFF = "off", HALATION_SUBTLE = "subtle", HALATION_STRONG = "strong";
    static final String[] HALATION_STRENGTHS = {HALATION_OFF, HALATION_SUBTLE, HALATION_STRONG};
    static final String PREF_AUTO_QUICK_REVIEW = "auto_quick_review";
    /** v0.9.15 batch 4: conservative focus-bracket configuration. Armed/running state is never persisted. */
    static final String PREF_FOCUS_BRACKET_SHOTS = "focus_bracket_shots";
    static final String PREF_FOCUS_BRACKET_STEP = "focus_bracket_step";
    static final String PREF_FOCUS_BRACKET_DIRECTION = "focus_bracket_direction";
    /** v0.9.16 batch 5: opt-in LinearRaw compute modes and static stack frame count. */
    static final String PREF_RAW_COMPUTE_MODE = "raw_compute_mode";
    static final String PREF_RAW_STACK_FRAMES = "raw_stack_frames";
    /** v1.2.0 mono108: linear optical filter weights used only by the CFA-derived mono synthesis. */
    static final String PREF_RAW_MONO_FILTER = "raw_mono_filter";
    static final String RAW_MONO_NEUTRAL = "neutral", RAW_MONO_YELLOW = "yellow",
            RAW_MONO_ORANGE = "orange", RAW_MONO_RED = "red", RAW_MONO_GREEN = "green";
    static final String[] RAW_MONO_FILTERS = {RAW_MONO_NEUTRAL, RAW_MONO_YELLOW, RAW_MONO_ORANGE, RAW_MONO_RED, RAW_MONO_GREEN};
    static final String[] RAW_MONO_FILTER_SHORT_LABELS = {"中性", "黄镜", "橙镜", "红镜", "绿镜"};
    static final String[] RAW_MONO_FILTER_LABELS = {
            "中性 · Rec.709", "黄镜 · 轻压蓝天", "橙镜 · 风光层次", "红镜 · 戏剧黑天", "绿镜 · 人像肤色"};
    /** Linear RGB -> panchromatic weights; each row sums to 1.0. */
    private static final double[][] RAW_MONO_WEIGHTS = {
            {0.2126, 0.7152, 0.0722},
            {0.42, 0.55, 0.03},
            {0.65, 0.34, 0.01},
            {0.85, 0.14, 0.01},
            {0.12, 0.80, 0.08}
    };
    static final String PREF_CUBE_NAME = "preview_cube_name";
    static final String PREF_CUBE_SIZE = "preview_cube_size";
    static final String PREF_MF_LOUPE_ENABLED = "mf_loupe_enabled";
    static final String PREF_LEVEL_ENABLED = "level_enabled";
    /** v0.9.28: 水平仪双样式 optical（默认）| minimal；非法值回退 optical。 */
    static final String PREF_LEVEL_STYLE = "level_style";
    static final String LEVEL_STYLE_OPTICAL = "optical";
    static final String LEVEL_STYLE_MINIMAL = "minimal";
    /** v0.9.30: 俯拍双十字单独开关，默认 true；不进 ThymePresets 39 字段 schema。 */
    static final String PREF_LEVEL_TOPDOWN_ENABLED = "level_topdown_enabled";
    /** v0.9.31: 曝光/堆栈/HDR 窗口内临时把面板背光归零（Root）；默认 false；独立 prefs，不进 ThymePresets。 */
    static final String PREF_BACKLIGHT_OFF_CAPTURE = "backlight_off_capture";
    /** v0.9.32: 前台期间临时把 /sys/class/qcom-battery/restrict_chg 设为 1；默认 false；独立 prefs，不进 ThymePresets。 */
    static final String PREF_LOW_TEMP_CHARGE_LIMIT = "low_temp_charge_limit";
    static final String PREF_VOLUME_SHUTTER_ENABLED = "volume_shutter_enabled";
    static final String PREF_LSC_ENABLED = "lsc_enabled";
    static final String PREF_DNG_LOSSLESS_ENABLED = "dng_lossless_enabled";
    static final String PREF_COUNTDOWN_SEC = "countdown_sec";
    static final String PREF_GRID_LAST_ON = "grid_last_enabled";
    static final String PREF_EV_INDEX = "state_ev_index";
    static final String PREF_AM_VALID = "am_snapshot_valid";

    static final int GRID_OFF = 0, GRID_THIRDS = 1, GRID_GOLDEN = 2, GRID_DIAGONAL = 3,
            GRID_CENTER_CROSS = 4, GRID_NINE_CROSS = 5;
    static final String[] GRID_NAMES = {"关闭", "三分线", "黄金比例", "对角线", "中心十字", "九宫+十字"};

    static final int METER_AVERAGE = 0, METER_CENTER = 1, METER_SPOT = 2;
    static final String[] METER_NAMES = {"平均测光", "中心重点测光", "点测光"};
    static final String WAVEFORM_OFF = "off", WAVEFORM_ON = "on";
    static final String CROP_43 = "4:3", CROP_32 = "3:2", CROP_169 = "16:9", CROP_6524 = "65:24", CROP_11 = "1:1";
    static final String MIN_SHUTTER_OFF = "off";
    static final String LOOK_OFF = "off", LOOK_BW_HC = "bw_hc", LOOK_FILM_WARM = "film_warm",
            LOOK_FILM_COOL = "film_cool", LOOK_FADE_MATTE = "fade_matte",
            LOOK_VIVID = "vivid", LOOK_BW_GOLD = "bw_gold", LOOK_JP_FRESH = "jp_fresh",
            LOOK_CINEMATIC = "cinematic", LOOK_CUSTOM = "custom";
    /** Original five ids and their order stay untouched; new built-ins precede custom. */
    static final String[] PREVIEW_LOOKS = {LOOK_OFF, LOOK_BW_HC, LOOK_FILM_WARM, LOOK_FILM_COOL, LOOK_FADE_MATTE,
            LOOK_VIVID, LOOK_BW_GOLD, LOOK_JP_FRESH, LOOK_CINEMATIC, LOOK_CUSTOM};
    static final String[] LOOK_LABELS = {"原图", "高反差黑白", "胶片暖调", "冷青负片", "哑光低反差",
            "生动", "黑金", "日系", "青橙", "自定义"};
    static final String[] MIN_SHUTTER_LABELS = {"off", "1/30", "1/60", "1/125", "1/250", "1/500"};
    static final long[] MIN_SHUTTER_NS = {0L, 33333333L, 16666667L, 8000000L, 4000000L, 2000000L};
    static final int DEFAULT_FOCUS_BRACKET_SHOTS = 3;
    static final double DEFAULT_FOCUS_BRACKET_STEP = 0.25;
    static final String FOCUS_BRACKET_NEAR = "near_to_far", FOCUS_BRACKET_FAR = "far_to_near";
    static final int[] FOCUS_BRACKET_SHOTS = {3, 5, 7};
    static final double[] FOCUS_BRACKET_STEPS = {0.15, 0.25, 0.50, 1.00};
    static final String[] FOCUS_BRACKET_DIRECTIONS = {FOCUS_BRACKET_NEAR, FOCUS_BRACKET_FAR};
    static final String RAW_COMPUTE_OFF = "off";
    static final int DEFAULT_RAW_STACK_FRAMES = 3;
    static final int[] RAW_STACK_FRAME_OPTIONS = {3, 5};

    // Snapshot keys written by MainActivity.saveCameraState().
    static final String STATE_ISO_IDX = "state_iso_idx";
    static final String STATE_SHUTTER_IDX = "state_shutter_idx";
    static final String STATE_EV = "state_ev";
    static final String STATE_WB_IDX = "state_wb_idx";
    static final String STATE_WB_AUTO = "state_wb_auto";
    static final String STATE_MANUAL_ISO = "state_manual_iso";
    static final String STATE_MANUAL_SHUTTER_NS = "state_manual_shutter_ns";
    static final String STATE_SHUTTER_NS = "state_shutter_ns";
    static final String STATE_SHUTTER_THIRD_EV = "state_shutter_third_ev";
    static final String STATE_F_IDX = "state_f_idx";
    static final String STATE_F_DIOPTER = "state_f_diopter";
    static final String STATE_F_AUTO = "state_f_auto";
    static final String STATE_ISO_STEP50 = "state_iso_step50";

    static int getGridType(SharedPreferences p) {
        int v = p.getInt(PREF_GRID_TYPE, GRID_THIRDS);
        return (v >= GRID_OFF && v <= GRID_NINE_CROSS) ? v : GRID_THIRDS;
    }

    static int getMeteringMode(SharedPreferences p) {
        int v = p.getInt(PREF_METERING_MODE, METER_AVERAGE);
        return (v >= METER_AVERAGE && v <= METER_SPOT) ? v : METER_AVERAGE;
    }

    static boolean keepState(SharedPreferences p) {
        return p.getBoolean(PREF_KEEP_STATE, true);
    }

    static boolean isValidOutputMode(String mode) {
        return OUTPUT_DNG_ONLY.equals(mode) || OUTPUT_DNG_JPEG.equals(mode) || OUTPUT_JPEG_ONLY.equals(mode);
    }

    /** New key wins; an old install with no new key migrates from skip_jpeg_on_dng without losing its choice. */
    static String getOutputMode(SharedPreferences p) {
        String mode = p.getString(PREF_OUTPUT_MODE, null);
        if (isValidOutputMode(mode)) return mode;
        return p.getBoolean(PREF_SKIP_JPEG_ON_DNG, false) ? OUTPUT_DNG_ONLY : OUTPUT_DNG_JPEG;
    }

    static String normalizeOutputMode(String mode) {
        return isValidOutputMode(mode) ? mode : OUTPUT_DNG_JPEG;
    }

    static String outputModeLabel(String mode) {
        if (OUTPUT_DNG_ONLY.equals(mode)) return OUTPUT_MODE_LABELS[0];
        if (OUTPUT_JPEG_ONLY.equals(mode)) return OUTPUT_MODE_LABELS[2];
        return OUTPUT_MODE_LABELS[1];
    }

    static String nextOutputMode(String mode) {
        if (OUTPUT_DNG_ONLY.equals(mode)) return OUTPUT_DNG_JPEG;
        if (OUTPUT_DNG_JPEG.equals(mode)) return OUTPUT_JPEG_ONLY;
        return OUTPUT_DNG_ONLY;
    }

    static SharedPreferences.Editor putOutputMode(SharedPreferences.Editor e, String mode) {
        String clean = normalizeOutputMode(mode);
        return e.putString(PREF_OUTPUT_MODE, clean).putBoolean(PREF_SKIP_JPEG_ON_DNG, OUTPUT_DNG_ONLY.equals(clean));
    }

    /** Legacy boolean view: true only in dng_only. New jpeg_only is deliberately false here and routed separately. */
    static boolean skipJpegOnDng(SharedPreferences p) {
        return OUTPUT_DNG_ONLY.equals(getOutputMode(p));
    }

    static String normalizeWaveformMode(String value) {
        return WAVEFORM_ON.equals(value) ? WAVEFORM_ON : WAVEFORM_OFF;
    }

    static String normalizeCropAspect(String value) {
        if (CROP_32.equals(value) || CROP_169.equals(value) || CROP_6524.equals(value) || CROP_11.equals(value)) return value;
        return CROP_43;
    }

    static String normalizeMinShutter(String value) {
        for (String label : MIN_SHUTTER_LABELS) if (label.equals(value)) return value;
        return MIN_SHUTTER_OFF;
    }

    static long minShutterNs(String value) {
        String normalized = normalizeMinShutter(value);
        for (int i = 0; i < MIN_SHUTTER_LABELS.length; i++) if (MIN_SHUTTER_LABELS[i].equals(normalized)) return MIN_SHUTTER_NS[i];
        return 0L;
    }

    static int normalizeGrayFrames(int value) { return (value == 1 || value == 3 || value == 5) ? value : 5; }
    static int normalizeGrayZonePct(int value) { return value == 8 ? 8 : 16; }

    static String normalizePreviewLook(String value) {
        for (String label : PREVIEW_LOOKS) if (label.equals(value)) return label;
        return LOOK_OFF;
    }

    static String lookLabel(String look) {
        for (int i = 0; i < PREVIEW_LOOKS.length; i++) if (PREVIEW_LOOKS[i].equals(look)) return LOOK_LABELS[i];
        return LOOK_LABELS[0];
    }

    static int normalizeLookIntensity(int value) {
        return Math.max(0, Math.min(100, value));
    }

    static int getLookIntensity(SharedPreferences p) {
        return normalizeLookIntensity(p.getInt(PREF_LOOK_INTENSITY, DEFAULT_LOOK_INTENSITY));
    }

    static boolean getLookBakeJpeg(SharedPreferences p) {
        return p.getBoolean(PREF_LOOK_BAKE_JPEG, false);
    }

    static boolean isValidGrainStrength(String value) {
        for (String v : GRAIN_STRENGTHS) if (v.equals(value)) return true;
        return false;
    }

    static boolean isValidGrainSize(String value) {
        for (String v : GRAIN_SIZES) if (v.equals(value)) return true;
        return false;
    }

    static String normalizeGrainStrength(String value) {
        return isValidGrainStrength(value) ? value : GRAIN_OFF;
    }

    static String normalizeGrainSize(String value) {
        return isValidGrainSize(value) ? value : GRAIN_FINE;
    }

    static String getGrainStrength(SharedPreferences p) {
        return normalizeGrainStrength(p.getString(PREF_GRAIN_STRENGTH, GRAIN_OFF));
    }

    static String getGrainSize(SharedPreferences p) {
        return normalizeGrainSize(p.getString(PREF_GRAIN_SIZE, GRAIN_FINE));
    }

    static boolean getGrainBakeJpeg(SharedPreferences p) {
        return p.getBoolean(PREF_GRAIN_BAKE_JPEG, false);
    }

    static boolean isValidHalationStrength(String value) {
        for (String v : HALATION_STRENGTHS) if (v.equals(value)) return true;
        return false;
    }

    static String normalizeHalationStrength(String value) {
        return isValidHalationStrength(value) ? value : HALATION_OFF;
    }

    static String getHalationStrength(SharedPreferences p) {
        return normalizeHalationStrength(p.getString(PREF_HALATION_STRENGTH, HALATION_OFF));
    }

    static boolean getHalationBakeJpeg(SharedPreferences p) {
        return p.getBoolean(PREF_HALATION_BAKE_JPEG, false);
    }

    /** Native/AGSL halation code: 0 off, 1 subtle, 2 strong. */
    static int halationStrengthCode(String value) {
        String v = normalizeHalationStrength(value);
        if (HALATION_SUBTLE.equals(v)) return 1;
        if (HALATION_STRONG.equals(v)) return 2;
        return 0;
    }

    /** Native/AGSL strength code: 0 off, 1 weak, 2 strong. */
    static int grainStrengthCode(String value) {
        String v = normalizeGrainStrength(value);
        if (GRAIN_WEAK.equals(v)) return 1;
        if (GRAIN_STRONG.equals(v)) return 2;
        return 0;
    }

    /** Native/AGSL size code: 0 fine, 1 coarse. */
    static int grainSizeCode(String value) {
        return GRAIN_COARSE.equals(normalizeGrainSize(value)) ? 1 : 0;
    }

    static String normalizeLevelStyle(String value) {
        return LEVEL_STYLE_MINIMAL.equals(value) ? LEVEL_STYLE_MINIMAL : LEVEL_STYLE_OPTICAL;
    }

    static int normalizeFocusBracketShots(int value) {
        for (int allowed : FOCUS_BRACKET_SHOTS) if (allowed == value) return value;
        return DEFAULT_FOCUS_BRACKET_SHOTS;
    }

    static boolean isValidFocusBracketStep(double value) {
        if (!Double.isFinite(value)) return false;
        for (double allowed : FOCUS_BRACKET_STEPS) if (Math.abs(allowed - value) <= 1e-6) return true;
        return false;
    }

    static double normalizeFocusBracketStep(double value) {
        for (double allowed : FOCUS_BRACKET_STEPS) if (Math.abs(allowed - value) <= 1e-6) return allowed;
        return DEFAULT_FOCUS_BRACKET_STEP;
    }

    static String normalizeFocusBracketDirection(String value) {
        return FOCUS_BRACKET_FAR.equals(value) ? FOCUS_BRACKET_FAR : FOCUS_BRACKET_NEAR;
    }

    static String normalizeRawComputeMode(String value) {
        for (String m : ThymeLinearRaw.MODES) if (m.equals(value)) return m;
        return RAW_COMPUTE_OFF;
    }

    static boolean isValidRawComputeMode(String value) {
        for (String m : ThymeLinearRaw.MODES) if (m.equals(value)) return true;
        return false;
    }

    static boolean isValidRawStackFrames(int value) { return value == 3 || value == 5; }

    static int normalizeRawStackFrames(int value) {
        return value == 5 ? 5 : DEFAULT_RAW_STACK_FRAMES;
    }

    static String normalizeRawMonoFilter(String value) {
        for (String f : RAW_MONO_FILTERS) if (f.equals(value)) return f;
        return RAW_MONO_NEUTRAL;
    }

    static boolean isValidRawMonoFilter(String value) {
        for (String f : RAW_MONO_FILTERS) if (f.equals(value)) return true;
        return false;
    }

    static String getRawMonoFilter(SharedPreferences p) {
        return normalizeRawMonoFilter(p.getString(PREF_RAW_MONO_FILTER, RAW_MONO_NEUTRAL));
    }

    static String rawMonoFilterLabel(String value) {
        String v = normalizeRawMonoFilter(value);
        for (int i = 0; i < RAW_MONO_FILTERS.length; i++) if (RAW_MONO_FILTERS[i].equals(v)) return RAW_MONO_FILTER_LABELS[i];
        return RAW_MONO_FILTER_LABELS[0];
    }

    static double[] rawMonoWeights(String value) {
        String v = normalizeRawMonoFilter(value);
        for (int i = 0; i < RAW_MONO_FILTERS.length; i++) if (RAW_MONO_FILTERS[i].equals(v)) return RAW_MONO_WEIGHTS[i].clone();
        return RAW_MONO_WEIGHTS[0].clone();
    }
}
