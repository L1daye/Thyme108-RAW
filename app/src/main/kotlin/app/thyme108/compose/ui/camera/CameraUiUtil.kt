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

/** Normalised 0/90/180/270 reading-view orientation used by overlay seat tables. */
internal fun normalizedRotation(rotation: Int): Int = ((rotation % 360) + 360) % 360

/**
 * v0.5.3 four-way seat mapping for viewfinder overlays (design px, origin = viewfinder top-left,
 * portrait 430 x 573.333). rotation is the engine overlay rotation: 0 portrait, 90 CCW
 * landscape (reading-view top is the viewfinder RIGHT edge), 180 inverted portrait
 * (reading-view top is the viewfinder BOTTOM edge), 270 CW landscape (reading-view top is
 * the viewfinder LEFT edge). The user always reads the UI as upright after rotationZ:
 *  0   : top bar = viewfinder top,      parameter rack = viewfinder bottom
 *  90  : top bar = viewfinder left,     parameter rack = viewfinder right
 *  180 : top bar = viewfinder bottom,   parameter rack = viewfinder top
 *  270 : top bar = viewfinder right,    parameter rack = viewfinder left
 * CaptureStatus is a reading-view TOP-centred capsule: 0 bottom-centre (10u above the
 * parameter rack), 90 right edge, 180 bottom edge, 270 left edge.
 * RawStatsToast is a reading-view corner card: 0 top-left (6u), 90 bottom-left, 180
 * bottom-right, 270 bottom-left.
 */
internal enum class OverlayCorner { TOP_START, TOP_END, BOTTOM_START, BOTTOM_END }

/**
 * RawStatsToast reading-view corner per rotation. TOP/BOTTOM are in the un-rotated
 * (framebuffer) design box, i.e. they are the visible screen corners that the reading view
 * calls top/bottom for that orientation. START/END follow the reading-view left/right
 * after rotationZ, so the seat is the visually correct corner in all four poses.
 */
internal fun rawStatsCorner(rotation: Int): OverlayCorner = when (normalizedRotation(rotation)) {
    90 -> OverlayCorner.BOTTOM_START
    180 -> OverlayCorner.BOTTOM_END
    270 -> OverlayCorner.BOTTOM_START
    else -> OverlayCorner.TOP_START
}

/**
 * v0.5.3 four-way seat geometry for the two viewfinder overlays, expressed in the 430 x
 * 573.333 portrait design viewfinder (origin top-left, u = viewportWidth / 430).
 *
 * Reading view after the engine overlay rotation + rememberShortestRotation(rotation):
 *   0   : upright portrait. Top bar at viewfinder TOP, parameter rack at viewfinder BOTTOM.
 *   90  : CCW landscape. Reading-view TOP edge is the viewfinder RIGHT edge (top bar sits
 *         at the left of the reading view); parameter rack is the viewfinder RIGHT edge.
 *   180 : inverted portrait. Reading-view TOP edge is the viewfinder BOTTOM edge; the
 *         parameter rack is at the viewfinder TOP.
 *   270 : CW landscape. Reading-view TOP edge is the viewfinder LEFT edge; parameter rack
 *         is the viewfinder LEFT edge.
 * Both seats are computed from the measured box size so they hold for any font scale.
 *
 * CaptureStatus = reading-view TOP-centred capsule, 10u in from that top edge:
 *   0   -> viewfinder bottom-centre (just above WB..EV rack, clear of level R/P readout)
 *   90  -> viewfinder right-edge centre
 *   180 -> viewfinder bottom-edge centre (below the rack)
 *   270 -> viewfinder left-edge centre
 *
 * RawStatsToast = reading-view corner card, 6u inset from both edges:
 *   0   -> reading-view top-left      = viewfinder top-left
 *   90  -> reading-view bottom-left   = viewfinder bottom-right (flash-icon side)
 *   180 -> reading-view bottom-right  = viewfinder top-left (away from WAVEFORM)
 *   270 -> reading-view bottom-left   = viewfinder bottom-left (EV side)
 * For the corner card the returned top-left is the layout box origin BEFORE Compose
 * rotates it about its centre; callers pass the post-rotation visual width/height.
 */
internal fun captureStatusCentre(rotation: Int, sizeW: Float, sizeH: Float): Offset = when (normalizedRotation(rotation)) {
    90 -> Offset(CAMERA_DESIGN_W - sizeW / 2f - 10f, CAMERA_VIEWFINDER_H / 2f)
    180 -> Offset(CAMERA_DESIGN_W / 2f, CAMERA_VIEWFINDER_H - sizeH / 2f - 10f)
    270 -> Offset(sizeW / 2f + 10f, CAMERA_VIEWFINDER_H / 2f)
    else -> Offset(CAMERA_DESIGN_W / 2f, CAMERA_VIEWFINDER_H - sizeH / 2f - 10f)
}

internal fun rawStatsTopLeft(rotation: Int, visualW: Float, visualH: Float, inset: Float = 6f): Offset {
    val vfW = CAMERA_DESIGN_W
    val vfH = CAMERA_VIEWFINDER_H
    // Visual corner in un-rotated viewfinder coordinates, then undo the centre-pivot
    // rotation to obtain the layout box top-left Compose needs.
    val visualLeft: Float; val visualTop: Float
    when (normalizedRotation(rotation)) {
        90 -> { visualLeft = vfW - visualW - inset; visualTop = vfH - visualH - inset }
        180 -> { visualLeft = inset; visualTop = inset }
        270 -> { visualLeft = inset; visualTop = vfH - visualH - inset }
        else -> { visualLeft = inset; visualTop = inset }
    }
    val visualCx = visualLeft + visualW / 2f
    val visualCy = visualTop + visualH / 2f
    // The rotated box has swapped dimensions, so its centre is unchanged; the layout box
    // top-left is centre - layoutSize/2.
    val layoutW = if (normalizedRotation(rotation) == 90 || normalizedRotation(rotation) == 270) visualH else visualW
    val layoutH = if (normalizedRotation(rotation) == 90 || normalizedRotation(rotation) == 270) visualW else visualH
    return Offset(visualCx - layoutW / 2f, visualCy - layoutH / 2f)
}