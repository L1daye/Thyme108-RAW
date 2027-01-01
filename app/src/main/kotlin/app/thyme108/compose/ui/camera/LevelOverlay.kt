package app.thyme108.compose.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * v0.9.36 electronic-level overlay — 1:1 port of app.js drawLevelAssist() (lines 971-1294).
 *
 * Coordinates are design pixels inside the 430 x 573.333 viewfinder (centre 215 / 286.67).
 * Every hairline is drawn as a two-pass "sharp dark under-stroke (core + 1.8px) then core
 * colour" pair for bright-field contrast (v0.9.29 pair).  The optical dial also carries
 * four rounded square corner brackets around the centre diamond (half 34u, arm 9u).
 */
private const val LEVEL_GOOD_ENTER = .5f
private const val LEVEL_GOOD_EXIT = .8f
private const val LEVEL_TOPDOWN_ENTER = 65f
private const val LEVEL_TOPDOWN_EXIT = 60f
/** v0.5.3: static dead zone on the filtered gravity vector (L1). Below this the level draws nothing new. */
private const val LEVEL_STATIC_DEAD_ZONE = 0.0008f
/** v1.4.0 Batch 2: clear the lower optical arc/labels above the expanded filter-strip category row in landscape. */
private const val LEVEL_LANDSCAPE_STRIP_LIFT_U = 28f

fun levelAnglesFromGravity(gx: Float, gy: Float, gz: Float, rotation: Int): Pair<Float, Float> {
    val deg = ((rotation % 360) + 360) % 360
    val (h, v) = when (deg) {
        90 -> gy to -gx
        180 -> -gx to -gy
        270 -> -gy to gx
        else -> gx to gy
    }
    val hyp = hypot(h, v)
    return Pair(atan2(h, v) * 180f / Math.PI.toFloat(), atan2(gz, hyp) * 180f / Math.PI.toFloat())
}

private fun levelSigned(v: Float): String {
    val x = if (abs(v) < .05f) 0f else v
    return (if (x < 0) "−" else "+") + String.format("%.1f", abs(x))
}

private data class LiveLevel(val gx: Float, val gy: Float, val gz: Float, val ready: Boolean)

