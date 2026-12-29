package app.thyme108.compose.ui.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

private val VfWhite = Color(0xFFF5F5F7)
private val VfGreen = Color(0xFF8FE3A7)
private const val HANDSHAKE_W_U = 108f
private const val HANDSHAKE_H_U = 28f
private const val MF_LOUPE_SIZE_U = 400f * 430f / 1080f
private const val MF_LOUPE_RADIUS_U = 22f

/** Grid + crop + exposure-monitor overlays of the 3:4 live viewfinder. */
@Composable
fun ViewfinderOverlays(
    state: CameraState,
    unit: Dp,
    onAeDrag: (Float, Float) -> Unit,
    onAeCommit: () -> Unit,
    onCancelCountdown: () -> Unit,
    onCancelAeb: () -> Unit,
    onCancelTripod: () -> Unit,
    hideRawStackMarker: Boolean = false,
    suppressTransientFocus: Boolean = false,
    suppressHandshakeWarning: Boolean = false,
    onTapFocus: (Float, Float) -> Unit = { _, _ -> },
) {
    // Actual-tap camera-style 3x3 matrix focus indicator. It is owned here (not by a
    // permanent centre reticle) and is repositioned on every tap.
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusEpoch by remember { mutableIntStateOf(0) }
    var focusVisible by remember { mutableStateOf(false) }
    var focusLocked by remember { mutableStateOf(false) }
    val latestState by rememberUpdatedState(state)
    val focusScale = remember { Animatable(1f) }
    // One persistent rotation track shared by the transient warning. The warning must NOT own a
    // rememberShortestRotation(): created on demand it would start at 0deg and spin into place on
    // every appearance (clipped mid-rotation). Hoisting it here means it is born already upright.
    val overlayRotation = rememberShortestRotation(state.rotation)
    val handshakeAlpha by animateFloatAsState(
        targetValue = if (state.handshakeWarningEnabled && state.gyroWarn && !suppressHandshakeWarning) 1f else 0f,
        animationSpec = ThymeSlowEffectsSpring,
        label = "handshakeWarningAlpha",
    )
    // The expanded Batch B filter strip owns outside taps and sits over the lower viewfinder;
    // never paint a transient AF matrix under it. Collapsed leaves focus feedback untouched.
    LaunchedEffect(suppressTransientFocus) {
        if (suppressTransientFocus) {
            focusVisible = false
            focusPoint = null
        }
    }

    // Independent effect so the scale-in animation never delays the AF-state watcher below.
    LaunchedEffect(focusEpoch) {
        if (focusEpoch == 0) return@LaunchedEffect
        focusScale.snapTo(.78f)
        focusScale.animateTo(1f, animationSpec = ThymeMotionTokens.slowSpatialSpring<Float>())
    }

    LaunchedEffect(focusEpoch) {
        if (focusEpoch == 0) return@LaunchedEffect
        focusLocked = false
        focusVisible = true
        // Event-driven wait: no 16 ms polling loop while idle. snapshotFlow suspends until
        // afPending actually flips; the 1.2 s timeout only bounds an in-flight AF wait.
        withTimeoutOrNull(1200L) {
            snapshotFlow { latestState.afPending }.first { it }
            snapshotFlow { latestState.afPending }.first { !it }
        }
        val cur = latestState
        focusLocked = cur.afState == 2 || cur.afState == 4
        delay(1000L)
        focusVisible = false
    }

    // Gesture-driven overlays (notably FocusMatrixReticle) may be centred on the very edge of
    // the framebuffer. Keep their drawing inside this 430 x 573.333 viewfinder; sibling cards
    // such as HistogramCard, RawComputeControl and RawStatsToast live outside this clipped Box.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        if (!state.independentAeEnabled) {
            // Blank tap layer; the independent-AE drag layer owns the gesture when enabled.
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures { pos ->
                    if (size.width > 0 && size.height > 0) {
                        val nx = (pos.x / size.width).coerceIn(0f, 1f)
                        val ny = (pos.y / size.height).coerceIn(0f, 1f)
                        focusPoint = pos
                        focusEpoch++
                        onTapFocus(nx, ny)
                    }
                }
            })
        }
        if (state.grid != 0) GridOverlay(state.grid)
        CropFrame(state.cropAspect)
        if (state.falseColorEnabled) FalseColorLegend(unit, state.rotation)
        if (state.grayProbePending) GraySampleFrame(state.grayFramesDone, state.grayFramesTarget)
        // Only the portrait strip slider shares the centre-bottom handshake seat. Its host
        // suppresses this warning while expanded; 90/180/270 keep it visible alongside the strip.
        if (!suppressHandshakeWarning && handshakeAlpha > .001f) {
            val centre = handshakeWarningCentre(state.rotation)
            HandshakeWarning(
                animatedRotation = overlayRotation,
                visibilityAlpha = handshakeAlpha,
                unit = unit,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(
                        x = ((centre.x - HANDSHAKE_W_U / 2f) * unit.value).dp,
                        y = ((centre.y - HANDSHAKE_H_U / 2f) * unit.value).dp,
                    ),
            )
        }
        if (state.independentAeEnabled) AeReticle(state.independentAeNx, state.independentAeNy, onAeDrag, onAeCommit)
        // v0.9.36: a transient matrix at the actual tap point, never a centre reticle.
        if (focusPoint != null && !suppressTransientFocus) FocusMatrixReticle(focusPoint!!, focusVisible, focusLocked, focusScale.value)
        if (state.aebArmed) AebMarker(state.aebStepEv)
        val rawStackVisible = !hideRawStackMarker && !state.rawComputeActive &&
            (state.rawComputeMode.startsWith("stack") || state.rawComputeMode.startsWith("hdr"))
        AnimatedVisibility(
            visible = rawStackVisible,
            enter = fadeIn(animationSpec = ThymeSlowEffectsSpring) + scaleIn(animationSpec = ThymeSlowSpatialSpring, initialScale = .88f),
            exit = fadeOut(animationSpec = ThymeSlowEffectsSpring) + scaleOut(animationSpec = ThymeSlowSpatialSpring, targetScale = .88f),
        ) { RawStackMarker(state, unit) }
        AnimatedVisibility(
            visible = state.aebActive,
            enter = slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it } + fadeIn(animationSpec = ThymeSlowEffectsSpring),
            exit = slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it } + fadeOut(animationSpec = ThymeSlowEffectsSpring),
        ) { AebHud(state, unit, onCancelAeb) }
        AnimatedVisibility(
            visible = state.countdownRunning,
            enter = scaleIn(animationSpec = ThymeSlowSpatialSpring, initialScale = .82f) + fadeIn(animationSpec = ThymeSlowEffectsSpring),
            exit = scaleOut(animationSpec = ThymeSlowSpatialSpring, targetScale = .82f) + fadeOut(animationSpec = ThymeSlowEffectsSpring),
        ) { CountdownOverlay(state.countdownRemaining, unit, onCancelCountdown) }
        AnimatedVisibility(
            visible = state.tripodWaitingStable,
            enter = slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it } + fadeIn(animationSpec = ThymeSlowEffectsSpring),
            exit = slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it } + fadeOut(animationSpec = ThymeSlowEffectsSpring),
        ) { TripodWait(state.tripodWaitElapsedMs, state.tripodWaitTimeoutMs, unit, onCancelTripod) }
        CaptureStatus(state, unit)
        // PreviewHint is shown by CameraMainScreen in its own local hint slot.
    }
}

