package app.thyme108.compose.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Texture
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.camera.gridLabel
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymePalettes
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.darkColorScheme

private fun meterLabel(v: Int): String = when (v) { 1 -> "中心重点测光"; 2 -> "点测光"; else -> "平均测光" }
private fun peakingModeLabel(v: String): String = when (v) { "mf" -> "仅 MF"; "always" -> "常开"; else -> "关" }
private fun peakingColorLabel(v: String): String = when (v) { "green" -> "绿"; "yellow" -> "黄"; "white" -> "白"; else -> "红" }
private fun peakingSensitivityLabel(v: String): String = when (v) { "low" -> "低"; "high" -> "高"; else -> "中" }
private fun hapticGearName(g: Int): String = when (g.coerceIn(0, 2)) { 0 -> "轻脆"; 2 -> "强劲"; else -> "清脆" }

@Composable
fun CameraSettingsPage(
    activity: ComposeCameraActivity,
    state: CameraState,
    palette: ThymePalette,
    onPalette: (ThymePalette) -> Unit,
    onChoice: (String) -> Unit,
) {
    var rootPrompt by remember { mutableStateOf<String?>(null) }
    val dngEnabled = state.dngFeaturesAvailable
    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        SettingsGroup("APPEARANCE", "外观与启动") {
            ThemeSection(palette, onPalette)
            SplashSpeedSection(activity, state)
            MotionSettingsSection(activity, state)
        }
        Spacer(Modifier.height(20.dp))
        SettingsGroup("VIEWFINDER", "取景与辅助") {
            SettingLinkRow("网格类型", if (state.grid == 0) "关闭" else gridLabel(state.grid), Icons.Filled.GridOn) { onChoice("grid") }
            SettingLinkRow("测光方式", meterLabel(state.metering), Icons.Filled.MyLocation) { onChoice("meter") }
            LevelSettingCard(activity, state)
            SettingSwitchRow("MF 对焦放大镜", "拖动 F 刻度时放大画面中心 3.3×，松手停留约 1.5 秒；纯预览裁切",
                Icons.Filled.ZoomIn, state.loupeEnabled) { activity.setting("loupeEnabled", if (it) "1" else "0") }
            SettingLinkRow("峰值对焦模式", peakingModeLabel(state.focusPeakingMode), Icons.Filled.FilterCenterFocus) { onChoice("focusPeakingMode") }
            SettingLinkRow("峰值颜色", peakingColorLabel(state.peakingColor), Icons.Filled.Palette) { onChoice("peakingColor") }
            SettingLinkRow("峰值灵敏度", peakingSensitivityLabel(state.peakingSensitivity), Icons.Filled.Tune) { onChoice("peakingSensitivity") }
            SettingSwitchRow("过曝斑马纹", "默认关 · 阈值 ${state.zebraThreshold}% · 基于 8-bit 预览 ISP 亮度（通常早于真 RAW 1023 溢出），拍后以真 RAW 告警为准",
                Icons.Filled.Texture, state.zebra) { activity.setting("zebra", if (it) "1" else "0") }
            SettingLinkRow("斑马纹阈值", "${state.zebraThreshold}%", Icons.Filled.Texture) { onChoice("zebraThreshold") }
        }
        Spacer(Modifier.height(20.dp))
        SettingsGroup("CAPTURE & STORAGE", "拍摄与存储") {
            OutputModeCard(activity, state)
            SettingSwitchRow("保留相机状态", "启动相机时沿用上次的拍摄参数（ISO、快门、EV、白平衡与 RAW 模式），不再每次重置为默认",
                Icons.Filled.Bookmark, state.keepState) { activity.setting("keep", if (it) "1" else "0") }
            SettingSwitchRow("DNG 无损压缩（SOF3）",
                if (dngEnabled) "试验性：无损可逆（ISO 100 约省 50%–72%，高 ISO 视噪点而定）；编码需数秒，失败自动回退未压缩"
                else "仅 JPEG 输出：不生成 DNG，SOF3 已安全旁路并置灰；切回仅DNG或双存后可启用",
                Icons.Filled.Bookmark, dngEnabled && state.dngLosslessEnabled, enabled = dngEnabled) { activity.setting("dngLosslessEnabled", if (it) "1" else "0") }
            SettingSwitchRow("LSC 暗角校正",
                if (dngEnabled) "试验性：应用 HAL 暗角校正（高 ISO 四角噪点会放大约 2.4 EV）"
                else "仅 JPEG 输出：B2 RAW16 路径不运行，LSC 已安全旁路并置灰；切回 DNG 输出后可启用",
                Icons.Filled.Tune, dngEnabled && state.lscEnabled, enabled = dngEnabled) { activity.setting("lscEnabled", if (it) "1" else "0") }
            SettingSwitchRow("拍后自动快检", "默认关 · DNG 或独立 JPEG 保存成功后自动弹出应用内快检浮层；关闭时仍可点右下缩略图随时打开",
                Icons.Filled.Bookmark, state.autoQuickReview) { activity.setting("autoQuickReview", if (it) "1" else "0") }
            ExifCard(activity, state)
        }
        Spacer(Modifier.height(20.dp))
        SettingsGroup("CONTROLS", "操控与反馈") {
            SettingSwitchRow("音量键快门", "音量加/减键触发快门，等同屏幕快门；倒计时或连拍/AEB 时再按取消",
                Icons.Filled.VolumeUp, state.volumeShutter) { activity.setting("volumeShutter", if (it) "1" else "0") }
            HapticCard(activity, state)
        }
        Spacer(Modifier.height(20.dp))
        SettingsGroup("ROOT LAB", "Root 实验室") {
            SettingSwitchRow("曝光期关背光（Root）", "仅在拍摄/堆栈/HDR 窗口将屏幕背光临时归零以减少暗场漏光与发热；触屏、音量键、拍完、取消或切后台立即恢复原亮度；默认关。",
                Icons.Filled.LightMode, state.backlightOffCapture) { on ->
                if (on) rootPrompt = "backlightOffCapture" else activity.setting("backlightOffCapture", "0")
            }
            SettingSwitchRow("低温限流充电（Root）", "仅在前台打开本应用期间将 /sys/class/qcom-battery/restrict_chg 设为 1，降低快充电流与发热（实测约 4.65A→1.47A / 19W→5.8W，仍会充电，不是 0mA 旁路）；切后台、息屏、退出或关闭开关时自动恢复；默认关。",
                Icons.Filled.BatteryChargingFull, state.lowTempChargeLimit) { on ->
                if (on) rootPrompt = "lowTempChargeLimit" else activity.setting("lowTempChargeLimit", "0")
            }
        }
        Spacer(Modifier.height(20.dp))
        SettingsGroup("DIAGNOSTICS", "诊断日志") {
            SettingCard(onClick = { activity.exportDiagnostics() }) {
                SettingIcon(Icons.Filled.Download)
                SettingCopy("导出诊断日志", "导出到 Download/Thyme108_logs：参数快照、su 状态、近 800 行日志、PRV 环与事件尾部")
                SettingChevron()
            }
            SettingCard(onClick = { activity.clearDiagnostics() }) {
                SettingIcon(Icons.Filled.Delete)
                SettingCopy("清空日志", "清理 App 私有 files/logs、内存 PRV 环，以及 Download/Thyme108_logs 下全部诊断导出文件")
                SettingChevron()
            }
        }
        SettingsFooter(state.versionName)
    }
    RootFeatureDialog(activity, state, rootPrompt) { rootPrompt = null }
}