/** Reusable, scale-bound Path set for the level artwork. Built once per size, zero Path alloc per frame. */
private class LevelPathCache(val s: Float) {
    private fun line(x1: Float, y1: Float, x2: Float, y2: Float): Path =
        Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
    val minNotches: List<Path> = buildList {
        for (sg in listOf(-1f, 1f)) {
            add(line(sg * 63f * s, -3.2f * s, sg * 63f * s, 3.2f * s))
            add(line(sg * 56f * s, 0f, sg * 60f * s, 0f))
        }
    }
    val minHorizon: Path = Path().apply { moveTo(-56f * s, 0f); lineTo(-18f * s, 0f); moveTo(18f * s, 0f); lineTo(56f * s, 0f) }
    val arcsAll: Path = Path().apply {
        for (c in listOf(0f, 180f)) addArc(androidx.compose.ui.geometry.Rect(-134f * s, -134f * s, 134f * s, 134f * s), c - 15f, 30f)
    }
    val tickMajor: Path = Path()
    val tickMinor: Path = Path()
    init {
        val rad = Math.PI.toFloat() / 180f; val R = 134f * s
        for (center in listOf(0f, 180f)) for (d in -15..15) {
            val t = (center + d) * rad; val ad = abs(d)
            val len = if (ad % 10 == 0) 7.2f else if (ad % 5 == 0) 4.6f else 2.3f
            val p = if (ad % 5 == 0) tickMajor else tickMinor
            p.moveTo(cos(t) * (R - len * s), sin(t) * (R - len * s)); p.lineTo(cos(t) * R, sin(t) * R)
        }
    }
    /**
     * v0.5.4 dynamic roll pointers.  The two small triangles are no longer welded to 0/180:
     * every frame the cached Path is rewound and rebuilt at (0 + roll, 180 + roll), clamped
     * to the ±15° arc.  roll=0 therefore points exactly at the 0° tick, and the coreBlend
     * colour state turns both pointers green together with the horizon on lock.
     */
    val tipsDynamic: Path = Path()
    fun updateTips(rollDeg: Float) {
        val r = rollDeg.coerceIn(-15f, 15f)
        tipsDynamic.rewind()
        for (center in listOf(0f, 180f)) {
            val a = (center + r) * Math.PI.toFloat() / 180f
            val cs = cos(a)
            val sn = sin(a)
            fun rx(x: Float, y: Float) = x * cs - y * sn
            fun ry(x: Float, y: Float) = x * sn + y * cs
            val R = 134f * s
            tipsDynamic.moveTo(rx(R - 2f * s, 0f), ry(R - 2f * s, 0f))
            tipsDynamic.lineTo(rx(R - 9f * s, -3.1f * s), ry(R - 9f * s, -3.1f * s))
            tipsDynamic.lineTo(rx(R - 9f * s, 3.1f * s), ry(R - 9f * s, 3.1f * s))
            tipsDynamic.close()
        }
    }
    val needle: Path = Path().apply { moveTo(0f, -90f * s); lineTo(0f, -22f * s); moveTo(0f, 22f * s); lineTo(0f, 90f * s) }
    val pitchTicksAll: Path = Path().apply { for (d in -15..15 step 5) if (d != 0) { moveTo(-3f * s, -d * 3.4f * s); lineTo(3f * s, -d * 3.4f * s) } }
    val diamond: Path = Path().apply { val r = 4.3f * s; addRect(androidx.compose.ui.geometry.Rect(-r, -r, r, r)) }
    val bracketsAll: Path = Path().apply {
        val h = 34f * s; val arm = 9f * s; val rad = 2.5f * s
        for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
            val bx = sx * h; val by = sy * h
            moveTo(bx - sx * arm, by); lineTo(bx - sx * rad, by)
            quadraticBezierTo(bx, by, bx, by - sy * rad); lineTo(bx, by - sy * arm)
        }
    }
    val wingNormal: List<Path> = wings(2.8f * s)
    val wingGood: List<Path> = wings(0.2f * s)
    private fun wings(sep: Float): List<Path> = listOf(-1f, 1f).map { sy ->
        Path().apply { moveTo(-124f * s, sy * sep); lineTo(-26f * s, sy * sep); moveTo(26f * s, sy * sep); lineTo(124f * s, sy * sep) }
    }
    val tdBase: Path = Path().apply {
        moveTo(-14f * s, 0f); lineTo(-2f * s, 0f); moveTo(2f * s, 0f); lineTo(14f * s, 0f)
        moveTo(0f, -14f * s); lineTo(0f, -2f * s); moveTo(0f, 2f * s); lineTo(0f, 14f * s)
    }
    val tdCross: Path = Path().apply { moveTo(-10f * s, 0f); lineTo(10f * s, 0f); moveTo(0f, -10f * s); lineTo(0f, 10f * s) }
    val tdOval: Path = Path().apply { addOval(androidx.compose.ui.geometry.Rect(-1.1f * s, -1.1f * s, 1.1f * s, 1.1f * s)) }
}

