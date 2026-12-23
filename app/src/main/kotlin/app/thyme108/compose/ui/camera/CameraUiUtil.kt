package app.thyme108.compose.ui.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring

/** v0.9.36 layout is authored at a 430 px-wide design viewport. All geometry is a multiple of u. */
const val CAMERA_DESIGN_W = 430f
const val CAMERA_TOP_BAR_H = 48f
const val CAMERA_VIEWFINDER_H = 573.333f

/** Shortest-path rotation for the whole Compose camera chrome (90/180/270 synthetic UI rotation). */
@Composable
fun rememberShortestRotation(rotation: Int): Float {
    val norm = when (((rotation % 360) + 360) % 360) {
        90 -> -90f
        180 -> 180f
        270 -> 90f
        else -> 0f
    }
    var target by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(norm) {
        var d = norm - target
        while (d > 180f) d -= 360f
        while (d < -180f) d += 360f
        target += d
    }
    val a by animateFloatAsState(targetValue = target, animationSpec = ThymeSlowSpatialSpring, label = "cameraRotation")
    return a
}

/** Block pinch-zoom and outer drag without blocking single-touch child clicks. */
fun Modifier.lockViewport(): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                if (e.changes.count { it.pressed } > 1) e.changes.forEach { it.consume() }
            }
        }
    }
    .nestedScroll(object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = available
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    })

fun formatShutterNs(ns: Long): String = when {
    ns <= 0L -> "AUTO"
    ns >= 1_000_000_000L -> String.format("%.1fs", ns / 1_000_000_000.0)
    ns >= 1_000_000L -> String.format("%.1fms", ns / 1_000_000.0)
    else -> "1/${(1_000_000_000.0 / ns).toInt()}s"
}

fun flashLabel(mode: Int): String = when (mode and 3) { 0 -> "关"; 1 -> "自动"; 2 -> "单闪"; else -> "常亮" }
fun meterLabel(mode: Int): String = when (mode) { 0 -> "平均"; 1 -> "中央重点"; else -> "点测" }
fun histLabel(mode: Int): String = when (mode) { 0 -> "HISTOGRAM"; 1 -> "RGB HIST"; else -> "WAVEFORM" }
fun gridLabel(grid: Int): String = when (grid) { 0 -> "关"; 1 -> "三分"; else -> "黄金" }
