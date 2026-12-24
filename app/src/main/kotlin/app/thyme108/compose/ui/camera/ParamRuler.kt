package app.thyme108.compose.ui.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.tabularNums
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * v0.9.36 inline ruler — 1:1 port of app.js drawRuler() + RULERS.
 *
 * The real value arrays are fixed: ISO has 32 stops (50..1600 step 50, 22px), S has 37 stops
 * (1/8000..0.6s, 20px), WB has 81 stops (2000..10000 step 100, 14px), F has 31 dioptre stops
 * (0..10D, 16px) and EV has 49 units (8.5px).  The old Phase 3 code treated focus as a
 * 0..1000 integer rail, which drew 1001 one-pixel ticks into a solid grey slab.  Focus is a
 * 31-stop dioptre rail here and setParam("focus") receives the dioptre * 1000.
 */
private val RULER_WB_VALUES: List<Int> = (0..80).map { 2000 + it * 100 }
private val RULER_ISO_VALUES: List<Int> = (0..31).map { 50 + it * 50 }
private val RULER_SHUTTER_VALUES: List<String> = listOf(
    "1/8000", "1/6400", "1/5000", "1/4000", "1/3200", "1/2500", "1/2000", "1/1600", "1/1250",
    "1/1000", "1/800", "1/640", "1/500", "1/400", "1/320", "1/250", "1/200", "1/160", "1/125",
    "1/100", "1/80", "1/60", "1/50", "1/40", "1/30", "1/25", "1/20", "1/15", "1/13", "1/10",
    "1/8", "1/6", "1/5", "1/4", "1/3", "1/2.5", "0.6s",
)
private val RULER_FOCUS_DIOPTERS: List<Float> = listOf(
    0f, .1f, .2f, .3f, .4f, .5f, .6f, .7f, .8f, .9f, 1f, 1.1f, 1.2f, 1.4f, 1.6f, 1.8f,
    2f, 2.2f, 2.5f, 2.8f, 3f, 3.5f, 4f, 4.5f, 5f, 6f, 7f, 8f, 9f, 10f,
)
private val RULER_FOCUS_MAJOR = setOf(0f, .5f, 1f, 2f, 3f, 4f, 5f, 10f)
private val RULER_EV_UNITS: List<Int> = (-24..24).toList()

/** v0.9.36 shutter display text (0.6s, 1/2.5, ...) for a manual shutter index. */
fun rulerShutterLabel(idx: Int): String = RULER_SHUTTER_VALUES.getOrElse(idx) { "" }

private fun rulerValues(kind: String): List<Float> = when (kind) {
    "wb" -> RULER_WB_VALUES.map { it.toFloat() }
    "shutter" -> RULER_SHUTTER_VALUES.indices.map { it.toFloat() }
    "iso" -> RULER_ISO_VALUES.map { it.toFloat() }
    "focus" -> RULER_FOCUS_DIOPTERS
    else -> RULER_EV_UNITS.map { it.toFloat() }
}
private fun rulerStep(kind: String): Float = when (kind) { "wb" -> 14f; "shutter" -> 20f; "iso" -> 22f; "focus" -> 16f; else -> 8.5f }
private fun rulerSubdivisions(kind: String): Int = when (kind) { "wb" -> 4; "iso" -> 4; "focus" -> 2; "shutter" -> 2; else -> 1 }
private fun rulerIsMajor(kind: String, i: Int): Boolean = when (kind) {
    "wb" -> RULER_WB_VALUES[i] % 500 == 0
    "shutter" -> i % 3 == 0 || i == RULER_SHUTTER_VALUES.lastIndex
    "iso" -> RULER_ISO_VALUES[i] % 100 == 0
    "focus" -> RULER_FOCUS_MAJOR.contains(RULER_FOCUS_DIOPTERS[i])
    else -> RULER_EV_UNITS[i] % 6 == 0
}
private fun rulerLabel(kind: String, i: Int): String = when (kind) {
    "wb" -> if (RULER_WB_VALUES[i] % 500 == 0) RULER_WB_VALUES[i].toString() else ""
    "shutter" -> RULER_SHUTTER_VALUES[i]
    "iso" -> if (RULER_ISO_VALUES[i] % 100 == 0) RULER_ISO_VALUES[i].toString() else ""
    "focus" -> if (RULER_FOCUS_MAJOR.contains(RULER_FOCUS_DIOPTERS[i])) rulerFocusLabel(RULER_FOCUS_DIOPTERS[i]) else ""
    else -> {
        val v = RULER_EV_UNITS[i]
        when {
            v % 6 != 0 -> ""
            v == 0 -> "0"
            else -> if (v > 0) "+${v / 6}" else "${v / 6}"
        }
    }
}
private fun rulerFocusLabel(d: Float): String {
    if (d == 0f) return "∞"
    val m = 1f / d
    return if (m >= 1f) String.format("%.2fm", m) else String.format("%.0fcm", m * 100f)
}
private fun rulerInitialIndex(state: CameraState, kind: String): Int = when (kind) {
    "iso" -> state.isoIndex.coerceIn(0, RULER_ISO_VALUES.lastIndex)
    "shutter" -> state.shutterIndex.coerceIn(0, RULER_SHUTTER_VALUES.lastIndex)
    "wb" -> state.wbIndex.coerceIn(0, RULER_WB_VALUES.lastIndex)
    "focus" -> RULER_FOCUS_DIOPTERS.indices.minByOrNull { abs(RULER_FOCUS_DIOPTERS[it] - state.fDiopter) } ?: 0
    else -> (state.evUnits + 24).coerceIn(0, RULER_EV_UNITS.lastIndex)
}
/** The exact integer the native setParam() contract expects for this ruler index. */
private fun rulerSetArg(kind: String, idx: Int): Int = when (kind) {
    "focus" -> Math.round(RULER_FOCUS_DIOPTERS[idx] * 1000f)
    "ev" -> RULER_EV_UNITS[idx]
    else -> idx
}

