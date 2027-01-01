package app.camprobe;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** Strict schemaVersion=1 backup envelope for C1/C2/C3. Contains only camera parameters, never EXIF/GPS privacy toggles or live locks. */
final class ThymePresets {
    private ThymePresets() {}
    static final String[] SLOTS = {"C1", "C2", "C3"};
    /** The original 23 fields are required by schemaVersion=1 backups, including old app exports. */
    static final Set<String> REQUIRED_PARAMS = new LinkedHashSet<>(Arrays.asList(
            "iso", "shutterNs", "evIndex", "focusAuto", "focusDiopter", "wbMode", "wbKelvin", "wbTint", "wbLockedR", "wbLockedB",
            "timerSec", "aebCount", "aebStepTenths", "lsc", "sof3", "focusPeakingMode", "peakingColor", "peakingSensitivity",
            "zebra", "zebraThreshold", "level", "histMode", "hapticGear"));
    /** Additive fields: monitors/exposure/Look/focus/raw-compute plus v0.5.9 output mode. Old v1 JSON stays valid. */
    static final Set<String> OPTIONAL_PARAMS = new LinkedHashSet<>(Arrays.asList(
            "falseColorEnabled", "waveformMode", "cropAspect",
            "minShutter", "ettrEnabled", "handshakeWarningEnabled", "grayFrames", "grayZonePct",
            "previewLook", "dngLookMetadataEnabled", "autoQuickReview",
            "lookIntensity", "lookBakeJpeg", "activeLutId",
            "focusBracketShots", "focusBracketStep", "focusBracketDirection",
            "rawComputeMode", "rawStackFrames", "rawMonoFilter", "outputMode",
            "grainStrength", "grainSize", "grainBakeJpeg",
            "halationStrength", "halationBakeJpeg"));
    static final Set<String> PARAMS = new LinkedHashSet<>();
    static { PARAMS.addAll(REQUIRED_PARAMS); PARAMS.addAll(OPTIONAL_PARAMS); }
    private static final Set<String> TOP = new LinkedHashSet<>(Arrays.asList("schemaVersion", "kind", "app", "exportedAt", "slots"));
    private static final Set<String> SLOT_FIELDS = new LinkedHashSet<>(Arrays.asList("name", "params"));

    private static String key(String slot) { return "preset_v1_" + slot; }
    private static String nameKey(String slot) { return "preset_name_" + slot; }
    static String slotName(SharedPreferences p, String slot) { return p.getString(nameKey(slot), ""); }
    static boolean hasSlot(SharedPreferences p, String slot) { return p.contains(key(slot)); }

    static String validateName(String name) throws JSONException {
        String n = name == null ? "" : name.trim();
        if (n.length() > 24) throw new JSONException("预设名称超过 24 字符");
        for (int i = 0; i < n.length(); i++) if (Character.isISOControl(n.charAt(i))) throw new JSONException("预设名称含控制字符");
        return n;
    }

    private static boolean isInt(JSONObject o, String k) { Object v = o.opt(k); return v instanceof Integer || v instanceof Long; }
    private static boolean isNum(JSONObject o, String k) { Object v = o.opt(k); return v instanceof Number && Double.isFinite(((Number) v).doubleValue()); }

