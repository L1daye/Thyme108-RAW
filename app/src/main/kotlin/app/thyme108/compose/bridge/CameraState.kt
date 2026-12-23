package app.thyme108.compose.bridge

import org.json.JSONObject

/**
 * CameraState — lightweight Phase 1 skeleton data classes for the CameraBridge snapshot payload.
 *
 * These models cover the top-level core domains of the 193-field snapshot JSON: exposure,
 * ISO, shutter, focus, white balance, histogram, level, raw compute, version and rotation.
 * They are intentionally a thin view model only: the authoritative payload stays the
 * CameraBridge.poll() JSON (field names are a compatibility contract and must not change).
 *
 * [fromSnapshotJson] is a basic parsing entry point for Phase 1. Phase 2 will wire it to the
 * real MainActivity snapshot() payload once NativeApi implements CameraBridge.
 */
data class CameraState(
    val versionName: String = "",
    val native: Boolean = false,
    val rotation: Int = 0,
    val exposure: ExposureState = ExposureState(),
    val iso: IsoState = IsoState(),
    val shutter: ShutterState = ShutterState(),
    val focus: FocusState = FocusState(),
    val whiteBalance: WhiteBalanceState = WhiteBalanceState(),
    val histogram: HistogramState = HistogramState(),
    val level: LevelState = LevelState(),
    val rawCompute: RawComputeState = RawComputeState(),
) {
    companion object {
        /**
         * Basic JSON entry point for the Phase 1 skeleton. Unknown or malformed input returns
         * the default [CameraState] instead of throwing.
         */
        @JvmStatic
        fun fromSnapshotJson(json: String): CameraState {
            if (json.isBlank()) return CameraState()
            return runCatching {
                val o = JSONObject(json)
                CameraState(
                    versionName = o.optString("versionName", ""),
                    native = o.optBoolean("native", false),
                    rotation = o.optInt("rotation", 0),
                    exposure = ExposureState(
                        evUnits = o.optInt("evUnits", 0),
                        aeLocked = o.optBoolean("aeLocked", false),
                        aeLockAvailable = o.optBoolean("aeLockAvailable", false),
                        independentAeEnabled = o.optBoolean("independentAeEnabled", false),
                        ettrEnabled = o.optBoolean("ettrEnabled", false),
                        ettrEngaged = o.optBoolean("ettrEngaged", false),
                        minShutterActive = o.optBoolean("minShutterActive", false),
                    ),
                    iso = IsoState(
                        isoIndex = o.optInt("isoIndex", 0),
                        isoManual = o.optBoolean("isoManual", false),
                        manualIso = o.optInt("manualIso", 0),
                        actualIso = o.optInt("actualIso", 0),
                    ),
                    shutter = ShutterState(
                        shutterIndex = o.optInt("shutterIndex", 0),
                        shutterManual = o.optBoolean("shutterManual", false),
                        manualShutterNs = o.optLong("manualShutterNs", 0L),
                        actualExpNs = o.optLong("actualExpNs", 0L),
                    ),
                    focus = FocusState(
                        focusAuto = o.optBoolean("focusAuto", true),
                        fDiopter = o.optDouble("fDiopter", 0.0).toFloat(),
                        afState = o.optString("afState", ""),
                        focusD = o.optDouble("focusD", 0.0).toFloat(),
                        focusPeakingMode = o.optString("focusPeakingMode", "off"),
                    ),
                    whiteBalance = WhiteBalanceState(
                        wbIndex = o.optInt("wbIndex", 0),
                        wbAuto = o.optBoolean("wbAuto", true),
                        wbMode = o.optString("wbMode", "auto"),
                        wbTempK = o.optInt("wbTempK", 5500),
                        wbTint = o.optInt("wbTint", 0),
                        awbLocked = o.optBoolean("awbLocked", false),
                    ),
                    histogram = HistogramState(
                        histMode = o.optInt("histMode", 0),
                        histSeq = o.optLong("histSeq", 0L),
                        histMs = o.optDouble("histMs", 0.0).toFloat(),
                        waveformMode = o.optBoolean("waveformMode", false),
                    ),
                    level = LevelState(
                        levelEnabled = o.optBoolean("levelEnabled", false),
                        levelStyle = o.optString("levelStyle", "optical"),
                        levelTopdownEnabled = o.optBoolean("levelTopdownEnabled", true),
                        levelReady = o.optBoolean("levelReady", false),
                        levelGx = o.optDouble("levelGx", 0.0).toFloat(),
                        levelGy = o.optDouble("levelGy", 0.0).toFloat(),
                        levelGz = o.optDouble("levelGz", 0.0).toFloat(),
                    ),
                    rawCompute = RawComputeState(
                        rawCompute = o.optString("rawCompute", "off"),
                    ),
                )
            }.getOrDefault(CameraState())
        }
    }
}

/** Exposure domain: EV compensation, AE lock, ETTR and min-shutter flags. */
data class ExposureState(
    val evUnits: Int = 0,
    val aeLocked: Boolean = false,
    val aeLockAvailable: Boolean = false,
    val independentAeEnabled: Boolean = false,
    val ettrEnabled: Boolean = false,
    val ettrEngaged: Boolean = false,
    val minShutterActive: Boolean = false,
)

/** ISO domain: index, manual flag, requested and actual ISO. */
data class IsoState(
    val isoIndex: Int = 0,
    val isoManual: Boolean = false,
    val manualIso: Int = 0,
    val actualIso: Int = 0,
)

/** Shutter domain: index, manual flag, requested nanoseconds and actual exposure nanoseconds. */
data class ShutterState(
    val shutterIndex: Int = 0,
    val shutterManual: Boolean = false,
    val manualShutterNs: Long = 0L,
    val actualExpNs: Long = 0L,
)

/** Focus domain: AF state, dioptre distance and peaking mode. */
data class FocusState(
    val focusAuto: Boolean = true,
    val fDiopter: Float = 0f,
    val afState: String = "",
    val focusD: Float = 0f,
    val focusPeakingMode: String = "off",
)

/** White balance domain: index, auto flag, mode, kelvin, tint and AWB lock. */
data class WhiteBalanceState(
    val wbIndex: Int = 0,
    val wbAuto: Boolean = true,
    val wbMode: String = "auto",
    val wbTempK: Int = 5500,
    val wbTint: Int = 0,
    val awbLocked: Boolean = false,
)

/** Histogram domain: histMode 0/1/2, payload sequence and last compute time. */
data class HistogramState(
    val histMode: Int = 0,
    val histSeq: Long = 0L,
    val histMs: Float = 0f,
    val waveformMode: Boolean = false,
)

/** Electronic level domain: enabled, style and the gravity vector. */
data class LevelState(
    val levelEnabled: Boolean = false,
    val levelStyle: String = "optical",
    val levelTopdownEnabled: Boolean = true,
    val levelReady: Boolean = false,
    val levelGx: Float = 0f,
    val levelGy: Float = 0f,
    val levelGz: Float = 0f,
)

/** Raw compute domain: active compute mode string (off by default). */
data class RawComputeState(
    val rawCompute: String = "off",
)