@Composable
private fun ThemeSection(palette: ThymePalette, onPalette: (ThymePalette) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("主题配色", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(palette.label, color = MaterialTheme.colorScheme.primary, fontSize = 11.5.sp)
        }
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ThymePalettes.forEach { p ->
                PaletteCard(p, p.id == palette.id, Modifier.weight(1f)) { onPalette(p) }
            }
        }
    }
}

@Composable
private fun OutputModeCard(activity: ComposeCameraActivity, state: CameraState) {
    var shown by remember { mutableStateOf(state.outputMode) }
    LaunchedEffect(state.outputMode) { shown = state.outputMode }
    val desc = when (shown) {
        "dng_only" -> "仅 DNG · B2 RAW16 单 IFD 路径；不并发 JPEG，省空间但无 JPEG 兜底"
        "jpeg_only" -> "仅 JPEG · 只输出 12032×9024 全分辨率 JPEG；跳过 DNG/B2/RAW 统计，SOF3、计算 RAW、LSC 自动旁路"
        else -> "双存 · 保留现有 DNG + 并发全分辨率 JPEG，同一帧同时生成预览与配对文件"
    }
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .25f), shape).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingIcon(Icons.Filled.PhotoSizeSelectLarge)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("输出模式", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(shownOutputDescription(shown), color = MaterialTheme.colorScheme.primary, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        ThymeSegment(
            listOf(SegmentOption("dng_only", "仅DNG"), SegmentOption("dng_jpeg", "双存"), SegmentOption("jpeg_only", "仅JPEG")),
            shown, height = 42.dp,
        ) { requested ->
            val committed = activity.setOutputModeAndGetMode(requested)
            if (committed.isNotEmpty()) shown = committed
        }
        Spacer(Modifier.height(8.dp))
        Text(desc, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp, lineHeight = 16.sp)
    }
}