/* v0.9.26 DOF scale constants (same as app.js). */
private const val DOF_FOCAL_MM = 6.72
private const val DOF_F_NUMBER = 1.69
private const val DOF_SENSOR_W_MM = 9.6256
private const val DOF_SENSOR_H_MM = 7.2192
private val DOF_CROP_FACTOR = 43.266615305567875 / hypot(DOF_SENSOR_W_MM, DOF_SENSOR_H_MM)
private val DOF_COC_MM = 0.030 / DOF_CROP_FACTOR
private val DOF_HYPERFOCAL_MM = (DOF_FOCAL_MM * DOF_FOCAL_MM) / (DOF_F_NUMBER * DOF_COC_MM) + DOF_FOCAL_MM

private data class DofEstimates(val nearM: Double, val farM: Double, val hyperfocalM: Double, val hyperfocalDiopter: Double)

private fun dofEstimate(diopter: Float): DofEstimates {
    val d = diopter.toDouble()
    val f = DOF_FOCAL_MM
    val h = DOF_HYPERFOCAL_MM
    if (d <= 0.0) return DofEstimates(h / 1000.0, Double.POSITIVE_INFINITY, h / 1000.0, 1000.0 / h)
    val s = 1000.0 / d
    val near = s * (h - f) / (h + s - 2 * f)
    val far = if (s < h) s * (h - f) / (h - s) else Double.POSITIVE_INFINITY
    return DofEstimates(near / 1000.0, far / 1000.0, h / 1000.0, 1000.0 / h)
}

private fun focusIndexForDiopter(diopter: Double): Float {
    val d = diopter.coerceIn(0.0, 10.0)
    for (i in 1 until RULER_FOCUS_DIOPTERS.size) {
        if (d <= RULER_FOCUS_DIOPTERS[i]) {
            val a = RULER_FOCUS_DIOPTERS[i - 1].toDouble()
            val b = RULER_FOCUS_DIOPTERS[i].toDouble()
            return (i - 1 + (d - a) / (b - a)).toFloat()
        }
    }
    return (RULER_FOCUS_DIOPTERS.size - 1).toFloat()
}

private fun dofDistanceLabel(m: Double): String = when {
    !m.isFinite() -> "∞"
    m >= 100 -> String.format("%.0fm", m)
    m >= 10 -> String.format("%.1fm", m)
    m >= 1 -> String.format("%.2fm", m)
    else -> String.format("%.0fcm", m * 100.0)
}

