package app.thyme108.compose.ui.camera

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import org.json.JSONObject

/** Decode the 96×40 RGBA histogram payload produced by LegacyActivity.buildHistogramFrame. */
fun decodeHistogramImage(json: String): ImageBitmap? = runCatching {
    val o = JSONObject(json)
    val bytes = Base64.decode(o.optString("data", ""), Base64.NO_WRAP)
    if (bytes.size < 96 * 40 * 4) return null
    val px = IntArray(96 * 40)
    for (i in px.indices) {
        val r = bytes[i * 4].toInt() and 255; val g = bytes[i * 4 + 1].toInt() and 255
        val b = bytes[i * 4 + 2].toInt() and 255; val a = bytes[i * 4 + 3].toInt() and 255
        px[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
    }
    val bmp = Bitmap.createBitmap(96, 40, Bitmap.Config.ARGB_8888)
    bmp.setPixels(px, 0, 96, 0, 0, 96, 40)
    bmp.asImageBitmap()
}.getOrNull()

/** Histogram/RGB/WAVEFORM Canvas card — tap cycles histMode (via activity.histNext). */
@Composable
fun HistogramCard(state: CameraState, image: ImageBitmap?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .955f else 1f, ThymeSlowSpatialSpring, label = "histPress")
    Column(modifier.size(96.dp, 46.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clickable(interactionSource = interaction, indication = null, onClick = onClick)) {
        Text(histLabel(state.histMode), color = MaterialTheme.colorScheme.onSurface, fontSize = 9.sp, maxLines = 1, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Canvas(Modifier.weight(1f).fillMaxWidth()) {
            if (image != null) drawImage(image = image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        }
    }
}

@Composable
fun RawBadge(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .95f else 1f, ThymeSlowSpatialSpring, label = "rawBadgePress")
    Box(modifier.width(108.dp).height(30.dp).graphicsLayer { scaleX = scale; scaleY = scale }
        .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .78f), RoundedCornerShape(15.dp))
        .clickable(interactionSource = interaction, indication = null, onClick = onClick), contentAlignment = Alignment.Center) {
        Text("RAW: DNG", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Anchored computed-RAW quick menu (OFF/BIN/STACK/HDR, 2×2/3×3, 3帧/5帧, 停止). */
@Composable
fun RawQuickMenu(state: CameraState, onDismiss: () -> Unit, onMode: (String, Int) -> Unit, onStop: () -> Unit) {
    val mode = state.rawComputeMode
    val cls = when { mode.startsWith("bin") -> "bin"; mode.startsWith("stack") -> "stack"; mode.startsWith("hdr") -> "hdr"; else -> "off" }
    val factor = when { mode.endsWith("3") -> 3; mode.endsWith("2") -> 2; else -> 2 }
    fun set(cls: String, f: Int = factor) { onMode(if (cls == "off") "off" else cls + f, state.rawComputeStackFrames) }
    Column(Modifier.width(230.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(18.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("off" to "OFF", "bin" to "BIN", "stack" to "STACK", "hdr" to "HDR").forEach { (k, s) ->
                val on = cls == k
                Text(s, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.background(if (on) MaterialTheme.colorScheme.primary.copy(alpha=.18f) else Color.Transparent, RoundedCornerShape(10.dp)).clickable { set(k) }.padding(6.dp))
            }
        }
        if (cls != "off") Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(2 to "2×2", 3 to "3×3").forEach { (f, s) -> Text(s, fontSize = 11.sp, color = if (factor == f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.clickable { set(cls, f) }.padding(5.dp)) }
        }
        if (cls == "stack" || cls == "hdr") Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(3 to "3帧", 5 to "5帧").forEach { (f, s) -> Text(s, fontSize = 11.sp, color = if (state.rawComputeStackFrames == f) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.clickable { onMode(mode, f) }.padding(5.dp)) }
        }
        Text(state.rawComputeLabel, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.rawComputeActive) Text("停止静态堆栈", fontSize = 11.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.clickable { onStop() }.padding(3.dp))
        Text("关闭", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clickable { onDismiss() }.padding(3.dp))
    }
}
