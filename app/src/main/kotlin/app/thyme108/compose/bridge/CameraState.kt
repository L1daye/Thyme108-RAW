package app.thyme108.compose.bridge

import org.json.JSONObject

/**
 * CameraState — Phase 3 full snapshot view model over the 193-field CameraBridge.poll() JSON.
 *
 * It exposes every key of the v0.9.36 snapshot contract as a typed property (same names as the
 * JSON keys) plus small parsed helpers for the two nested objects (rawCompute / focusBracket).
 * This is a read model only; the original JSON field names remain the compatibility contract.
 */
class CameraState(val json: JSONObject = JSONObject()) {
    val hasSnapshot: Boolean get() = json.length() > 0

    val versionName: String get() = json.optString("versionName", "")
    val native: Boolean get() = json.optBoolean("native", false)
    val busy: Boolean get() = json.optBoolean("busy", false)
    val b2Active: Boolean get() = json.optBoolean("b2Active", false)
    val captureCallActive: Boolean get() = json.optBoolean("captureCallActive", false)
    val status: String get() = json.optString("status", "")
    val isoIndex: Int get() = json.optInt("isoIndex", 0)
    val isoManual: Boolean get() = json.optBoolean("isoManual", false)
    val manualIso: Int get() = json.optInt("manualIso", 0)
    val shutterIndex: Int get() = json.optInt("shutterIndex", 0)
    val shutterManual: Boolean get() = json.optBoolean("shutterManual", false)
    val manualShutterNs: Long get() = json.optLong("manualShutterNs", 0L)
    val focusAuto: Boolean get() = json.optBoolean("focusAuto", false)
    val fDiopter: Float get() = json.optDouble("fDiopter", 0.0).toFloat()
    val wbIndex: Int get() = json.optInt("wbIndex", 0)
    val wbAuto: Boolean get() = json.optBoolean("wbAuto", false)
    val wbMode: String get() = json.optString("wbMode", "")
    val wbTempK: Int get() = json.optInt("wbTempK", 0)
    val wbTint: Int get() = json.optInt("wbTint", 0)
    val awbLocked: Boolean get() = json.optBoolean("awbLocked", false)
    val aeLocked: Boolean get() = json.optBoolean("aeLocked", false)
    val awbLockAvailable: Boolean get() = json.optBoolean("awbLockAvailable", false)
    val aeLockAvailable: Boolean get() = json.optBoolean("aeLockAvailable", false)
    val manualPostAvailable: Boolean get() = json.optBoolean("manualPostAvailable", false)
    val maxRegionsAe: Int get() = json.optInt("maxRegionsAe", 0)
    val maxRegionsAf: Int get() = json.optInt("maxRegionsAf", 0)
    val lastWbLog: String get() = json.optString("lastWbLog", "")
    val resultGainR: Float get() = json.optDouble("resultGainR", 0.0).toFloat()
    val resultGainB: Float get() = json.optDouble("resultGainB", 0.0).toFloat()
    val resultAwbMode: Int get() = json.optInt("resultAwbMode", 0)
    val resultCcMode: Int get() = json.optInt("resultCcMode", 0)
    val resultAwbLock: Boolean get() = json.optBoolean("resultAwbLock", false)
    val resultAeLock: Boolean get() = json.optBoolean("resultAeLock", false)
    val grayProbePending: Boolean get() = json.optBoolean("grayProbePending", false)
    val grayProbeSeq: Int get() = json.optInt("grayProbeSeq", 0)
    val grayProbeJson: String get() = json.optString("grayProbeJson", "")
    val independentAeEnabled: Boolean get() = json.optBoolean("independentAeEnabled", false)
    val independentAeNx: Float get() = json.optDouble("independentAeNx", 0.0).toFloat()
    val independentAeNy: Float get() = json.optDouble("independentAeNy", 0.0).toFloat()
    val evUnits: Int get() = json.optInt("evUnits", 0)
    val rawMode: Int get() = json.optInt("rawMode", 0)
    val rotation: Int get() = json.optInt("rotation", 0)
    val afPending: Boolean get() = json.optBoolean("afPending", false)
    val afState: Int get() = json.optInt("afState", 0)
    val focusD: Float get() = json.optDouble("focusD", 0.0).toFloat()
    val peakingColor: String get() = json.optString("peakingColor", "")
    val peakingSensitivity: String get() = json.optString("peakingSensitivity", "")
    val focusPeakingMode: String get() = json.optString("focusPeakingMode", "")
    val zebraThreshold: Int get() = json.optInt("zebraThreshold", 0)
    val assistLoopState: String get() = json.optString("assistLoopState", "")
    val assistLoopRunning: Boolean get() = json.optBoolean("assistLoopRunning", false)
    val assistLoopStarts: Int get() = json.optInt("assistLoopStarts", 0)
    val assistLoopStops: Int get() = json.optInt("assistLoopStops", 0)
    val overlayPublishSeq: Int get() = json.optInt("overlayPublishSeq", 0)
    val previewFrames: Int get() = json.optInt("previewFrames", 0)
    val previewBitmapLease: String get() = json.optString("previewBitmapLease", "")
    val previewFrameAgeMs: Int get() = json.optInt("previewFrameAgeMs", 0)
    val analyzerMs: Int get() = json.optInt("analyzerMs", 0)
    val analyzerLastMs: Int get() = json.optInt("analyzerLastMs", 0)
    val analyzerFrames: Int get() = json.optInt("analyzerFrames", 0)
    val analyzerEdges: Int get() = json.optInt("analyzerEdges", 0)
    val analyzerZebra: Int get() = json.optInt("analyzerZebra", 0)
    val analyzerPeak: Int get() = json.optInt("analyzerPeak", 0)
    val analyzerZebraPixels: Int get() = json.optInt("analyzerZebraPixels", 0)
    val analyzerThresholdY: Int get() = json.optInt("analyzerThresholdY", 0)
    val analyzerModeMask: Int get() = json.optInt("analyzerModeMask", 0)
    val histMode: Int get() = json.optInt("histMode", 0)
    val histSeq: Long get() = json.optLong("histSeq", 0L)
    val histMs: Float get() = json.optDouble("histMs", 0.0).toFloat()
    val falseColorEnabled: Boolean get() = json.optBoolean("falseColorEnabled", false)
    val waveformMode: String get() = json.optString("waveformMode", "")
    val cropAspect: String get() = json.optString("cropAspect", "")
    val fcComputeMsAvg: Int get() = json.optInt("fcComputeMsAvg", 0)
    val fcDrawMsAvg: Int get() = json.optInt("fcDrawMsAvg", 0)
    val waveBuildMsAvg: Int get() = json.optInt("waveBuildMsAvg", 0)
    val waveDrawMsAvg: Int get() = json.optInt("waveDrawMsAvg", 0)
    val waveformFrames: Int get() = json.optInt("waveformFrames", 0)
    val falseColorFrames: Int get() = json.optInt("falseColorFrames", 0)
    val minShutter: String get() = json.optString("minShutter", "")
    val minShutterStatus: String get() = json.optString("minShutterStatus", "")
    val minShutterActive: Boolean get() = json.optBoolean("minShutterActive", false)
    val exposureServoEngaged: Boolean get() = json.optBoolean("exposureServoEngaged", false)
    val exposureServoIso: Int get() = json.optInt("exposureServoIso", 0)
    val exposureServoExpNs: Int get() = json.optInt("exposureServoExpNs", 0)
    val ceilingFallback: Boolean get() = json.optBoolean("ceilingFallback", false)
    val ettrEnabled: Boolean get() = json.optBoolean("ettrEnabled", false)
    val ettrStatus: String get() = json.optString("ettrStatus", "")
    val ettrReason: String get() = json.optString("ettrReason", "")
    val ettrEngaged: Boolean get() = json.optBoolean("ettrEngaged", false)
    val ettrAppliedEv: Int get() = json.optInt("ettrAppliedEv", 0)
    val ettrP995: Float get() = json.optDouble("ettrP995", 0.0).toFloat()
    val ettrP990: Float get() = json.optDouble("ettrP990", 0.0).toFloat()
    val ettrTargetCenter: Int get() = json.optInt("ettrTargetCenter", 0)
    val ettrTargetLow: Int get() = json.optInt("ettrTargetLow", 0)
    val ettrTargetHigh: Int get() = json.optInt("ettrTargetHigh", 0)
    val handshakeWarningEnabled: Boolean get() = json.optBoolean("handshakeWarningEnabled", false)
    val tripodStabilityTrigger: Boolean get() = json.optBoolean("tripodStabilityTrigger", false)
    val tripodWaitingStable: Boolean get() = json.optBoolean("tripodWaitingStable", false)
    val tripodWaitElapsedMs: Int get() = json.optInt("tripodWaitElapsedMs", 0)
    val tripodWaitTimeoutMs: Int get() = json.optInt("tripodWaitTimeoutMs", 0)
    val tripodStableMs: Int get() = json.optInt("tripodStableMs", 0)
    val gyroAvailable: Boolean get() = json.optBoolean("gyroAvailable", false)
    val gyroRegistered: Boolean get() = json.optBoolean("gyroRegistered", false)
    val gyroWarn: Boolean get() = json.optBoolean("gyroWarn", false)
    val gyroRate: Int get() = json.optInt("gyroRate", 0)
    val gyroRaw: Int get() = json.optInt("gyroRaw", 0)
    val gyroThreshold: Int get() = json.optInt("gyroThreshold", 0)
    val gyroShutterMs: Int get() = json.optInt("gyroShutterMs", 0)
    val gyroCallbacks: Int get() = json.optInt("gyroCallbacks", 0)
    val grayFrames: Int get() = json.optInt("grayFrames", 0)
    val grayZonePct: Int get() = json.optInt("grayZonePct", 0)
    val grayFramesDone: Int get() = json.optInt("grayFramesDone", 0)
    val grayFramesTarget: Int get() = json.optInt("grayFramesTarget", 0)
    val grayProbeNx: Float get() = json.optDouble("grayProbeNx", 0.0).toFloat()
    val grayProbeNy: Float get() = json.optDouble("grayProbeNy", 0.0).toFloat()
    val actualIso: Int get() = json.optInt("actualIso", 0)
    val actualExpNs: Long get() = json.optLong("actualExpNs", 0L)
    val actualAeMode: Int get() = json.optInt("actualAeMode", 0)
    val servoReqIso: Int get() = json.optInt("servoReqIso", 0)
    val servoReqExpNs: Long get() = json.optLong("servoReqExpNs", 0L)
    val safPresetSeq: Int get() = json.optInt("safPresetSeq", 0)
    val safPresetResult: String get() = json.optString("safPresetResult", "")
    val safPresetState: String get() = json.optString("safPresetState", "")
    val loupeEnabled: Boolean get() = json.optBoolean("loupeEnabled", false)
    val loupeFrames: Int get() = json.optInt("loupeFrames", 0)
    val loupeMs: Int get() = json.optInt("loupeMs", 0)
    val aebArmed: Boolean get() = json.optBoolean("aebArmed", false)
    val aebActive: Boolean get() = json.optBoolean("aebActive", false)
    val aebStepEv: Int get() = json.optInt("aebStepEv", 0)
    val aebCount: Int get() = json.optInt("aebCount", 0)
    val aebStepTenths: Int get() = json.optInt("aebStepTenths", 0)
    val aebEtaSec: Long get() = json.optLong("aebEtaSec", 0L)
    val aebEmaShotMs: Long get() = json.optLong("aebEmaShotMs", 0L)
    val burstActive: Boolean get() = json.optBoolean("burstActive", false)
    val burstCount: Int get() = json.optInt("burstCount", 3)
    val burstIntervalSec: Int get() = json.optInt("burstIntervalSec", 0)
    val aebDone: Int get() = json.optInt("aebDone", 0)
    val aebIndex: Int get() = json.optInt("aebIndex", 0)
    val focusBracket: JSONObject get() = json.optJSONObject("focusBracket") ?: JSONObject()
    val rawCompute: JSONObject get() = json.optJSONObject("rawCompute") ?: JSONObject()
    val levelEnabled: Boolean get() = json.optBoolean("levelEnabled", false)
    val levelStyle: String get() = json.optString("levelStyle", "")
    val levelTopdownEnabled: Boolean get() = json.optBoolean("levelTopdownEnabled", false)
    val backlightOffCapture: Boolean get() = json.optBoolean("backlightOffCapture", false)
    val backlightOffActive: Boolean get() = json.optBoolean("backlightOffActive", false)
    val backlightOriginalBrightness: Int get() = json.optInt("backlightOriginalBrightness", 0)
    val lowTempChargeLimit: Boolean get() = json.optBoolean("lowTempChargeLimit", false)
    val lowTempChargeLimitActive: Boolean get() = json.optBoolean("lowTempChargeLimitActive", false)
    val lowTempChargeLimitReadback: Int get() = json.optInt("lowTempChargeLimitReadback", 0)
    val lowTempChargeLimitOrig: Int get() = json.optInt("lowTempChargeLimitOrig", 0)
    val levelRegistered: Boolean get() = json.optBoolean("levelRegistered", false)
    val levelReady: Boolean get() = json.optBoolean("levelReady", false)
    val levelGx: Float get() = json.optDouble("levelGx", 0.0).toFloat()
    val levelGy: Float get() = json.optDouble("levelGy", 0.0).toFloat()
    val levelGz: Float get() = json.optDouble("levelGz", 0.0).toFloat()
    val volumeShutter: Boolean get() = json.optBoolean("volumeShutter", false)
    val lscEnabled: Boolean get() = json.optBoolean("lscEnabled", false)
    val dngLosslessEnabled: Boolean get() = json.optBoolean("dngLosslessEnabled", false)
    val skipJpeg: Boolean get() = json.optBoolean("skipJpeg", false)
    /** v0.5.9: dng_only | dng_jpeg | jpeg_only. Typed getter mirrors the persisted three-state output contract. */
    val outputMode: String get() = json.optString("outputMode", "dng_jpeg").let { if (it == "dng_only" || it == "dng_jpeg" || it == "jpeg_only") it else "dng_jpeg" }
    val outputModeLabel: String get() = json.optString("outputModeLabel", if (outputMode == "jpeg_only") "仅JPEG" else if (outputMode == "dng_only") "仅DNG" else "双存")
    val dngFeaturesAvailable: Boolean get() = json.optBoolean("dngFeaturesAvailable", outputMode != "jpeg_only")
    val rootAuthSeq: Int get() = json.optInt("rootAuthSeq", 0)
    val rootAuthStatus: String get() = json.optString("rootAuthStatus", "idle")
    val rootAuthFeature: String get() = json.optString("rootAuthFeature", "")
    val rootAuthReason: String get() = json.optString("rootAuthReason", "")
    val rootAuthElapsedMs: Long get() = json.optLong("rootAuthElapsedMs", 0L)
    val previewReadbackMainCount: Int get() = json.optInt("previewReadbackMainCount", 0)
    val previewReadbackSkipCount: Int get() = json.optInt("previewReadbackSkipCount", 0)
    val previewReadbackTimeoutCount: Int get() = json.optInt("previewReadbackTimeoutCount", 0)
    val previewReadbackWaitMsMax: Float get() = json.optDouble("previewReadbackWaitMsMax", 0.0).toFloat()
    val peaking: Boolean get() = json.optBoolean("peaking", false)
    val zebra: Boolean get() = json.optBoolean("zebra", false)
    val countdown: Int get() = json.optInt("countdown", 0)
    val countdownRunning: Boolean get() = json.optBoolean("countdownRunning", false)
    val countdownRemaining: Int get() = json.optInt("countdownRemaining", 0)
    val metering: Int get() = json.optInt("metering", 0)
    val grid: Int get() = json.optInt("grid", 0)
    val flashMode: Int get() = json.optInt("flashMode", 0)
    val keepState: Boolean get() = json.optBoolean("keepState", false)
    val splashSpeedTier: String get() = json.optString("splashSpeedTier", "")
    val motionStyle: String get() = json.optString("motionStyle", "expressive")
    val motionSpeed: String get() = json.optString("motionSpeed", "medium")
    val hapticGear: Int get() = json.optInt("hapticGear", 0)
    val rawStatsSeq: Int get() = json.optInt("rawStatsSeq", 0)
    val exifArtistEnabled: Boolean get() = json.optBoolean("exifArtistEnabled", false)
    val exifArtistText: String get() = json.optString("exifArtistText", "")
    val exifCopyrightEnabled: Boolean get() = json.optBoolean("exifCopyrightEnabled", false)
    val exifCopyrightText: String get() = json.optString("exifCopyrightText", "")
    val exifGpsEnabled: Boolean get() = json.optBoolean("exifGpsEnabled", false)
    val previewLook: String get() = json.optString("previewLook", "")
    val lookIntensity: Int get() = json.optInt("lookIntensity", 100).coerceIn(0, 100)
    val lookBakeJpeg: Boolean get() = json.optBoolean("lookBakeJpeg", false)
    val activeLutId: String get() = json.optString("activeLutId", "")
    val lookLabel: String get() = json.optString("lookLabel", "")
    val lutCount: Int get() = json.optInt("lutCount", 0)
    val filterStripActive: Boolean get() = json.optBoolean("filterStripActive", false)
    val filterStripSeq: Int get() = json.optInt("filterStripSeq", 0)
    val filterStripBuilds: Int get() = json.optInt("filterStripBuilds", 0)
    val dngLookMetadataEnabled: Boolean get() = json.optBoolean("dngLookMetadataEnabled", false)
    val autoQuickReview: Boolean get() = json.optBoolean("autoQuickReview", false)
    val lookRenderMode: String get() = json.optString("lookRenderMode", "")
    val lookSurfaceFps: Float get() = json.optDouble("lookSurfaceFps", 0.0).toFloat()
    val lookCubeName: String get() = json.optString("lookCubeName", "")
    val lookCubeSize: Int get() = json.optInt("lookCubeSize", 0)
    val lookError: String get() = json.optString("lookError", "")
    val grainStrength: String get() = json.optString("grainStrength", "off").let { if (it == "weak" || it == "strong") it else "off" }
    val grainSize: String get() = json.optString("grainSize", "fine").let { if (it == "coarse") "coarse" else "fine" }
    val grainBakeJpeg: Boolean get() = json.optBoolean("grainBakeJpeg", false)
    val grainRenderMode: String get() = json.optString("grainRenderMode", "off")
    val grainError: String get() = json.optString("grainError", "")
    val halationStrength: String get() = json.optString("halationStrength", "off").let { if (it == "subtle" || it == "strong") it else "off" }
    val halationBakeJpeg: Boolean get() = json.optBoolean("halationBakeJpeg", false)
    val halationRenderMode: String get() = json.optString("halationRenderMode", "off")
    val halationError: String get() = json.optString("halationError", "")
    val quickReviewOpen: Boolean get() = json.optBoolean("quickReviewOpen", false)
    val captureRecordCount: Int get() = json.optInt("captureRecordCount", 0)
    val captureSavedSeq: Long get() = json.optLong("captureSavedSeq", 0L)
    val latestMediaId: Long get() = json.optLong("latestMediaId", 0L)
    val thumbRefreshSeq: Long get() = json.optLong("thumbRefreshSeq", 0L)
    val safCubeSeq: Int get() = json.optInt("safCubeSeq", 0)
    val safCubeResult: String get() = json.optString("safCubeResult", "")
    val safCubeState: String get() = json.optString("safCubeState", "")
    val error: String? get() = if (json.isNull("error")) null else json.optString("error", null)
    val presetC1Saved: Boolean get() = json.optBoolean("presetC1Saved", false)
    val presetC1Name: String get() = json.optString("presetC1Name", "")
    val presetC2Saved: Boolean get() = json.optBoolean("presetC2Saved", false)
    val presetC2Name: String get() = json.optString("presetC2Name", "")
    val presetC3Saved: Boolean get() = json.optBoolean("presetC3Saved", false)
    val presetC3Name: String get() = json.optString("presetC3Name", "")

