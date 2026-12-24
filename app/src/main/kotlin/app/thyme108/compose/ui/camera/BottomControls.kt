package app.thyme108.compose.ui.camera

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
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

/** Real soft radial glow; the brush is built in drawWithCache, never per draw frame. */
private fun Modifier.softRadialGlow(color: Color, alpha: Float, radiusScale: Float): Modifier = drawWithCache {
    if (alpha <= .001f) {
        onDrawBehind { }
    } else {
        val glowRadius = radiusScale * size.minDimension
        val c = Offset(size.width / 2f, size.height / 2f)
        val glowBrush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to color.copy(alpha = alpha),
                .34f to color.copy(alpha = alpha * .62f),
                .68f to color.copy(alpha = alpha * .22f),
                1f to Color.Transparent,
            ),
            center = c,
            radius = glowRadius,
        )
        onDrawBehind { drawCircle(brush = glowBrush, radius = glowRadius, center = c) }
    }
}

private class CachedShaderBrush(private val shader: Shader) : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader
}

/**
 * v0.5.5 tight dual-layer rim glow.  Both layers are built once in drawWithCache and drawn
 * behind the opaque control (zero per-frame allocation, no breathing animation):
 *   1. a 360° very faint halo that hugs the silhouette and decays to zero within a few dp;
 *   2. a 240° directional upper layer made from SweepGradient × RadialGradient ComposeShader
 *      (MULTIPLY), centred at -60°, with both ends feathered smoothly to 0%.  The remaining
 *      120° back side receives only the faint 360° halo.
 * [silhouetteFraction] is the opaque body radius as a fraction of minDimension.  Radial
 * profiles are anchored to that silhouette, so M and the shutter both start their visible
 * falloff exactly at their own rim instead of producing a detached large light patch.
 * Angles are Compose canvas degrees: 0 = 3 o'clock, -60 = upper right, -90 = 12 o'clock.
 */
