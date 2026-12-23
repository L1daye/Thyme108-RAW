package app.thyme108.compose.ui.camera

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import org.json.JSONObject

/** Placement (design px within the 430 x 573.333 viewfinder) and rotation for the top-right stack. */
data class UiPlacement(val x: Float, val y: Float, val angle: Float)

/**
 * v0.5.3: WAVEFORM + RAW: DNG stack re-seated for the four-way READING view (same physical-pose
 * naming as CameraUiUtil.captureStatusCentre; `rotation` is the snapshot deviceRotation):
 *  0   (portrait)            -> framebuffer top-right  = reading-view top-right
 *  90  (user "270° 顺时针")  -> framebuffer top-left   = reading-view top-right
 *  180 (inverted portrait)   -> framebuffer top-right  = reading-view bottom-left
 *  270 (user "90° 逆时针")   -> framebuffer bottom-right = reading-view top-right
 * In every pose the reading view shows WAVEFORM above RAW: DNG, upright (v0.9.36 only rotated
 * the glyphs in place, so the 90° pose landed bottom-right with the stack order inverted).
 * Layout box top-lefts are in the 430 x 573.333 viewfinder; rotationZ is around the box centre,
 * so the returned offsets already account for the width/height swap (108x65 -> 65x108 etc.).
 * The stack keeps 5u side inset / 6u top inset in the reading view and stays clear of
 * CaptureStatus, RawStatsToast, the level dial and the WAVEFORM-free corners.
 * 180° keeps the legacy bottom-left seat because the top-right corner (framebuffer bottom-left)
 * is occupied by the bottom-centred CaptureStatus capsule; only its internal order is fixed
 * (badge moved above histogram in the framebuffer so the reading view reads WAVEFORM first).
 */
fun histogramCardPlacement(rotation: Int): UiPlacement = when (((rotation % 360) + 360) % 360) {
    90 -> UiPlacement(-15.5f, 26.5f, -90f)   // framebuffer top-left -> reading-view top-right
    180 -> UiPlacement(317f, 41f, 180f)      // framebuffer top-right, below badge -> reading bottom-left
    270 -> UiPlacement(337.5f, 481.833f, 90f) // framebuffer bottom-right -> reading-view top-right
    else -> UiPlacement(317f, 6f, 0f)
}

fun rawBadgePlacement(rotation: Int): UiPlacement = when (((rotation % 360) + 360) % 360) {
    90 -> UiPlacement(37f, 44f, -90f)        // framebuffer top-left, right of histogram card
    180 -> UiPlacement(317f, 6f, 180f)       // framebuffer top-right, above histogram card
    270 -> UiPlacement(285f, 499.333f, 90f)  // framebuffer bottom-right, left of histogram card
    else -> UiPlacement(317f, 76f, 0f)
}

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

/**
 * v0.9.36 HistogramCard: 108×65, radius 16, surfaceContainerHighest 78% + outline 38%
 * 1dp hairline, padding h6 v5, right-aligned 9sp serif title, 96×40 Canvas inside.
 */
@Composable
fun HistogramCard(
    state: CameraState,
    image: ImageBitmap?,
    unit: Dp,
    rotation: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val place = histogramCardPlacement(rotation)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .96f else 1f, ThymeSlowSpatialSpring, label = "histPress")
    val shape = RoundedCornerShape((16f * u).dp)
    Column(
        modifier
            .padding(top = 0.dp)
            .offsetThen(place, u)
            .graphicsLayer { rotationZ = place.angle; scaleX = scale; scaleY = scale }
            .size((108f * u).dp, (65f * u).dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .78f), shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .38f), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = (6f * u).dp, vertical = (5f * u).dp),
    ) {
        Text(
            histLabel(state.histMode),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = (9f * u).sp,
            lineHeight = (10f * u).sp,
            fontFamily = FontFamily.Serif,
            letterSpacing = (.06f * 9f * u).sp,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height((2f * u).dp))
        Canvas(Modifier.fillMaxWidth().height((40f * u).dp)) {
            if (image != null) drawImage(image = image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
        }
    }
}

