package app.thyme108.compose.ui.camera

import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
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
import app.thyme108.compose.ui.settings.SettingsPage
import app.thyme108.compose.ui.settings.RootFeatureDialog
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Two-page pull-down tool drawer (常用 / 快捷) — v0.9.36 iconography.
 * Every icon is a real Material ImageVector (material-icons-extended); no Unicode emoji or
 * stand-in geometric glyphs anywhere.  Closed state is not composed at all.
 *
 * v0.5.8: pages are a real Compose HorizontalPager with tab taps + finger swipes kept in sync;
 * every pill/tile/pressed state runs animateColorAsState / animateFloatAsState on the
 * ThymeSlowSpatialSpring / ThymeSlowEffectsSpring tokens (no hard cuts).
 */
@Composable
fun ToolsDrawer(
    visible: Boolean,
    state: CameraState,
    activity: ComposeCameraActivity,
    unit: Dp,
    onDismiss: () -> Unit,
    onOpenSettings: (SettingsPage) -> Unit,
    onGridHint: (Int) -> Unit = {},
    onOutputHint: (String) -> Unit = {},
    onInfoHint: (String) -> Unit = {},
) {
    if (!visible) return
    val u = unit.value
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var burstOpen by remember { mutableStateOf(false) }
    var burstAeb by remember { mutableStateOf(false) }
    var aebCount by remember { mutableIntStateOf(state.aebCount.coerceIn(3, 5)) }
    var aebStep by remember { mutableIntStateOf(if (state.aebStepTenths == 5) 5 else if (state.aebStepTenths == 20) 20 else 10) }
    val pagerFling = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        // Critically damped on both styles; speed still follows the global motion token.
        snapAnimationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
    )
    LaunchedEffect(visible) { if (!visible) { pagerState.scrollToPage(0); burstOpen = false } }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage to pagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (current, scrolling) ->
                Log.i("THYME108_DRAWER", "PAGER_STATE current=$current target=${pagerState.targetPage} settled=${pagerState.settledPage} scrolling=$scrolling")
            }
    }
    Column(
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(bottomStart = (28f * u).dp, bottomEnd = (28f * u).dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
            .padding(horizontal = (14f * u).dp, vertical = (14f * u).dp),
    ) {
        DrawerTabs(pagerState.currentPage, { target ->
            if (target != pagerState.currentPage || pagerState.isScrollInProgress) {
                scope.launch {
                    pagerState.animateScrollToPage(target, animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>())
                }
            }
        }, u)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
                .onSizeChanged { Log.i("THYME108_DRAWER", "PAGER_SIZE w=${it.width} h=${it.height} current=${pagerState.currentPage} target=${pagerState.targetPage}") }
                .animateContentSize(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()),
            pageSpacing = (10f * u).dp,
            verticalAlignment = Alignment.Top,
            flingBehavior = pagerFling,
        ) { p ->
            Column(Modifier.fillMaxWidth().onSizeChanged { Log.i("THYME108_DRAWER", "PAGE_SIZE page=$p w=${it.width} h=${it.height}") }) {
                when (p) {
                    0 -> CommonPage(state, activity, burstOpen, { burstOpen = it }, burstAeb, { burstAeb = it }, aebCount, { aebCount = it }, aebStep, { aebStep = it }, onOpenSettings, onGridHint, onOutputHint, onInfoHint, u)
                    else -> QuickPage(state, activity, onInfoHint, u)
                }
            }
        }
    }
}

@Composable
private fun DrawerTabs(page: Int, onPage: (Int) -> Unit, u: Float) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().padding(bottom = (8f * u).dp).height((44f * u).dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, shape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f), shape)
            .padding((3f * u).dp),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        listOf("常用", "快捷").forEachIndexed { i, label ->
            val on = page == i
            val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "drawerTabBg$i")
            val fg by animateColorAsState(if (on) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "drawerTabFg$i")
            val checkAlpha by animateFloatAsState(if (on) 1f else 0f, ThymeSlowEffectsSpring, label = "drawerTabCheckAlpha$i")
            val checkScale by animateFloatAsState(if (on) 1f else .55f, ThymeSlowSpatialSpring, label = "drawerTabCheckScale$i")
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable { onPage(i) },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.size((16f * u).dp).graphicsLayer { alpha = checkAlpha; scaleX = checkScale; scaleY = checkScale })
                    Spacer(Modifier.width((4f * u).dp))
                    Text(label, color = fg, fontSize = (14f * u).sp, fontFamily = FontFamily.Serif)
                }
            }
        }
    }
}

