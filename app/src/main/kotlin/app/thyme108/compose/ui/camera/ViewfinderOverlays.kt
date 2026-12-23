package app.thyme108.compose.ui.camera

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.tabularNums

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
) {
    Box(Modifier.fillMaxSize()) {
        if (state.grid != 0) GridOverlay(state.grid)
        CropFrame(state.cropAspect)
        if (state.falseColorEnabled) FalseColorLegend(unit)
        if (state.grayProbePending) GraySampleFrame(state.grayFramesDone, state.grayFramesTarget)
        if (state.handshakeWarningEnabled && state.gyroWarn) HandshakeWarning()
        if (state.independentAeEnabled) AeReticle(state.independentAeNx, state.independentAeNy, onAeDrag, onAeCommit)
        if (state.afPending || (state.afState == 1 || state.afState == 2)) FocusReticle(unit)
        if (state.aebArmed) AebMarker(state.aebStepEv)
        RawStackMarker(state, unit)
        if (state.aebActive) AebHud(state, unit, onCancelAeb)
        if (state.countdownRunning) CountdownOverlay(state.countdownRemaining, unit, onCancelCountdown)
        if (state.tripodWaitingStable) TripodWait(state.tripodWaitElapsedMs, state.tripodWaitTimeoutMs, unit, onCancelTripod)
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
private fun FocusReticle(unit: Dp) {
    Canvas(Modifier.fillMaxSize()) {
        val c = Offset(size.width / 2f, size.height / 2f); val r = 28.dp.toPx(); val sw = 2.dp.toPx(); val a = 8.dp.toPx()
        listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEach { (sx, sy) ->
            val x = c.x + sx * r; val y = c.y + sy * r
            drawLine(VfWhite, Offset(x, y), Offset(x - sx * a, y), sw); drawLine(VfWhite, Offset(x, y), Offset(x, y - sy * a), sw)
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
 * Native centre-anchored raw stack marker. Its centre stays at design (215, 141.333) and the
 * whole text rotates with the four-way preview. Away from top-right hist / RAW: DNG / level plate.
 */
@Composable
fun RawStackMarker(state: CameraState, unit: Dp) {
    val rc = state.rawComputeMode
    if (!(rc.startsWith("stack") || rc.startsWith("hdr")) || state.rawComputeActive) return
    val rot = rememberShortestRotation(state.rotation)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = "此模式请使用静止机位拍摄",
            color = Color(0xFF1E1602),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier
                .offset(y = (-145).dp)
                .background(Color(0xFFF5BE00), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 7.dp)
                .then(Modifier),
        )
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
        Text("$remaining", Modifier.align(Alignment.Center), color = VfWhite, fontSize = 112.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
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

/** Bottom-centre capture status pill; single-line ellipsis, rotation-aware, fades after its class lifetime. */
@Composable
fun CaptureStatus(state: CameraState, unit: Dp) {
    val active = state.busy || state.status.isNotEmpty()
    AnimatedVisibility(visible = active) {
        val rot = rememberShortestRotation(state.rotation)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Text(
                text = state.status.ifEmpty { if (state.busy) "拍摄中…" else "" },
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(bottom = (141.333f * (unit.value / 1f)).dp.coerceAtLeast(0.dp) / 1f)
                    .background(Color(0xCC16161A), RoundedCornerShape(15.dp))
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .then(Modifier),
            )
        }
    }
}

@Composable
fun PreviewHint(text: String, visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = visible && text.isNotEmpty(), modifier = modifier) {
        Text(text, color = VfWhite, fontSize = 12.sp, modifier = Modifier.background(Color(0xCC16161A), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@Composable
fun BoxScope.RawStatsToast(rawStatsJson: String?, visible: Boolean) {
    if (!visible || rawStatsJson.isNullOrBlank()) return
    Box(Modifier.align(Alignment.TopStart).padding(top = 150.dp, start = 8.dp).background(Color(0xCC101014), RoundedCornerShape(10.dp)).padding(8.dp)) {
        Text("真 RAW · 10-bit Bayer · 轻点收起", color = VfWhite, fontSize = 10.sp)
    }
}

private fun Modifier.clickableSafe(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