@Composable
fun GridOverlay(grid: Int) {
    Canvas(Modifier.fillMaxSize()) {
        val c = Color.White.copy(alpha = .34f)
        val sw = 1.2.dp.toPx()
        fun vertical(f: Float) = drawLine(c, Offset(size.width * f, 0f), Offset(size.width * f, size.height), sw)
        fun horizontal(f: Float) = drawLine(c, Offset(0f, size.height * f), Offset(size.width, size.height * f), sw)
        fun thirds() {
            listOf(1f / 3f, 2f / 3f).forEach { f -> vertical(f); horizontal(f) }
        }
        when (grid) {
            1 -> thirds()
            2 -> listOf(.382f, .618f).forEach { f -> vertical(f); horizontal(f) }
            3 -> {
                drawLine(c, Offset(0f, 0f), Offset(size.width, size.height), sw)
                drawLine(c, Offset(size.width, 0f), Offset(0f, size.height), sw)
            }
            4 -> {
                vertical(.5f)
                horizontal(.5f)
            }
            5 -> {
                thirds()
                vertical(.5f)
                horizontal(.5f)
            }
        }
    }
}

/** 无损裁切框: exact v0.9.36 percentage rects (4:3 = full, no frame). */
@Composable
fun CropFrame(aspect: String) {
    val rect = when (aspect) {
        "3:2" -> listOf(502f / 9024f * 100f, 0f, 8020f / 9024f * 100f, 100f)
        "16:9" -> listOf(1128f / 9024f * 100f, 0f, 6768f / 9024f * 100f, 100f)
        "65:24" -> listOf(2292f / 9024f * 100f, 0f, 4440f / 9024f * 100f, 100f)
        "1:1" -> listOf(0f, 1504f / 12032f * 100f, 100f, 9024f / 12032f * 100f)
        else -> null
    } ?: return
    Canvas(Modifier.fillMaxSize()) {
        val l = size.width * rect[0] / 100f; val t = size.height * rect[1] / 100f
        val r = l + size.width * rect[2] / 100f; val b = t + size.height * rect[3] / 100f
        val c = Color.White.copy(alpha = .82f); val sw = 1.8.dp.toPx(); val arm = 22.dp.toPx()
        // four corner brackets only, like .crop-corner
        drawLine(c, Offset(l, t), Offset(l + arm, t), sw); drawLine(c, Offset(l, t), Offset(l, t + arm), sw)
        drawLine(c, Offset(r, t), Offset(r - arm, t), sw); drawLine(c, Offset(r, t), Offset(r, t + arm), sw)
        drawLine(c, Offset(l, b), Offset(l + arm, b), sw); drawLine(c, Offset(l, b), Offset(l, b - arm), sw)
        drawLine(c, Offset(r, b), Offset(r - arm, b), sw); drawLine(c, Offset(r, b), Offset(r, b - arm), sw)
    }
}

private data class FalseColorStep(val range: String, val color: Color)

private val FalseColorSteps = listOf(
    FalseColorStep("<5%", Color(0xFF6A3FD1)),
    FalseColorStep("5–18%", Color(0xFF3AA7FF)),
    FalseColorStep("38–46%", Color(0xFF2BCB73)),
    FalseColorStep("54–66%", Color(0xFFFF91A6)),
    FalseColorStep("80–94%", Color(0xFFFFC928)),
    FalseColorStep("≥95%", Color(0xFFFF2D2D)),
)

