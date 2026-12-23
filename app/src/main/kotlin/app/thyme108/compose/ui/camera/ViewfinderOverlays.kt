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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val VfWhite = Color(0xFFF5F5F7)
private val VfGreen = Color(0xFF8FE3A7)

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
        // Wait for this tap's AF trigger to go pending -> settle/lock (max 1.2s), then let
        // the matrix linger 1000ms (inside the required 0.9-1.1s window) and fade out.
        val startedAt = System.nanoTime()
        var sawPending = false
        while (isActive) {
            val cur = latestState
            if (cur.afPending) sawPending = true
            if (sawPending && !cur.afPending) {
                focusLocked = cur.afState == 2 || cur.afState == 4
                break
            }
            if ((System.nanoTime() - startedAt) / 1_000_000L > 1200L) {
                focusLocked = cur.afState == 2 || cur.afState == 4
                break
            }
            delay(16L)
        }
        delay(1000L)
        focusVisible = false
    }

    Box(Modifier.fillMaxSize()) {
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
        if (state.falseColorEnabled) FalseColorLegend(unit)
        if (state.grayProbePending) GraySampleFrame(state.grayFramesDone, state.grayFramesTarget)
        if (state.handshakeWarningEnabled && state.gyroWarn) HandshakeWarning()
        if (state.independentAeEnabled) AeReticle(state.independentAeNx, state.independentAeNy, onAeDrag, onAeCommit)
        // v0.9.36: a transient matrix at the actual tap point, never a centre reticle.
        if (focusPoint != null) FocusMatrixReticle(focusPoint!!, focusVisible, focusLocked, focusScale.value)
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
        if (grid == 1) {
            listOf(1f / 3f, 2f / 3f).forEach { f ->
                drawLine(c, Offset(size.width * f, 0f), Offset(size.width * f, size.height), sw)
                drawLine(c, Offset(0f, size.height * f), Offset(size.width, size.height * f), sw)
            }
        } else {
            // golden-section-like thirds used by v0.9.36 黄金 grid
            listOf(.382f, .618f).forEach { f ->
                drawLine(c, Offset(size.width * f, 0f), Offset(size.width * f, size.height), sw)
                drawLine(c, Offset(0f, size.height * f), Offset(size.width, size.height * f), sw)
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

@Composable
private fun BoxScope.FalseColorLegend(unit: Dp) {
    val steps = listOf("<5%" to Color(0xFF6A3FD1), "5–18%" to Color(0xFF3AA7FF), "38–46%" to Color(0xFF2BCB73), "54–66%" to Color(0xFFFF91A6), "80–94%" to Color(0xFFFFC928), "≥95%" to Color(0xFFFF2D2D))
    Column(Modifier.align(Alignment.TopStart).padding(top = 6.dp, start = 6.dp).background(Color(0xCC101014), RoundedCornerShape(8.dp)).padding(6.dp)) {
        Text("FALSE COLOR · IRE", color = VfWhite, fontSize = 8.sp)
        Row { steps.forEach { (s, c) -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.width(20.dp).height(7.dp).background(c)); Text(s, color = VfWhite, fontSize = 6.sp) } } }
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

@Composable
private fun BoxScope.HandshakeWarning() {
    Box(Modifier.align(Alignment.TopStart).padding(top = 76.dp, start = 10.dp).background(Color(0xCC16161A), RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text("慢门 · 握稳", color = VfWhite, fontSize = 11.sp)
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

/** Bottom-centre capture status pill; single-line ellipsis, four-way anchored like v0.9.30. */
@Composable
fun CaptureStatus(state: CameraState, unit: Dp) {
    // v0.9.36 has ONE hint: while the raw-stack marker is visible (armed, not active) the
    // legacy long status line is the same sentence and must not be painted a second time.
    val stackDuplicate = !state.rawComputeActive &&
        (state.rawComputeMode.startsWith("stack") || state.rawComputeMode.startsWith("hdr")) &&
        state.status.startsWith("此模式请使用静止机位拍摄")
    if (stackDuplicate) return
    val active = state.busy || state.status.isNotEmpty()
    if (!active) return
    val u = unit.value
    val deg = ((state.rotation % 360) + 360) % 360
    val dx: Float; val dy: Float; val angle: Float
    when (deg) {
        90 -> { dx = -145.333f; dy = 0f; angle = -90f }
        180 -> { dx = 0f; dy = -145.333f; angle = 180f }
        270 -> { dx = 145.333f; dy = 0f; angle = 90f }
        else -> { dx = 0f; dy = 145.333f; angle = 0f }
    }
    val shape = RoundedCornerShape((15f * u).dp)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.Center).offset(x = (dx * u).dp, y = (dy * u).dp).graphicsLayer { rotationZ = angle },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = state.status.ifEmpty { if (state.busy) "拍摄中…" else "" },
                color = MaterialTheme.colorScheme.primary,
                fontSize = (11.5f * u).sp,
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .78f), shape)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .32f), shape)
                    .padding(horizontal = (12f * u).dp, vertical = (4f * u).dp),
            )
        }
    }
}

@Composable
fun PreviewHint(text: String, visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible && text.isNotEmpty(),
        modifier = modifier,
        enter = fadeIn(animationSpec = ThymeSlowEffectsSpring) + slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it / 3 },
        exit = fadeOut(animationSpec = ThymeSlowEffectsSpring) + slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it / 3 },
    ) {
        Text(text, color = VfWhite, fontSize = 12.sp, modifier = Modifier.background(Color(0xCC16161A), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@Composable
fun BoxScope.RawStatsToast(rawStatsJson: String?, visible: Boolean) {
    AnimatedVisibility(
        visible = visible && !rawStatsJson.isNullOrBlank(),
        modifier = Modifier.align(Alignment.TopStart),
        enter = fadeIn(animationSpec = ThymeSlowEffectsSpring) + slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it / 2 },
        exit = fadeOut(animationSpec = ThymeSlowEffectsSpring) + slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it / 2 },
    ) {
        Box(Modifier.padding(top = 150.dp, start = 8.dp).background(Color(0xCC101014), RoundedCornerShape(10.dp)).padding(8.dp)) {
            Text("真 RAW · 10-bit Bayer · 轻点收起", color = VfWhite, fontSize = 10.sp)
        }
    }
}

private fun Modifier.clickableSafe(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