    /** Validate one params object strictly; unknown keys (including privacy EXIF/GPS or AE/AWB locks) are rejected. */
    static JSONObject validateParams(JSONObject p) throws JSONException {
        if (p == null) throw new JSONException("缺少 params");
        Iterator<String> it = p.keys();
        while (it.hasNext()) { String k = it.next(); if (!PARAMS.contains(k)) throw new JSONException("不允许的参数: " + k); }
        for (String k : REQUIRED_PARAMS) if (!p.has(k)) throw new JSONException("缺少参数: " + k);
        String[] ints = {"iso", "shutterNs", "evIndex", "wbKelvin", "wbTint", "timerSec", "aebCount", "aebStepTenths", "zebraThreshold", "histMode", "hapticGear"};
        for (String k : ints) if (!isInt(p, k)) throw new JSONException(k + " 必须为整数");
        String[] nums = {"focusDiopter", "wbLockedR", "wbLockedB"};
        for (String k : nums) if (!isNum(p, k)) throw new JSONException(k + " 必须为数字");
        String[] bools = {"focusAuto", "lsc", "sof3", "zebra", "level"};
        for (String k : bools) if (!(p.opt(k) instanceof Boolean)) throw new JSONException(k + " 必须为布尔值");
        String[] strs = {"wbMode", "focusPeakingMode", "peakingColor", "peakingSensitivity"};
        for (String k : strs) if (!(p.opt(k) instanceof String)) throw new JSONException(k + " 必须为字符串");
        long iso = p.getLong("iso"), shutter = p.getLong("shutterNs"), ev = p.getLong("evIndex");
        if (iso != 0 && (iso < 50 || iso > 1600 || iso % 50 != 0)) throw new JSONException("iso 必须为 0 或 50..1600 的 50 步进");
        // Only 36 photographic stops can be produced by the UI; 0 means AUTO. Reject arbitrary ns values.
        if (shutter != 0) {
            boolean known = false;
            for (long s : LegacyActivity.SHUTTER_PRESETS_NS) if (s == shutter) { known = true; break; }
            if (!known) throw new JSONException("shutterNs 不是支持的快门档位");
        }
        if (ev < -24 || ev > 24) throw new JSONException("evIndex 超范围");
        double fd = p.getDouble("focusDiopter");
        if (fd < 0 || fd > 10 || !Double.isFinite(fd)) throw new JSONException("focusDiopter 超范围");
        String wm = p.getString("wbMode");
        if (!("auto".equals(wm) || "manual".equals(wm) || "locked".equals(wm))) throw new JSONException("wbMode 非法");
        long k = p.getLong("wbKelvin"), tint = p.getLong("wbTint");
        if (k < 2000 || k > 10000) throw new JSONException("wbKelvin 超范围");
        if (tint < -50 || tint > 50) throw new JSONException("wbTint 超范围");
        double r = p.getDouble("wbLockedR"), b = p.getDouble("wbLockedB");
        if (r < 0.25 || r > 4 || b < 0.15 || b > 6) throw new JSONException("锁定 WB 增益超范围");
        long timer = p.getLong("timerSec");
        if (!(timer == 0 || timer == 2 || timer == 5 || timer == 10)) throw new JSONException("timerSec 只能为 0/2/5/10");
        long ac = p.getLong("aebCount"), as = p.getLong("aebStepTenths");
        if (!(ac == 3 || ac == 5)) throw new JSONException("aebCount 只能为 3/5");
        if (!(as == 5 || as == 10 || as == 20)) throw new JSONException("aebStepTenths 只能为 5/10/20");
        String pm = p.getString("focusPeakingMode");
        if (!("off".equals(pm) || "mf".equals(pm) || "always".equals(pm))) throw new JSONException("focusPeakingMode 非法");
        String pc = p.getString("peakingColor");
        if (!("red".equals(pc) || "green".equals(pc) || "yellow".equals(pc) || "white".equals(pc))) throw new JSONException("peakingColor 非法");
        String ps = p.getString("peakingSensitivity");
        if (!("low".equals(ps) || "medium".equals(ps) || "high".equals(ps))) throw new JSONException("peakingSensitivity 非法");
        long zt = p.getLong("zebraThreshold");
        if (!(zt == 90 || zt == 95 || zt == 98)) throw new JSONException("zebraThreshold 非法");
        long hm = p.getLong("histMode"), hg = p.getLong("hapticGear");
        if (hm < 0 || hm > 2) throw new JSONException("histMode 超范围");
        if (hg < 0 || hg > 2) throw new JSONException("hapticGear 超范围");
        // New fields are optional on input (old v1 backups), but are always present and validated on output.
        JSONObject clean = new JSONObject();
        for (String key : REQUIRED_PARAMS) clean.put(key, p.get(key));
        if (p.has("falseColorEnabled")) {
            if (!(p.opt("falseColorEnabled") instanceof Boolean)) throw new JSONException("falseColorEnabled 必须为布尔值");
            clean.put("falseColorEnabled", p.getBoolean("falseColorEnabled"));
        } else clean.put("falseColorEnabled", false);
        if (p.has("waveformMode")) {
            if (!(p.opt("waveformMode") instanceof String)) throw new JSONException("waveformMode 必须为字符串");
            String w = p.getString("waveformMode");
            if (!("off".equals(w) || "on".equals(w))) throw new JSONException("waveformMode 非法");
            clean.put("waveformMode", w);
        } else clean.put("waveformMode", "off");
        if (p.has("cropAspect")) {
            if (!(p.opt("cropAspect") instanceof String)) throw new JSONException("cropAspect 必须为字符串");
            String a = p.getString("cropAspect");
            if (!("4:3".equals(a) || "3:2".equals(a) || "16:9".equals(a) || "65:24".equals(a) || "1:1".equals(a))) throw new JSONException("cropAspect 非法");
            clean.put("cropAspect", a);
        } else clean.put("cropAspect", "4:3");
        if (p.has("minShutter")) {
            if (!(p.opt("minShutter") instanceof String)) throw new JSONException("minShutter 必须为字符串");
            String m = p.getString("minShutter");
            boolean valid = false;
            for (String label : ThymeSettings.MIN_SHUTTER_LABELS) if (label.equals(m)) { valid = true; break; }
            if (!valid) throw new JSONException("minShutter 非法");
            clean.put("minShutter", m);
        } else clean.put("minShutter", ThymeSettings.MIN_SHUTTER_OFF);
        for (String key : new String[]{"ettrEnabled", "handshakeWarningEnabled"}) {
            if (p.has(key)) {
                if (!(p.opt(key) instanceof Boolean)) throw new JSONException(key + " 必须为布尔值");
                clean.put(key, p.getBoolean(key));
            } else clean.put(key, false);
        }
        if (p.has("grayFrames")) {
            if (!isInt(p, "grayFrames")) throw new JSONException("grayFrames 必须为整数");
            long gf = p.getLong("grayFrames");
            if (!(gf == 1 || gf == 3 || gf == 5)) throw new JSONException("grayFrames 只能为 1/3/5");
            clean.put("grayFrames", (int) gf);
        } else clean.put("grayFrames", 5);
        if (p.has("grayZonePct")) {
            if (!isInt(p, "grayZonePct")) throw new JSONException("grayZonePct 必须为整数");
            long gz = p.getLong("grayZonePct");
            if (!(gz == 8 || gz == 16)) throw new JSONException("grayZonePct 只能为 8/16");
            clean.put("grayZonePct", (int) gz);
        } else clean.put("grayZonePct", 16);
        if (p.has("previewLook")) {
            if (!(p.opt("previewLook") instanceof String)) throw new JSONException("previewLook 必须为字符串");
            String look = p.getString("previewLook");
            boolean validLook = false;
            for (String label : ThymeSettings.PREVIEW_LOOKS) if (label.equals(look)) { validLook = true; break; }
            if (!validLook) throw new JSONException("previewLook 非法");
            clean.put("previewLook", look);
        } else clean.put("previewLook", ThymeSettings.LOOK_OFF);
        if (p.has("lookIntensity")) {
            if (!isInt(p, "lookIntensity")) throw new JSONException("lookIntensity 必须为整数");
            long li = p.getLong("lookIntensity");
            if (li < 0 || li > 100) throw new JSONException("lookIntensity 必须在 0..100");
            clean.put("lookIntensity", (int) li);
        } else clean.put("lookIntensity", ThymeSettings.DEFAULT_LOOK_INTENSITY);
        if (p.has("lookBakeJpeg")) {
            if (!(p.opt("lookBakeJpeg") instanceof Boolean)) throw new JSONException("lookBakeJpeg 必须为布尔值");
            clean.put("lookBakeJpeg", p.getBoolean("lookBakeJpeg"));
        } else clean.put("lookBakeJpeg", false);
        if (p.has("activeLutId")) {
            if (!(p.opt("activeLutId") instanceof String)) throw new JSONException("activeLutId 必须为字符串");
            String lutId = p.getString("activeLutId");
            if (!lutId.isEmpty() && !lutId.matches("[A-Za-z0-9_-]{1,80}")) throw new JSONException("activeLutId 非法");
            clean.put("activeLutId", lutId);
        } else clean.put("activeLutId", "");
        for (String key : new String[]{"dngLookMetadataEnabled", "autoQuickReview"}) {
            if (p.has(key)) {
                if (!(p.opt(key) instanceof Boolean)) throw new JSONException(key + " 必须为布尔值");
                clean.put(key, p.getBoolean(key));
            } else clean.put(key, false);
        }
        if (p.has("focusBracketShots")) {
            if (!isInt(p, "focusBracketShots")) throw new JSONException("focusBracketShots 必须为整数");
            long shots = p.getLong("focusBracketShots");
            if (!(shots == 3 || shots == 5 || shots == 7)) throw new JSONException("focusBracketShots 只能为 3/5/7");
            clean.put("focusBracketShots", (int) shots);
        } else clean.put("focusBracketShots", ThymeSettings.DEFAULT_FOCUS_BRACKET_SHOTS);
        if (p.has("focusBracketStep")) {
            if (!isNum(p, "focusBracketStep")) throw new JSONException("focusBracketStep 必须为数字");
            double step = p.getDouble("focusBracketStep");
            if (!ThymeSettings.isValidFocusBracketStep(step)) throw new JSONException("focusBracketStep 只能为 0.15/0.25/0.50/1.00 D");
            clean.put("focusBracketStep", ThymeSettings.normalizeFocusBracketStep(step));
        } else clean.put("focusBracketStep", ThymeSettings.DEFAULT_FOCUS_BRACKET_STEP);
        if (p.has("focusBracketDirection")) {
            if (!(p.opt("focusBracketDirection") instanceof String)) throw new JSONException("focusBracketDirection 必须为字符串");
            String direction = p.getString("focusBracketDirection");
            if (!(ThymeSettings.FOCUS_BRACKET_NEAR.equals(direction) || ThymeSettings.FOCUS_BRACKET_FAR.equals(direction))) throw new JSONException("focusBracketDirection 只能为 near_to_far/far_to_near");
            clean.put("focusBracketDirection", direction);
        } else clean.put("focusBracketDirection", ThymeSettings.FOCUS_BRACKET_NEAR);
        if (p.has("rawComputeMode")) {
            if (!(p.opt("rawComputeMode") instanceof String)) throw new JSONException("rawComputeMode 必须为字符串");
            String mode = p.getString("rawComputeMode");
            if (!ThymeSettings.isValidRawComputeMode(mode)) throw new JSONException("rawComputeMode 只能为 off/bin2/bin3/stack2/stack3/hdr2/hdr3/mono108");
            clean.put("rawComputeMode", mode);
        } else clean.put("rawComputeMode", ThymeSettings.RAW_COMPUTE_OFF);
        if (p.has("rawStackFrames")) {
            if (!isInt(p, "rawStackFrames")) throw new JSONException("rawStackFrames 必须为整数");
            long frames = p.getLong("rawStackFrames");
            if (!ThymeSettings.isValidRawStackFrames((int) frames)) throw new JSONException("rawStackFrames 只能为 3/5");
            clean.put("rawStackFrames", (int) frames);
        } else clean.put("rawStackFrames", ThymeSettings.DEFAULT_RAW_STACK_FRAMES);
        if (p.has("rawMonoFilter")) {
            if (!(p.opt("rawMonoFilter") instanceof String)) throw new JSONException("rawMonoFilter 必须为字符串");
            String filter = p.getString("rawMonoFilter");
            if (!ThymeSettings.isValidRawMonoFilter(filter)) throw new JSONException("rawMonoFilter 只能为 neutral/yellow/orange/red/green");
            clean.put("rawMonoFilter", filter);
        } else clean.put("rawMonoFilter", ThymeSettings.RAW_MONO_NEUTRAL);
        if (p.has("outputMode")) {
            if (!(p.opt("outputMode") instanceof String)) throw new JSONException("outputMode 必须为字符串");
            String outMode = p.getString("outputMode");
            if (!ThymeSettings.isValidOutputMode(outMode)) throw new JSONException("outputMode 只能为 dng_only/dng_jpeg/jpeg_only");
            clean.put("outputMode", outMode);
        } else clean.put("outputMode", ThymeSettings.OUTPUT_DNG_JPEG);
        if (p.has("grainStrength")) {
            if (!(p.opt("grainStrength") instanceof String)) throw new JSONException("grainStrength 必须为字符串");
            String gs = p.getString("grainStrength");
            if (!ThymeSettings.isValidGrainStrength(gs)) throw new JSONException("grainStrength 只能为 off/weak/strong");
            clean.put("grainStrength", gs);
        } else clean.put("grainStrength", ThymeSettings.GRAIN_OFF);
        if (p.has("grainSize")) {
            if (!(p.opt("grainSize") instanceof String)) throw new JSONException("grainSize 必须为字符串");
            String gz = p.getString("grainSize");
            if (!ThymeSettings.isValidGrainSize(gz)) throw new JSONException("grainSize 只能为 fine/coarse");
            clean.put("grainSize", gz);
        } else clean.put("grainSize", ThymeSettings.GRAIN_FINE);
        if (p.has("grainBakeJpeg")) {
            if (!(p.opt("grainBakeJpeg") instanceof Boolean)) throw new JSONException("grainBakeJpeg 必须为布尔值");
            clean.put("grainBakeJpeg", p.getBoolean("grainBakeJpeg"));
        } else clean.put("grainBakeJpeg", false);
        if (p.has("halationStrength")) {
            if (!(p.opt("halationStrength") instanceof String)) throw new JSONException("halationStrength 必须为字符串");
            String hs = p.getString("halationStrength");
            if (!ThymeSettings.isValidHalationStrength(hs)) throw new JSONException("halationStrength 只能为 off/subtle/strong");
            clean.put("halationStrength", hs);
        } else clean.put("halationStrength", ThymeSettings.HALATION_OFF);
        if (p.has("halationBakeJpeg")) {
            if (!(p.opt("halationBakeJpeg") instanceof Boolean)) throw new JSONException("halationBakeJpeg 必须为布尔值");
            clean.put("halationBakeJpeg", p.getBoolean("halationBakeJpeg"));
        } else clean.put("halationBakeJpeg", false);
        return clean;
    }