@Composable
private fun CommonPage(state: CameraState, activity: ComposeCameraActivity, burstOpen: Boolean, onBurstOpen: (Boolean) -> Unit, burstAeb: Boolean, onBurstAeb: (Boolean) -> Unit, aebCount: Int, onAebCount: (Int) -> Unit, aebStep: Int, onAebStep: (Int) -> Unit, onOpenSettings: (SettingsPage) -> Unit, onGridHint: (Int) -> Unit, onOutputHint: (String) -> Unit, onInfoHint: (String) -> Unit, u: Float) {
    // Optimistically show the synchronously committed mode; normal snapshot polling catches up.
    var shownGrid by remember { mutableIntStateOf(state.grid) }
    LaunchedEffect(state.grid) { shownGrid = state.grid }
    var shownOutput by remember { mutableStateOf(state.outputMode) }
    LaunchedEffect(state.outputMode) { shownOutput = state.outputMode }
    Row(Modifier.fillMaxWidth().height((42f * u).dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(50)).padding((3f * u).dp), horizontalArrangement = Arrangement.spacedBy((2f * u).dp)) {
        listOf(0 to "关", 2 to "2S", 5 to "5S", 10 to "10S").forEach { (sec, label) ->
            val on = state.countdown == sec
            val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "countdownBg$sec")
            val fg by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "countdownFg$sec")
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val sc by animateFloatAsState(if (pressed) .93f else 1f, ThymeSlowSpatialSpring, label = "countdownPress$sec")
            Box(
                Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleX = sc; scaleY = sc }.clip(RoundedCornerShape(50)).background(bg).clickable(interactionSource = interaction, indication = null) { activity.setting("countdown", sec.toString()) },
                contentAlignment = Alignment.Center,
            ) {
                if (sec == 0) Icon(Icons.Filled.Schedule, contentDescription = "倒计时关闭", tint = fg, modifier = Modifier.size((19f * u).dp))
                else Text(label, color = fg, fontSize = (14f * u).sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center)
            }
        }
    }
    Spacer(Modifier.height((10f * u).dp))
    Column(verticalArrangement = Arrangement.spacedBy((6f * u).dp)) {
        Row(Modifier.fillMaxWidth()) {
            DrawerTile("设置", Icons.Filled.Settings, false, Modifier.weight(1f), u) { onOpenSettings(SettingsPage.CAMERA) }
            DrawerTile("参考线", Icons.Filled.GridOn, shownGrid != 0, Modifier.weight(1f), u, subtitle = gridLabel(shownGrid)) {
                val committed = activity.gridCycleAndGetMode()
                if (committed >= 0) {
                    shownGrid = committed
                    onGridHint(committed)
                }
            }
            DrawerTile("定时连拍", Icons.Filled.Timer, burstOpen, Modifier.weight(1f), u) { onBurstOpen(!burstOpen) }
        }
        Row(Modifier.fillMaxWidth()) {
            DrawerTile(shownOutputLabel(shownOutput), Icons.Filled.PhotoLibrary, shownOutput != "dng_jpeg", Modifier.weight(1f), u, subtitle = "点按循环") {
                val committed = activity.outputCycleAndGetMode()
                if (committed.isNotEmpty()) {
                    shownOutput = committed
                    onOutputHint(committed)
                }
            }
            DrawerTile("峰值对焦", Icons.Filled.FilterCenterFocus, state.peaking, Modifier.weight(1f), u) { activity.setting("peaking", if (state.peaking) "0" else "1") }
            DrawerTile("过曝斑马纹", Icons.Filled.Texture, state.zebra, Modifier.weight(1f), u) { activity.setting("zebra", if (state.zebra) "0" else "1") }
        }
    }
    AnimatedVisibility(
        visible = burstOpen,
        enter = expandVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()) + fadeIn(ThymeSlowEffectsSpring),
        exit = shrinkVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()) + fadeOut(ThymeSlowEffectsSpring),
    ) {
        Spacer(Modifier.height((10f * u).dp))
        Column(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape((20f * u).dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .78f), RoundedCornerShape((20f * u).dp))
                .padding(horizontal = (12f * u).dp, vertical = (12f * u).dp),
            verticalArrangement = Arrangement.spacedBy((10f * u).dp),
        ) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape((18f * u).dp)).padding((3f * u).dp),
                horizontalArrangement = Arrangement.spacedBy((4f * u).dp),
            ) {
                val timedBg by animateColorAsState(if (!burstAeb) MaterialTheme.colorScheme.primary else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "burstTabTimedBg")
                val timedFg by animateColorAsState(if (!burstAeb) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "burstTabTimedFg")
                val aebBg by animateColorAsState(if (burstAeb) MaterialTheme.colorScheme.primary else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "burstTabAebBg")
                val aebFg by animateColorAsState(if (burstAeb) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "burstTabAebFg")
                Text("定时连拍", Modifier.weight(1f).clip(RoundedCornerShape((15f * u).dp)).background(timedBg).clickable { if (state.aebActive || state.aebArmed) activity.aebCancel(); onBurstAeb(false) }.padding(vertical = (8f * u).dp), fontFamily = FontFamily.Serif, fontSize = (12f * u).sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, color = timedFg)
                Text("包围曝光 AEB", Modifier.weight(1f).clip(RoundedCornerShape((15f * u).dp)).background(aebBg).clickable { onBurstAeb(true) }.padding(vertical = (8f * u).dp), fontFamily = FontFamily.Serif, fontSize = (12f * u).sp, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, color = aebFg)
            }
            AnimatedContent(
                targetState = burstAeb,
                modifier = Modifier.fillMaxWidth(),
                transitionSpec = {
                    val dir = if (targetState) 1 else -1
                    (slideInHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it * dir / 3 } + fadeIn(ThymeSlowEffectsSpring)) togetherWith
                        (slideOutHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it * dir / 3 } + fadeOut(ThymeSlowEffectsSpring))
                },
                label = "burstModeSwitch",
            ) { isAeb ->
                if (isAeb) {
                    val aebRunning = state.aebArmed || state.aebActive
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy((10f * u).dp)) {
                        BurstChoiceRow("张数", listOf(3 to "3 张", 5 to "5 张").map { it.first.toString() to it.second }, aebCount.toString(), u) { onAebCount(it.toInt()); activity.aebConfig(it.toInt(), aebStep, state.aebArmed && !state.aebActive) }
                        BurstChoiceRow("步长", listOf(5 to "±0.5 EV", 10 to "±1 EV", 20 to "±2 EV").map { it.first.toString() to it.second }, aebStep.toString(), u) { onAebStep(it.toInt()); activity.aebConfig(aebCount, it.toInt(), state.aebArmed && !state.aebActive) }
                        Text(
                            "固定机位 · $aebCount 张串行 · ±${"%.1f".format(aebStep / 10f)} EV · 完成后还原参数",
                            fontSize = (10.2f * u).sp, lineHeight = (14f * u).sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                        BurstPrimaryButton(
                            text = if (state.aebActive) "取消 AEB（在途帧收尾）" else if (aebRunning) "取消 AEB 待命" else "启用 AEB ${aebCount}张 ±${"%.1f".format(aebStep / 10f)} EV",
                            emphasized = !aebRunning,
                            u = u,
                        ) {
                            if (state.aebActive) activity.aebCancel()
                            else if (state.aebArmed) activity.aebConfig(aebCount, aebStep, false)
                            else activity.aebConfig(aebCount, aebStep, true)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy((10f * u).dp)) {
                        BurstChoiceRow("张数", listOf("3" to "3", "5" to "5", "10" to "10", "-1" to "∞"), state.burstCount.toString(), u) { activity.setting("burstCount", it) }
                        BurstChoiceRow("间隔", listOf("0" to "0s", "3" to "3s", "5" to "5s", "10" to "10s", "30" to "30s"), state.burstIntervalSec.toString(), u) { activity.setting("burstInterval", it) }
                        BurstPrimaryButton(text = if (state.burstActive) "停止连拍" else "开始定时连拍", emphasized = true, u = u) { activity.burstAction() }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height((9f * u).dp))
    // ── v0.9.36 PRO quick control card: surfaceContainerHighest 78%, radius 18, hairline. ──
    val proShape = RoundedCornerShape((18f * u).dp)
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .78f), proShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .25f), proShape)
            .padding(start = (8f * u).dp, end = (8f * u).dp, top = (9f * u).dp, bottom = (8f * u).dp),
        verticalArrangement = Arrangement.spacedBy((7f * u).dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = (3f * u).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("PRO · 快捷控制", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = (10f * u).sp, fontWeight = FontWeight.Bold, letterSpacing = (.07f * 10f * u).sp)
            Spacer(Modifier.weight(1f))
            Text("默认自动", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .9f), fontSize = (9.5f * u).sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((5f * u).dp)) {
            ProChip("AWB-L", state.awbLocked, Modifier.weight(1f), u) { activity.awbLock(!state.awbLocked) }
            ProChip("AE-L", state.aeLocked, Modifier.weight(1f), u) { activity.aeLock(!state.aeLocked) }
            ProChip("独立测光", state.independentAeEnabled, Modifier.weight(1f), u) { activity.independentAe(!state.independentAeEnabled, state.independentAeNx.toFloat(), state.independentAeNy.toFloat()) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((5f * u).dp), verticalAlignment = Alignment.CenterVertically) {
            Text("预设", fontSize = (10.5f * u).sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = (2f * u).dp))
            ProChip("C1", state.presetC1Saved, Modifier.weight(1f), u) { if (state.presetC1Saved) activity.applyPreset("C1") else onOpenSettings(SettingsPage.PRO) }
            ProChip("C2", state.presetC2Saved, Modifier.weight(1f), u) { if (state.presetC2Saved) activity.applyPreset("C2") else onOpenSettings(SettingsPage.PRO) }
            ProChip("C3", state.presetC3Saved, Modifier.weight(1f), u) { if (state.presetC3Saved) activity.applyPreset("C3") else onOpenSettings(SettingsPage.PRO) }
            ProChip("设置…", false, Modifier.weight(1f), u) { onOpenSettings(SettingsPage.PRO) }
        }
    }
}

