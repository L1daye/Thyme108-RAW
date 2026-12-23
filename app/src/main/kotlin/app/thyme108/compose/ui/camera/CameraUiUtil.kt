package app.thyme108.compose.ui.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring

/** v0.9.36 layout is authored at a 430 px-wide design viewport. All geometry is a multiple of u. */
const val CAMERA_DESIGN_W = 430f
const val CAMERA_TOP_BAR_H = 48f
const val CAMERA_VIEWFINDER_H = 573.333f

/** Shortest-path rotation for the whole Compose camera chrome (90/180/270 synthetic UI rotation). */
@Composable
fun rememberShortestRotation(rotation: Int): Float {
    val norm = when (((rotation % 360) + 360) % 360) {
        90 -> -90f
        180 -> 180f
        270 -> 90f
        else -> 0f
    }
    var target by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(norm) {
        var d = norm - target
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        target += d
    }
    // Critically damped, still driven by the global motionStyle/motionSpeed factory: a
    // shortest-path 90/180/270° rotation must not overshoot its target.
    val a by animateFloatAsState(targetValue = target, animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(), label = "cameraRotation")
    return a
}

/** Block pinch-zoom and outer drag without blocking single-touch child clicks. */
fun Modifier.lockViewport(): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.changes.count { it.pressed } > 1) e.changes.forEach { it.consume() }
            }
        }
    }
    .nestedScroll(object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = available
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    })

fun formatShutterNs(ns: Long): String = when {
    ns <= 0L -> "AUTO"
    ns >= 1_000_000_000L -> String.format("%.1fs", ns / 1_000_000_000.0)
    ns >= 1_000_000L -> String.format("%.1fms", ns / 1_000_000.0)
    else -> "1/${(1_000_000_000.0 / ns).toInt()}s"
}

fun flashLabel(mode: Int): String = when (mode and 3) { 0 -> "关"; 1 -> "自动"; 2 -> "单闪"; else -> "常亮" }
fun meterLabel(mode: Int): String = when (mode) { 0 -> "平均"; 1 -> "中央重点"; else -> "点测" }
fun histLabel(mode: Int): String = when (mode) { 0 -> "HISTOGRAM"; 1 -> "RGB HIST"; else -> "WAVEFORM" }
fun gridLabel(grid: Int): String = when (grid) { 0 -> "关"; 1 -> "三分"; else -> "黄金" }

/** True for the whole real capture window: prepare, capture request, B2 wait, DNG encode/write. */
fun isCaptureActive(state: CameraState): Boolean = state.busy || state.captureCallActive || state.b2Active

/**
 * Coarse real capture phase derived from the live camera status/booleans. These are the
 * actual stages broadcast by LegacyActivity while a DNG is being produced; the wavy
 * progress bar and shutter ring animate between these measured checkpoints (never a fake
 * indefinite spinner). The returned value is clamped to 0..1.
 */
fun captureProgressOf(state: CameraState): Float {
    val s = state.status
    if (!isCaptureActive(state)) {
        return if (s.contains("已保存") || s.contains("完成")) 1f else 0f
    }
    return when {
        s.contains("正在封装") || s.contains("封装 DNG") -> .78f
        s.contains("正在抓拍") -> .30f
        s.contains("拍摄中") -> .52f
        s.contains("准备拍摄") -> .42f
        s.contains("对焦") -> .36f
        s.contains("切换到") -> .22f
        s.contains("准备 B2") -> .08f
        state.b2Active -> .32f
        state.captureCallActive -> .16f
        else -> .06f
    }.coerceIn(0f, 1f)
}

/** Coarse phase name used only in diagnostics/evidence. */
fun capturePhaseOf(state: CameraState): String {
    val s = state.status
    return when {
        !isCaptureActive(state) && (s.contains("已保存") || s.contains("完成")) -> "done"
        !isCaptureActive(state) -> "idle"
        s.contains("正在封装") -> "encode"
        s.contains("正在抓拍") || s.contains("拍摄中") || s.contains("对焦") || s.contains("准备拍摄") || s.contains("切换到") -> "capture"
        state.b2Active -> "capture"
        else -> "prepare"
    }
}