    // Nested JSON (rawCompute/focusBracket) are exposed as JSONObject because their sub-shapes are
    // consumed by small helpers in the camera UI. Key names below match the snapshot payload.
    val rawComputeMode: String get() = rawCompute.optString("mode", "off")
    val rawComputeStackFrames: Int get() = rawCompute.optInt("stackFrames", 3)
    val rawComputeActive: Boolean get() = rawCompute.optBoolean("active", false)
    val rawComputePhase: String get() = rawCompute.optString("phase", "idle")
    val rawComputeLabel: String get() = rawCompute.optString("label", "OFF · 108MP")
    val rawMonoFilter: String get() = rawCompute.optString("monoFilter", "neutral").let { f ->
        if (MONO_FILTER_OPTIONS.any { it.first == f }) f else "neutral"
    }
    val rawMonoFilterLabel: String get() = rawCompute.optString("monoFilterLabel", "中性 · Rec.709")
    val rawMonoActive: Boolean get() = dngFeaturesAvailable && rawComputeMode == "mono108"
    val rawMonoDisclaimer: String get() = rawCompute.optString("monoDisclaimer", "单通道线性黑白 DNG（由 S5KHMX CFA 线性合成）")

    val focusBracketArmed: Boolean get() = focusBracket.optBoolean("armed", false)
    val focusBracketActive: Boolean get() = focusBracket.optBoolean("active", false)
    val focusBracketPhase: String get() = focusBracket.optString("phase", "idle")