    /** Deep copies and validates a slot object {name, params}. */
    static JSONObject validateSlot(JSONObject slot) throws JSONException {
        if (slot == null) throw new JSONException("预设槽必须为对象");
        Iterator<String> it = slot.keys();
        while (it.hasNext()) { String k = it.next(); if (!SLOT_FIELDS.contains(k)) throw new JSONException("预设槽不允许字段: " + k); }
        String name = validateName(slot.has("name") ? slot.getString("name") : "");
        JSONObject params = validateParams(slot.getJSONObject("params"));
        JSONObject clean = new JSONObject();
        clean.put("name", name);
        clean.put("params", params);
        return clean;
    }

    static JSONObject saveSlot(SharedPreferences p, String slot, JSONObject slotObject) throws JSONException {
        if (!Arrays.asList(SLOTS).contains(slot)) throw new JSONException("未知槽位: " + slot);
        JSONObject clean = validateSlot(slotObject);
        p.edit().putString(key(slot), clean.toString()).putString(nameKey(slot), clean.getString("name")).apply();
        return clean;
    }

    static JSONObject loadSlot(SharedPreferences p, String slot) throws JSONException {
        if (!Arrays.asList(SLOTS).contains(slot)) throw new JSONException("未知槽位: " + slot);
        String raw = p.getString(key(slot), null);
        if (raw == null) throw new JSONException(slot + " 尚未保存");
        return validateSlot(new JSONObject(raw));
    }

