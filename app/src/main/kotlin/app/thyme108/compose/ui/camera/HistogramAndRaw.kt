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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/** Placement (design px within the 430 x 573.333 viewfinder) and rotation for the top-right stack. */
data class UiPlacement(val x: Float, val y: Float, val angle: Float)

/**
 * v0.5.5 WAVEFORM + RAW: DNG physical anchors.  `rotation` is CameraState.rotation; every
 * layout stays in the portrait framebuffer and only rotates about its own centre:
 *  0   (portrait)            -> fb top-right    = reading-view top-right
 *  90  (user "270° 顺时针")  -> fb top-left     = reading-view top-right
 *  180 (inverted portrait)   -> fb top-right    = reading-view bottom-left
 *  270 (user "90° 逆时针")   -> fb top-right    = reading-view top-left
 * The 270° pose is anchored to the physical menu corner: framebuffer top-right, just below
 * the ≡ glyph (fb top bar is y=0..48, viewfinder starts at y=48).  Rotating that framebuffer
 * counter-clockwise by 90° for reading puts the stack at the reading view's top-left beside ≡,
 * with WAVEFORM above RAW: DNG and both glyphs upright.  It must never fall back to the old
 * fb bottom-right / EV corner.  Layout box top-lefts are in the 430 x 573.333 viewfinder;
 * rotationZ is around the box centre, so the returned offsets already account for the
 * width/height swap (108x65 -> 65x108 for 90/270).
 */
fun histogramCardPlacement(rotation: Int): UiPlacement = when (((rotation % 360) + 360) % 360) {
    90 -> UiPlacement(-15.5f, 26.5f, -90f)   // framebuffer top-left -> reading-view top-right
    180 -> UiPlacement(317f, 41f, 180f)      // framebuffer top-right, below badge -> reading bottom-left
    270 -> UiPlacement(337.5f, 26.5f, 90f)   // framebuffer top-right -> reading-view top-left beside menu
    else -> UiPlacement(317f, 6f, 0f)
}

fun rawBadgePlacement(rotation: Int): UiPlacement = when (((rotation % 360) + 360) % 360) {
    90 -> UiPlacement(37f, 44f, -90f)        // framebuffer top-left, right of histogram card
    180 -> UiPlacement(317f, 6f, 180f)       // framebuffer top-right, above histogram card
    270 -> UiPlacement(285f, 44f, 90f)       // framebuffer top-right, left of histogram card (legacy helper)
    else -> UiPlacement(317f, 76f, 0f)
}

/** Design-space top-left offset helper (all placements are relative to the viewfinder box). */
private fun Modifier.offsetThen(p: UiPlacement, u: Float): Modifier =
    this.offset(x = (p.x * u).dp, y = (p.y * u).dp)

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
            if (state.waveformMode == "on") "WAVEFORM" else histLabel(state.histMode),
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

@Composable
private fun RawMenuButton(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeStyle: Boolean = false,
    fontSize: TextUnit = 12.sp,
    onClick: () -> Unit,
) {
    val bg = when {
        selected -> MaterialTheme.colorScheme.primary
        activeStyle -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val fg = when {
        selected -> MaterialTheme.colorScheme.onPrimary
        activeStyle -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else .42f }
            .background(bg, RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text, color = fg, fontSize = fontSize, lineHeight = fontSize,
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, maxLines = 1,
            modifier = Modifier.padding(horizontal = 0.5.dp),
        )
    }
}

// =====================================================================================
// v0.5.4 RAW: DNG container transform
// =====================================================================================
//
// The old independent RawQuickMenu was offset to a hard-coded far side of the screen.  This
// control instead owns ONE container whose centre/size/corner radius are interpolated from
// the RAW: DNG pill to the 计算 RAW panel with noBounceSpatialSpring (critically damped).
// The pill/panel live in reading orientation and are rotated by the existing per-pose angle,
// so the text stays upright in the user's reading view.  Geometry was solved against every
// fixed overlay in the 430 x 573.333 viewfinder:
//   * panel sizes: 300x114u for 0/90, 310x92u for 180, and 274x100u for 270.
//     0/90 anchor the pill's reading top-right corner; 180 expands right from the bottom-left
//     pill; 270 anchors the pill's framebuffer top-right (reading top-left) and expands toward
//     framebuffer left/down (reading right/down).
//   * every pose clears WAVEFORM / RAW badge, RawStatsToast (suppressed while expanded), the
//     optical-level dial + R/P readout, CaptureStatus and the viewfinder edges.  For 270 the
//     optical dial occupies reading-local [131.67,125.0,441.67,401.5]; the 274x100 panel at
//     reading-local [5,76,279,176] stops before the central needle/ticks (outer edge x≈282.7
//     at y164) and above the top brackets/arcs (y≈179.7), giving a measured zero-overlap seat.
private const val RAW_PILL_W = 108f
private const val RAW_PILL_H = 30f
private const val RAW_PANEL_W = 300f
private const val RAW_PANEL_H = 114f
private const val RAW_PANEL_W_180 = 310f
private const val RAW_PANEL_H_180 = 92f
private const val RAW_PANEL_W_270 = 274f
private const val RAW_PANEL_H_270 = 100f