@Composable
fun ParamRuler(
    state: CameraState,
    kind: String,
    activity: ComposeCameraActivity,
    unit: Dp,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val values = rulerValues(kind)
    val step = rulerStep(kind)
    val subdiv = rulerSubdivisions(kind)
    val lastIndex = values.lastIndex
    var pos by remember(kind) { mutableFloatStateOf(rulerInitialIndex(state, kind).toFloat()) }
    var lastIdx by remember(kind) { mutableIntStateOf(rulerInitialIndex(state, kind)) }
    var dragging by remember(kind) { mutableStateOf(false) }
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.surfaceContainerLow
    val pillColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .90f)
    val textMeasurer = rememberTextMeasurer()
    // Static tick labels are measured once per (kind, size), never inside Canvas on every frame.
    val staticLabelLayouts: Map<Int, TextLayoutResult> = remember(textMeasurer, kind, u) {
        val style = TextStyle(
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = (11f * u).sp,
        ).tabularNums()
        (0..lastIndex).mapNotNull { i ->
            if (!rulerIsMajor(kind, i)) return@mapNotNull null
            val text = rulerLabel(kind, i)
            if (text.isEmpty()) null else i to textMeasurer.measure(text, style)
        }.toMap()
    }
    val dynamicTextLayouts = remember(textMeasurer, u) { HashMap<String, TextLayoutResult>() }
    val latestState = rememberUpdatedState(state)
    val scope = rememberCoroutineScope()
    var loupeHideJob by remember(kind) { mutableStateOf<Job?>(null) }
    val scheduleLoupeHide: () -> Unit = {
        loupeHideJob?.cancel()
        loupeHideJob = scope.launch {
            delay(1500L)
            if (kind == "focus") {
                activity.loupe("0")
                loupeHideJob = null
            }
        }
    }
    // Switching away from the focus ruler, turning the loupe setting off, or leaving composition
    // must stop the native sampler request immediately, never waiting for the 1.5 s idle hold.
    DisposableEffect(kind, activity, state.loupeEnabled) {
        if (kind == "focus" && !state.loupeEnabled) {
            loupeHideJob?.cancel(); loupeHideJob = null
            activity.loupe("0")
        }
        onDispose {
            if (kind == "focus") {
                loupeHideJob?.cancel(); loupeHideJob = null
                activity.loupe("0")
            }
        }
    }
    val pointerGlow by animateFloatAsState(if (dragging) 1f else 0f, animationSpec = ThymeSlowEffectsSpring, label = "rulerPointerGlow")

    fun applyIndex(idx: Int) {
        val i = idx.coerceIn(0, lastIndex)
        activity.setParam(kind, rulerSetArg(kind, i))
        activity.hapticDial(if (rulerIsMajor(kind, i)) 1 else 0)
    }

    Box(modifier.fillMaxWidth().height((78f * u).dp)) {
        // Full-width, symmetric ruler: centre pointer is exactly at x = 215 * u (screen
        // centre), lining up with the shutter ring and the middle S slot. No left A button;
        // double-tap a parameter slot resets to AUTO instead.
        Canvas(
            Modifier
                .fillMaxWidth()
                .height((78f * u).dp)
                .pointerInput(kind) {
                    val pxPerDesign = size.width / 430f
                    var startPos = 0f
                    var accum = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            startPos = pos
                            accum = 0f
                            dragging = true
                            val st = latestState.value
                            if (kind == "focus" && st.loupeEnabled) {
                                loupeHideJob?.cancel()
                                loupeHideJob = null
                                activity.loupe("1")
                            }
                            val autoNow = when (kind) {
                                "iso" -> !st.isoManual
                                "shutter" -> !st.shutterManual
                                "wb" -> st.wbAuto
                                "focus" -> st.focusAuto
                                else -> false
                            }
                            if (autoNow) applyIndex(lastIdx)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            accum += dragAmount
                            val np = (startPos - accum / (pxPerDesign * step)).coerceIn(0f, lastIndex.toFloat())
                            pos = np
                            val ni = np.roundToInt()
                            if (ni != lastIdx) { lastIdx = ni; applyIndex(ni) }
                        },
                        onDragEnd = {
                            dragging = false
                            pos = pos.roundToInt().toFloat()
                            if (kind == "focus" && latestState.value.loupeEnabled) scheduleLoupeHide()
                        },
                        onDragCancel = {
                            dragging = false
                            pos = pos.roundToInt().toFloat()
                            if (kind == "focus" && latestState.value.loupeEnabled) scheduleLoupeHide()
                        },
                    )
                },
        ) {
            val s = size.width / 430f
            val center = size.width / 2f
            val stepPx = step * s
            val minIndex = maxOf(0, floor(pos - center / stepPx).toInt() - 1)
            val maxIndex = minOf(lastIndex, ceil(pos + center / stepPx).toInt() + 1)
            fun xOf(i: Int): Float = center + (i - pos) * stepPx
            fun xOfFraction(i: Float): Float = center + (i - pos) * stepPx
            val dofMode = kind == "focus"

            // Fine subdivisions sit behind the numbered ticks.
            if (subdiv > 1) {
                for (i in minIndex until maxIndex) {
                    val x0 = xOf(i); val x1 = xOf(i + 1)
                    for (j in 1 until subdiv) {
                        val x = x0 + (x1 - x0) * (j.toFloat() / subdiv)
                        if (x < 2f * s || x > size.width - 2f * s) continue
                        drawLine(
                            onSurface.copy(alpha = if (j * 2 == subdiv) .31f else .19f),
                            Offset(x, 16f * s), Offset(x, 22f * s),
                            strokeWidth = 1f * s, cap = StrokeCap.Round,
                        )
                    }
                }
            }
            // Major and secondary ticks.
            for (i in minIndex..maxIndex) {
                val x = xOf(i)
                if (x < -2f * s || x > size.width + 2f * s) continue
                val major = rulerIsMajor(kind, i)
                drawLine(
                    onSurface.copy(alpha = if (major) .86f else .38f),
                    Offset(x, (if (major) 10f else 15f) * s), Offset(x, (if (major) 34f else 27f) * s),
                    strokeWidth = (if (major) 1.3f else 1f) * s, cap = StrokeCap.Round,
                )
            }
            // Major value labels only; tabular numerals.  Collision guard: walk from the
            // centre outward and require >= 6 design-px between two label boxes (minimum
            // pixel spacing).  This kills the old `1/131/10 ... 1/31/2.50.6s` clump.
            val labelCandidates = ArrayList<Triple<Int, androidx.compose.ui.text.TextLayoutResult, Float>>()
            for (i in minIndex..maxIndex) {
                if (!rulerIsMajor(kind, i)) continue
                val layout = staticLabelLayouts[i] ?: continue
                labelCandidates.add(Triple(i, layout, xOf(i)))
            }
            labelCandidates.sortBy { kotlin.math.abs(it.third - center) }
            val placedLabels = ArrayList<Pair<Float, Float>>()
            for ((i, layout, x) in labelCandidates) {
                val half = layout.size.width / 2f
                if (x - half < -1f * s || x + half > size.width + 1f * s) continue
                val l = x - half; val r = x + half
                if (placedLabels.any { l < it.second + 6f * s && r > it.first - 6f * s }) continue
                placedLabels.add(l to r)
                // Label centre moved 58 -> 62 design-px (+4dp) so the centre pointer never
                // touches numbers such as 100 (pointer itself is also shortened below).
                drawText(layout, color = onSurface.copy(alpha = .86f), topLeft = Offset(l, (if (dofMode) 51f else 62f) * s - layout.size.height / 2f))
            }

            // F-mode DOF band + hyperfocal diamond + estimate line (v0.9.26).
            if (dofMode) {
                val live = state.focusD
                if (state.focusAuto && !(live > 0f)) {
                    val msg = "AUTO · 等待实时对焦距离"
                    val lay = dynamicTextLayouts.getOrPut(msg) { textMeasurer.measure(msg, TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = (10.5f * u).sp)) }
                    drawText(lay, color = onSurface.copy(alpha = .78f), topLeft = Offset(center - lay.size.width / 2f, 67f * s - lay.size.height / 2f))
                } else {
                    val fd = if (state.focusAuto) live else RULER_FOCUS_DIOPTERS[pos.roundToInt().coerceIn(0, lastIndex)]
                    val dof = dofEstimate(fd)
                    val dNear = if (dof.nearM > 0) 1.0 / dof.nearM else 0.0
                    val dFar = if (dof.farM.isFinite()) 1.0 / dof.farM else 0.0
                    val xNear = xOf(focusIndexForDiopter(dNear).roundToInt())
                    val xFar = xOf(focusIndexForDiopter(dFar).roundToInt())
                    val left = maxOf(2f * s, minOf(xNear, xFar)); val right = minOf(size.width - 2f * s, maxOf(xNear, xFar))
                    drawRoundRect(Color(0x3DF5BE00), Offset(left, 32f * s), Size(maxOf(2f * s, right - left), 11f * s), CornerRadius(3f * s))
                    drawLine(Color(0xD6F5BE00), Offset(xNear, 26f * s), Offset(xNear, 45f * s), 1f * s)
                    drawLine(Color(0xD6F5BE00), Offset(xFar, 26f * s), Offset(xFar, 45f * s), 1f * s)
                    val xH = xOfFraction(focusIndexForDiopter(dof.hyperfocalDiopter))
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(xH, 22f * s); lineTo(xH - 4.5f * s, 28f * s); lineTo(xH, 34f * s); lineTo(xH + 4.5f * s, 28f * s); close()
                    }
                    drawPath(p, Color(0xFFF5BE00))
                    val pre = "景深 ${dofDistanceLabel(dof.nearM)} – ${dofDistanceLabel(dof.farM)} · "
                    val post = "超焦距 ${dofDistanceLabel(dof.hyperfocalM)} · 估 CoC0.0083mm"
                    val pillStyle = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = (10.5f * u).sp)
                    val preLay = dynamicTextLayouts.getOrPut("dof:pre:$pre") { textMeasurer.measure(pre, pillStyle) }
                    val postLay = dynamicTextLayouts.getOrPut("dof:post:$post") { textMeasurer.measure(post, pillStyle) }
                    // Inline vector twin of the amber hyperfocal diamond, inside the DOF capsule
                    // directly before "超焦距". It shares the pill's measurement so it can never
                    // cover the tick numerals or the capsule copy.
                    val iconSlot = 11f * s
                    val contentW = preLay.size.width + iconSlot + postLay.size.width
                    val padX = 8f * s; val padY = 2.5f * s
                    val contentH = maxOf(preLay.size.height, postLay.size.height)
                    val pillTop = 66f * s - contentH / 2f - padY
                    val pillLeft = center - contentW / 2f - padX
                    drawRoundRect(pillColor, Offset(pillLeft, pillTop), Size(contentW + 2 * padX, contentH + 2 * padY), CornerRadius(contentH / 2f + padY))
                    drawRoundRect(onSurface.copy(alpha = .18f), Offset(pillLeft, pillTop), Size(contentW + 2 * padX, contentH + 2 * padY), CornerRadius(contentH / 2f + padY), style = Stroke(1f * s))
                    val contentLeft = center - contentW / 2f
                    drawText(preLay, color = onSurface.copy(alpha = .92f), topLeft = Offset(contentLeft, 66f * s - preLay.size.height / 2f))
                    val iconX = contentLeft + preLay.size.width + iconSlot / 2f
                    val iconY = 66f * s
                    val icon = androidx.compose.ui.graphics.Path().apply {
                        moveTo(iconX, iconY - 4.2f * s); lineTo(iconX - 3.3f * s, iconY); lineTo(iconX, iconY + 4.2f * s); lineTo(iconX + 3.3f * s, iconY); close()
                    }
                    drawPath(icon, Color(0xFFF5BE00))
                    drawText(postLay, color = onSurface.copy(alpha = .92f), topLeft = Offset(contentLeft + preLay.size.width + iconSlot, 66f * s - postLay.size.height / 2f))
                }
            }

            // Edge fade masks (mask-image linear-gradient in the reference) so the ruler melts
            // into the controls-area background at both ends.
            val fadeW = 42f * s
            drawRect(Brush.horizontalGradient(listOf(bgColor, bgColor.copy(alpha = 0f)), startX = 0f, endX = fadeW), Offset(0f, 0f), Size(fadeW, size.height))
            drawRect(Brush.horizontalGradient(listOf(bgColor.copy(alpha = 0f), bgColor), startX = size.width - fadeW, endX = size.width), Offset(size.width - fadeW, 0f), Size(fadeW, size.height))

            // Fixed centre pointer: 2px primary bar; bottom ends at 44 design-px, clear of
            // the label band which starts around 53 design-px after the +4dp shift.
            val px = center
            drawLine(primary.copy(alpha = .20f + .30f * pointerGlow), Offset(px, 6f * s), Offset(px, 44f * s), strokeWidth = (6f + 3f * pointerGlow) * s, cap = StrokeCap.Round)
            drawLine(primary, Offset(px, 6f * s), Offset(px, 44f * s), strokeWidth = 2f * s, cap = StrokeCap.Round)
        }
    }
}