@Composable
private fun BurstChoiceRow(label: String, options: List<Pair<String, String>>, selected: String, u: Float, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((8f * u).dp)) {
        Text(
            label, fontFamily = FontFamily.Serif, fontSize = (11.5f * u).sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End, maxLines = 1, softWrap = false,
            modifier = Modifier.width((38f * u).dp),
        )
        Row(
            Modifier.weight(1f).height((34f * u).dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding((2f * u).dp),
            horizontalArrangement = Arrangement.spacedBy((2f * u).dp),
        ) {
            options.forEach { (value, text) ->
                val on = value == selected
                val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "burstChoiceBg")
                val fg by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "burstChoiceFg")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).background(bg).clickable { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text, fontFamily = FontFamily.Serif, fontSize = (11.5f * u).sp, color = fg, maxLines = 1, softWrap = false, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
private fun BurstPrimaryButton(text: String, emphasized: Boolean, u: Float, onClick: () -> Unit) {
    val shape = RoundedCornerShape((21f * u).dp)
    Box(
        Modifier.fillMaxWidth().height((42f * u).dp).clip(shape)
            .background(if (emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (emphasized) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
            fontFamily = FontFamily.Serif,
            fontSize = (13f * u).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = (12f * u).dp),
        )
    }
}

private data class QuickEntry(val label: String, val icon: ImageVector, val on: Boolean, val click: () -> Unit, val enabled: Boolean = true)

private fun shownOutputLabel(mode: String): String = when (mode) {
    "dng_only" -> "仅DNG"
    "jpeg_only" -> "仅JPEG"
    else -> "双存"
}

@Composable
private fun QuickPage(state: CameraState, activity: ComposeCameraActivity, onInfoHint: (String) -> Unit, u: Float) {
    var rootPrompt by remember { mutableStateOf<String?>(null) }
    val dngAllowed = state.dngFeaturesAvailable
    val entries = listOf(
        QuickEntry("电子水平仪", Icons.Filled.Balance, state.levelEnabled, click = { activity.setting("levelEnabled", if (state.levelEnabled) "0" else "1") }),
        QuickEntry("MF放大镜", Icons.Filled.ZoomIn, state.loupeEnabled, click = { activity.setting("loupeEnabled", if (state.loupeEnabled) "0" else "1") }),
        QuickEntry("假色曝光", Icons.Filled.Palette, state.falseColorEnabled, click = { activity.setting("falseColorEnabled", if (state.falseColorEnabled) "0" else "1") }),
        QuickEntry("波形图", Icons.Filled.ShowChart, state.waveformMode == "on", click = { activity.setting("waveformMode", if (state.waveformMode == "on") "off" else "on") }),
        QuickEntry("SOF3无损", Icons.Filled.Archive, dngAllowed && state.dngLosslessEnabled, {
            if (dngAllowed) activity.setting("dngLosslessEnabled", if (state.dngLosslessEnabled) "0" else "1")
            else onInfoHint("仅JPEG输出 · SOF3 无损已旁路（仅 DNG 可用）")
        }, enabled = dngAllowed),
        QuickEntry("黑白108", Icons.Filled.Contrast, dngAllowed && state.rawComputeMode == "mono108", {
            if (dngAllowed) {
                activity.rawComputeConfig(if (state.rawComputeMode == "mono108") "off" else "mono108", state.rawComputeStackFrames)
            } else onInfoHint("仅JPEG输出 · 黑白 108MP 已旁路（仅 DNG 可用）")
        }, enabled = dngAllowed),
        QuickEntry("LSC校正", Icons.Filled.Tune, dngAllowed && state.lscEnabled, {
            if (dngAllowed) activity.setting("lscEnabled", if (state.lscEnabled) "0" else "1")
            else onInfoHint("仅JPEG输出 · LSC 校正已旁路（仅 DNG 可用）")
        }, enabled = dngAllowed),
        QuickEntry("防抖提醒", Icons.Filled.Vibration, state.handshakeWarningEnabled, click = { activity.setting("handshakeWarningEnabled", if (state.handshakeWarningEnabled) "0" else "1") }),
        QuickEntry("关背光·Root", Icons.Filled.LightMode, state.backlightOffCapture, click = {
            if (state.backlightOffCapture) activity.setting("backlightOffCapture", "0") else rootPrompt = "backlightOffCapture"
        }),
        QuickEntry("限流充·Root", Icons.Filled.BatteryChargingFull, state.lowTempChargeLimit, click = {
            if (state.lowTempChargeLimit) activity.setting("lowTempChargeLimit", "0") else rootPrompt = "lowTempChargeLimit"
        }),
    )
    Column(verticalArrangement = Arrangement.spacedBy((8f * u).dp)) {
        entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { e -> DrawerTile(e.label, e.icon, e.on, Modifier.weight(1f), u, enabled = e.enabled) { e.click() } }
            }
        }
    }
    RootFeatureDialog(activity, state, rootPrompt) { rootPrompt = null }
}