private const val FALSE_COLOR_W_U = 112f
private const val FALSE_COLOR_H_U = 86f

/**
 * v0.5.8 four-way FalseColorLegend centres in RAW framebuffer design coordinates.
 * The card keeps its 112x86u reading layout and is rotated about its centre by the shared
 * rememberShortestRotation track. Therefore 0/180 occupy 112x86u visually while 90/270 occupy
 * 86x112u. Each seat is deliberately chosen against the full occupied boxes of the siblings:
 *   raw fb 0   centre (62, 146.5) -> visual [6,103.5..118,189.5]; upright angle 0.
 *              Between RawStatsToast top-left (ends ~97.4u) and RAW expanded (starts x=125u),
 *              above the optical level and Waveform/RAW top-right stack.
 *   raw fb 90  centre (62, 511)   -> visual [19,455..105,567]; upright angle -90.
 *   raw fb 270 centre (62, 511)   -> visual [19,455..105,567]; upright angle +90.
 *              Bottom-left framebuffer pocket, below the level (ends <440u), WAVEFORM/RAW
 *              (bottom <=305u), CaptureStatus (ends <=406u) and HandshakeWarning (ends <=341u).
 *              rot90 RawStatsToast is bottom-right (starts x≈232u); rot270 is top-left.
 *   raw fb 180 centre (62, 473)   -> visual [6,430..118,516]; upright angle 180.
 *              Between the level bottom (<378u) and CaptureStatus top (≈521u).
 * All four rotated visual boxes remain strictly inside [0,430]x[0,573.333], so the parent's
 * clipToBounds is only a safety boundary and never crops the legend.
 */
private fun falseColorLegendCentre(rotation: Int): Offset = when (normalizedRotation(rotation)) {
    90, 270 -> Offset(62f, 511f)
    180 -> Offset(62f, 473f)
    else -> Offset(62f, 146.5f)
}