@Composable
fun LevelOverlay(state: CameraState, unit: Dp, onHaptic: () -> Unit, modifier: Modifier = Modifier, activity: ComposeCameraActivity? = null, suppressOpticalReadout: Boolean = false, liftForExpandedStrip: Boolean = false) {
    if (!state.levelEnabled || !state.levelReady) return
    // Sensor samples stay in local state read inside the Canvas draw lambda only. The activity
    // publishes gravity floats; reading them here never recomposes CameraMainScreen or this
    // composable's body — only the draw scope invalidates.
    val liveLevel = remember { mutableStateOf(LiveLevel(state.levelGx, state.levelGy, state.levelGz, state.levelReady)) }
    if (activity != null) {
        // v0.5.3: 60 Hz VSync-synchronised local sensor loop. withFrameNanos wakes on every
        // display frame; the sensor already runs at 60 Hz, so each frame reads the latest
        // filtered gravity. Nothing is written unless the sample moved beyond the static
        // dead zone: |dgx| + |dgy| + |dgz| >= 0.0008, so a still phone costs 0 state writes,
        // 0 Canvas invalidations and 0 redraws. The value is read only inside Canvas.
        LaunchedEffect(activity) {
            var lastGx = liveLevel.value.gx
            var lastGy = liveLevel.value.gy
            var lastGz = liveLevel.value.gz
            var lastReady = liveLevel.value.ready
            while (isActive) {
                withFrameNanos { }
                val gx = activity.levelGxLive()
                val gy = activity.levelGyLive()
                val gz = activity.levelGzLive()
                val ready = activity.levelReadyLive()
                val delta = abs(gx - lastGx) + abs(gy - lastGy) + abs(gz - lastGz)
                if (delta >= LEVEL_STATIC_DEAD_ZONE || ready != lastReady) {
                    lastGx = gx; lastGy = gy; lastGz = gz; lastReady = ready
                    liveLevel.value = LiveLevel(gx, gy, gz, ready)
                }
            }
        }
    }
    // v0.5.3: lock latches and the dynamic text cache live in draw-only state. Reading them
    // inside Canvas invalidates the draw scope, never this composable's body or the tree.
    val goodState = remember { mutableStateOf(false) }
    val tdLatchState = remember { mutableStateOf(false) }
    val tdGoodState = remember { mutableStateOf(false) }
    LaunchedEffect(state.levelTopdownEnabled, state.rotation) {
        snapshotFlow { liveLevel.value }.collect { lv ->
            val good = goodState.value
            val tdLatch = tdLatchState.value
            val tdGood = tdGoodState.value
            val (roll, pitch) = levelAnglesFromGravity(lv.gx, lv.gy, lv.gz, state.rotation)
            val absR = abs(roll); val absP = abs(pitch)
            val newGood = when {
                !good && absR <= LEVEL_GOOD_ENTER && absP <= LEVEL_GOOD_ENTER -> true
                good && (absR > LEVEL_GOOD_EXIT || absP > LEVEL_GOOD_EXIT) -> false
                else -> good
            }
            if (newGood && !good) onHaptic()
            val newTd = when {
                !state.levelTopdownEnabled -> false
                !tdLatch && absP > LEVEL_TOPDOWN_ENTER -> true
                tdLatch && absP <= LEVEL_TOPDOWN_EXIT -> false
                else -> tdLatch
            }
            val planeOff = abs(90f - absP)
            val newTdGood = when {
                newTd && !tdGood && planeOff <= LEVEL_GOOD_ENTER -> true
                tdGood && (!newTd || planeOff > LEVEL_GOOD_EXIT) -> false
                else -> tdGood
            }
            if (newTdGood && !tdGood) onHaptic()
            if (newGood != good) goodState.value = newGood
            if (newTd != tdLatch) tdLatchState.value = newTd
            if (newTdGood != tdGood) tdGoodState.value = newTdGood
        }
    }

    val uiAngle = rememberShortestRotation(state.rotation)
    // Optical readout plate: portrait/inverted keep the original local +175.5u seat. In the
    // two landscape poses local +Y maps onto the narrow radial corridor toward RawStackMarker
    // and HandshakeWarning. Device pixel measurement showed the actual green RawStackMarker
    // pill starts at radial 125u (not 130u), so the provisional +114u seat touched it.
    // Final seat is +111u: 22u plate => 100..122u (+0.4u centred stroke => 99.6..122.4u),
    // clearing the 90u needle tip, MF loupe at <=79.63u, marker from ~125u and warning at 167u+.
    val landscapeReadout = normalizedRotation(state.rotation).let { it == 90 || it == 270 }
    // The expanded filter strip owns y450..562u in every pose. In landscape one optical arc maps
    // to the lower half of the dial and crowds the category capsules. Lift the whole dial artwork
    // (arcs, ticks, labels, needle, brackets, horizon wings) by 28u only for that combination;
    // portrait/inverted keep their original measured centre and clean Batch 1 layout.
    val landscapeStripLift by animateFloatAsState(
        targetValue = if (liftForExpandedStrip && landscapeReadout) LEVEL_LANDSCAPE_STRIP_LIFT_U else 0f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "landscapeStripLift",
    )
    val opticalReadoutLocalY by animateFloatAsState(
        targetValue = if (landscapeReadout) 111f else 175.5f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "opticalReadoutLocalY",
    )
    val ink = Color(0xFFF5F5F7)
    val green = Color(0xFF8FE3A7)
    // v0.5.3: lock latches are read in the Canvas draw lambda only (goodState / tdLatchState /
    // tdGoodState), so a lock toggle repaints the overlay without recomposing it.
    val u = unit.value
    // v0.5.3: static label measurements live in draw-only state, so the very first Canvas
    // pass populates them once without scheduling a recomposition of this composable.
    val textMeasurer = rememberTextMeasurer()
    val angleStyle = remember(u) { TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (8.8f * u).sp) }
    val readoutMinStyle = remember(u) { TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (12.5f * u).sp) }
    val readoutOpticalStyle = remember(u) { TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (12f * u).sp) }
    val tdStyle = remember(u) { TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (11.5f * u).sp) }
    val staticTextState = remember(textMeasurer, u) {
        val holder = arrayOfNulls<TextLayoutResult>(2)
        mutableStateOf(holder)
    }
    val dynamicTextLayouts = remember(textMeasurer, u) { HashMap<String, TextLayoutResult>() }
    val sPx = with(LocalDensity.current) { unit.toPx() }
    val levelArt = remember(sPx) { LevelPathCache(sPx) }

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val n = if (goodState.value) 1f else 0f
            val td = tdLatchState.value
            val tg = if (tdGoodState.value) 1f else 0f
            val lv = liveLevel.value
            // Static labels: measured once per size, cached in a draw-only holder.
            var staticTexts = staticTextState.value
            if (staticTexts[0] == null) {
                staticTexts = arrayOfNulls<TextLayoutResult>(2)
                staticTexts[0] = textMeasurer.measure("0°", angleStyle)
                staticTexts[1] = textMeasurer.measure("10°", angleStyle)
                staticTextState.value = staticTexts
            }
            val label0 = staticTexts[0]!!
            val label10 = staticTexts[1]!!
            val (roll, pitch) = levelAnglesFromGravity(lv.gx, lv.gy, lv.gz, state.rotation)
            val drawAngle = uiAngle + roll
            val readout = "R ${levelSigned(roll)}°  ·  P ${levelSigned(pitch)}°"
            val readoutMin: TextLayoutResult = dynamicTextLayouts.getOrPut("m|$readout") { textMeasurer.measure(readout, readoutMinStyle) }
            val readoutOptical: TextLayoutResult = dynamicTextLayouts.getOrPut("o|$readout") { textMeasurer.measure(readout, readoutOpticalStyle) }
            val tdText = "P ${levelSigned(pitch)}°"
            val tdLayout: TextLayoutResult = dynamicTextLayouts.getOrPut("t|$tdText") { textMeasurer.measure(tdText, tdStyle) }
            val s = size.width / 430f
            val cx = 215f * s
            val cy = (286.67f - landscapeStripLift) * s
            val normal = if (td) 0f else 1f
            val pitchPtr = Path()

            fun DrawScope.coreBlend(path: Path, width: Float, alpha: Float) {
                // v0.5.4: lighter, thinner dark under-stroke keeps bright-scene legibility while
                // letting the bright-field readout feel airy in optical, minimal and topdown.
                drawPath(path, Color.Black.copy(alpha = .34f), style = Stroke((width + 1.2f) * s, cap = StrokeCap.Round))
                drawPath(path, ink.copy(alpha = alpha * (1f - n)), style = Stroke(width * s, cap = StrokeCap.Round))
                if (n > .002f) drawPath(path, green.copy(alpha = alpha * n), style = Stroke(width * s, cap = StrokeCap.Round))
            }

            fun linePath(x1: Float, y1: Float, x2: Float, y2: Float): Path =
                Path().apply { moveTo(x1, y1); lineTo(x2, y2) }

            if (normal > .001f) {
                if (state.levelStyle == "minimal") {
                    // Layer order is the fix for the white line through the readout plate:
                    // 1) zero-gap notch ticks (below), 2) tilt-following horizon wings,
                    // 3) smoked readout plate LAST (topmost, near-opaque) so no core line
                    //    can ever be painted through "R +89.6° · P +0.7°".
                    withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                        coreBlend(levelArt.minNotches[0], 1.05f, .94f)
                        coreBlend(levelArt.minNotches[1], .95f, .88f)
                        coreBlend(levelArt.minNotches[2], 1.05f, .94f)
                        coreBlend(levelArt.minNotches[3], .95f, .88f)
                    }
                    withTransform({ translate(cx, cy); rotate(drawAngle, Offset.Zero) }) {
                        coreBlend(levelArt.minHorizon, 1.25f, .99f)
                    }
                    withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                        val w = readoutMin.size.width
                        // Phase 4.5: fully opaque readout plate (0xFF0A0A0E) so the wing core
                        // can never show through the centre dot "·" even at subpixel AA.
                        drawRoundRect(Color(0xFF0A0A0E), Offset(-w / 2f - 8f * s, 46f * s - (2 * 3.2f + 15.2f) * s / 2f), Size(w + 16f * s, (6.4f + 15.2f) * s), CornerRadius(10.2f * s))
                        drawRoundRect(Color.White.copy(alpha = .26f), Offset(-w / 2f - 8f * s, 46f * s - (2 * 3.2f + 15.2f) * s / 2f), Size(w + 16f * s, (6.4f + 15.2f) * s), CornerRadius(10.2f * s), style = Stroke(.8f * s))
                        drawText(readoutMin, color = (if (n > .5f) green else ink).copy(alpha = .98f), topLeft = Offset(-w / 2f, 46f * s - readoutMin.size.height / 2f))
                    }
                } else {
                    withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                        val R = 134f * s
                        val rad = Math.PI.toFloat() / 180f
                        coreBlend(levelArt.arcsAll, 1.15f, .82f)
                        for (center in listOf(0f, 180f)) {
                            for (d in -15..15) {
                                val t = (center + d) * rad
                                val ad = abs(d)
                                if (d == 0 || ad == 10) {
                                    val layout = if (d == 0) label0 else label10
                                    val tx = cos(t) * (R + 12f * s); val ty = sin(t) * (R + 12f * s)
                                    drawText(layout, color = ink.copy(alpha = .92f), topLeft = Offset(tx - layout.size.width / 2f, ty - layout.size.height / 2f))
                                }
                            }
                        }
                        coreBlend(levelArt.tickMajor, 1.12f, .93f)
                        coreBlend(levelArt.tickMinor, .72f, .76f)
                        levelArt.updateTips(roll)
                        coreBlend(levelArt.tipsDynamic, .9f, .95f)
                        // thin needle + hollow diamond pitch cursor (vertical rail, centre gap)
                        coreBlend(levelArt.needle, .8f, .64f)
                        coreBlend(levelArt.pitchTicksAll, .75f, .78f)
                        val py = (pitch * 3.4f).coerceIn(-76f, 76f) * s
                        pitchPtr.reset(); pitchPtr.moveTo(0f, if (py < 0) 16f * s else -16f * s); pitchPtr.lineTo(0f, py)
                        coreBlend(pitchPtr, 1.05f, .99f)
                        withTransform({ translate(0f, py); rotate(45f, Offset.Zero) }) {
                            coreBlend(levelArt.diamond, 1.15f, .99f)
                        }
                        // Four restrained rounded L corner brackets around the centre diamond.
                        // They live in the same uiAngle transform as the optical dial and reuse
                        // coreBlend's dark under-stroke so they stay legible on bright scenes;
                        // the normal good-lock n blend turns their cores green with the dial.
                        coreBlend(levelArt.bracketsAll, 1.25f, .95f)
                        // v1.4 expanded filter strip owns the lower-right pocket. In portrait its
                        // category row starts at y450u; the dial itself clears it (bottom <434u),
                        // while this 22u optical plate would intersect at y453..470u. Yield only
                        // that plate while expanded; the horizon/dial remains live and other
                        // rotations keep their measured corridor seat.
                        if (!suppressOpticalReadout) {
                            val w = readoutOptical.size.width
                            val plateH = (2 * 3.4f + 15.2f) * s
                            val plateY = opticalReadoutLocalY * s
                            drawRoundRect(Color(0xAD0A0A0E), Offset(-w / 2f - 10f * s, plateY - plateH / 2f), Size(w + 20f * s, plateH), CornerRadius(11.5f * s))
                            drawRoundRect(Color.White.copy(alpha = .22f), Offset(-w / 2f - 10f * s, plateY - plateH / 2f), Size(w + 20f * s, plateH), CornerRadius(11.5f * s), style = Stroke(.8f * s))
                            drawText(readoutOptical, color = (if (n > .5f) green else ink).copy(alpha = .98f), topLeft = Offset(-w / 2f, plateY - readoutOptical.size.height / 2f))
                        }
                    }
                    // First thin horizon wing follows the real horizon (uiAngle + roll).
                    withTransform({ translate(cx, cy); rotate(drawAngle, Offset.Zero) }) {
                        val wings = if (n > .5f) levelArt.wingGood else levelArt.wingNormal
                        coreBlend(wings[0], 1.25f, .99f)
                        coreBlend(wings[1], 1.0f, .94f)
                    }
                }
            }

            if (td) {
                // v0.9.30 top-down minimal double cross: no rings, no tick bars, no centre text.
                val tdColor = lerp(Color.White, green, tg)
                fun DrawScope.tdStroke(path: Path, width: Float, alpha: Float) {
                    drawPath(path, Color.Black.copy(alpha = .34f), style = Stroke((width + 1.2f) * s, cap = StrokeCap.Round))
                    drawPath(path, tdColor.copy(alpha = alpha), style = Stroke(width * s, cap = StrokeCap.Round))
                }
                withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                    tdStroke(levelArt.tdBase, 1.05f, .96f)
                    val tiltNorm = ((90f - abs(pitch)) / (90f - LEVEL_TOPDOWN_ENTER)).coerceIn(0f, 1f)
                    val conv = 1f - tg
                    val mx = sin(roll * Math.PI.toFloat() / 180f) * 10f * tiltNorm * conv * s
                    val my = -cos(roll * Math.PI.toFloat() / 180f) * 10f * tiltNorm * conv * s
                    withTransform({ translate(mx, my) }) {
                        tdStroke(levelArt.tdCross, 1.05f, .96f)
                    }
                    tdStroke(levelArt.tdOval, .8f, .80f)
                    val w = tdLayout.size.width
                    val ph = (2 * 3.2f + 15.2f) * s
                    drawRoundRect(Color(0xAD0A0A0E), Offset(-w / 2f - 8f * s, 46f * s - ph / 2f), Size(w + 16f * s, ph), CornerRadius(10.2f * s))
                    drawRoundRect(Color.White.copy(alpha = .22f), Offset(-w / 2f - 8f * s, 46f * s - ph / 2f), Size(w + 16f * s, ph), CornerRadius(10.2f * s), style = Stroke(.8f * s))
                    drawText(tdLayout, color = lerp(ink, green, tg).copy(alpha = .98f), topLeft = Offset(-w / 2f, 46f * s - tdLayout.size.height / 2f))
                }
            }
        }
    }
}
