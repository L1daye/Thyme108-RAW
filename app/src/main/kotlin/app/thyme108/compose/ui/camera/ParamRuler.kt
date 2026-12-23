package app.thyme108.compose.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.tabularNums
import kotlin.math.roundToInt

private fun wbText(s: CameraState): String = when { !s.wbAuto -> if (s.wbMode == "manual") "${s.wbTempK}K" else "GREY"; else -> "AUTO" }
private fun fText(s: CameraState): String = if (s.focusAuto) "AUTO" else String.format("%.2fD", s.fDiopter)
private fun sText(s: CameraState): String = if (!s.shutterManual) "AUTO" else formatShutterNs(s.manualShutterNs)
private fun isoText(s: CameraState): String = if (!s.isoManual) "AUTO" else s.manualIso.toString()
private fun evText(s: CameraState): String = if (s.ettrEnabled) String.format("%+.1f", s.ettrAppliedEv) else s.evUnits.toString()

/** Inline Canvas parameter ruler shown below the rack (ISO / S / F in screenshots; WB/EV supported). */
@Composable
fun ParamRuler(state: CameraState, kind: String, activity: ComposeCameraActivity, onClose: () -> Unit) {
    val maxIdx = when (kind) { "iso" -> 31; "shutter" -> 40; "wb" -> 80; "focus" -> 1000; else -> 8 }
    val initial = when (kind) { "iso" -> state.isoIndex; "shutter" -> state.shutterIndex; "wb" -> state.wbIndex; "focus" -> (state.fDiopter / 10f * 1000f).roundToInt().coerceIn(0, 1000); else -> state.evUnits }
    var pos by remember(kind) { mutableFloatStateOf(initial.toFloat().coerceIn(0f, maxIdx.toFloat())) }
    fun emit(i: Int) { when (kind) { "iso" -> activity.setParam("iso", i); "shutter" -> activity.setParam("shutter", i); "wb" -> activity.setParam("wb", i); "focus" -> activity.setParam("focus", (i / 1000f * 10f * 1000f).roundToInt()); else -> activity.setParam("ev", i) } }
    Column(Modifier.fillMaxWidth().height(82.dp).background(Color(0xCC111115), RoundedCornerShape(12.dp)).padding(4.dp)) {
        Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).background(Color.White, CircleShape).clickable { activity.resetParam(kind); onClose() }, contentAlignment = Alignment.Center) { Text("A", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            Text(" $kind  ${if (kind == "iso") isoText(state) else if (kind == "shutter") sText(state) else fText(state)}", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
            if (kind == "focus") Text("  景深 / 超焦距提示：${String.format("%.2f", state.focusD)}D · ${String.format("%.1f", if (state.focusD > 0.01f) 1f / state.focusD else 0f)}m", color = Color.White.copy(alpha = .75f), fontSize = 9.sp)
            Text("  完成", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, modifier = Modifier.clickable { onClose() })
        }
        val primaryColor = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxWidth().weight(1f).pointerInput(kind) {
            detectHorizontalDragGestures { change, drag ->
                change.consume(); pos = (pos + drag / size.width * maxIdx).coerceIn(0f, maxIdx.toFloat()); emit(pos.roundToInt())
                activity.hapticDial(0)
            }
        }) {
            val cy = size.height * .55f
            drawLine(Color.White.copy(alpha=.45f), Offset(0f, cy), Offset(size.width, cy), 1.dp.toPx())
            val count = maxIdx.coerceAtLeast(1)
            for (i in 0..count) {
                val x = size.width * i / count
                val major = i % (if (kind == "iso") 4 else if (kind == "shutter") 4 else if (kind == "focus") 100 else 10) == 0
                drawLine(Color.White.copy(alpha = if (major) .9f else .35f), Offset(x, cy - if (major) 14.dp.toPx() else 7.dp.toPx()), Offset(x, cy), if (major) 1.3.dp.toPx() else .8.dp.toPx())
            }
            val px = size.width * pos / count
            drawLine(primaryColor, Offset(px, 0f), Offset(px, size.height), 2.2.dp.toPx())
            drawCircle(primaryColor, 4.dp.toPx(), Offset(px, cy))
        }
    }
}
