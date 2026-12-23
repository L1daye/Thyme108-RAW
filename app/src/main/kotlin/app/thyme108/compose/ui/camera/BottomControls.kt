package app.thyme108.compose.ui.camera

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.LocalThymeMotionConfig
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt

private fun wbText(s: CameraState): String = when { !s.wbAuto -> if (s.wbMode == "manual") "${s.wbTempK}K" else "GREY"; else -> "AUTO" }
private fun fText(s: CameraState): String = if (s.focusAuto) "AUTO" else focusLabelFromDiopter(s.fDiopter)
private fun sText(s: CameraState): String = if (!s.shutterManual) "AUTO" else rulerShutterLabel(s.shutterIndex)
private fun isoText(s: CameraState): String = if (!s.isoManual) "AUTO" else s.manualIso.toString()

/** Real soft radial glow (not the nearly invisible Compose shadow() on a dark scene). */
private fun Modifier.softRadialGlow(color: Color, alpha: Float, radiusScale: Float): Modifier = drawBehind {
    if (alpha <= .001f) return@drawBehind
    val glowRadius = radiusScale * size.minDimension
    drawCircle(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to color.copy(alpha = alpha),
                .34f to color.copy(alpha = alpha * .62f),
                .68f to color.copy(alpha = alpha * .22f),
                1f to Color.Transparent,
            ),
            center = center,
            radius = glowRadius,
        ),
        radius = glowRadius,
        center = center,
    )
}

/** v0.9.36 measurementEv(): live metering readout shown only when ISO and shutter are both manual. */
fun measurementEvText(s: CameraState): String {
    val iso = s.manualIso.coerceAtLeast(1)
    val seconds = s.manualShutterNs / 1_000_000_000.0
    if (seconds <= 0.0) return "0.0"
    val ev = log2(iso / 100.0) + log2(seconds / (1.0 / 125.0))
    if (ev > 3.0) return ">+3.0"
    if (ev < -3.0) return "<-3.0"
    if (abs(ev) < .05) return "0.0"
    return String.format(Locale.US, "%+.1f", ev)
}

fun evText(s: CameraState): String = when {
    s.isoManual && s.shutterManual -> measurementEvText(s)
    s.isoManual != s.shutterManual -> "--"
    s.ettrEnabled -> String.format(Locale.US, "%+.1f", s.ettrAppliedEv)
    else -> s.evUnits.toString()
}

/** v0.9.36 focus label: ∞ / metres with two decimals / centimetres. */
private fun focusLabelFromDiopter(d: Float): String {
    if (d <= 0.000001f) return "∞"
    val m = 1f / d
    return if (m >= 1f) String.format("%.2fm", m) else String.format("%.0fcm", m * 100f)
}

/**
 * v0.9.36 bottom controls (design 430 x 310.667, local top = controls-area top).
 *
 * Each of the five ParamSlots, the M/A button, the Shutter ring and the Thumbnail carries its
 * OWN centre-pivot graphicsLayer rotationZ.  Never rotate an outer Column/Box: in v0.9.36 the
 * native CSS `rotate` is applied per .param-slot / .am-button / .shutter-wrap / .thumb-button,
 * so the layout box never moves and every control stays in its seat at 90/180/270.
 */
