package app.thyme108.compose.ui.camera

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
 * Phase 3.5 full native Compose main viewfinder screen.
 *
 * Layout is derived from the v0.9.36 430 x 932 design frame: top bar 48 / viewfinder 573.333 /
 * controls 310.667.  All geometry is a multiple of `unit = maxWidth / 430` so a 392.7dp-wide
 * phone (density 440) matches the reference screenshot pixel-for-pixel after scaling.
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

    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().lockViewport()) {
        val unit = maxWidth / 430f
        val u = unit.value
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            Box(Modifier.fillMaxWidth().height((48f * u).dp).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                CameraTopBar(state, { activity.flash(); hint = "闪光灯 · ${flashLabel(state.flashMode)}" }, { activity.meter(); hint = "测光 · ${meterLabel(state.metering)}" }, { drawerOpen = !drawerOpen }, unit, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxWidth().height((573.333f * u).dp).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
                ViewfinderOverlays(
                    state, unit,
                    onAeDrag = { nx, ny -> activity.aePoint(nx, ny) },
                    onAeCommit = { activity.aeCommit() },
                    onCancelCountdown = { activity.setting("countdown", "0") },
                    onCancelAeb = { activity.aebCancel() },
                    onCancelTripod = { activity.tripodCancel() },
                    hideRawStackMarker = rawMenuOpen,
                )
                LevelOverlay(state, unit, onHaptic = { activity.hapticDial(0) })
                HistogramCard(
                    state, hist, unit, state.rotation,
                    onClick = { activity.histNext() },
                    modifier = Modifier.align(Alignment.TopStart),
                )
                RawBadge(
                    unit, state.rotation, rawMenuOpen,
                    onClick = { rawMenuOpen = !rawMenuOpen },
                    modifier = Modifier.align(Alignment.TopStart),
                )
                if (rawMenuOpen) {
                    val rdeg = ((state.rotation % 360) + 360) % 360
                    val menuPlacement = when (rdeg) {
                        90 -> UiPlacement(8f, 28f, -90f)
                        180 -> UiPlacement(125f, 114f, 180f)
                        270 -> UiPlacement(8f, 28f, 90f)
                        else -> UiPlacement(125f, 114f, 0f)
                    }
                    RawQuickMenu(
                        state, unit,
                        onDismiss = { rawMenuOpen = false },
                        onMode = { mode, frames -> activity.rawComputeConfig(mode, frames) },
                        onStop = { activity.rawComputeCancel() },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset(x = (menuPlacement.x * u).dp, y = (menuPlacement.y * u).dp)
                            .graphicsLayer { rotationZ = menuPlacement.angle },
                    )
                }
                PreviewHint(hint, hint.isNotEmpty(), Modifier.align(Alignment.BottomCenter).padding(bottom = (10f * u).dp))
                RawStatsToast(rawStatsJson, state.rawStatsSeq > 0)
            }
            Box(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                BottomControls(state, activity, thumbnail, unit, rulerKind) { kind ->
                    rulerKind = if (rulerKind == kind) null else kind
                }
                if (rulerKind != null) {
                    ParamRuler(
                        state, rulerKind!!, activity, unit,
                        modifier = Modifier.align(Alignment.TopStart).offset(y = (82f * u).dp),
                    )
                }
            }
        }
        if (drawerOpen) ToolsDrawer(true, state, activity, unit, onDismiss = { drawerOpen = false }, onOpenSettings = { drawerOpen = false; settingsOpen = true })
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
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
        ) {
            Text("设置", fontSize = 24.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            // This sentence appears exactly once (Phase 3 had it twice).
            Text("完整双分页设置页将在 Phase 4 提供", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(18.dp))
            Text("主题配色（可临时切换验收）", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            ThymePalettes.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { p ->
                        val selected = p == palette
                        val shape = RoundedCornerShape(14.dp)
                        Row(
                            Modifier.weight(1f).height(46.dp)
                                .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer, shape)
                                .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f), shape)
                                .clickable { onPalette(p) }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(18.dp).background(p.seed, CircleShape))
                            Spacer(Modifier.size(6.dp))
                            Text(p.label, fontSize = 13.sp, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Serif)
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("共 6 套深色主题 · 点击即可即时切换", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