    static void resetSlot(SharedPreferences p, String slot) {
        if (!Arrays.asList(SLOTS).contains(slot)) return;
        p.edit().remove(key(slot)).remove(nameKey(slot)).apply();
    }

    static JSONObject exportBackup(SharedPreferences p) throws JSONException {
        JSONObject slots = new JSONObject();
        for (String slot : SLOTS) {
            String raw = p.getString(key(slot), null);
            if (raw == null) continue;
            JSONObject clean = validateSlot(new JSONObject(raw));
            slots.put(slot, clean);
        }
        JSONObject root = new JSONObject();
        root.put("schemaVersion", 1);
        root.put("kind", "thyme_presets");
        root.put("app", "app.thyme108.compose");
        root.put("exportedAt", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(new Date()));
        root.put("slots", slots);
        return root;
    }

    /** Parse + validate every slot before any write. Throws on malformed JSON, missing keys, wrong types/ranges or privacy/lock keys. */
    static JSONObject parseBackup(String raw) throws JSONException {
        if (raw == null || raw.trim().length() == 0) throw new JSONException("JSON 为空");
        if (raw.length() > 32768) throw new JSONException("JSON 过大（上限 32 KiB）");
        JSONObject root;
        try { root = new JSONObject(raw); }
        catch (JSONException badRoot) { throw new JSONException("文件不是合法的 JSON 对象"); }
        Iterator<String> it = root.keys();
        while (it.hasNext()) { String k = it.next(); if (!TOP.contains(k)) throw new JSONException("顶层不允许字段: " + k); }
        for (String k : Arrays.asList("schemaVersion", "kind", "app", "slots")) if (!root.has(k)) throw new JSONException("缺少字段: " + k);
        if (!(root.opt("schemaVersion") instanceof Integer) || root.getInt("schemaVersion") != 1) throw new JSONException("schemaVersion 必须为 1");
        if (!"thyme_presets".equals(root.opt("kind"))) throw new JSONException("kind 非 thyme_presets");
        if (!"app.thyme108.compose".equals(root.opt("app"))) throw new JSONException("app 包名不匹配");
        Object so = root.opt("slots");
        if (!(so instanceof JSONObject)) throw new JSONException("slots 必须为对象");
        JSONObject slots = (JSONObject) so;
        if (slots.length() == 0) throw new JSONException("slots 为空，无可导入预设");
        JSONObject cleanSlots = new JSONObject();
        Iterator<String> si = slots.keys();
        while (si.hasNext()) {
            String slot = si.next();
            if (!Arrays.asList(SLOTS).contains(slot)) throw new JSONException("未知槽位: " + slot);
            Object val = slots.opt(slot);
            if (!(val instanceof JSONObject)) throw new JSONException(slot + " 必须为对象");
            cleanSlots.put(slot, validateSlot((JSONObject) val));
        }
        JSONObject clean = new JSONObject();
        clean.put("schemaVersion", 1); clean.put("kind", "thyme_presets"); clean.put("app", "app.thyme108.compose");
        clean.put("exportedAt", root.optString("exportedAt", "")); clean.put("slots", cleanSlots);
        return clean;
    }
}
