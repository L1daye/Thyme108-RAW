package app.thyme108.compose.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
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

@Composable
fun LevelOverlay(state: CameraState, unit: Dp, onHaptic: () -> Unit, modifier: Modifier = Modifier) {
    if (!state.levelEnabled || !state.levelReady) return
    val gx = state.levelGx; val gy = state.levelGy; val gz = state.levelGz
    val (roll, pitch) = levelAnglesFromGravity(gx, gy, gz, state.rotation)
    val absR = abs(roll); val absP = abs(pitch)

    var good by remember { mutableStateOf(false) }
    var tdLatch by remember { mutableStateOf(false) }
    var tdGood by remember { mutableStateOf(false) }
    LaunchedEffect(absR, absP, state.levelTopdownEnabled) {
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
        good = newGood; tdLatch = newTd; tdGood = newTdGood
    }

    val uiAngle = when (((state.rotation % 360) + 360) % 360) { 90 -> -90f; 180 -> 180f; 270 -> 90f; else -> 0f }
    val drawAngle = uiAngle + roll
    val ink = Color(0xFFF5F5F7)
    val green = Color(0xFF8FE3A7)
    val n = if (good) 1f else 0f
    val td = tdLatch
    val tg = if (tdGood) 1f else 0f
    val readout = "R ${levelSigned(roll)}°  ·  P ${levelSigned(pitch)}°"
    val textMeasurer = rememberTextMeasurer()
    val u = unit.value

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val s = size.width / 430f
            val cx = 215f * s
            val cy = 286.67f * s
            val normal = if (td) 0f else 1f

            fun DrawScope.coreBlend(path: Path, width: Float, alpha: Float) {
                drawPath(path, Color.Black.copy(alpha = .68f), style = Stroke((width + 1.8f) * s, cap = StrokeCap.Round))
                drawPath(path, ink.copy(alpha = alpha * (1f - n)), style = Stroke(width * s, cap = StrokeCap.Round))
                if (n > .002f) drawPath(path, green.copy(alpha = alpha * n), style = Stroke(width * s, cap = StrokeCap.Round))
            }

            fun linePath(x1: Float, y1: Float, x2: Float, y2: Float): Path =
                Path().apply { moveTo(x1, y1); lineTo(x2, y2) }

            fun DrawScope.textAt(text: String, dx: Float, dy: Float, sizePx: Float, color: Color, alpha: Float = 1f) {
                val layout = textMeasurer.measure(text, TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (sizePx * u).sp))
                drawText(layout, color = color.copy(alpha = alpha), topLeft = Offset(dx - layout.size.width / 2f, dy - layout.size.height / 2f))
            }

            if (normal > .001f) {
                if (state.levelStyle == "minimal") {
                    // Layer order is the fix for the white line through the readout plate:
                    // 1) zero-gap notch ticks (below), 2) tilt-following horizon wings,
                    // 3) smoked readout plate LAST (topmost, near-opaque) so no core line
                    //    can ever be painted through "R +89.6° · P +0.7°".
                    withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                        for (sg in listOf(-1f, 1f)) {
                            coreBlend(linePath(sg * 63f * s, -3.2f * s, sg * 63f * s, 3.2f * s), 1.05f, .94f)
                            coreBlend(linePath(sg * 56f * s, 0f, sg * 60f * s, 0f), .95f, .88f)
                        }
                    }
                    withTransform({ translate(cx, cy); rotate(drawAngle, Offset.Zero) }) {
                        val p = Path().apply { moveTo(-56f * s, 0f); lineTo(-18f * s, 0f); moveTo(18f * s, 0f); lineTo(56f * s, 0f) }
                        coreBlend(p, 1.25f, .99f)
                    }
                    withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                        val mfont = 12.5f
                        val w = textMeasurer.measure(readout, TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (mfont * u).sp)).size.width
                        // Phase 4.5: fully opaque readout plate (0xFF0A0A0E) so the wing core
                        // can never show through the centre dot "·" even at subpixel AA.
                        drawRoundRect(Color(0xFF0A0A0E), Offset(-w / 2f - 8f * s, 46f * s - (2 * 3.2f + 15.2f) * s / 2f), Size(w + 16f * s, (6.4f + 15.2f) * s), CornerRadius(10.2f * s))
                        drawRoundRect(Color.White.copy(alpha = .26f), Offset(-w / 2f - 8f * s, 46f * s - (2 * 3.2f + 15.2f) * s / 2f), Size(w + 16f * s, (6.4f + 15.2f) * s), CornerRadius(10.2f * s), style = Stroke(.8f * s))
                        textAt(readout, 0f, 46f * s, mfont, if (good) green else ink, .98f)
                    }
                } else {
                    withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                        val R = 134f * s
                        val rad = Math.PI.toFloat() / 180f
                        for (center in listOf(0f, 180f)) {
                            val arcPath = Path().apply { addArc(androidx.compose.ui.geometry.Rect(-R, -R, R, R), center - 15f, 30f) }
                            coreBlend(arcPath, 1.15f, .82f)
                            for (d in -15..15) {
                                val t = (center + d) * rad
                                val ad = abs(d)
                                val len = if (ad % 10 == 0) 7.2f else if (ad % 5 == 0) 4.6f else 2.3f
                                val p = linePath(cos(t) * (R - len * s), sin(t) * (R - len * s), cos(t) * R, sin(t) * R)
                                coreBlend(p, if (ad % 5 == 0) 1.12f else .72f, if (ad % 5 == 0) .93f else .76f)
                                if (d == 0 || ad == 10) {
                                    textAt(if (d == 0) "0°" else "10°", cos(t) * (R + 12f * s), sin(t) * (R + 12f * s), 8.8f, ink, .92f)
                                }
                            }
                            val tp = Path().apply {
                                val a = center * rad
                                val cs = cos(a); val sn = sin(a)
                                fun rx(x: Float, y: Float) = x * cs - y * sn
                                fun ry(x: Float, y: Float) = x * sn + y * cs
                                moveTo(rx(R - 2f * s, 0f), ry(R - 2f * s, 0f))
                                lineTo(rx(R - 9f * s, -3.1f * s), ry(R - 9f * s, -3.1f * s))
                                lineTo(rx(R - 9f * s, 3.1f * s), ry(R - 9f * s, 3.1f * s)); close()
                            }
                            coreBlend(tp, .9f, .95f)
                        }
                        // thin needle + hollow diamond pitch cursor (vertical rail, centre gap)
                        coreBlend(Path().apply { moveTo(0f, -90f * s); lineTo(0f, -22f * s); moveTo(0f, 22f * s); lineTo(0f, 90f * s) }, .8f, .64f)
                        for (d in -15..15 step 5) {
                            if (d == 0) continue
                            val y = -d * 3.4f * s
                            coreBlend(linePath(-3f * s, y, 3f * s, y), .75f, .78f)
                        }
                        val py = (pitch * 3.4f).coerceIn(-76f, 76f) * s
                        coreBlend(linePath(0f, if (py < 0) 16f * s else -16f * s, 0f, py), 1.05f, .99f)
                        withTransform({ translate(0f, py); rotate(45f, Offset.Zero) }) {
                            val r = 4.3f * s
                            coreBlend(Path().apply { addRect(androidx.compose.ui.geometry.Rect(-r, -r, r, r)) }, 1.15f, .99f)
                        }
                        // Four restrained rounded L corner brackets around the centre diamond.
                        // They live in the same uiAngle transform as the optical dial and reuse
                        // coreBlend's dark under-stroke so they stay legible on bright scenes;
                        // the normal good-lock n blend turns their cores green with the dial.
                        val bracketHalf = 34f * s
                        val bracketArm = 9f * s
                        val bracketRadius = 2.5f * s
                        for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                            val bx = sx * bracketHalf
                            val by = sy * bracketHalf
                            val bp = Path().apply {
                                moveTo(bx - sx * bracketArm, by)
                                lineTo(bx - sx * bracketRadius, by)
                                quadraticBezierTo(bx, by, bx, by - sy * bracketRadius)
                                lineTo(bx, by - sy * bracketArm)
                            }
                            coreBlend(bp, 1.25f, .95f)
                        }
                        val ofont = 12f
                        val w = textMeasurer.measure(readout, TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (ofont * u).sp)).size.width
                        val plateH = (2 * 3.4f + 15.2f) * s
                        drawRoundRect(Color(0xAD0A0A0E), Offset(-w / 2f - 10f * s, 175.5f * s - plateH / 2f), Size(w + 20f * s, plateH), CornerRadius(11.5f * s))
                        drawRoundRect(Color.White.copy(alpha = .22f), Offset(-w / 2f - 10f * s, 175.5f * s - plateH / 2f), Size(w + 20f * s, plateH), CornerRadius(11.5f * s), style = Stroke(.8f * s))
                        textAt(readout, 0f, 175.5f * s, ofont, if (good) green else ink, .98f)
                    }
                    // First thin horizon wing follows the real horizon (uiAngle + roll).
                    withTransform({ translate(cx, cy); rotate(drawAngle, Offset.Zero) }) {
                        val half = 124f * s; val inner = 26f * s
                        val sep = (2.6f * (1f - n) + .2f) * s
                        for (sy in listOf(-1f, 1f)) {
                            val p = Path().apply {
                                moveTo(-half, sy * sep); lineTo(-inner, sy * sep)
                                moveTo(inner, sy * sep); lineTo(half, sy * sep)
                            }
                            coreBlend(p, if (sy < 0) 1.25f else 1.0f, if (sy < 0) .99f else .94f)
                        }
                    }
                }
            }

            if (td) {
                // v0.9.30 top-down minimal double cross: no rings, no tick bars, no centre text.
                val tdColor = lerp(Color.White, green, tg)
                fun DrawScope.tdStroke(path: Path, width: Float, alpha: Float) {
                    drawPath(path, Color.Black.copy(alpha = .68f), style = Stroke((width + 1.8f) * s, cap = StrokeCap.Round))
                    drawPath(path, tdColor.copy(alpha = alpha), style = Stroke(width * s, cap = StrokeCap.Round))
                }
                withTransform({ translate(cx, cy); rotate(uiAngle, Offset.Zero) }) {
                    val base = Path().apply {
                        moveTo(-14f * s, 0f); lineTo(-2f * s, 0f); moveTo(2f * s, 0f); lineTo(14f * s, 0f)
                        moveTo(0f, -14f * s); lineTo(0f, -2f * s); moveTo(0f, 2f * s); lineTo(0f, 14f * s)
                    }
                    tdStroke(base, 1.05f, .96f)
                    val tiltNorm = ((90f - abs(pitch)) / (90f - LEVEL_TOPDOWN_ENTER)).coerceIn(0f, 1f)
                    val conv = 1f - tg
                    val mx = sin(roll * Math.PI.toFloat() / 180f) * 10f * tiltNorm * conv * s
                    val my = -cos(roll * Math.PI.toFloat() / 180f) * 10f * tiltNorm * conv * s
                    withTransform({ translate(mx, my) }) {
                        val cross = Path().apply { moveTo(-10f * s, 0f); lineTo(10f * s, 0f); moveTo(0f, -10f * s); lineTo(0f, 10f * s) }
                        tdStroke(cross, 1.05f, .96f)
                    }
                    tdStroke(Path().apply { addOval(androidx.compose.ui.geometry.Rect(-1.1f * s, -1.1f * s, 1.1f * s, 1.1f * s)) }, .8f, .80f)
                    val tdText = "P ${levelSigned(pitch)}°"
                    val tfont = 11.5f
                    val w = textMeasurer.measure(tdText, TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = (tfont * u).sp)).size.width
                    val ph = (2 * 3.2f + 15.2f) * s
                    drawRoundRect(Color(0xAD0A0A0E), Offset(-w / 2f - 8f * s, 46f * s - ph / 2f), Size(w + 16f * s, ph), CornerRadius(10.2f * s))
                    drawRoundRect(Color.White.copy(alpha = .22f), Offset(-w / 2f - 8f * s, 46f * s - ph / 2f), Size(w + 16f * s, ph), CornerRadius(10.2f * s), style = Stroke(.8f * s))
                    textAt(tdText, 0f, 46f * s, tfont, lerp(ink, green, tg), .98f)
                }
            }
        }
    }
}
