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

/** 5-slot parameter rack + action row; all children rotate with the preview (shortest-path spring). */
@Composable
fun BottomControls(state: CameraState, activity: ComposeCameraActivity, onSlotClick: (String) -> Unit) {
    val rot = rememberShortestRotation(state.rotation)
    Column(Modifier.fillMaxSize().graphicsLayer { rotationZ = rot }) {
        Row(Modifier.fillMaxWidth().height(79.dp), verticalAlignment = Alignment.CenterVertically) {
            ParamSlot("WB", wbText(state), !state.wbAuto, Modifier.weight(1f), onClick = { onSlotClick("wb") })
            ParamSlot("F", fText(state), !state.focusAuto, Modifier.weight(1f), onClick = { onSlotClick("focus") })
            ParamSlot("S", sText(state), state.shutterManual, Modifier.weight(1f), onClick = { onSlotClick("shutter") })
            ParamSlot("ISO", isoText(state), state.isoManual, Modifier.weight(1f), onClick = { onSlotClick("iso") })
            ParamSlot("EV", evText(state), state.ettrEnabled, Modifier.weight(1f), onClick = { onSlotClick("ev") })
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(170.dp)) {
                Box(Modifier.align(Alignment.CenterStart).padding(start = 52.dp).size(60.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape).clickable { activity.master() }, contentAlignment = Alignment.Center) {
                    Text(if (state.isoManual || state.shutterManual || !state.focusAuto || !state.wbAuto) "M" else "A", color = MaterialTheme.colorScheme.surface, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.align(Alignment.Center).size(78.dp).background(MaterialTheme.colorScheme.primary, CircleShape).clickable { activity.shutter() }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) { drawCircle(Color.White.copy(alpha = .45f), radius = size.minDimension / 2f + 4.dp.toPx(), style = Stroke(2.dp.toPx())) }
                    Text("拍摄", color = MaterialTheme.colorScheme.onPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 28.dp).size(85.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp)).clickable { activity.thumbnail() }, contentAlignment = Alignment.Center) {
                    Text("缩略图", color = MaterialTheme.colorScheme.onSurface, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ParamSlot(label: String, value: String, manual: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = if (manual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(modifier.fillMaxHeight().clickable { onClick() }, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = c, fontSize = 12.sp)
        Text(value, color = c, fontSize = 15.sp, fontWeight = if (manual) FontWeight.Bold else FontWeight.Normal)
    }
}
