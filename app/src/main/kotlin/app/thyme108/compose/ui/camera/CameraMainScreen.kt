package app.thyme108.compose.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymePalettes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Phase 3 full native Compose main viewfinder screen.
 *
 * Replaces the Phase 2 minimal validation strip. All layout follows the 430 x 932 design
 * proportions of v0.9.36; state comes from CameraBridge.poll() every 80ms, with histogram,
 * rawStats and the thumbnail refreshed asynchronously (never on the UI thread).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraMainScreen(activity: ComposeCameraActivity, palette: ThymePalette, onPalette: (ThymePalette) -> Unit) {
    var state by remember { mutableStateOf(CameraState.fromSnapshotJson(activity.pollSnapshotJson())) }
    var hist by remember { mutableStateOf<ImageBitmap?>(null) }
    var rawStatsJson by remember { mutableStateOf("") }
    var thumbnail by remember { mutableStateOf<ImageBitmap?>(null) }
    var drawerOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var rawMenuOpen by remember { mutableStateOf(false) }
    var rulerKind by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf("") }

    LaunchedEffect(activity) {
        while (isActive) {
            state = CameraState.fromSnapshotJson(activity.pollSnapshotJson())
            delay(80L)
        }
    }
    LaunchedEffect(activity) {
        while (isActive) {
            hist = withContext(Dispatchers.Default) { decodeHistogramImage(activity.histogramJson()) }
            rawStatsJson = activity.rawStatsJson()
            delay(220L)
        }
    }
    LaunchedEffect(activity) {
        while (isActive) {
            val b = withContext(Dispatchers.Default) { activity.thumbnailBitmap() }
            if (b != null) thumbnail = b.asImageBitmap()
            delay(1000L)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().lockViewport()) {
        val unit = maxWidth / 430f
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height((48f * unit.value).dp)) {
                CameraTopBar(state, { activity.flash(); hint = "闪光灯 · ${flashLabel(state.flashMode)}" }, { activity.meter(); hint = "测光 · ${meterLabel(state.metering)}" }, { drawerOpen = !drawerOpen }, unit, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxWidth().height((573.333f * unit.value).dp)) {
                ViewfinderOverlays(
                    state, unit,
                    onAeDrag = { nx, ny -> activity.aePoint(nx, ny) },
                    onAeCommit = { activity.aeCommit() },
                    onCancelCountdown = { activity.setting("countdown", "0") },
                    onCancelAeb = { activity.aebCancel() },
                    onCancelTripod = { activity.tripodCancel() },
                )
                HistogramCard(state, hist, onClick = { activity.histNext() }, modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 4.dp))
                RawBadge(onClick = { rawMenuOpen = !rawMenuOpen }, modifier = Modifier.align(Alignment.TopEnd).padding(top = 76.dp, end = 5.dp))
                if (rawMenuOpen) Box(Modifier.align(Alignment.TopEnd).padding(top = 112.dp, end = 4.dp)) {
                    RawQuickMenu(state, onDismiss = { rawMenuOpen = false }, onMode = { mode, frames -> activity.rawComputeConfig(mode, frames) }, onStop = { activity.rawComputeCancel() })
                }
                LevelOverlay(state, onHaptic = { activity.hapticDial(0) })
                PreviewHint(hint, hint.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp))
                RawStatsToast(rawStatsJson, state.rawStatsSeq > 0)
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                BottomControls(state, activity, onSlotClick = { kind -> rulerKind = if (rulerKind == kind) null else kind })
                if (rulerKind != null) {
                    val k = rulerKind!!
                    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 82.dp)) { ParamRuler(state, k, activity, onClose = { rulerKind = null }) }
                }
            }
        }
        if (drawerOpen) ToolsDrawer(true, state, activity, onDismiss = { drawerOpen = false }, onOpenSettings = { drawerOpen = false; settingsOpen = true })
        if (settingsOpen) SettingsPlaceholderSheet(onDismiss = { settingsOpen = false }, palette, onPalette)
    }
    if (hint.isNotEmpty()) {
        LaunchedEffect(hint) { delay(1800L); if (hint.isNotEmpty()) hint = "" }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPlaceholderSheet(onDismiss: () -> Unit, palette: ThymePalette, onPalette: (ThymePalette) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Text("设置", fontSize = 24.sp)
            Text("完整双分页设置页将在 Phase 4 提供", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("主题配色（可临时切换验收）", fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            ThymePalettes.chunked(3).forEach { row ->
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    row.forEach { p -> Text(p.label, color = if (p == palette) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(10.dp).then(Modifier).clickableSafe { onPalette(p) }) }
                }
            }
            Text("完整双分页设置页将在 Phase 4 提供", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun Modifier.clickableSafe(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