@Composable
private fun BoxScope.FalseColorLegend(unit: Dp, rotation: Int) {
    val u = unit.value
    val upright = rememberShortestRotation(rotation)
    val centre = falseColorLegendCentre(rotation)
    val shape = RoundedCornerShape((10f * u).dp)
    Column(
        Modifier.align(Alignment.TopStart)
            .offset(x = ((centre.x - FALSE_COLOR_W_U / 2f) * u).dp, y = ((centre.y - FALSE_COLOR_H_U / 2f) * u).dp)
            .graphicsLayer { rotationZ = upright }
            .size((FALSE_COLOR_W_U * u).dp, (FALSE_COLOR_H_U * u).dp)
            .clip(shape)
            .background(Color(0xF20D0E12), shape)
            .border((.8f * u).dp, Color.White.copy(alpha = .20f), shape)
            .padding(horizontal = (6f * u).dp, vertical = (5f * u).dp)
            .semantics { contentDescription = "假色曝光 IRE 图例：<5%、5–18%、38–46%、54–66%、80–94%、≥95%" },
    ) {
        Text(
            "FALSE COLOR · IRE",
            color = VfWhite,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = (8.4f * u).sp,
            lineHeight = (10f * u).sp,
            letterSpacing = (.055f * 8.4f * u).sp,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.height((2f * u).dp))
        Column(verticalArrangement = Arrangement.spacedBy((2f * u).dp)) {
            FalseColorSteps.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((6f * u).dp)) {
                    pair.forEach { step ->
                        Column(Modifier.weight(1f)) {
                            Box(
                                Modifier.fillMaxWidth().height((7f * u).dp)
                                    .clip(RoundedCornerShape((2f * u).dp))
                                    .background(step.color),
                            )
                            Spacer(Modifier.height((1f * u).dp))
                            Text(
                                step.range,
                                color = VfWhite,
                                fontFamily = FontFamily.Serif,
                                fontSize = (8.8f * u).sp,
                                lineHeight = (10.5f * u).sp,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle().tabularNums(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GraySampleFrame(done: Int, target: Int) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(120.dp).border(1.5.dp, VfWhite.copy(alpha = .8f), RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = .12f)), contentAlignment = Alignment.TopCenter) {
            Text("GRAY SAMPLE  $done/$target", color = VfWhite, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * v0.5.6 four-way centre seat (design units inside 430 x 573.333 framebuffer). The 108x28u warm
 * amber pill is rotated about its centre by the persistent overlay rotation, so only the centre
 * matters. In every reading orientation the hint is horizontally centred at the bottom of the
 * viewfinder; portrait raises it just enough to clear CaptureStatus (0) or the top-of-framebuffer
 * RAW/toast band that becomes the reading bottom when inverted (180):
 *   0   -> reading/fb bottom-centre, centre (215, 489.333), 70u above bottom, 15u above CaptureStatus
 *   90  -> reading bottom-centre toast, centre (286.667, 396) -> fb centre (396, 286.667)
 *   180 -> reading bottom-centre, centre (215, 434) -> fb centre (215, 139.333), 28u below expanded RAW panel
 *   270 -> reading bottom-centre toast, centre (286.667, 396) -> fb centre (34, 286.667)
 * All seats clear WAVEFORM, RAW pill/expanded panel, CaptureStatus and RawStatsToast.
 */
private fun handshakeWarningCentre(rotation: Int): Offset = when (normalizedRotation(rotation)) {
    90 -> Offset(396f, 286.667f)
    180 -> Offset(215f, 139.333f)
    270 -> Offset(34f, 286.667f)
    else -> Offset(215f, 489.333f)
}

@Composable
private fun HandshakeWarning(animatedRotation: Float, visibilityAlpha: Float, unit: Dp, modifier: Modifier = Modifier) {
    val u = unit.value
    val shape = RoundedCornerShape(50)
    val ink = Color(0xFF2B1C00)
    val amber = Color(0xFFFFD678)
    Row(
        modifier
            .size((HANDSHAKE_W_U * u).dp, (HANDSHAKE_H_U * u).dp)
            .graphicsLayer {
                rotationZ = animatedRotation
                alpha = visibilityAlpha
            }
            .background(amber.copy(alpha = .94f), shape)
            .border(1.dp, Color.White.copy(alpha = .32f), shape)
            .semantics { contentDescription = "慢门 · 握稳" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Vibration,
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size((16f * u).dp),
        )
        Spacer(Modifier.width((5f * u).dp))
        Text(
            "慢门 · 握稳",
            color = ink,
            fontSize = (11.5f * u).sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * v0.5.6 centred 3.3x manual-focus loupe. Copies only the 96x96 centre ROI from the real
 * loupeFront through ComposeCameraActivity.loupeBitmap(); no TextureView readback happens here.
 * While inactive the AnimatedVisibility branch disposes this item, so no polling loop, bitmap
 * wrapper or draw node remains resident. Active polling only fetches when loupeSeq advances.
 */
@Composable
fun MfLoupeOverlay(
    activity: ComposeCameraActivity,
    visible: Boolean,
    rotation: Int,
    unit: Dp,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(animationSpec = ThymeSlowEffectsSpring) + scaleIn(animationSpec = ThymeSlowSpatialSpring, initialScale = .90f),
        exit = fadeOut(animationSpec = ThymeSlowEffectsSpring) + scaleOut(animationSpec = ThymeSlowSpatialSpring, targetScale = .94f),
    ) {
        MfLoupeContent(activity, visible, rotation, unit)
    }
}

@Composable
private fun MfLoupeContent(activity: ComposeCameraActivity, active: Boolean, rotation: Int, unit: Dp) {
    val u = unit.value
    val rot = rememberShortestRotation(rotation)
    val primary = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape((MF_LOUPE_RADIUS_U * u).dp)
    var snapshot by remember(activity) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(activity, active) {
        if (!active) return@LaunchedEffect
        var lastSeq = withContext(Dispatchers.Default) { activity.loupeSeq() }
        while (isActive) {
            val seq = withContext(Dispatchers.Default) { activity.loupeSeq() }
            if (seq != lastSeq) {
                if (seq >= 0) {
                    val bmp = withContext(Dispatchers.Default) { activity.loupeBitmap() }
                    if (bmp != null && !bmp.isRecycled) {
                        snapshot = bmp.asImageBitmap()
                        lastSeq = seq
                    }
                } else lastSeq = seq
            }
            delay(48L)
        }
    }
    Box(
        Modifier
            .size((MF_LOUPE_SIZE_U * u).dp)
            .graphicsLayer { rotationZ = rot }
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border((1.5f * u).dp, primary.copy(alpha = .92f), shape)
            .semantics { contentDescription = "MF 放大镜 3.3×" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val img = snapshot
            if (img != null) {
                drawImage(
                    image = img,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(img.width, img.height),
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
            }
            // Thin theme-coloured crosshair with a quiet dark under-stroke for bright chart/scene areas.
            val pxPerU = size.width / MF_LOUPE_SIZE_U
            val cx = size.width / 2f
            val cy = size.height / 2f
            val pad = 16f * pxPerU
            val gap = 6.5f * pxPerU
            val thin = .55f * pxPerU
            val under = thin + 1.4f * pxPerU
            val underColour = Color.Black.copy(alpha = .32f)
            val lineColour = primary.copy(alpha = .92f)
            val segments = listOf(
                Offset(pad, cy) to Offset(cx - gap, cy),
                Offset(cx + gap, cy) to Offset(size.width - pad, cy),
                Offset(cx, pad) to Offset(cx, cy - gap),
                Offset(cx, cy + gap) to Offset(cx, size.height - pad),
            )
            for ((a, b) in segments) drawLine(underColour, a, b, under, StrokeCap.Round)
            for ((a, b) in segments) drawLine(lineColour, a, b, thin, StrokeCap.Round)
        }
        Text(
            "MF 3.3×",
            color = primary,
            fontSize = (10f * u).sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = (10f * u).dp, bottom = (10f * u).dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .88f), RoundedCornerShape((10f * u).dp))
                .border(1.dp, primary.copy(alpha = .30f), RoundedCornerShape((10f * u).dp))
                .padding(horizontal = (7f * u).dp, vertical = (2f * u).dp),
        )
    }
}

@Composable
private fun FocusMatrixReticle(point: Offset, visible: Boolean, locked: Boolean, scale: Float) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, ThymeSlowEffectsSpring, label = "focusMatrixAlpha")
    if (alpha <= .001f || scale <= .01f) return
    Canvas(Modifier.fillMaxSize()) {
        val color = (if (locked) VfGreen else VfWhite).copy(alpha = alpha)
        val cell = 5.6.dp.toPx() * scale
        val gap = 4.4.dp.toPx() * scale
        val total = cell * 3f + gap * 2f
        val left = point.x - total / 2f
        val top = point.y - total / 2f
        for (row in 0..2) for (col in 0..2) {
            drawRect(
                color = color,
                topLeft = Offset(left + col * (cell + gap), top + row * (cell + gap)),
                size = Size(cell, cell),
                style = Stroke(1.3.dp.toPx()),
            )
        }
    }
}

@Composable
private fun AeReticle(nx: Float, ny: Float, onDrag: (Float, Float) -> Unit, onCommit: () -> Unit) {
    var box by remember { mutableStateOf<Pair<Float, Float>>(nx to ny) }
    androidx.compose.runtime.LaunchedEffect(nx, ny) { box = nx to ny }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDrag = { change, _ -> change.consume(); onDrag((change.position.x / size.width).coerceIn(0f, 1f), (change.position.y / size.height).coerceIn(0f, 1f)) },
                        onDragEnd = { onCommit() },
                    )
                }
        )
        Canvas(Modifier.fillMaxSize()) {
            val cx = box.first * size.width; val cy = box.second * size.height
            drawCircle(VfWhite, 15.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
            drawLine(VfWhite, Offset(cx - 22.dp.toPx(), cy), Offset(cx - 8.dp.toPx(), cy), 2.dp.toPx())
            drawLine(VfWhite, Offset(cx + 8.dp.toPx(), cy), Offset(cx + 22.dp.toPx(), cy), 2.dp.toPx())
            drawLine(VfWhite, Offset(cx, cy - 22.dp.toPx()), Offset(cx, cy - 8.dp.toPx()), 2.dp.toPx())
            drawLine(VfWhite, Offset(cx, cy + 8.dp.toPx()), Offset(cx, cy + 22.dp.toPx()), 2.dp.toPx())
        }
    }
}

@Composable
private fun BoxScope.AebMarker(stepEv: Int) {
    Box(Modifier.align(Alignment.TopStart).padding(top = 110.dp, start = 12.dp).background(Color(0xCC16161A), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 3.dp)) {
        Text("AEB ±$stepEv", color = VfWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * v0.9.36 raw-stack marker: centre-anchored at (215, 141.333) design px for orient 0 and
 * mirrored to the user-view top seat for 90/180/270 (styles.css 1356-1366).  The ONE visible
 * hint uses theme primary / onPrimary (never the old blinding #F5BE00) and replaces the
 * duplicate long status line (CaptureStatus suppresses its copy while this is shown).
 */
@Composable
fun RawStackMarker(state: CameraState, unit: Dp) {
    val rc = state.rawComputeMode
    val rot = rememberShortestRotation(state.rotation)
    val u = unit.value
    val deg = ((state.rotation % 360) + 360) % 360
    val dx: Float; val dy: Float
    when (deg) {
        90 -> { dx = 145.333f; dy = 0f }
        180 -> { dx = 0f; dy = 145.333f }
        270 -> { dx = -145.333f; dy = 0f }
        else -> { dx = 0f; dy = -145.333f }
    }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.Center).offset(x = (dx * u).dp, y = (dy * u).dp).graphicsLayer { rotationZ = rot },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "此模式请使用静止机位拍摄",
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = (13f * u).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape((14f * u).dp))
                    .padding(horizontal = (12f * u).dp, vertical = (7f * u).dp),
            )
        }
    }
}

@Composable
private fun BoxScope.AebHud(state: CameraState, unit: Dp, onCancel: () -> Unit) {
    val total = state.aebCount.coerceAtLeast(1)
    val idx = state.aebIndex + 1
    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 104.dp).width(250.dp).background(Color(0xCC151519), RoundedCornerShape(14.dp)).padding(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("AEB $idx/$total", color = VfWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(if (state.aebEtaSec > 0) "余 ${state.aebEtaSec}s" else "单帧耗时估算中", color = VfWhite, fontSize = 10.sp)
            Text("取消", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, modifier = Modifier.clickableSafe(onCancel))
        }
        Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = .2f))) {
            Box(Modifier.fillMaxWidth(idx.toFloat() / total).height(4.dp).background(MaterialTheme.colorScheme.primary))
        }
    }
}