@Composable
fun BottomControls(
    state: CameraState,
    activity: ComposeCameraActivity,
    thumbnail: ImageBitmap?,
    unit: Dp,
    openKind: String?,
    onSlotClick: (String) -> Unit,
    onSlotDoubleClick: (String) -> Unit,
) {
    val rot = rememberShortestRotation(state.rotation)
    val u = unit.value
    // Phase 4.5: real ShutterButton outer-ring window RectF + safeBottom feed the splash flight
    // anchor. Measured from the actual composed ShutterButton box, never hard-coded.
    val rootHeight = LocalView.current.rootView.height
    val navBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    val safeBottom = (rootHeight - navBottom).toFloat()

    Box(Modifier.fillMaxSize()) {
        // ── 5-slot parameter rack: top 0, 430 x 79 design ──
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().height((79f * u).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ParamSlot("WB", wbText(state), !state.wbAuto, openKind == "wb", unit, rot, { onSlotClick("wb") }, { onSlotDoubleClick("wb") })
            ParamSlot("F", fText(state), !state.focusAuto, openKind == "focus", unit, rot, { onSlotClick("focus") }, { onSlotDoubleClick("focus") })
            ParamSlot("S", sText(state), state.shutterManual, openKind == "shutter", unit, rot, { onSlotClick("shutter") }, { onSlotDoubleClick("shutter") })
            ParamSlot("ISO", isoText(state), state.isoManual, openKind == "iso", unit, rot, { onSlotClick("iso") }, { onSlotDoubleClick("iso") })
            ParamSlot("EV", evText(state), state.ettrEnabled, openKind == "ev", unit, rot, { onSlotClick("ev") }, { onSlotDoubleClick("ev") })
        }

        // ── action row: exact v0.9.36 geometry (left/top in the 430-wide design frame) ──
        AmButton(state, activity, unit, rot)
        ShutterButton(state, activity, unit, rot) { r -> activity.setSplashShutterRingGeometry(r.left, r.top, r.right, r.bottom, safeBottom) }
        ThumbnailButton(activity, thumbnail, unit, rot)

        // Phase 4.5: the old static Text("Thyme") duplicate was removed — the only bottom
        // wordmark is the splashPlate (serif italic, 10.5sp + 5px, tracking .14, alpha .44).
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.ParamSlot(
    label: String,
    value: String,
    manual: Boolean,
    selected: Boolean,
    unit: Dp,
    rot: Float,
    onClick: () -> Unit,
    onDoubleClick: () -> Unit,
) {
    val u = unit.value
    val shape = RoundedCornerShape((22f * u).dp)
    val valueColor by animateColorAsState(if (manual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "paramSlotValue")
    val labelColor by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "paramSlotLabel")
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "paramSlotBg")
    val borderColor by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = .34f) else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "paramSlotBorder")
    val glowAlpha by animateFloatAsState(if (selected) .11f else 0f, ThymeSlowEffectsSpring, label = "paramSlotGlow")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .94f else 1f, ThymeSlowSpatialSpring, label = "paramSlotPress")
    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
        val m = Modifier
            .size((76f * u).dp, (62f * u).dp)
            .graphicsLayer { rotationZ = rot; scaleX = press; scaleY = press }
            .softRadialGlow(MaterialTheme.colorScheme.primary, glowAlpha, .98f)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, borderColor, shape)
            .semantics { contentDescription = "$label $value，双击重置为自动" }
            .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onDoubleClick = onDoubleClick)
        Column(
            m,
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                style = TextStyle(
                    fontFamily = FontFamily.Serif,
                    fontSize = (12f * u).sp,
                    lineHeight = (12f * u).sp,
                    letterSpacing = (0.025f * 12f * u).sp,
                ),
                color = labelColor,
                maxLines = 1,
            )
            Text(
                value,
                style = TextStyle(
                    fontFamily = FontFamily.Serif,
                    fontSize = (24f * u).sp,
                    lineHeight = (25f * u).sp,
                    letterSpacing = (-0.015f * 24f * u).sp,
                ).tabularNums(),
                color = valueColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AmButton(state: CameraState, activity: ComposeCameraActivity, unit: Dp, rot: Float) {
    val u = unit.value
    val manual = state.isoManual || state.shutterManual || !state.focusAuto || !state.wbAuto
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .91f else 1f, ThymeSlowSpatialSpring, label = "amScale")
    val glowColor by animateColorAsState(
        if (manual) MaterialTheme.colorScheme.primary else Color(0xFF8FA7C4),
        ThymeMotionTokens.slowEffectsSpring<Color>(), label = "amGlowColor",
    )
    val glowAlpha by animateFloatAsState(
        if (manual) .32f else .16f,
        ThymeSlowEffectsSpring, label = "amGlowAlpha",
    )
    Box(
        Modifier
            .offset(x = (52f * u).dp, y = (186.667f * u).dp)
            .size((60f * u).dp)
            .graphicsLayer { rotationZ = rot; scaleX = scale; scaleY = scale }
            .softRadialGlow(glowColor, glowAlpha, 1.18f)
            .background(if (manual) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, CircleShape)
            .clickable(interactionSource = interaction, indication = null) { activity.master() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (manual) "M" else "A",
            color = if (manual) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.surface,
            fontSize = (29f * u).sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun ShutterButton(state: CameraState, activity: ComposeCameraActivity, unit: Dp, rot: Float, onShutterBounds: (androidx.compose.ui.geometry.Rect) -> Unit) {
    val u = unit.value
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .92f else 1f, ThymeSlowSpatialSpring, label = "shutterScale")
    val corner by animateFloatAsState(if (pressed) 46f else 50f, ThymeSlowSpatialSpring, label = "shutterCorner")
    val shape = RoundedCornerShape(percent = corner.roundToInt())
    val capturing = isCaptureActive(state)
    val waveAlpha by animateFloatAsState(if (capturing) 1f else 0f, ThymeSlowEffectsSpring, label = "shutterWaveAlpha")
    val wavyProgress by animateFloatAsState(
        targetValue = if (capturing) captureProgressOf(state) else 0f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "shutterWavyProgress",
    )
    val speedScale = LocalThymeMotionConfig.current.speed.stiffnessScale
    val infinite = rememberInfiniteTransition(label = "shutterBreath")
    val pulse by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween((1500f / speedScale).toInt(), easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "shutterGlowPulse",
    )
    val waveSpin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween((2600f / speedScale).toInt(), easing = LinearEasing), RepeatMode.Restart),
        label = "shutterWaveSpin",
    )
    val glowAlpha by animateFloatAsState(
        when {
            capturing -> .28f + .08f * pulse
            pressed -> .34f
            else -> .28f
        },
        ThymeSlowEffectsSpring, label = "shutterGlowAlpha",
    )
    Box(
        Modifier
            .offset(x = (162f * u).dp, y = (163.667f * u).dp)
            .size((106f * u).dp)
            .onGloballyPositioned { coords -> onShutterBounds(coords.boundsInWindow()) }
            .graphicsLayer { rotationZ = rot }
            .softRadialGlow(MaterialTheme.colorScheme.primary, glowAlpha, .72f),
        contentAlignment = Alignment.Center,
    ) {
        // 106.dp circular flat progress ring: diameter 102, thickness 5.
        val ringTrack = MaterialTheme.colorScheme.surfaceContainerHighest
        val ringColor = MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - waveAlpha }) {
            val sw = 5f * size.width / 106f
            val r = (102f * size.width / 106f - sw) / 2f
            drawCircle(color = ringTrack, radius = r, style = Stroke(sw))
            drawCircle(color = ringColor, radius = r, style = Stroke(sw))
        }
        // Material 3 1.5.0 supplies the official CircularWavyProgressIndicator (verified in
        // the local material3-1.5.0 material3.aar classes). It gives the closed sinusoidal
        // wavy ring; we rotate it slowly and drive progress from the real capture stage.
        if (waveAlpha > .001f) {
            CircularWavyProgressIndicator(
                progress = { wavyProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = waveAlpha; rotationZ = waveSpin },
                color = ringColor,
                trackColor = ringTrack,
                stroke = Stroke(width = 5f * u, cap = StrokeCap.Round),
                trackStroke = Stroke(width = 5f * u, cap = StrokeCap.Round),
            )
        }
        // Pure solid primary 78.dp disc — no "拍摄" text. Expressive press morphs scale + corner.
        Box(
            Modifier
                .size((78f * u).dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(elevation = (18f * u).dp, shape = shape, spotColor = MaterialTheme.colorScheme.primary, ambientColor = MaterialTheme.colorScheme.primary)
                .background(MaterialTheme.colorScheme.primary, shape)
                .border(4.dp, MaterialTheme.colorScheme.surfaceContainerLowest, shape)
                .clickable(interactionSource = interaction, indication = null) { activity.shutter() },
        )
    }
}

@Composable
private fun ThumbnailButton(activity: ComposeCameraActivity, thumbnail: ImageBitmap?, unit: Dp, rot: Float) {
    val u = unit.value
    val shape = RoundedCornerShape((16f * u).dp)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .945f else 1f, ThymeSlowSpatialSpring, label = "thumbScale")
    Box(
        Modifier
            .offset(x = (305.4f * u).dp, y = (175.067f * u).dp)
            .size((85.2f * u).dp)
            .graphicsLayer { rotationZ = rot; scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = .52f), shape)
            .clickable(interactionSource = interaction, indication = null) { activity.thumbnail() },
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = "最新实拍缩略图",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // Restrained empty frame: a thin inner hairline only, never the word "缩略图".
            Box(
                Modifier
                    .fillMaxSize()
                    .padding((14f * u).dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f), RoundedCornerShape((10f * u).dp)),
            )
        }
    }
}
