package app.thyme108.compose.ui.camera

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.review.QuickReviewUi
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
    var loupeRequested by remember { mutableStateOf(activity.loupeRequested()) }
    var hint by remember { mutableStateOf("") }
    var filterStripExpanded by remember { mutableStateOf(false) }
    var captureOutcomeHold by remember { mutableStateOf(false) }

    // Snapshot work stays OFF the main thread. The compact UI fingerprint ignores diagnostic
    // counters (previewFrames / analyzerMs / histSeq / levelGx/y/z ...), so state changes only
    // when a field the UI actually renders changes — no more 80 ms full-screen recomposition.
    LaunchedEffect(activity) {
        var lastFingerprint = state.uiFingerprint()
        while (isActive) {
            val next = withContext(Dispatchers.Default) {
                CameraState.fromSnapshotJson(activity.pollSnapshotJson())
            }
            val fp = next.uiFingerprint()
            if (fp != lastFingerprint) {
                lastFingerprint = fp
                state = next
            }
            delay(if (isCaptureActive(next)) 120L else 500L)
        }
    }
    // Histogram: one decode only when its sequence changes, off-main and only while the screen
    // is visible. The old 220 ms unconditional decode reallocated a 96x40 bitmap every tick.
    LaunchedEffect(activity, settingsOpen) {
        if (settingsOpen) return@LaunchedEffect
        var lastSeq = state.histSeq.toInt()
        while (isActive) {
            val seq = withContext(Dispatchers.Default) { activity.histogramSeq() }
            if (seq != lastSeq) {
                val img = withContext(Dispatchers.Default) { decodeHistogramImage(activity.histogramJson()) }
                hist = img
                lastSeq = seq
            }
            delay(200L)
        }
    }
    // Thumbnail only changes on a new saved capture (sequence/media id); never re-decode every s.
    LaunchedEffect(activity, state.captureSavedSeq, state.latestMediaId, state.thumbRefreshSeq) {
        val b = withContext(Dispatchers.Default) { activity.thumbnailBitmap() }
        if (b != null) thumbnail = b.asImageBitmap()
    }
    // Raw stats is a pull-on-new-seq payload, not a 220 ms hot loop.
    LaunchedEffect(state.rawStatsSeq) {
        if (state.rawStatsSeq > 0) rawStatsJson = withContext(Dispatchers.Default) { activity.rawStatsJson() }
    }
    LaunchedEffect(state.peaking, state.zebra, state.falseColorEnabled) {
        activity.invalidateAnalysisOverlay()
    }

    // Splash plate avoidance: only overlays that really cover the bottom Thyme wordmark.
    // ToolsDrawer and RawQuickMenu are top-area only and must never fade the bottom Thyme.
    val splashBlockReasons = buildList {
        if (settingsOpen) add("settings")
        if (state.aebActive) add("aebHud")
        // QuickReview's morph keeps the plate hidden through the whole reverse shrink,
        // even after the Java session flag has already been cleared by dismiss().
        if (QuickReviewUi.morphSplashBlocking) add("quickReviewMorph")
    }.joinToString(",")
    LaunchedEffect(settingsOpen, state.aebActive, QuickReviewUi.morphSplashBlocking) {
        activity.setSplashUiBlocked(splashBlockReasons.isNotEmpty(), splashBlockReasons)
    }
    DisposableEffect(Unit) { onDispose { activity.setSplashUiBlocked(false, "") } }

    // Batch B filter strip is a zero-extra-work opt-in consumer. Native sampling is enabled only
    // while the strip is actually expanded; every close/pause/dispose path tears it down.
    val monoRawActive = state.rawMonoActive
    LaunchedEffect(filterStripExpanded, monoRawActive) { activity.setFilterStripActive(filterStripExpanded && !monoRawActive) }
    DisposableEffect(Unit) { onDispose { activity.setFilterStripActive(false) } }
    LaunchedEffect(monoRawActive) { if (monoRawActive && filterStripExpanded) filterStripExpanded = false }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) filterStripExpanded = false
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(drawerOpen, settingsOpen) {
        if (drawerOpen || settingsOpen) filterStripExpanded = false
    }
    LaunchedEffect(state.status, state.captureSavedSeq) {
        if (isCaptureOutcomeStatus(state.status)) {
            captureOutcomeHold = true
            delay(2000L)
            captureOutcomeHold = false
        } else if (!isCaptureActive(state)) {
            captureOutcomeHold = false
        }
    }
    val captureCollision = isCaptureActive(state) || captureOutcomeHold
    // The filter strip now keeps one fixed bottom-right framebuffer seat in every pose.
    // Rotated diagnostic overlays that would share that pocket collapse the expanded strip
    // (the circular button itself remains clear of them); rot90 RawStatsToast is suppressed.
    val falseColorStripCollision = state.falseColorEnabled && normalizedRotation(state.rotation) != 0
    LaunchedEffect(captureCollision, falseColorStripCollision) {
        if ((captureCollision || falseColorStripCollision) && filterStripExpanded) filterStripExpanded = false
    }

    // Back closing order: filter strip -> settings -> drawer -> raw menu -> ruler.
    BackHandler(enabled = filterStripExpanded || settingsOpen || drawerOpen || rawMenuOpen || rulerKind != null) {
        when {
            filterStripExpanded -> filterStripExpanded = false
            settingsOpen -> settingsOpen = false
            drawerOpen -> drawerOpen = false
            rawMenuOpen -> rawMenuOpen = false
            rulerKind != null -> rulerKind = null
        }
    }
    // Switching into both-manual while the EV ruler is open must collapse it immediately.
    LaunchedEffect(state.isoManual, state.shutterManual) {
        if (state.isoManual && state.shutterManual && rulerKind == "ev") rulerKind = null
    }
    // MF loupe request is owned by native activity; listener mirrors immediate on/off for composition.
    DisposableEffect(activity) {
        activity.setLoupeStateListener { loupeRequested = activity.loupeRequested() }
        loupeRequested = activity.loupeRequested()
        onDispose {
            activity.setLoupeStateListener(null)
            activity.loupe("0")
        }
    }
    // Leaving the focus ruler, closing it, or turning its switch off stops sampling immediately.
    LaunchedEffect(rulerKind, state.loupeEnabled) {
        if (rulerKind != "focus" || !state.loupeEnabled) activity.loupe("0")
    }

    // Edge-to-edge page: no statusBarsPadding()/navigationBarsPadding() in the page tree.
    // A transient system bar would otherwise re-layout (push down) the whole page by its
    // inset. ComposeCameraActivity hides both bars with WindowInsetsControllerCompat; this
    // container stays at the full-screen top and is stable if they ever blink in.
    // lockViewport() installs a full-consume nestedScroll that intentionally blocks the
    // viewfinder from scrolling — while settings or the paged tool drawer are open the lock
    // is lifted so their horizontal gestures are not swallowed by the viewfinder guard.
    BoxWithConstraints(Modifier.fillMaxSize().then(if (settingsOpen || drawerOpen || filterStripExpanded) Modifier else Modifier.lockViewport())) {
        val unit = maxWidth / 430f
        val u = unit.value
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height((48f * u).dp).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                CameraTopBar(
                    state,
                    {
                        val committed = activity.flashCycleAndGetMode()
                        if (committed >= 0) hint = "闪光灯 · ${flashLabel(committed)}"
                    },
                    {
                        val committed = activity.meterCycleAndGetMode()
                        if (committed >= 0) hint = "测光 · ${meterLabel(committed)}"
                    },
                    { drawerOpen = !drawerOpen },
                    unit,
                    Modifier.fillMaxSize(),
                )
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
                    suppressTransientFocus = filterStripExpanded,
                    suppressHandshakeWarning = filterStripExpanded && normalizedRotation(state.rotation) == 0,
                    onTapFocus = { nx, ny -> activity.focus(nx * 430f, 48f + ny * 573.333f) },
                )
                LevelOverlay(
                    state, unit, onHaptic = { activity.hapticDial(0) }, activity = activity,
                    suppressOpticalReadout = filterStripExpanded && normalizedRotation(state.rotation) == 0,
                    liftForExpandedStrip = filterStripExpanded,
                )
                HistogramCard(
                    state, hist, unit, state.rotation,
                    onClick = { activity.histNext() },
                    modifier = Modifier.align(Alignment.TopStart),
                )
                // v0.5.4 RAW: DNG container transform. A transparent full-viewfinder scrim
                // catches outside taps while expanded; the pill itself morphs into the panel
                // anchored at its own corner instead of a detached card on the other side.
                if (rawMenuOpen) {
                    Box(
                        Modifier.fillMaxSize()
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                            ) { rawMenuOpen = false }
                            .semantics { contentDescription = "计算 RAW 面板外空白，点击收起" },
                    )
                }
                RawComputeControl(
                    state, unit, state.rotation, rawMenuOpen,
                    onToggle = { rawMenuOpen = !rawMenuOpen },
                    onDismiss = { rawMenuOpen = false },
                    onMode = { mode, frames -> activity.rawComputeConfig(mode, frames) },
                    onMonoFilter = { filter -> activity.rawMonoFilterConfig(filter) },
                    onStop = { activity.rawComputeCancel() },
                    modifier = Modifier.align(Alignment.TopStart),
                )
                PreviewHint(
                    hint,
                    hint.isNotEmpty() && !filterStripExpanded,
                    rotation = state.rotation,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = (10f * u).dp),
                )
                RawStatsToast(
                    rawStatsJson,
                    state.rawStatsSeq,
                    unit,
                    state.rotation,
                    suppressed = rawMenuOpen || normalizedRotation(state.rotation) == 90,
                )
                MfLoupeOverlay(
                    activity = activity,
                    visible = state.loupeEnabled && loupeRequested,
                    rotation = state.rotation,
                    unit = unit,
                    modifier = Modifier.align(Alignment.Center),
                )
                FilterStripOverlay(
                    activity = activity,
                    state = state,
                    unit = unit,
                    expanded = filterStripExpanded,
                    onExpandedChange = { want ->
                        if (!want) {
                            filterStripExpanded = false
                        } else if (monoRawActive) {
                            hint = "黑白 RAW 控制中 · 彩色滤镜暂不可用"
                        } else if (captureCollision) {
                            hint = "拍摄或保存提示期间，暂不可展开滤镜"
                        } else if (falseColorStripCollision) {
                            hint = "当前角度开启假色曝光时，暂不可展开滤镜"
                        } else {
                            rawMenuOpen = false
                            filterStripExpanded = true
                        }
                    },
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                val onSlotClick: (String) -> Unit = { kind ->
                    when {
                        kind == "ev" && state.isoManual && state.shutterManual -> hint = "全手动 · EV ${evText(state)} 为实时测光读数"
                        kind == "ev" && state.isoManual != state.shutterManual -> hint = "ISO 或 S 手动时 AE 关闭，EV 只读不生效"
                        else -> rulerKind = if (rulerKind == kind) null else kind
                    }
                }
                val onSlotDoubleClick: (String) -> Unit = { kind ->
                    when {
                        kind == "ev" && state.isoManual && state.shutterManual -> hint = "全手动 · EV ${evText(state)} 为实时测光读数"
                        kind == "ev" && state.isoManual != state.shutterManual -> hint = "ISO 或 S 手动时 AE 关闭，EV 只读不生效"
                        else -> {
                            activity.resetParam(kind)
                            activity.hapticDial(0)
                            hint = when (kind) {
                                "iso" -> "已重置 ISO 为 AUTO"
                                "shutter" -> "已重置 S 为 AUTO"
                                "wb" -> "已重置 WB 为 AUTO"
                                "focus" -> "已重置 F 为 AUTO"
                                else -> "已重置 EV 为 0"
                            }
                        }
                    }
                }
                BottomControls(
                    state, activity, thumbnail, unit, rulerKind, onSlotClick, onSlotDoubleClick,
                    onThumbBounds = { rect, radiusPx -> QuickReviewUi.updateThumbAnchor(rect, radiusPx) },
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = rulerKind != null,
                    enter = slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it / 10 } +
                        fadeIn(ThymeSlowEffectsSpring),
                    exit = slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it / 10 } +
                        fadeOut(ThymeSlowEffectsSpring),
                    modifier = Modifier.align(Alignment.TopStart).offset(y = (82f * u).dp),
                ) {
                    AnimatedContent(
                        targetState = rulerKind ?: "",
                        transitionSpec = {
                            val order = listOf("wb", "focus", "shutter", "iso", "ev")
                            val dir = if (order.indexOf(targetState) > order.indexOf(initialState)) 1 else -1
                            ((slideInHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it * dir / 14 } + fadeIn(ThymeSlowEffectsSpring)) togetherWith
                                (slideOutHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it * dir / 14 } + fadeOut(ThymeSlowEffectsSpring)))
                                .using(SizeTransform(clip = false))
                        },
                        label = "rulerKindSwitch",
                    ) { kind ->
                        if (kind.isNotEmpty()) ParamRuler(state, kind, activity, unit)
                    }
                }
            }
        }
        // ToolsDrawer starts exactly at the viewfinder top (page y = 48u) and its slide is
        // clipped to that region so it can never cover the 48u top bar. A barely-there scrim
        // below the panel claims taps outside it; both exit composition after the close anim.
        Box(Modifier.fillMaxSize().padding(top = (48f * u).dp).clipToBounds()) {
            androidx.compose.animation.AnimatedVisibility(
                visible = drawerOpen,
                enter = fadeIn(ThymeSlowEffectsSpring),
                exit = fadeOut(ThymeSlowEffectsSpring),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .02f))
                    .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { drawerOpen = false })
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = drawerOpen,
                enter = slideInVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it } + fadeIn(ThymeSlowEffectsSpring),
                exit = slideOutVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it } + fadeOut(ThymeSlowEffectsSpring),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                ToolsDrawer(
                    true, state, activity, unit,
                    onDismiss = { drawerOpen = false },
                    onOpenSettings = { page -> drawerOpen = false; settingsStartPage = page; settingsOpen = true },
                    onGridHint = { mode ->
                        if (mode in 0..5) {
                            val text = "参考线 · ${gridLabel(mode)}"
                            hint = text
                            android.util.Log.i("THYME108_COMPOSE", "GRID_HINT mode=$mode text=\"$text\"")
                        }
                    },
                    onOutputHint = { mode ->
                        val label = when (mode) { "dng_only" -> "仅DNG"; "jpeg_only" -> "仅JPEG"; else -> "双存" }
                        val text = when (mode) {
                            "jpeg_only" -> "输出 · 仅JPEG · 全分辨率直出（RAW 已旁路）"
                            "dng_only" -> "输出 · 仅DNG · RAW16 单 IFD"
                            else -> "输出 · 双存 · DNG + JPEG"
                        }
                        hint = text
                        android.util.Log.i("THYME108_COMPOSE", "OUTPUT_HINT mode=$mode label=\"$label\" text=\"$text\"")
                    },
                    onInfoHint = { text -> hint = text },
                )
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = settingsOpen,
            enter = slideInHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it } + fadeIn(ThymeSlowEffectsSpring),
            exit = slideOutHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it } + fadeOut(ThymeSlowEffectsSpring),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            SettingsScreen(activity, state, settingsStartPage, palette, onPalette, onClose = { settingsOpen = false })
        }
    }
    if (hint.isNotEmpty()) {
        LaunchedEffect(hint) { delay(1800L); if (hint.isNotEmpty()) hint = "" }
    }
}
