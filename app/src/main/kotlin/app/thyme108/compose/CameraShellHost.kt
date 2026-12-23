@file:JvmName("CameraShellHostKt")

package app.thyme108.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.bridge.CameraState
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.ui.theme.ThymeTheme
import app.thyme108.compose.ui.theme.tabularNums
import kotlinx.coroutines.delay

/**
 * Phase 2 minimal transparent Compose camera shell.
 *
 * Mounted in the legacyRoot FrameLayout *above* the real TextureView + analysisView. It adds
 * only the validation chrome: top bar (flash / metering / state badge / RAW: DNG), a live
 * CameraState readout strip, M/A toggle, shutter and thumbnail buttons.
 */
@Composable
fun CameraShell(activity: ComposeCameraActivity) {
    var ui by remember { mutableStateOf(CameraUiState()) }

    LaunchedEffect(activity) {
        while (true) {
            ui = CameraUiState.fromSnapshot(activity.pollSnapshotJson())
            delay(120L)
        }
    }

    Box(modifier = Modifier.fillMaxSize().lockViewport()) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShellPill("闪光灯 FLASH") { activity.flash() }
            Spacer(Modifier.width(8.dp))
            ShellPill("测光 METER") { activity.meter() }
            Spacer(Modifier.weight(1f))
            Text(
                text = "Compose v0.2.0 · rot ${ui.rotation}",
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                color = Color.White,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "RAW: DNG",
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                color = Color(0xFFFFD18C),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xA6000000))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "WB ${ui.wb} / F ${ui.f} / S ${ui.shutter} / ISO ${ui.iso} / EV ${ui.evUnits}",
                style = MaterialTheme.typography.labelSmall.tabularNums().copy(fontSize = 10.sp),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "histMode ${ui.histMode} / level ${ui.level}",
                style = MaterialTheme.typography.labelSmall.tabularNums().copy(fontSize = 10.sp),
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShellPill("M/A") { activity.master() }
                    ShellPill("缩略图 THUMB") { activity.thumbnail() }
                }
                Surface(
                    onClick = { activity.shutter() },
                    modifier = Modifier.size(64.dp).border(2.dp, Color.White, CircleShape),
                    shape = CircleShape,
                    color = Color.White,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("快门", color = Color.Black, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

private data class CameraUiState(
    val rotation: Int = 0,
    val wb: String = "—",
    val f: String = "—",
    val shutter: String = "—",
    val iso: String = "—",
    val evUnits: Int = 0,
    val histMode: Int = 0,
    val level: String = "OFF",
) {
    companion object {
        fun fromSnapshot(json: String): CameraUiState = runCatching {
            val s = CameraState.fromSnapshotJson(json)
            val wb = if (s.whiteBalance.wbAuto) "AUTO ${s.whiteBalance.wbTempK}K" else "${s.whiteBalance.wbMode} ${s.whiteBalance.wbTempK}K"
            CameraUiState(
                rotation = s.rotation,
                wb = wb,
                f = String.format("%.2fD", s.focus.fDiopter),
                shutter = formatShutter(s.shutter.actualExpNs),
                iso = s.iso.actualIso.toString(),
                evUnits = s.exposure.evUnits,
                histMode = s.histogram.histMode,
                level = if (s.level.levelEnabled) "ON ${s.level.levelStyle}" else "OFF",
            )
        }.getOrDefault(CameraUiState())

        private fun formatShutter(ns: Long): String = when {
            ns <= 0L -> "—"
            ns >= 1_000_000L -> String.format("%.1fms", ns / 1_000_000.0)
            else -> String.format("1/%.0fs", 1_000_000_000.0 / ns)
        }
    }
}

@Composable
private fun ShellPill(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color(0x99000000),
        contentColor = Color.White,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelSmall.tabularNums(),
        )
    }
}

private fun Modifier.lockViewport(): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } > 1) {
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }
    .nestedScroll(object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = available
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    })

/** Java entry point used by ComposeCameraActivity after it has set the view-tree owners. */
fun setCameraShell(view: ComposeView, activity: ComposeCameraActivity) {
    view.setContent {
        ThymeTheme(palette = app.thyme108.compose.ui.theme.ThymePalettes.last()) {
            CameraShell(activity)
        }
    }
}