@Composable
private fun DrawerTile(label: String, icon: ImageVector, active: Boolean, modifier: Modifier, u: Float, enabled: Boolean = true, subtitle: String? = null, onClick: () -> Unit) {
    val shownActive = enabled && active
    val bg by animateColorAsState(if (shownActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "drawerTileBg")
    val tint by animateColorAsState(if (shownActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "drawerTileTint")
    val labelColor by animateColorAsState(if (shownActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "drawerTileLabel")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) .93f else 1f, ThymeSlowSpatialSpring, label = "drawerTilePress")
    Column(modifier.graphicsLayer { scaleX = sc; scaleY = sc; alpha = if (enabled) 1f else .38f }.clickable(interactionSource = interaction, indication = null) { onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size((58f * u).dp).background(bg, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((27f * u).dp))
        }
        Spacer(Modifier.height((4f * u).dp))
        Text(label, color = labelColor, fontSize = (12f * u).sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center, maxLines = 1)
        if (subtitle != null) {
            Text(
                subtitle,
                color = if (shownActive) labelColor else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = (10f * u).sp,
                lineHeight = (13f * u).sp,
                fontFamily = FontFamily.Serif,
                fontWeight = if (shownActive) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun ProChip(label: String, active: Boolean, modifier: Modifier, u: Float, onClick: () -> Unit) {
    val bg by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "proChipBg")
    val fg by animateColorAsState(if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "proChipFg")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) .94f else 1f, ThymeSlowSpatialSpring, label = "proChipPress")
    Box(
        modifier.height((27f * u).dp).graphicsLayer { scaleX = sc; scaleY = sc }
            .background(bg, RoundedCornerShape((14f * u).dp))
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = (11f * u).sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
    }
}
