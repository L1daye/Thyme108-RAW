package app.thyme108.compose.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.view.View
import android.view.WindowManager
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import kotlinx.coroutines.delay

/** The three pages of the native Compose settings view (Batch B adds the dedicated Look page). */
enum class SettingsPage(val label: String) {
    CAMERA("相机设置"),
    PRO("专业控制"),
    LOOK("滤镜预设"),
}

/**
 * Dynamic footer / kicker display version: take the real versionName, strip the Compose build
 * suffix and render one leading v ("0.4.1-compose" -> "v0.4.1").
 */
fun displayVersionName(raw: String): String {
    val core = raw.trim().removePrefix("v").removeSuffix("-compose").trim()
    return if (core.isEmpty()) "v0.4.1" else "v$core"
}

/**
 * Full-screen native Compose settings view.
 *
 * Header (back + title + three-way segmented switcher) is OUTSIDE the pager, so it never
 * scrolls.  The three pages own independent LazyListState objects; switching tabs neither
 * resets nor shares scroll.  The caller recreates this composable for every open, so the
 * requested landing page always starts at scroll 0 (no jump-scroll path exists).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    activity: ComposeCameraActivity,
    state: CameraState,
    startPage: SettingsPage,
    palette: ThymePalette,
    onPalette: (ThymePalette) -> Unit,
    onClose: () -> Unit,
) {
    var page by remember { mutableStateOf(startPage) }
    val cameraList: LazyListState = rememberLazyListState()
    val proList: LazyListState = rememberLazyListState()
    val lookList: LazyListState = rememberLazyListState()
    var choiceKey by remember { mutableStateOf<String?>(null) }
    val ambientPrimary by animateColorAsState(MaterialTheme.colorScheme.primary, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "settingsAmbientPrimary")
    val ambientLow by animateColorAsState(MaterialTheme.colorScheme.surfaceContainerLow, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "settingsAmbientLow")
    val ambientLowest by animateColorAsState(MaterialTheme.colorScheme.surfaceContainerLowest, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "settingsAmbientLowest")

    Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
        Box(Modifier.fillMaxSize().drawBehind {
            // v0.9.36 styles.css:734-736, bottom layer first then the top-right radial glow.
            drawRect(Brush.verticalGradient(0f to ambientLow, .42f to ambientLowest, 1f to ambientLowest))
            drawRect(
                Brush.radialGradient(
                    listOf(lerp(ambientLow, ambientPrimary, .15f), Color.Transparent),
                    center = Offset(size.width, 0f),
                    radius = maxOf(size.width, size.height) * .38f,
                )
            )
        }) {
            Column(Modifier.fillMaxSize()) {
                SettingsHeader(onClose)
                SettingsTabs(page) { page = it }
                // Phase 4.5 / Batch B: all three LazyListState objects stay OUTSIDE AnimatedContent, so each
                // page keeps its exact scroll offset across the direction-aware slide + fade.
                AnimatedContent(
                    targetState = page,
                    transitionSpec = {
                        val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                        (slideInHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { it * dir } + fadeIn(ThymeSlowEffectsSpring)) togetherWith
                            (slideOutHorizontally(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntOffset>()) { -it * dir } + fadeOut(ThymeSlowEffectsSpring))
                    },
                    label = "settingsTabPage",
                    modifier = Modifier.fillMaxSize().weight(1f),
                ) { p ->
                    when (p) {
                        SettingsPage.CAMERA -> LazyColumn(
                            state = cameraList,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            item { CameraSettingsPage(activity, state, palette, onPalette) { choiceKey = it } }
                        }
                        SettingsPage.PRO -> LazyColumn(
                            state = proList,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            item { ProSettingsPage(activity, state, { choiceKey = it }, onOpenLook = { page = SettingsPage.LOOK }) }
                        }
                        SettingsPage.LOOK -> LazyColumn(
                            state = lookList,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            item { SettingsLookPage(activity, state) }
                        }
                    }
                }
            }
        }
    }

    val spec = choiceKey?.let { settingChoiceSpec(it, state) }
    if (spec != null) {
        SettingChoiceSheet(spec, onDismiss = { choiceKey = null }) { value ->
            activity.setting(spec.key, value)
            choiceKey = null
        }
    }
}

@Composable
private fun SettingsHeader(onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 19.dp, end = 19.dp, top = 25.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "返回取景器", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text("设置", fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp)
    }
}

/** Fixed three-way switcher: 相机设置 / 专业控制 / 滤镜预设 — never scrolls, one centred line each. */
@Composable
private fun SettingsTabs(page: SettingsPage, onPage: (SettingsPage) -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 19.dp).padding(bottom = 10.dp).height(44.dp)
            .clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f), shape)
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SettingsPage.values().forEach { p ->
            val on = p == page
            val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "settingsTabBg")
            val fg by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "settingsTabFg")
            val checkScale by animateFloatAsState(if (on) 1f else .55f, ThymeSlowSpatialSpring, label = "settingsTabCheckScale")
            val checkAlpha by animateFloatAsState(if (on) 1f else 0f, ThymeSlowEffectsSpring, label = "settingsTabCheckAlpha")
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable { onPage(p) },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(15.dp).graphicsLayer { alpha = checkAlpha; scaleX = checkScale; scaleY = checkScale })
                    Spacer(Modifier.width(4.dp))
                    Text(
                        p.label,
                        color = fg,
                        fontSize = 13.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsFooter(versionName: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.width(30.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)))
        Spacer(Modifier.height(8.dp))
        Text("Thyme108 · @L1daye", fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(3.dp))
        Text(displayVersionName(versionName), fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.45.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------------------------------------
// Unified ModalBottomSheet single-select dialog (replaces the old choiceSheet for all 6 groups)
// ---------------------------------------------------------------------------------------------

data class ChoiceOption(val value: String, val label: String)
data class SettingChoiceSpec(val key: String, val title: String, val options: List<ChoiceOption>, val current: String)

fun settingChoiceSpec(key: String, state: CameraState): SettingChoiceSpec? = when (key) {
    "grid" -> SettingChoiceSpec("grid", "网格类型", listOf(
        ChoiceOption("off", "关闭"), ChoiceOption("thirds", "三分线"), ChoiceOption("golden", "黄金比例"),
        ChoiceOption("diagonal", "对角线"), ChoiceOption("centerCross", "中心十字"), ChoiceOption("nineCross", "九宫+十字")),
        when (state.grid) {
            1 -> "thirds"
            2 -> "golden"
            3 -> "diagonal"
            4 -> "centerCross"
            5 -> "nineCross"
            else -> "off"
        })
    "meter" -> SettingChoiceSpec("meter", "测光方式", listOf(
        ChoiceOption("average", "平均测光"), ChoiceOption("center", "中心重点测光"), ChoiceOption("spot", "点测光")),
        when (state.metering) { 1 -> "center"; 2 -> "spot"; else -> "average" })
    "focusPeakingMode" -> SettingChoiceSpec("focusPeakingMode", "峰值对焦模式", listOf(
        ChoiceOption("off", "关"), ChoiceOption("mf", "仅 MF"), ChoiceOption("always", "常开")), state.focusPeakingMode)
    "peakingColor" -> SettingChoiceSpec("peakingColor", "峰值颜色", listOf(
        ChoiceOption("red", "红"), ChoiceOption("green", "绿"), ChoiceOption("yellow", "黄"), ChoiceOption("white", "白")), state.peakingColor)
    "peakingSensitivity" -> SettingChoiceSpec("peakingSensitivity", "峰值灵敏度", listOf(
        ChoiceOption("low", "低"), ChoiceOption("medium", "中"), ChoiceOption("high", "高")), state.peakingSensitivity)
    "zebraThreshold" -> SettingChoiceSpec("zebraThreshold", "斑马纹阈值", listOf(
        ChoiceOption("90", "90%"), ChoiceOption("95", "95%"), ChoiceOption("98", "98%")), state.zebraThreshold.toString())
    else -> null
}

/** MIUI/Android 13: a Dialog window ignores the Activity's decor-fits flags unless both the
 *  legacy FLAG_FULLSCREEN and the controller hide are applied to the dialog itself.
 *  Re-applied after attach because ModalBottomSheet's window can regain focus late. */
private fun applyChoiceSheetFullscreen(window: android.view.Window) {
    try {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
        window.clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val decor = window.decorView
        @Suppress("DEPRECATION")
        decor.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
        val controller = WindowCompat.getInsetsController(window, decor)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } catch (_: Throwable) {}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingChoiceSheet(spec: SettingChoiceSpec, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        // LocalView here lives inside the ModalBottomSheet Dialog window (the outer call-site
        // context is still the Activity window). Apply the same immersive policy to this Dialog.
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { if (dialogWindow != null) applyChoiceSheetFullscreen(dialogWindow) }
        LaunchedEffect(dialogWindow) {
            if (dialogWindow != null) {
                val decor = dialogWindow.decorView
                val listener = View.OnSystemUiVisibilityChangeListener { visibility ->
                    if ((visibility and View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
                        decor.post { applyChoiceSheetFullscreen(dialogWindow) }
                    }
                }
                decor.setOnSystemUiVisibilityChangeListener(listener)
                repeat(16) {
                    applyChoiceSheetFullscreen(dialogWindow)
                    delay(120)
                }
            }
        }
        DisposableEffect(dialogWindow) {
            onDispose {
                if (dialogWindow != null) {
                    try { dialogWindow.decorView.setOnSystemUiVisibilityChangeListener(null) } catch (_: Throwable) {}
                    try { dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN) } catch (_: Throwable) {}
                }
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 26.dp)) {
            SettingsKicker("CAMERA SETTING")
            Text(spec.title, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            spec.options.forEach { o ->
                val on = o.value == spec.current
                Row(
                    Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { onPick(o.value) }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(o.label, fontSize = 16.sp, color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.weight(1f))
                    if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