@Composable
private fun CountdownOverlay(remaining: Int, unit: Dp, onCancel: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Text("$remaining", Modifier.align(Alignment.Center), color = VfWhite, fontSize = 112.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("取消倒计时", Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).clickableSafe(onCancel).background(Color(0xCC16161A), RoundedCornerShape(12.dp)).padding(8.dp), color = VfWhite, fontSize = 12.sp)
    }
}

@Composable
private fun BoxScope.TripodWait(elapsedMs: Int, timeoutMs: Int, unit: Dp, onCancel: () -> Unit) {
    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 92.dp).background(Color(0xD918181C), RoundedCornerShape(12.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("三脚架稳态 · 保持稳定 $elapsedMs/$timeoutMs ms", color = VfWhite, fontSize = 11.sp)
        Text("  取消", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, modifier = Modifier.clickableSafe(onCancel))
    }
}

/**
 * Capture status: Material 3 1.5.0 Expressive LoadingIndicator, one live status line and
 * the official LinearWavyProgressIndicator determined from the actual capture stage.
 * v0.5.3 seats the measured capsule at the reading-view top-centre of each pose (0 bottom-
 * centre, 90 framebuffer left edge, 180 bottom-centre, 270 framebuffer right edge) and the
 * whole block follows rememberShortestRotation(state.rotation).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CaptureStatus(state: CameraState, unit: Dp) {
    // v0.9.36 has ONE hint: while the raw-stack marker is visible (armed, not active) the
    // legacy long status line is the same sentence and must not be painted a second time.
    val stackDuplicate = !state.rawComputeActive &&
        (state.rawComputeMode.startsWith("stack") || state.rawComputeMode.startsWith("hdr")) &&
        state.status.startsWith("此模式请使用静止机位拍摄")
    val active = isCaptureActive(state)
    val statusText = state.status
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(active, statusText) {
        // Guard: only live capture stages or a real capture outcome may show the wavy progress
        // capsule. Mode-selection advisories such as "计算 RAW · BIN…" must never trigger it.
        if (active || isCaptureOutcomeStatus(statusText)) {
            visible = true
            // Completion/final states stay readable briefly, then fade out by themselves.
            if (!active) {
                delay(1800L)
                visible = false
            }
        } else {
            visible = false
        }
    }
    val targetProgress = captureProgressOf(state)
    val progress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "captureLinearProgress",
    )
    val u = unit.value
    val rot = rememberShortestRotation(state.rotation)
    val shape = RoundedCornerShape((16f * u).dp)
    // v0.5.3: seat is derived from the measured capsule size so the capsule sits centred on
    // the required reading-view edge in all four poses (see captureStatusCentre). Measured
    // once on first composition and remembered; until then the capsule stays at the parent
    // centre while its enter fade/slide is still starting, so there is no visible jump.
    val density = LocalDensity.current.density
    var measuredW by remember { mutableIntStateOf(0) }
    var measuredH by remember { mutableIntStateOf(0) }
    val statusCentre = if (measuredW > 0 && measuredH > 0) {
        // onSizeChanged reports px; 1 design unit = u dp = u * density px.
        val pxPerDesign = u * density
        val wDesign = measuredW.toFloat() / pxPerDesign
        val hDesign = measuredH.toFloat() / pxPerDesign
        captureStatusCentre(state.rotation, wDesign, hDesign)
    } else {
        null
    }
    // The parent aligns the capsule at its CENTRE, so offset = target centre - parent centre.
    val statusOffsetX = (statusCentre?.x ?: (CAMERA_DESIGN_W / 2f)) - CAMERA_DESIGN_W / 2f
    val statusOffsetY = (statusCentre?.y ?: (CAMERA_VIEWFINDER_H / 2f)) - CAMERA_VIEWFINDER_H / 2f
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible && !stackDuplicate,
            modifier = Modifier.align(Alignment.Center)
                .offset(x = (statusOffsetX * u).dp, y = (statusOffsetY * u).dp)
                .graphicsLayer { rotationZ = rot },
            enter = fadeIn(animationSpec = ThymeSlowEffectsSpring) +
                slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it / 5 },
            exit = fadeOut(animationSpec = ThymeSlowEffectsSpring) +
                slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it / 5 },
        ) {
            Column(
                Modifier.onSizeChanged { sz -> measuredW = sz.width; measuredH = sz.height }
                    .width((238f * u).dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .82f), shape)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .34f), shape)
                    .padding(horizontal = (12f * u).dp, vertical = (7f * u).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy((5f * u).dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((6f * u).dp),
                ) {
                    if (active) {
                        LoadingIndicator(
                            modifier = Modifier.size((17f * u).dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = statusText.ifEmpty { if (active) "拍摄中…" else "" },
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = (11.5f * u).sp,
                        lineHeight = (14f * u).sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                LinearWavyProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height((6f * u).dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .20f),
                )
            }
        }
    }
}

/** Native statuses emitted when a real still/sequence finishes or fails (never mode switches). */
internal fun isCaptureOutcomeStatus(status: String): Boolean {
    val s = status.trim()
    if (s.isEmpty()) return false
    val done = s.startsWith("已保存") || s.startsWith("HDR 完成") || s.startsWith("堆栈完成") ||
        s.startsWith("AEB 完成") || s.startsWith("包围对焦完成")
    val failed = s.startsWith("拍摄失败") || s.startsWith("保存失败") || s.startsWith("封装失败") ||
        s.startsWith("请求失败") || s.startsWith("会话失败") || s.startsWith("108MP 配置失败") ||
        s.startsWith("分配失败") || s.startsWith("DNG 封装失败") || s.startsWith("RAW16 超时") ||
        s.startsWith("RAW16 数据不完整") || s.startsWith("已拒绝保存")
    return done || failed
}