private fun Modifier.tightRimGlow(
    color: Color,
    directionalAlpha: Float,
    haloAlpha: Float,
    haloRadiusScale: Float,
    directionalRadiusScale: Float,
    silhouetteFraction: Float,
    arcCenterDeg: Float,
    arcSweepDeg: Float = 240f,
): Modifier = drawWithCache {
    if (directionalAlpha <= .001f && haloAlpha <= .001f) {
        onDrawBehind { }
    } else {
        val c = Offset(size.width / 2f, size.height / 2f)
        val minDim = size.minDimension
        val haloRadius = haloRadiusScale * minDim
        val directionalRadius = directionalRadiusScale * minDim

        // ---- Layer 1: faint 360° rim halo (colored radial gradient, cached) ----
        val eH = (silhouetteFraction / haloRadiusScale).coerceIn(.35f, .94f)
        val haloStops = floatArrayOf(
            0f,
            eH * .55f,
            eH * .82f,
            eH,
            eH + (1f - eH) * .22f,
            eH + (1f - eH) * .45f,
            eH + (1f - eH) * .68f,
            eH + (1f - eH) * .86f,
            1f,
        )
        val haloProfile = floatArrayOf(.25f, .38f, .72f, 1f, .72f, .42f, .18f, .045f, 0f)
        val haloColors = IntArray(haloStops.size) { i ->
            color.copy(alpha = (haloAlpha * haloProfile[i]).coerceIn(0f, 1f)).toArgb()
        }
        val haloShader = android.graphics.RadialGradient(
            c.x, c.y, haloRadius, haloColors, haloStops, android.graphics.Shader.TileMode.CLAMP,
        )
        val haloBrush = CachedShaderBrush(haloShader)

        // ---- Layer 2: 240° directional glow, SweepGradient × RadialGradient MULTIPLY ----
        val half = (arcSweepDeg * .5f / 360f).coerceIn(.05f, 1f / 3f)
        val edge0 = .5f - half
        val edge1 = .5f + half
        val featherSteps = 8
        val sweepStops = FloatArray(2 * featherSteps + 4)
        val sweepAlphas = FloatArray(sweepStops.size)
        // Outside [edge0, edge1] the sweep alpha is exactly zero: the 120° back side has no
        // directional contribution.  Inside the 240° arc both ends use smoothstep feathering.
        sweepStops[0] = 0f
        sweepAlphas[0] = 0f
        for (i in 0..featherSteps) {
            val u = i.toFloat() / featherSteps
            sweepStops[1 + i] = edge0 + (.5f - edge0) * u
            sweepAlphas[1 + i] = u * u * (3f - 2f * u)
        }
        for (i in 1..featherSteps) {
            val u = i.toFloat() / featherSteps
            val idx = 1 + featherSteps + i
            sweepStops[idx] = .5f + (edge1 - .5f) * u
            sweepAlphas[idx] = (1f - u) * (1f - u) * (3f - 2f * (1f - u))
        }
        sweepStops[sweepStops.lastIndex] = 1f
        sweepAlphas[sweepAlphas.lastIndex] = 0f
        val sweepColors = IntArray(sweepStops.size) { i ->
            color.copy(alpha = (directionalAlpha * sweepAlphas[i]).coerceIn(0f, 1f)).toArgb()
        }
        val sweep = android.graphics.SweepGradient(c.x, c.y, sweepColors, sweepStops).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setRotate(arcCenterDeg - 180f, c.x, c.y) })
        }
        val eD = (silhouetteFraction / directionalRadiusScale).coerceIn(.35f, .94f)
        val radialStops = floatArrayOf(
            0f,
            eD * .55f,
            eD * .82f,
            eD,
            eD + (1f - eD) * .10f,
            eD + (1f - eD) * .24f,
            eD + (1f - eD) * .42f,
            eD + (1f - eD) * .62f,
            eD + (1f - eD) * .82f,
            1f,
        )
        val radialProfile = floatArrayOf(1f, .99f, .97f, .922f, .745f, .529f, .314f, .149f, .039f, 0f)
        val radialColors = IntArray(radialStops.size) { i ->
            val a = (radialProfile[i] * 255f).roundToInt().coerceIn(0, 255)
            android.graphics.Color.argb(a, 255, 255, 255)
        }
        val radial = android.graphics.RadialGradient(
            c.x, c.y, directionalRadius, radialColors, radialStops, android.graphics.Shader.TileMode.CLAMP,
        )
        val composed = android.graphics.ComposeShader(sweep, radial, android.graphics.PorterDuff.Mode.MULTIPLY)
        val directionalBrush = CachedShaderBrush(composed)

        onDrawBehind {
            if (haloAlpha > .001f) drawCircle(brush = haloBrush, radius = haloRadius, center = c)
            if (directionalAlpha > .001f) drawCircle(brush = directionalBrush, radius = directionalRadius, center = c)
        }
    }
}