    // ---- compatibility views kept from Phase 1's grouped sketch ----
    val exposure: ExposureState get() = ExposureState(evUnits, aeLocked, aeLockAvailable, independentAeEnabled, ettrEnabled, ettrEngaged, minShutterActive)
    val iso: IsoState get() = IsoState(isoIndex, isoManual, manualIso, actualIso)
    val shutter: ShutterState get() = ShutterState(shutterIndex, shutterManual, manualShutterNs, actualExpNs)
    val focus: FocusState get() = FocusState(focusAuto, fDiopter, afState.toString(), focusD, focusPeakingMode)
    val whiteBalance: WhiteBalanceState get() = WhiteBalanceState(wbIndex, wbAuto, wbMode, wbTempK, wbTint, awbLocked)
    val histogram: HistogramState get() = HistogramState(histMode, histSeq.toLong(), histMs, waveformMode == "on")
    val level: LevelState get() = LevelState(levelEnabled, levelStyle, levelTopdownEnabled, levelReady, levelGx, levelGy, levelGz)

    /**
     * Cheap equality key for the UI-visible state only. High-frequency diagnostics / counters
     * (previewFrames, analyzerMs, histSeq, levelGx/y/z, resultGain*) are intentionally absent:
     * they must not drive full-screen recomposition. LevelOverlay reads live level samples
     * through its own local state instead.
     */
    fun uiFingerprint(): Int = listOf<Any?>(
        versionName, aeLockAvailable, aeLocked, aebActive, aebArmed, aebCount, aebEtaSec,
        aebIndex, aebStepEv, aebStepTenths, autoQuickReview, awbLockAvailable, awbLocked,
        b2Active, backlightOffCapture, burstActive, burstCount, burstIntervalSec, busy,
        captureCallActive, captureSavedSeq, latestMediaId, thumbRefreshSeq, countdown, countdownRemaining,
        countdownRunning, cropAspect, dngLookMetadataEnabled, dngLosslessEnabled, ettrEnabled,
        evUnits, ettrAppliedEv, exifArtistEnabled, exifArtistText, exifCopyrightEnabled, exifCopyrightText,
        exifGpsEnabled, fDiopter, falseColorEnabled, flashMode, focusAuto, focusBracket.toString(),
        afPending, afState, manualIso, manualShutterNs,
        focusD, focusPeakingMode, grayFrames, grayFramesDone, grayFramesTarget, grayProbePending,
        grayZonePct, grid, gyroWarn, handshakeWarningEnabled, hapticGear, histMode,
        independentAeEnabled, independentAeNx, independentAeNy, isoIndex, isoManual, keepState,
        levelEnabled, levelReady, levelStyle, levelTopdownEnabled, lookCubeName, lookCubeSize,
        loupeEnabled, lowTempChargeLimit, lscEnabled, maxRegionsAe, metering, minShutter,
        motionSpeed, motionStyle, peaking, peakingColor, peakingSensitivity, presetC1Name,
        presetC1Saved, presetC2Name, presetC2Saved, presetC3Name, presetC3Saved, previewLook,
        lookIntensity, lookBakeJpeg, activeLutId, lookLabel, lutCount,
        safCubeSeq, safCubeState, safCubeResult, lookError,
        grainStrength, grainSize, grainBakeJpeg, grainRenderMode, grainError,
        halationStrength, halationBakeJpeg, halationRenderMode, halationError,
        rawComputeActive, rawComputeLabel, rawComputeMode, rawComputePhase, rawComputeStackFrames,
        rawMonoFilter, rawMonoFilterLabel, rawMonoDisclaimer,
        rawStatsSeq, rotation, shutterIndex, shutterManual, skipJpeg, outputMode, outputModeLabel, dngFeaturesAvailable,
        rootAuthSeq, rootAuthStatus, rootAuthFeature, rootAuthReason, rootAuthElapsedMs,
        splashSpeedTier, status,
        tripodStabilityTrigger, tripodWaitElapsedMs, tripodWaitTimeoutMs, tripodWaitingStable,
        volumeShutter, waveformMode, wbAuto, wbIndex, wbMode, wbTempK, wbTint, zebra,
        zebraThreshold,
    ).hashCode()

