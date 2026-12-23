package app.thyme108.compose.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Electronic level — same-source v0.9.36 math.
 *
 * Gravity world-up expressed in device coords is rotated into screen-facing axes for the current
 * four-way rotation. optical = precision dial (arc/ticks/vertical pitch rail + diamond cursor),
 * minimal = horizon gap. Hysteresis: enters green <=0.5°, leaves >0.8°; one hapticDial(0) per
 * rising edge. Top-down double-cross enters |pitch|>65°, leaves <=60°; flat-good <=0.5°/>0.8°.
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

@Composable
fun LevelOverlay(state: CameraState, onHaptic: () -> Unit, modifier: Modifier = Modifier) {
    if (!state.levelEnabled) return
    val gx = state.levelGx; val gy = state.levelGy; val gz = state.levelGz
    val (roll, pitch) = levelAnglesFromGravity(gx, gy, gz, state.rotation)
    if (!state.levelReady) return

    val absR = abs(roll); val absP = abs(pitch)
    var good by remember { mutableStateOf(false) }
    var tdLatch by remember { mutableStateOf(false) }
    var tdGood by remember { mutableStateOf(false) }
    LaunchedEffect(absR, absP) {
        val newGood = when {
            !good && absR <= LEVEL_GOOD_ENTER && absP <= LEVEL_GOOD_ENTER -> true
            good && (absR > LEVEL_GOOD_EXIT || absP > LEVEL_GOOD_EXIT) -> false
            else -> good
        }
        if (newGood && !good) onHaptic()
        val newTd = when {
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
    val ink = Color(0xFFF5F5F7); val green = Color(0xFF8FE3A7); val accent = if (good) green else ink
    val readout = "R ${signed(roll)}°  ·  P ${signed(pitch)}°"

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width * .5f; val cy = size.height * .50f
            fun stroke(c: Color, w: Float, alpha: Float = 1f) = drawLine(c.copy(alpha = alpha), Offset.Zero, Offset.Zero, w) // placeholder to keep scope
            if (state.levelStyle == "minimal") {
                rotate(uiAngle) {
                    drawLine(accent, Offset(cx - 63f, cy), Offset(cx - 63f, cy), 1.5f)
                    drawLine(accent, Offset(cx - 63f, cy - 3f), Offset(cx - 63f, cy + 3f), 1.3f)
                    drawLine(accent, Offset(cx + 63f, cy - 3f), Offset(cx + 63f, cy + 3f), 1.3f)
                    drawLine(accent, Offset(cx - 56f, cy), Offset(cx - 60f, cy), 1.2f)
                    drawLine(accent, Offset(cx + 56f, cy), Offset(cx + 60f, cy), 1.2f)
                }
                rotate(uiAngle + roll) {
                    drawLine(accent, Offset(cx - 56f, cy), Offset(cx - 18f, cy), 2.0f)
                    drawLine(accent, Offset(cx + 18f, cy), Offset(cx + 56f, cy), 2.0f)
                }
            } else {
                rotate(uiAngle) {
                    val R = 134f
                    for (center in listOf(0f, 180f)) {
                        drawArc(color = accent, startAngle = center - 15f, sweepAngle = 30f, useCenter = false, topLeft = Offset(cx - R, cy - R), size = Size(R * 2, R * 2), style = Stroke(1.4f))
                        for (d in -15..15) {
                            val t = (center + d) * Math.PI.toFloat() / 180f
                            val len = if (abs(d) % 10 == 0) 7.2f else if (abs(d) % 5 == 0) 4.6f else 2.3f
                            drawLine(accent.copy(alpha = if (abs(d) % 5 == 0) .93f else .76f), Offset(cx + cos(t) * (R - len), cy + sin(t) * (R - len)), Offset(cx + cos(t) * R, cy + sin(t) * R), if (abs(d) % 5 == 0) 1.2f else .8f)
                        }
                    }
                    drawLine(accent.copy(alpha = .64f), Offset(cx, cy - 90f), Offset(cx, cy - 22f), .8f)
                    drawLine(accent.copy(alpha = .64f), Offset(cx, cy + 22f), Offset(cx, cy + 90f), .8f)
                    val py = (pitch * -3.4f).coerceIn(-76f, 76f)
                    drawLine(accent, Offset(cx, cy + py), Offset(cx, cy + py), 1.4f)
                    drawLine(accent, Offset(cx - 5f, cy + py), Offset(cx + 5f, cy + py), 1.4f)
                }
                rotate(uiAngle + roll) {
                    val sep = if (good) .2f else 2.6f
                    drawLine(accent, Offset(cx - 124f, cy - sep), Offset(cx - 26f, cy - sep), 1.4f)
                    drawLine(accent, Offset(cx + 26f, cy - sep), Offset(cx + 124f, cy - sep), 1.4f)
                    drawLine(accent, Offset(cx - 124f, cy + sep), Offset(cx - 26f, cy + sep), 1.4f)
                    drawLine(accent, Offset(cx + 26f, cy + sep), Offset(cx + 124f, cy + sep), 1.4f)
                }
            }
            if (tdLatch) {
                val tc = if (tdGood) green else Color.White
                rotate(uiAngle) {
                    for (r in listOf(14f, 10f)) {
                        drawLine(tc, Offset(cx - r, cy), Offset(cx - 2f, cy), 1.1f); drawLine(tc, Offset(cx + 2f, cy), Offset(cx + r, cy), 1.1f)
                        drawLine(tc, Offset(cx, cy - r), Offset(cx, cy - 2f), 1.1f); drawLine(tc, Offset(cx, cy + 2f), Offset(cx, cy + r), 1.1f)
                    }
                }
            }
        }
        Text(readout, color = accent, fontSize = 12.sp, modifier = Modifier.align(Alignment.Center).offset(y = 150.dp).background(Color(0xAA0A0A0E), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
        if (tdLatch) Text("P ${signed(pitch)}°", color = accent, fontSize = 11.sp, modifier = Modifier.align(Alignment.Center).offset(y = 40.dp).background(Color(0xAA0A0A0E), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
    }
}

private fun signed(v: Float): String = (if (v < 0) "−" else "+") + String.format("%.1f", abs(v))