@Composable
fun PreviewHint(text: String, visible: Boolean, rotation: Int = 0, modifier: Modifier = Modifier) {
    // Keep the last non-empty caption for the exit fade. CameraMainScreen clears hint to "" at
    // timeout; feeding that empty string straight into the exiting Text collapsed its measured
    // width to just the horizontal padding (the "small round pill then fade" bug).
    var retainedText by remember { mutableStateOf(text) }
    if (text.isNotEmpty() && retainedText != text) retainedText = text
    // v1.2.0 release prep: transient hints use the same shortest-path four-way rotation as the
    // camera chrome. The pill stays centred on its seat and reads upright in 0/90/180/270 poses;
    // without this it lay sideways in the 90/270 reading views and upside down at 180.
    val hintRotation = rememberShortestRotation(rotation)
    AnimatedVisibility(
        visible = visible && text.isNotEmpty(),
        modifier = modifier.graphicsLayer { rotationZ = hintRotation },
        // Calm fade only; the measured text bounds stay identical through the whole exit.
        enter = fadeIn(animationSpec = ThymeSlowEffectsSpring),
        exit = fadeOut(animationSpec = ThymeSlowEffectsSpring),
    ) {
        Text(retainedText, color = VfWhite, fontSize = 12.sp, modifier = Modifier.background(Color(0xCC16161A), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

private data class RawStatsData(
    val total: Long,
    val clipped: Long,
    val clippedPct: Double,
    val zeros: Long,
    val maxRun: Long,
    val belowBlack: Long,
    val belowBlackPct: Double,
    val histR: FloatArray,
    val histG: FloatArray,
    val histB: FloatArray,
    val histLuma: FloatArray,
)

private fun rawStatsArray(a: JSONArray?): FloatArray {
    if (a == null) return FloatArray(0)
    return FloatArray(a.length()) { i -> a.optDouble(i, 0.0).toFloat().coerceAtLeast(0f) }
}

private fun parseRawStats(json: String?): RawStatsData? {
    if (json.isNullOrBlank()) return null
    return runCatching {
        val o = JSONObject(json)
        val total = o.optLong("total", 0L)
        if (total <= 0L) return null
        RawStatsData(
            total = total,
            clipped = o.optLong("clipped", 0L),
            clippedPct = o.optDouble("clippedPct", 0.0),
            zeros = o.optLong("zeros", 0L),
            maxRun = o.optLong("maxRun", 0L),
            belowBlack = o.optLong("belowBlack", 0L),
            belowBlackPct = o.optDouble("belowBlackPct", 0.0),
            histR = rawStatsArray(o.optJSONArray("histR")),
            histG = rawStatsArray(o.optJSONArray("histG")),
            histB = rawStatsArray(o.optJSONArray("histB")),
            histLuma = rawStatsArray(o.optJSONArray("histLuma")),
        )
    }.getOrNull()
}

private fun fmtRawPct(v: Double): String {
    if (v > 0.0 && v < 0.0001) return String.format(Locale.US, "%.6f", v)
    return String.format(Locale.US, "%.4f", v)
}

/**
 * v0.5.3: the true-RAW card is seated from its measured box size with [rawStatsTopLeft].
 * Reading-view corners (snapshot rotation -> framebuffer corner -> user pose):
 *   0   -> top-left      = reading-view top-left, 6u inset, symmetric with WAVEFORM
 *   90  -> bottom-right  = reading-view bottom-left (EV-parameter side, user "270° 顺时针")
 *   180 -> top-left      = reading-view bottom-right (flash-icon side, away from WAVEFORM)
 *   270 -> top-left      = reading-view bottom-left (flash-icon side, user "90° 逆时针")
 * Compose rotates around the box centre, so the caller passes the post-rotation visual
 * width/height and receives the layout top-left such that the rotated visual box is inset
 * 6u from the requested framebuffer corner. The 90/180/270 poses are rotated with
 * rememberShortestRotation and never clip.
 */

/** 176x42 histogram canvas: gray sqrt-scaled Luma bars plus red/green/blue channel curves. */
@Composable
private fun RawStatsChart(data: RawStatsData, unit: Dp) {
    val shape = RoundedCornerShape((7f * unit.value).dp)
    Canvas(
        Modifier.fillMaxWidth().height((42f * unit.value).dp)
            .clip(shape).background(Color(0x33000000))
    ) {
        val w = size.width
        val h = size.height
        val sc = w / 176f
        val luma = data.histLuma
        val maxL = max(1f, luma.maxOrNull() ?: 1f)
        val barColor = Color(224, 219, 233, 46)
        if (luma.isNotEmpty()) {
            val n = luma.size.toFloat()
            for (i in luma.indices) {
                val bh = sqrt(luma[i] / maxL) * (h - 3f * sc)
                val x0 = i * w / n
                val x1 = (i + 1) * w / n - .5f * sc
                drawRect(barColor, Offset(x0, h - bh), Size(max(.6f * sc, x1 - x0), bh))
            }
        }
        val channels = listOf(
            Triple(data.histR, Color(255, 116, 116, 235), "r"),
            Triple(data.histG, Color(124, 231, 151, 235), "g"),
            Triple(data.histB, Color(120, 180, 255, 235), "b"),
        )
        for ((hist, color, _) in channels) {
            if (hist.isEmpty()) continue
            val mx = max(1f, hist.maxOrNull() ?: 1f)
            val path = Path()
            val n = hist.size.toFloat()
            for (i in hist.indices) {
                val x = (i + .5f) * w / n
                val y = h - 1f * sc - sqrt(hist[i] / mx) * (h - 4f * sc)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 1.05f * sc, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        drawRect(Color.White.copy(alpha = .24f), Offset(w - 1f * sc, 0f), Size(1f * sc, h))
    }
}

/**
 * Post-capture true-RAW statistics card.  Values come only from the real native JSON
 * (64-bin R/G/B/Luma); the card is sequence-bound: a click or its 6.5 s lifetime closes
 * only the current rawStatsSeq, and the next new capture re-arms it.  v0.5.3 seats the card
 * in the reading-view corner required for each pose (see rawStatsTopLeft): framebuffer
 * top-left for 0/180/270 and framebuffer bottom-right for 90, always 6u from the edges and
 * clear of WAVEFORM / RAW: DNG and the electronic-level readout.
 */
@Composable
fun BoxScope.RawStatsToast(rawStatsJson: String?, seq: Int, unit: Dp, rotation: Int, suppressed: Boolean = false) {
    val data = remember(rawStatsJson) { parseRawStats(rawStatsJson) }
    var dismissedSeq by remember { mutableIntStateOf(-1) }
    // v0.5.4: while the enlarged RAW container is expanded it intentionally dismisses this
    // transient toast (never overlapping it); the 6.5s timer still runs from the capture.
    val show = seq > 0 && seq != dismissedSeq && data != null && !suppressed
    LaunchedEffect(seq, show) {
        if (show) {
            delay(6500L)
            if (dismissedSeq != seq) dismissedSeq = seq
        }
    }
    val rot = rememberShortestRotation(rotation)
    val u = unit.value
    val shape = RoundedCornerShape((16f * u).dp)
    // v0.5.3: the card is rotated about its own centre by rotationZ, so its VISUAL box is the
    // un-rotated box swapped in width/height. Measure the box once and compute the layout
    // top-left from the visual corner seat (rawStatsTopLeft) so all four poses hug their
    // reading-view corner with a 6u inset and never clip or overlap WAVEFORM / level.
    val density = LocalDensity.current.density
    var measuredW by remember { mutableIntStateOf(0) }
    var measuredH by remember { mutableIntStateOf(0) }
    val rotated90 = normalizedRotation(rotation) == 90 || normalizedRotation(rotation) == 270
    val seat = if (measuredW > 0 && measuredH > 0) {
        // onSizeChanged reports px; 1 design unit = u dp = u * density px.
        val pxPerDesign = u * density
        val wDesign = measuredW.toFloat() / pxPerDesign
        val hDesign = measuredH.toFloat() / pxPerDesign
        val visualW = if (rotated90) hDesign else wDesign
        val visualH = if (rotated90) wDesign else hDesign
        rawStatsTopLeft(rotation, visualW, visualH)
    } else {
        null
    }
    val seatX = seat?.x ?: 6f
    val seatY = seat?.y ?: 6f
    AnimatedVisibility(
        visible = show,
        modifier = Modifier.align(Alignment.TopStart)
            .offset(x = (seatX * u).dp, y = (seatY * u).dp)
            .graphicsLayer { rotationZ = rot },
        enter = fadeIn(animationSpec = ThymeSlowEffectsSpring) +
            slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it / 8 },
        exit = fadeOut(animationSpec = ThymeSlowEffectsSpring) +
            slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it / 8 },
    ) {
        if (data != null) {
            val clipped = data.clipped
            val warnColor = if (clipped == 0L) Color(0xFFAEE8C1) else Color(0xFFFFD18C)
            val zeroColor = if (data.zeros > 0L || data.belowBlack > 0L) Color(0xFF9EDCFF) else Color(0xFFD5D1DF)
            val warnLine = "高光 ≥1023：${fmtRawPct(data.clippedPct)}%" +
                if (clipped > 0L) " · $clipped 点" else " · 无溢出"
            val zeroLine = "零值：${data.zeros} 点 · 连续maxRun=${data.maxRun} · <黑64：${fmtRawPct(data.belowBlackPct)}%"
            Column(
                Modifier.onSizeChanged { sz -> measuredW = sz.width; measuredH = sz.height }
                    .width((192f * u).dp).clip(shape).background(Color(0xE018181D))
                    .border(1.dp, Color.White.copy(alpha = .12f), shape)
                    .pointerInput(seq) { detectTapGestures { dismissedSeq = seq } }
                    .semantics {
                        contentDescription = "真 RAW 统计：过曝 ${fmtRawPct(data.clippedPct)}%，零值 ${data.zeros}，最大连续零 ${data.maxRun}；轻点收起"
                    }
                    .padding(horizontal = (8f * u).dp, vertical = (4f * u).dp),
                verticalArrangement = Arrangement.spacedBy((2f * u).dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "真 RAW · 10-bit Bayer",
                        color = Color(0xFFD9D3E3),
                        style = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = (9f * u).sp, lineHeight = (11f * u).sp, letterSpacing = (.035f * 9f * u).sp),
                    )
                    Text(
                        "轻点收起",
                        color = Color(0xFFD9D3E3).copy(alpha = .62f),
                        style = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = (8.5f * u).sp, lineHeight = (10f * u).sp),
                    )
                }
                RawStatsChart(data, unit)
                Text(warnLine, color = warnColor, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = (10f * u).sp, lineHeight = (12.2f * u).sp).tabularNums())
                Text(zeroLine, color = zeroColor, maxLines = 1, softWrap = false, style = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Serif, fontSize = (8.0f * u).sp, lineHeight = (12.2f * u).sp, letterSpacing = (-.012f * 8.0f * u).sp).tabularNums())
            }
        }
    }
}

private fun Modifier.clickableSafe(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