/** v0.5.5 tight-glow geometry shared by manual M and the shutter. */
private const val RIM_ARC_CENTER_DEG = -60f
private const val RIM_ARC_SWEEP_DEG = 240f
private const val RIM_HALO_ALPHA = .16f
private const val M_HALO_RADIUS_SCALE = .64f
private const val M_DIRECTIONAL_RADIUS_SCALE = .80f
private const val SHUTTER_HALO_RADIUS_SCALE = .58f
private const val SHUTTER_DIRECTIONAL_RADIUS_SCALE = .64f
private const val SHUTTER_RING_OUTER_FRACTION = 51f / 106f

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
    onThumbBounds: (Rect, Float) -> Unit,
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
        ThumbnailButton(activity, thumbnail, unit, rot, onThumbBounds)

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
        if (manual) MaterialTheme.colorScheme.primary else Color.Black,
        ThymeMotionTokens.slowEffectsSpring<Color>(), label = "amGlowColor",
    )
    val glowAlpha by animateFloatAsState(
        .28f,
        ThymeSlowEffectsSpring, label = "amGlowAlpha",
    )
    Box(
        Modifier
            .offset(x = (52f * u).dp, y = (186.667f * u).dp)
            .size((60f * u).dp)
            .graphicsLayer { rotationZ = rot; scaleX = scale; scaleY = scale }
            .then(
                if (manual) Modifier.tightRimGlow(
                    color = glowColor,
                    directionalAlpha = glowAlpha,
                    haloAlpha = RIM_HALO_ALPHA,
                    haloRadiusScale = M_HALO_RADIUS_SCALE,
                    directionalRadiusScale = M_DIRECTIONAL_RADIUS_SCALE,
                    silhouetteFraction = .5f,
                    arcCenterDeg = RIM_ARC_CENTER_DEG,
                    arcSweepDeg = RIM_ARC_SWEEP_DEG,
                )
                else Modifier.softRadialGlow(Color.Black, .28f, 1.18f),
            )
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
    val glowAlpha by animateFloatAsState(
        if (pressed) .34f else .30f,
        ThymeSlowEffectsSpring, label = "shutterGlowAlpha",
    )
    Box(
        Modifier
            .offset(x = (162f * u).dp, y = (163.667f * u).dp)
            .size((106f * u).dp)
            .onGloballyPositioned { coords -> onShutterBounds(coords.boundsInWindow()) }
            .graphicsLayer { rotationZ = rot }
            .tightRimGlow(
                color = MaterialTheme.colorScheme.primary,
                directionalAlpha = glowAlpha,
                haloAlpha = RIM_HALO_ALPHA,
                haloRadiusScale = SHUTTER_HALO_RADIUS_SCALE,
                directionalRadiusScale = SHUTTER_DIRECTIONAL_RADIUS_SCALE,
                silhouetteFraction = SHUTTER_RING_OUTER_FRACTION,
                arcCenterDeg = RIM_ARC_CENTER_DEG,
                arcSweepDeg = RIM_ARC_SWEEP_DEG,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // v0.5.3: flat circular progress ring 1:1 with v0.9.36 styles.css L495-506.
        // One clean Canvas: outer diameter 102u, 5u round-capped stroke; track
        // surfaceContainerHighest, progress primary. No wavy indicator, no petals, no rotation.
        // Idle (!capturing): 100% full ring. Capturing: 0..1 clockwise from 12 o'clock (-90deg)
        // driven by the real captureProgressOf(state) with a critically damped smooth spring.
        val ringTrack = MaterialTheme.colorScheme.surfaceContainerHighest
        val ringColor = MaterialTheme.colorScheme.primary
        val progressTarget = if (capturing) captureProgressOf(state).coerceIn(0f, 1f) else 1f
        val ringProgress by animateFloatAsState(
            targetValue = progressTarget,
            animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
            label = "shutterFlatRingProgress",
        )
        Canvas(Modifier.fillMaxSize()) {
            val sw = 5f * size.width / 106f
            val r = (102f * size.width / 106f - sw) / 2f
            drawCircle(color = ringTrack, radius = r, style = Stroke(sw))
            val sweep = 360f * ringProgress.coerceIn(0f, 1f)
            if (sweep > 0f) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = sw, cap = StrokeCap.Round),
                )
            }
        }
        // Pure solid primary 78.dp disc — no "拍摄" text. Expressive press morphs scale + corner.
        Box(
            Modifier
                .size((78f * u).dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .background(MaterialTheme.colorScheme.primary, shape)
                .border(4.dp, MaterialTheme.colorScheme.surfaceContainerLowest, shape)
                .clickable(interactionSource = interaction, indication = null) { activity.shutter() },
        )
    }
}

@Composable
private fun ThumbnailButton(
    activity: ComposeCameraActivity,
    thumbnail: ImageBitmap?,
    unit: Dp,
    rot: Float,
    onThumbBounds: (Rect, Float) -> Unit,
) {
    val u = unit.value
    val shape = RoundedCornerShape((16f * u).dp)
    val cornerRadiusPx = with(LocalDensity.current) { (16f * u).dp.toPx() }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .945f else 1f, ThymeSlowSpatialSpring, label = "thumbScale")
    Box(
        Modifier
            .offset(x = (305.4f * u).dp, y = (175.067f * u).dp)
            .size((85.2f * u).dp)
            .onGloballyPositioned { coords -> onThumbBounds(coords.boundsInWindow(), cornerRadiusPx) }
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