    companion object {
        @JvmStatic
        fun fromSnapshotJson(json: String): CameraState {
            if (json.isBlank()) return CameraState()
            return runCatching { CameraState(JSONObject(json)) }.getOrDefault(CameraState())
        }
        @JvmStatic
        fun empty(): CameraState = CameraState()

        /** Short labels for the compact five-way mono108 filter selector. */
        @JvmField
        val MONO_FILTER_OPTIONS: List<Pair<String, String>> = listOf(
            "neutral" to "中性",
            "yellow" to "黄镜",
            "orange" to "橙镜",
            "red" to "红镜",
            "green" to "绿镜",
        )
    }
}

data class ExposureState(val evUnits: Int=0, val aeLocked: Boolean=false, val aeLockAvailable: Boolean=false, val independentAeEnabled: Boolean=false, val ettrEnabled: Boolean=false, val ettrEngaged: Boolean=false, val minShutterActive: Boolean=false)
data class IsoState(val isoIndex: Int=0, val isoManual: Boolean=false, val manualIso: Int=0, val actualIso: Int=0)
data class ShutterState(val shutterIndex: Int=0, val shutterManual: Boolean=false, val manualShutterNs: Long=0L, val actualExpNs: Long=0L)
data class FocusState(val focusAuto: Boolean=true, val fDiopter: Float=0f, val afState: String="", val focusD: Float=0f, val focusPeakingMode: String="off")
data class WhiteBalanceState(val wbIndex: Int=0, val wbAuto: Boolean=true, val wbMode: String="auto", val wbTempK: Int=5500, val wbTint: Int=0, val awbLocked: Boolean=false)
data class HistogramState(val histMode: Int=0, val histSeq: Long=0L, val histMs: Float=0f, val waveformMode: Boolean=false)
data class LevelState(val levelEnabled: Boolean=false, val levelStyle: String="optical", val levelTopdownEnabled: Boolean=true, val levelReady: Boolean=false, val levelGx: Float=0f, val levelGy: Float=0f, val levelGz: Float=0f)
data class RawComputeState(val rawCompute: String="off")