private data class RawComputeSeat(
    val pillCenter: Offset,
    val expandedCenter: Offset,
    val angle: Float,
    val expandedW: Float = RAW_PANEL_W,
    val expandedH: Float = RAW_PANEL_H,
)

private fun rawComputeSeat(rotation: Int): RawComputeSeat = when (((rotation % 360) + 360) % 360) {
    // Framebuffer design coordinates. Centres are rotation-invariant; reading orientation is
    // preserved by the same rotationZ as the accepted v0.5.3 badge seat.
    90 -> RawComputeSeat(Offset(91f, 59f), Offset(133f, 155f), -90f)
    180 -> RawComputeSeat(Offset(371f, 21f), Offset(160f, 51.333f), 180f, RAW_PANEL_W_180, RAW_PANEL_H_180)
    270 -> RawComputeSeat(Offset(339f, 59f), Offset(304f, 142f), 90f, RAW_PANEL_W_270, RAW_PANEL_H_270)
    else -> RawComputeSeat(Offset(371f, 91f), Offset(275f, 133f), 0f)
}

private fun rawSmooth(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun rawMix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * v0.5.4 RAW: DNG -> 计算 RAW container transform.  Set [expanded] from CameraMainScreen;
 * outside taps are consumed by the transparent scrim there and call [onDismiss].
 */
@Composable
fun RawComputeControl(
    state: CameraState,
    unit: Dp,
    rotation: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
    onMode: (String, Int) -> Unit,
    onMonoFilter: (String) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val available = state.dngFeaturesAvailable
    val seat = rawComputeSeat(rotation)
    val t by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "rawContainerTransform",
    )
    val p = t.coerceIn(0f, 1f)
    val center = Offset(rawMix(seat.pillCenter.x, seat.expandedCenter.x, p), rawMix(seat.pillCenter.y, seat.expandedCenter.y, p))
    val w = rawMix(RAW_PILL_W, seat.expandedW, p)
    val h = rawMix(RAW_PILL_H, seat.expandedH, p)
    val corner = rawMix(15f, 22f, p)
    val shape = RoundedCornerShape((corner * u).dp)
    val bg = lerp(
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .78f),
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .97f),
        p,
    )
    val border = lerp(
        MaterialTheme.colorScheme.primary.copy(alpha = .32f),
        MaterialTheme.colorScheme.primary.copy(alpha = .68f),
        p,
    )
    val pillAlpha = 1f - rawSmooth(0f, .52f, p)
    val panelAlpha = rawSmooth(.55f, .98f, p)
    val panelScaleX = w / seat.expandedW
    val panelScaleY = h / seat.expandedH
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .955f else 1f, ThymeSlowSpatialSpring, label = "rawPillPress")
    Box(
        modifier
            .offset(x = ((center.x - w / 2f) * u).dp, y = ((center.y - h / 2f) * u).dp)
            .size((w * u).dp, (h * u).dp)
            .graphicsLayer {
                rotationZ = seat.angle
                scaleX = press
                scaleY = press
                alpha = if (available) 1f else .58f
            }
            // Never let mid-flight content spill outside the growing rounded container.
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .then(
                if (!expanded) Modifier
                    .clickable(interactionSource = interaction, indication = null, onClick = onToggle)
                    .semantics { contentDescription = if (available) "RAW: DNG，展开计算 RAW 面板" else "RAW: 仅JPEG 已旁路，点按查看说明" }
                else Modifier.semantics { contentDescription = "计算 RAW 面板" },
            ),
    ) {
        if (pillAlpha > .001f) {
            val monoPill = available && state.rawComputeMode == "mono108"
            Text(
                if (monoPill) "黑白 · 108MP" else "RAW: DNG",
                color = if (available) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = ((if (monoPill) 12.2f else 14f) * u).sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Normal,
                letterSpacing = (.015f * 14f * u).sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = pillAlpha },
            )
        }
        if (panelAlpha > .001f) {
            RawComputePanel(
                state, u, compact = seat.expandedH <= 102f, onDismiss, onMode, onMonoFilter, onStop,
                modifier = Modifier.align(Alignment.Center)
                    .requiredSize((seat.expandedW * u).dp, (seat.expandedH * u).dp)
                    .graphicsLayer {
                        alpha = panelAlpha
                        scaleX = panelScaleX
                        scaleY = panelScaleY
                    },
            )
        }
    }
}