/** v0.9.36 RAW: DNG pill: 108×30, radius 15, surfaceContainerHighest 78% + primary 32% hairline. */
@Composable
fun RawBadge(
    unit: Dp,
    rotation: Int,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val place = rawBadgePlacement(rotation)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .945f else 1f, ThymeSlowSpatialSpring, label = "rawBadgePress")
    val shape = RoundedCornerShape((15f * u).dp)
    val bg = if (expanded) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = .52f).compositeOver(MaterialTheme.colorScheme.surfaceContainerHighest)
    } else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .78f)
    val border = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = .68f)
    else MaterialTheme.colorScheme.primary.copy(alpha = .32f)
    Box(
        modifier
            .offsetThen(place, u)
            .graphicsLayer { rotationZ = place.angle; scaleX = scale; scaleY = scale }
            .width((108f * u).dp).height((30f * u).dp)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "RAW: DNG",
            color = MaterialTheme.colorScheme.primary,
            fontSize = (14f * u).sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Normal,
            letterSpacing = (.015f * 14f * u).sp,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
    }
}

/** Design-space top-left offset helper (all placements are relative to the viewfinder box). */
private fun Modifier.offsetThen(p: UiPlacement, u: Float): Modifier =
    this.offset(x = (p.x * u).dp, y = (p.y * u).dp)

/**
 * v0.9.36 computed-RAW quick menu: 300 wide, radius 24, outline 48% hairline, full-width
 * equal-weight pill rows: OFF/BIN/STACK/HDR · 2×2/3×3 · 3帧/5帧 · 停止静态堆栈.
 */
@Composable
fun RawQuickMenu(
    state: CameraState,
    unit: Dp,
    onDismiss: () -> Unit,
    onMode: (String, Int) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val mode = state.rawComputeMode
    val cls = when { mode.startsWith("bin") -> "bin"; mode.startsWith("stack") -> "stack"; mode.startsWith("hdr") -> "hdr"; else -> "off" }
    val factor = when { mode.endsWith("3") -> 3; mode.endsWith("2") -> 2; else -> 2 }
    fun set(c: String, f: Int = factor) { onMode(if (c == "off") "off" else c + f, state.rawComputeStackFrames) }
    val shape = RoundedCornerShape((24f * u).dp)

    Column(
        modifier
            .width((300f * u).dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f), shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .48f), shape)
            .padding(start = (12f * u).dp, end = (12f * u).dp, top = (12f * u).dp, bottom = (10f * u).dp),
        verticalArrangement = Arrangement.spacedBy((7f * u).dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = (2f * u).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("计算 RAW", color = MaterialTheme.colorScheme.onSurface, fontSize = (16f * u).sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                "仅 DNG · 已收口",
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontSize = (11f * u).sp,
                fontFamily = FontFamily.Serif,
                modifier = Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape((14f * u).dp)).padding(horizontal = (10f * u).dp, vertical = (4f * u).dp),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((6f * u).dp)) {
            listOf("off" to "OFF", "bin" to "BIN", "stack" to "STACK", "hdr" to "HDR").forEach { (k, s) ->
                RawMenuButton(s, selected = cls == k, modifier = Modifier.weight(1f)) { set(k) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((6f * u).dp)) {
            listOf(2 to "2×2 · 27MP", 3 to "3×3 · 12MP").forEach { (f, s) ->
                RawMenuButton(s, selected = factor == f, modifier = Modifier.weight(1f)) { set(cls, f) }
            }
        }
        if (cls == "stack" || cls == "hdr") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy((7f * u).dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((6f * u).dp)) {
                    listOf(3 to "3 帧", 5 to "5 帧").forEach { (f, s) ->
                        RawMenuButton(s, selected = state.rawComputeStackFrames == f, modifier = Modifier.weight(1f)) { onMode(mode, f) }
                    }
                }
                RawMenuButton(if (state.rawComputeActive) "停止静态堆栈" else "停止静态堆栈", selected = false, enabled = state.rawComputeActive, modifier = Modifier.fillMaxWidth(), activeStyle = true) { onStop() }
            }
        }
        Text(state.rawComputeLabel, fontSize = (10.5f * u).sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Serif)
    }
}

@Composable
private fun RawMenuButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeStyle: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        selected -> MaterialTheme.colorScheme.primary
        activeStyle -> Color(0xFFFFB4AB)
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val fg = when {
        selected -> MaterialTheme.colorScheme.onPrimary
        activeStyle -> Color(0xFF3D0A0A)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier.height(36.dp)
            .background(bg, RoundedCornerShape(15.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 12.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
