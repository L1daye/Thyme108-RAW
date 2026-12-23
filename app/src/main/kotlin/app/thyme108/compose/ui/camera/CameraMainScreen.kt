package app.thyme108.compose.ui.camera

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.settings.SettingsPage
import app.thyme108.compose.ui.settings.SettingsScreen
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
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
 *
 * Phase 4.5 adds the M3E expressive/slow motion shell: every overlay enters/exits with the
 * exported ThymeSlowSpatialSpring / ThymeSlowEffectsSpring tokens (never hard cuts).
 * The cold-start splash is a separate Java View block and never uses these tokens.
 */
@Composable
fun CameraMainScreen(activity: ComposeCameraActivity, palette: ThymePalette, onPalette: (ThymePalette) -> Unit) {
    var state by remember { mutableStateOf(CameraState.fromSnapshotJson(activity.pollSnapshotJson())) }
    var hist by remember { mutableStateOf<ImageBitmap?>(null) }
    var rawStatsJson by remember { mutableStateOf("") }
    var thumbnail by remember { mutableStateOf<ImageBitmap?>(null) }
    var drawerOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsStartPage by remember { mutableStateOf(SettingsPage.CAMERA) }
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

    // Phase 4.5: Compose overlay visibility joins the 150ms splashPlate avoidance fade.
    val splashBlockReasons = buildList {
        if (drawerOpen) add("drawer")
        if (settingsOpen) add("settings")
        if (rawMenuOpen) add("rawMenu")
        if (state.aebActive) add("aebHud")
    }.joinToString(",")
    LaunchedEffect(drawerOpen, settingsOpen, rawMenuOpen, state.aebActive) {
        activity.setSplashUiBlocked(splashBlockReasons.isNotEmpty(), splashBlockReasons)
    }
    DisposableEffect(Unit) { onDispose { activity.setSplashUiBlocked(false, "") } }

    // Back closing order: settings -> drawer -> raw menu -> ruler.
    BackHandler(enabled = settingsOpen || drawerOpen || rawMenuOpen || rulerKind != null) {
        when {
            settingsOpen -> settingsOpen = false
            drawerOpen -> drawerOpen = false
            rawMenuOpen -> rawMenuOpen = false
            rulerKind != null -> rulerKind = null
        }
    }

    // Subtle alpha/scale push-back of the camera under the settings page (slow springs).
    val camAlpha by animateFloatAsState(if (settingsOpen) .70f else 1f, ThymeSlowEffectsSpring, label = "cameraUnderSettingsAlpha")
    val camScale by animateFloatAsState(if (settingsOpen) .96f else 1f, ThymeSlowSpatialSpring, label = "cameraUnderSettingsScale")

    // Hotfix v0.4.2: the viewfinder must stay fully transparent so the legacy previewView
    // (and the analysisView above it) shows through.  Only the two system-bar strips get
    // their own surfaceContainerLow bed; never paint the viewfinder band.
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    val navigationBarBottomPx = WindowInsets.navigationBars.getBottom(density)

    Box(Modifier.fillMaxSize()) {
        if (statusBarTopPx > 0) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(with(density) { statusBarTopPx.toDp() })
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            )
        }
        if (navigationBarBottomPx > 0) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(with(density) { navigationBarBottomPx.toDp() })
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
            )
        }
    // lockViewport() installs a full-consume nestedScroll that intentionally blocks the
    // viewfinder from scrolling — but the settings pages need real LazyColumn scroll.
    // While settings are open the lock is lifted so the two page lists can scroll.
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().then(if (settingsOpen) Modifier else Modifier.lockViewport())) {
        val unit = maxWidth / 430f
        val u = unit.value
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = camAlpha; scaleX = camScale; scaleY = camScale }) {
            Box(Modifier.fillMaxWidth().height((48f * u).dp).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                CameraTopBar(state, { activity.flash(); hint = "闪光灯 · ${flashLabel(state.flashMode)}" }, { activity.meter(); hint = "测光 · ${meterLabel(state.metering)}" }, { drawerOpen = !drawerOpen }, unit, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxWidth().height((573.333f * u).dp).background(Color.Transparent)) {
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
                val rdeg = ((state.rotation % 360) + 360) % 360
                val menuPlacement = when (rdeg) {
                    90 -> UiPlacement(8f, 28f, -90f)
                    180 -> UiPlacement(125f, 114f, 180f)
                    270 -> UiPlacement(8f, 28f, 90f)
                    else -> UiPlacement(125f, 114f, 0f)
                }
                val rawOrigin = when (rdeg) {
                    90 -> TransformOrigin(1f, 1f)
                    180 -> TransformOrigin(1f, 1f)
                    270 -> TransformOrigin(0f, 0f)
                    else -> TransformOrigin(1f, 0f) // top-right anchor before rotation
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = rawMenuOpen,
                    enter = scaleIn(animationSpec = ThymeSlowSpatialSpring, initialScale = .86f, transformOrigin = rawOrigin) + fadeIn(ThymeSlowEffectsSpring),
                    exit = scaleOut(animationSpec = ThymeSlowSpatialSpring, targetScale = .86f, transformOrigin = rawOrigin) + fadeOut(ThymeSlowEffectsSpring),
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    RawQuickMenu(
                        state, unit,
                        onDismiss = { rawMenuOpen = false },
                        onMode = { mode, frames -> activity.rawComputeConfig(mode, frames) },
                        onStop = { activity.rawComputeCancel() },
                        modifier = Modifier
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
                androidx.compose.animation.AnimatedVisibility(
                    visible = rulerKind != null,
                    enter = expandVertically(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntSize>(), expandFrom = Alignment.Top) +
                        slideInVertically(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { it / 4 } +
                        fadeIn(ThymeSlowEffectsSpring),
                    exit = shrinkVertically(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntSize>(), shrinkTowards = Alignment.Top) +
                        slideOutVertically(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { it / 4 } +
                        fadeOut(ThymeSlowEffectsSpring),
                    modifier = Modifier.align(Alignment.TopStart).offset(y = (82f * u).dp),
                ) {
                    AnimatedContent(
                        targetState = rulerKind ?: "",
                        transitionSpec = {
                            (slideInHorizontally(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { it / 4 } + fadeIn(ThymeSlowEffectsSpring)) togetherWith
                                (slideOutHorizontally(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { -it / 4 } + fadeOut(ThymeSlowEffectsSpring))
                        },
                        label = "rulerKindSwitch",
                    ) { kind ->
                        if (kind.isNotEmpty()) ParamRuler(state, kind, activity, unit)
                    }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInVertically(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { -it } + fadeIn(ThymeSlowEffectsSpring),
            exit = slideOutVertically(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { -it } + fadeOut(ThymeSlowEffectsSpring),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            ToolsDrawer(true, state, activity, unit, onDismiss = { drawerOpen = false }, onOpenSettings = { page -> drawerOpen = false; settingsStartPage = page; settingsOpen = true })
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = settingsOpen,
            enter = slideInHorizontally(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { it } + fadeIn(ThymeSlowEffectsSpring),
            exit = slideOutHorizontally(animationSpec = ThymeMotionTokens.slowSpatialSpring<IntOffset>()) { it } + fadeOut(ThymeSlowEffectsSpring),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            SettingsScreen(activity, state, settingsStartPage, palette, onPalette, onClose = { settingsOpen = false })
        }
    }
    }
    if (hint.isNotEmpty()) {
        LaunchedEffect(hint) { delay(1800L); if (hint.isNotEmpty()) hint = "" }
    }
}