@Composable
private fun RawComputePanel(
    state: CameraState,
    u: Float,
    compact: Boolean,
    onDismiss: () -> Unit,
    onMode: (String, Int) -> Unit,
    onMonoFilter: (String) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val available = state.dngFeaturesAvailable
    val mode = state.rawComputeMode
    val cls = when {
        mode.startsWith("bin") -> "bin"
        mode.startsWith("stack") -> "stack"
        mode.startsWith("hdr") -> "hdr"
        mode == "mono108" -> "mono"
        else -> "off"
    }
    val factor = when {
        mode.endsWith("3") -> 3
        mode.endsWith("2") -> 2
        else -> 2
    }
    fun set(c: String, f: Int = factor) {
        onMode(when (c) { "off" -> "off"; "mono" -> "mono108"; else -> c + f }, state.rawComputeStackFrames)
    }
    val mono = cls == "mono"
    val padH = 14f
    val padV = if (compact) 4f else 5f
    val headerH = if (compact) 18f else 24f
    val gap = if (compact) 2f else 4f
    val modeH = if (compact) 25f else 28f
    val row2H = if (compact) 25f else 28f
    val footerH = if (compact) 10f else 12f
    val btnGap = if (compact) 5f else 6f
    Column(
        modifier.padding(start = (padH * u).dp, end = (padH * u).dp, top = (padV * u).dp, bottom = (padV * u).dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height((headerH * u).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "计算 RAW",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = ((if (compact) 14f else 16f) * u).sp,
                lineHeight = ((if (compact) 17f else 20f) * u).sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                if (mono) state.rawComputeLabel else if (available) "仅 DNG · 已收口" else "仅JPEG · 已旁路",
                color = if (available) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = ((if (compact) 8.4f else 9.4f) * u).sp,
                lineHeight = ((if (compact) 10f else 12f) * u).sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape((12f * u).dp))
                    .padding(horizontal = ((if (compact) 6f else 8f) * u).dp, vertical = ((if (compact) 2.5f else 3f) * u).dp),
            )
            Spacer(Modifier.width(((if (compact) 6f else 8f) * u).dp))
            Box(
                Modifier
                    .height(((if (compact) 19f else 23f) * u).dp)
                    .width(((if (compact) 46f else 54f) * u).dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50))
                    .clickable(onClick = onDismiss)
                    .semantics { contentDescription = "收起计算 RAW 面板" },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "收起",
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontSize = ((if (compact) 9.5f else 10.5f) * u).sp,
                    lineHeight = ((if (compact) 11f else 12f) * u).sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
        if (!available) {
            Spacer(Modifier.height((8f * u).dp))
            Text(
                "仅 JPEG 输出 · 计算 RAW 已安全旁路",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = ((if (compact) 11f else 12.5f) * u).sp,
                lineHeight = ((if (compact) 13f else 15f) * u).sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height((3f * u).dp))
            Text(
                "不生成 DNG / 不抓取 RAW16；切回仅DNG或双存后可选择。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = ((if (compact) 8.6f else 9.4f) * u).sp,
                lineHeight = ((if (compact) 10.5f else 12f) * u).sp,
                fontFamily = FontFamily.Serif,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            return@Column
        }
        Spacer(Modifier.height((gap * u).dp))
        Row(
            Modifier.fillMaxWidth().height((modeH * u).dp),
            horizontalArrangement = Arrangement.spacedBy((btnGap * u).dp),
        ) {
            listOf("off" to "OFF", "bin" to "BIN", "stack" to "STACK", "hdr" to "HDR", "mono" to "黑白").forEach { (k, s) ->
                RawMenuButton(
                    s, selected = cls == k,
                    fontSize = ((if (compact) 9.7f else 10.6f) * u).sp,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { set(k) }
            }
        }
        Spacer(Modifier.height((gap * u).dp))
        Row(
            Modifier.fillMaxWidth().height((row2H * u).dp),
            horizontalArrangement = Arrangement.spacedBy((btnGap * u).dp),
        ) {
            if (mono) {
                CameraState.MONO_FILTER_OPTIONS.forEach { (id, label) ->
                    RawMenuButton(
                        label, selected = state.rawMonoFilter == id,
                        fontSize = ((if (compact) 9.8f else 10.6f) * u).sp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { onMonoFilter(id) }
                }
            } else {
                listOf(2 to "2×2 · 27MP", 3 to "3×3 · 12MP").forEach { (f, s) ->
                    RawMenuButton(
                        s, selected = factor == f,
                        fontSize = ((if (compact) 10f else 11f) * u).sp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { set(cls, f) }
                }
                if (cls == "stack" || cls == "hdr") {
                    listOf(3 to "3 帧", 5 to "5 帧").forEach { (f, s) ->
                        RawMenuButton(
                            s, selected = state.rawComputeStackFrames == f,
                            fontSize = ((if (compact) 9.5f else 10.5f) * u).sp,
                            modifier = Modifier.weight(.55f).fillMaxHeight(),
                        ) { onMode(mode, f) }
                    }
                    RawMenuButton(
                        "停止堆栈", selected = false, enabled = state.rawComputeActive, activeStyle = true,
                        fontSize = ((if (compact) 9f else 9.8f) * u).sp,
                        modifier = Modifier.weight(.9f).fillMaxHeight(),
                    ) { onStop() }
                }
            }
        }
        Spacer(Modifier.height((gap * u).dp))
        Text(
            if (mono) state.rawMonoDisclaimer else "仅 DNG · " + state.rawComputeLabel,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = ((if (compact) 8.4f else 9f) * u).sp,
            lineHeight = ((if (compact) 10f else 11f) * u).sp,
            fontFamily = FontFamily.Serif,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().height((footerH * u).dp),
        )
    }
}