private fun shownOutputDescription(mode: String): String = when (mode) {
    "dng_only" -> "仅DNG · RAW16 单 IFD"
    "jpeg_only" -> "仅JPEG · 全分辨率直出"
    else -> "双存 · DNG + JPEG"
}

/** Shared by Camera settings and quick-drawer: explicit consent before any Root probe/node I/O. */
@Composable
internal fun RootFeatureDialog(
    activity: ComposeCameraActivity,
    state: CameraState,
    feature: String?,
    onClose: () -> Unit,
) {
    if (feature == null) return
    val isBacklight = feature == "backlightOffCapture"
    val label = if (isBacklight) "曝光期关背光" else "低温限流充电"
    var awaiting by remember(feature) { mutableStateOf(false) }
    var startSeq by remember(feature) { mutableIntStateOf(0) }
    var localError by remember(feature) { mutableStateOf<String?>(null) }
    var cancelledNotice by remember(feature) { mutableStateOf(false) }
    LaunchedEffect(awaiting, state.rootAuthSeq, state.rootAuthStatus, state.rootAuthFeature) {
        if (awaiting && state.rootAuthSeq > startSeq && state.rootAuthFeature == feature) {
            if (state.rootAuthStatus == "success") {
                awaiting = false
                onClose()
            } else if (state.rootAuthStatus == "failed") {
                awaiting = false
                localError = state.rootAuthReason.ifEmpty { "Root 验证失败，开关已保持 OFF" }
            }
        }
    }
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh
    val titleSmall = FontFamily.Serif
    if (localError != null) {
        AlertDialog(
            onDismissRequest = onClose, containerColor = bg,
            title = { Text("未能开启「$label」 · 开关保持 OFF", fontFamily = titleSmall, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp) },
            text = { Text(localError ?: "", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.2.sp, lineHeight = 19.sp) },
            confirmButton = { Button(onClick = onClose) { Text("知道了", fontFamily = titleSmall) } },
        )
        return
    }
    if (cancelledNotice) {
        AlertDialog(
            onDismissRequest = onClose, containerColor = bg,
            title = { Text("已取消开启 · 开关保持 OFF", fontFamily = titleSmall, fontWeight = FontWeight.Bold, fontSize = 20.sp) },
            text = { Text("未发送授权请求，未执行 Root 探测，未写入任何节点；「$label」保持关闭。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.2.sp, lineHeight = 19.sp) },
            confirmButton = { Button(onClick = onClose) { Text("知道了", fontFamily = titleSmall) } },
        )
        return
    }
    if (awaiting) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = bg,
            title = { Text("正在请求 Root 权限…", fontFamily = titleSmall, fontWeight = FontWeight.Bold, fontSize = 21.sp) },
            text = { Text("已获得你的确认。后台线程正在探测 su -c id 并检查目标节点；若系统弹出 KernelSU / Magisk 授权框，请选择允许。\n\n验证成功前开关保持 OFF。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.4.sp, lineHeight = 20.sp) },
            confirmButton = { TextButton(enabled = false, onClick = {}) { Text("后台验证中…", fontFamily = titleSmall) } },
        )
        return
    }
    val path = if (isBacklight) "/sys/class/backlight/panel0-backlight/brightness" else "/sys/class/qcom-battery/restrict_chg"
    val why = if (isBacklight) "关闭面板背光需要直接写入内核 sysfs 节点；普通应用无此权限，因此仅在拍摄/堆栈/HDR 曝光窗口临时把亮度写为 0，减少暗场漏光与发热。" else "降低快充电流与发热需要直接写入电池限流 sysfs 节点；普通应用无此权限，因此需由 Root 把节点置 1，仍会充电，不是 0mA 旁路。"
    val restore = if (isBacklight) "触屏、再次按快门、取消、拍完或序列结束、切后台、退出、关闭开关，以及最长 180 秒看门狗都会恢复原亮度；节点读取/写入/回读失败会立即自动回滚开关为 OFF。" else "仅前台开启期间生效；关闭开关、切后台、息屏、退出或看门狗都会把节点恢复为原值（本机基线为 0）；读取/写入/回读失败或发现节点已被其他程序置 1 时保持 OFF 并给出原因。"
    AlertDialog(
        onDismissRequest = { cancelledNotice = true },
        containerColor = bg,
        title = { Text("开启「$label」？\n需要 Root 权限", fontFamily = titleSmall, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp) },
        text = {
            Text(buildString {
                append("① 为何需要 Root\n").append(why).append("\n\n")
                append("② 将访问的具体 sysfs 节点\n").append(path).append("\n\n")
                append("③ 自动恢复与回滚保护\n").append(restore).append("\n\n")
                append("④ 系统授权提示\n仅当你点击“确认并继续”后，才会在后台线程执行 su -c id 并检查节点；若尚未授权，KernelSU / Magisk 将弹出系统授权框，请选择允许。拒绝、超时或节点失败均不会把开关留在 ON。")
            }, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.8.sp, lineHeight = 18.sp)
        },
        confirmButton = {
            Button(onClick = {
                startSeq = state.rootAuthSeq
                awaiting = true
                activity.setting(feature, "1")
            }) { Text("确认并继续", fontFamily = titleSmall, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = { cancelledNotice = true }) { Text("取消", fontFamily = titleSmall) } },
    )
}

/** Phase 4.5: the 6-theme card animates its selected border, scale and check mark. */
@Composable
private fun PaletteCard(p: ThymePalette, sel: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (sel) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "paletteCardBg")
    val borderColor by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent, ThymeMotionTokens.slowEffectsSpring<Color>(), label = "paletteCardBorder")
    val scale by animateFloatAsState(if (sel) 1f else .94f, ThymeSlowSpatialSpring, label = "paletteCardScale")
    val checkScale by animateFloatAsState(if (sel) 1f else .4f, ThymeSlowSpatialSpring, label = "paletteCheckScale")
    val checkAlpha by animateFloatAsState(if (sel) 1f else 0f, ThymeSlowEffectsSpring, label = "paletteCheckAlpha")
    val scheme = remember(p.id) { p.darkColorScheme() }
    val outlineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)
    Column(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            // v0.9.36 styles.css:924 flat hard-edge three-colour conic pie: from 215deg,
            // primary 55% / secondary 25% / tertiary 20%. Compose drawArc uses 3 o'clock
            // zero degrees, so CSS 215deg (from top) -> 215 - 90 = 125deg.
            Canvas(Modifier.size(46.dp)) {
                val ring = 1.dp.toPx()
                val inset = ring / 2f
                val arcSize = Size(size.width - ring, size.height - ring)
                val topLeft = Offset(inset, inset)
                val start = 215f - 90f
                drawArc(scheme.primary, start, 360f * .55f, true, topLeft, arcSize)
                drawArc(scheme.secondary, start + 360f * .55f, 360f * .25f, true, topLeft, arcSize)
                drawArc(scheme.tertiary, start + 360f * .80f, 360f * .20f, true, topLeft, arcSize)
                drawCircle(outlineColor, size.width / 2f, Offset(size.width / 2f, size.height / 2f), style = Stroke(ring))
                if (sel) drawCircle(borderColor, size.width / 2f - ring / 2f, Offset(size.width / 2f, size.height / 2f), style = Stroke(2.dp.toPx()))
            }
            Box(Modifier.size(16.dp).graphicsLayer { alpha = checkAlpha; scaleX = checkScale; scaleY = checkScale }.clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(11.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(p.label, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun SplashSpeedSection(activity: ComposeCameraActivity, state: CameraState) {
    val cur = when (state.splashSpeedTier) { "fast" -> "快"; "slow" -> "慢"; else -> "中等" }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(Icons.Filled.Speed, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("开屏动画速度", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("下次冷启动生效 · 快起慢收", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp)
            }
            Text(cur, color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 11.5.sp,
                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 5.dp))
        }
        Spacer(Modifier.height(10.dp))
        ThymeSegment(listOf(SegmentOption("fast", "快"), SegmentOption("medium", "中等"), SegmentOption("slow", "慢")), state.splashSpeedTier.ifEmpty { "medium" }) {
            activity.setting("splashSpeedTier", it)
        }
    }
}

/** Global Compose motion rhythm + speed. Splash speed above stays a separate Java View track. */
@Composable
private fun MotionSettingsSection(activity: ComposeCameraActivity, state: CameraState) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(Icons.Filled.Speed, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("全局动画节奏与速度", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Compose 全局设置 · 开屏独立", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp)
            }
            Text("${state.motionStyle} · ${state.motionSpeed}", color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = 10.5.sp,
                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 8.dp, vertical = 5.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text("动画节奏 · motionStyle", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        ThymeSegment(listOf(SegmentOption("expressive", "expressive · 活泼"), SegmentOption("standard", "standard · 稳重")),
            state.motionStyle.ifEmpty { "expressive" }) { activity.setting("motionStyle", it) }
        Text("expressive：内部小控件允许轻回弹；standard：全无回弹（容器位移始终无过冲）",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.5.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(10.dp))
        Text("动画速度 · motionSpeed", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        ThymeSegment(listOf(SegmentOption("fast", "快"), SegmentOption("medium", "中等"), SegmentOption("slow", "慢")),
            state.motionSpeed.ifEmpty { "medium" }) { activity.setting("motionSpeed", it) }
        Text("快 x1.8 · 中等 x1.0 · 慢 x0.55 刚度倍率 · 立即生效并重启保留",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.5.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun LevelSettingCard(activity: ComposeCameraActivity, state: CameraState) {
    val arrow by animateFloatAsState(if (state.levelEnabled) 180f else 0f, ThymeSlowSpatialSpring, label = "levelExpandArrow")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(20.dp)),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 13.dp, bottom = 13.dp, end = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingIcon(Icons.Filled.Balance)
            SettingCopy("电子水平仪", "双样式：精密光学 / 极简地平 · ±0.5° 进入 / >0.8° 退出锁定变色 · 俯拍双十字 · 水平锁定轻震")
            androidx.compose.material3.Icon(Icons.Filled.ExpandMore, contentDescription = if (state.levelEnabled) "收起" else "展开", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(23.dp).graphicsLayer { rotationZ = arrow })
            Spacer(Modifier.width(4.dp))
            ThymeSwitch(state.levelEnabled) { activity.setting("levelEnabled", if (it) "1" else "0") }
        }
        AnimatedVisibility(
            visible = state.levelEnabled,
            enter = expandVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()) + fadeIn(animationSpec = ThymeSlowEffectsSpring),
            exit = shrinkVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()) + fadeOut(animationSpec = ThymeSlowEffectsSpring),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                Text("水平仪样式", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                ThymeSegment(listOf(SegmentOption("optical", "精密光学"), SegmentOption("minimal", "极简地平")), state.levelStyle.ifEmpty { "optical" }) {
                    activity.setting("levelStyle", it)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("俯拍双十字", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("俯拍 / 仰拍 |pitch|>65° 时显示极简双十字；关闭则完全不切换", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp, lineHeight = 16.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    ThymeSwitch(state.levelTopdownEnabled) { activity.setting("levelTopdownEnabled", if (it) "1" else "0") }
                }
            }
        }
    }
}

@Composable
private fun ExifCard(activity: ComposeCameraActivity, state: CameraState) {
    var open by remember { mutableStateOf(false) }
    val arrow by animateFloatAsState(if (open) 180f else 0f, ThymeSlowSpatialSpring, label = "exifExpandArrow")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(20.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 12.dp, top = 13.dp, bottom = 13.dp, end = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingIcon(Icons.Filled.Bookmark)
            SettingCopy("扩展 EXIF（可选）", "作者 / 版权 / GPS · 默认全部关闭")
            androidx.compose.material3.Icon(Icons.Filled.ExpandMore, contentDescription = if (open) "收起" else "展开", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(23.dp).graphicsLayer { rotationZ = arrow })
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()) + fadeIn(animationSpec = ThymeSlowEffectsSpring),
            exit = shrinkVertically(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()) + fadeOut(animationSpec = ThymeSlowEffectsSpring),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExifTextRow("Artist", "作者", "开启后填写作者名", activity, state.exifArtistText, state.exifArtistEnabled) { on -> activity.setting("exifArtistEnabled", if (on) "1" else "0") }
                ExifTextRow("Copyright", "版权", "开启后填写版权文本", activity, state.exifCopyrightText, state.exifCopyrightEnabled) { on -> activity.setting("exifCopyrightEnabled", if (on) "1" else "0") }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.width(74.dp)) { Text("GPS", fontSize = 14.sp); Text("位置", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text("仅开启且授权；优先有效缓存，单次最多等1.2秒", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    ThymeSwitch(state.exifGpsEnabled) { activity.setting("exifGpsEnabled", if (it) "1" else "0") }
                }
            }
        }
    }
}

@Composable
private fun ExifTextRow(label: String, sub: String, placeholder: String, activity: ComposeCameraActivity, text: String, enabled: Boolean, onEnabled: (Boolean) -> Unit) {
    var local by remember { mutableStateOf(text) }
    LaunchedEffect(text) { if (text != local) local = text }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.width(74.dp)) { Text(label, fontSize = 14.sp); Text(sub, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        OutlinedTextField(
            value = local,
            onValueChange = { local = it; activity.setting(if (label == "Artist") "exifArtistText" else "exifCopyrightText", it) },
            enabled = enabled, singleLine = true,
            placeholder = { Text(placeholder, fontSize = 10.5.sp, lineHeight = 14.sp) },
            modifier = Modifier.weight(1f).height(56.dp),
            textStyle = MaterialTheme.typography.bodySmall,
        )
        ThymeSwitch(checked = enabled, onCheckedChange = onEnabled)
    }
}

@Composable
private fun HapticCard(activity: ComposeCameraActivity, state: CameraState) {
    val gear = state.hapticGear.coerceIn(0, 2)
    val name = hapticGearName(gear)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), RoundedCornerShape(20.dp)).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SettingIcon(Icons.Filled.Tune)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("快门触感", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("${name}档 · 模块线性触感优先 · 拨盘 / 快门 / 保存 / 警示", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.secondaryContainer).clickable { activity.setting("hapticGear", ((gear + 1) % 3).toString()) }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text("${name}档", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary).clickable { activity.setting("hapticTest", gear.toString()) }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text("试震", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}
