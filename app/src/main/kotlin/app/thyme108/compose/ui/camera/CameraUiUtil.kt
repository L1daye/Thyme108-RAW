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
import androidx.compose.ui.geometry.Rect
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

/** Viewport of the 430 x 573.333 design viewfinder; seats are computed in these coordinates. */
val CAMERA_VIEWFINDER = Rect(0f, 0f, CAMERA_DESIGN_W, CAMERA_VIEWFINDER_H)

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
fun gridLabel(grid: Int): String = when (grid) {
    0 -> "关"
    1 -> "三分线"
    2 -> "黄金比例"
    3 -> "对角线"
    4 -> "中心十字"
    5 -> "九宫+十字"
    else -> "关"
}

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

/** Normalised snapshot rotation 0/90/180/270 used by the overlay seat tables. */
internal fun normalizedRotation(rotation: Int): Int = ((rotation % 360) + 360) % 360

/**
 * v0.5.3 four-way seat geometry for CaptureStatus and RawStatsToast.
 *
 * All numbers are design px inside the portrait 430 x 573.333 viewfinder
 * (origin = viewfinder top-left, u = viewportWidth / 430, 1u = 2.5116 px on the 1080-wide device).
 *
 * `rotation` is CameraState.rotation, i.e. the snapshot's deviceRotation. The Compose layout stays
 * in the portrait framebuffer; every control only applies rotationZ = rememberShortestRotation(rotation)
 * around its own centre. The UI reads upright to the user in these PHYSICAL poses:
 *
 *   snapshot 0   : normal portrait. Top bar at framebuffer TOP, parameter rack at framebuffer BOTTOM.
 *                  Reading view == framebuffer. Reading-view TOP = framebuffer TOP.
 *   snapshot 90  : user turned the phone CLOCKWISE (top edge to the right) - the user's "270° 顺时针
 *                  横拍" pose (parameter rack on the left, top bar on the right in the reading view).
 *                  The framebuffer must be rotated CW to read it: reading-view TOP = framebuffer LEFT
 *                  edge, reading-view LEFT = framebuffer BOTTOM edge, reading-view BOTTOM = framebuffer
 *                  RIGHT edge, reading-view RIGHT = framebuffer TOP edge.
 *   snapshot 180 : inverted portrait (parameter rack above, top bar below in the reading view).
 *                  Reading-view TOP = framebuffer BOTTOM edge; reading-view LEFT = framebuffer RIGHT.
 *   snapshot 270 : user turned the phone COUNTER-CLOCKWISE (top edge to the left) - the user's
 *                  "90° 逆时针横拍" pose (top bar on the left, parameter rack on the right in the
 *                  reading view). The framebuffer must be rotated CCW to read it: reading-view TOP =
 *                  framebuffer RIGHT edge, reading-view LEFT = framebuffer TOP edge, reading-view
 *                  BOTTOM = framebuffer LEFT edge, reading-view RIGHT = framebuffer BOTTOM edge.
 *
 * CaptureStatus (reading-view TOP-centred capsule, 10u inside that edge, measured size w x h):
 *   snapshot 0   -> framebuffer bottom-centre (above the WB..EV rack, clear of the R/P readout)
 *   snapshot 90  -> framebuffer LEFT-edge centre   (user "270° 顺时针": reading-view top-centre)
 *   snapshot 180 -> framebuffer bottom-centre      (below the rack in the reading view)
 *   snapshot 270 -> framebuffer RIGHT-edge centre  (user "90° 逆时针": reading-view top-centre)
 * For 90/270 the capsule is rotated +/-90 so its visual width is the layout HEIGHT (sizeH).
 * Returns the capsule CENTRE; the caller places it with align(Center) + offset(centre - parent centre).
 *
 * RawStatsToast (reading-view corner card, 6u inset from both edges, measured layout w x h):
 *   snapshot 0   -> framebuffer TOP-LEFT      = reading-view top-left (symmetric with WAVEFORM)
 *   snapshot 90  -> framebuffer BOTTOM-RIGHT  = reading-view bottom-left (EV-parameter side)
 *   snapshot 180 -> framebuffer TOP-LEFT      = reading-view bottom-right (flash-icon side)
 *   snapshot 270 -> framebuffer TOP-LEFT      = reading-view bottom-left (flash-icon side)
 * Returns the layout top-left BEFORE the centre-pivot rotation; pass the post-rotation visual w/h.
 */
internal fun captureStatusCentre(rotation: Int, sizeW: Float, sizeH: Float): Offset = when (normalizedRotation(rotation)) {
    90 -> Offset(10f + sizeH / 2f, CAMERA_VIEWFINDER_H / 2f)
    180 -> Offset(CAMERA_DESIGN_W / 2f, CAMERA_VIEWFINDER_H - sizeH / 2f - 10f)
    270 -> Offset(CAMERA_DESIGN_W - sizeH / 2f - 10f, CAMERA_VIEWFINDER_H / 2f)
    else -> Offset(CAMERA_DESIGN_W / 2f, CAMERA_VIEWFINDER_H - sizeH / 2f - 10f)
}

internal fun rawStatsTopLeft(rotation: Int, visualW: Float, visualH: Float, inset: Float = 6f): Offset {
    val vfW = CAMERA_DESIGN_W
    val vfH = CAMERA_VIEWFINDER_H
    val rot = normalizedRotation(rotation)
    // Target VISUAL corner in framebuffer coordinates.
    val visualLeft: Float
    val visualTop: Float
    when (rot) {
        90 -> { visualLeft = vfW - visualW - inset; visualTop = vfH - visualH - inset } // bottom-right
        180 -> { visualLeft = inset; visualTop = inset }                                 // top-left
        270 -> { visualLeft = inset; visualTop = inset }                                 // top-left
        else -> { visualLeft = inset; visualTop = inset }                                // top-left
    }
    val visualCx = visualLeft + visualW / 2f
    val visualCy = visualTop + visualH / 2f
    // Compose rotates the layout box around its centre, so the centre is unchanged by rotationZ.
    // Undo the width/height swap to get the layout box top-left.
    val swapped = rot == 90 || rot == 270
    val layoutW = if (swapped) visualH else visualW
    val layoutH = if (swapped) visualW else visualH
    return Offset(visualCx - layoutW / 2f, visualCy - layoutH / 2f)
}
