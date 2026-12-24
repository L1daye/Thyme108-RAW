package app.thyme108.compose.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import org.json.JSONArray

private fun cropAspectLabel(s: String): String = s.ifEmpty { "4:3" }

private fun lookStateLabel(v: String): String = when (v) {
    "bw_hc" -> "高反差黑白"
    "film_warm" -> "FILM WARM · 胶片暖调"
    "film_cool" -> "冷青负片"
    "fade_matte" -> "哑光低反差"
    "custom" -> "自定义 .cube"
    else -> "OFF · 原图"
}

private fun rawClassOf(mode: String): String = when {
    mode.startsWith("bin") -> "bin"
    mode.startsWith("stack") -> "stack"
    mode.startsWith("hdr") -> "hdr"
    else -> "off"
}
private fun rawFactorOf(mode: String): String = if (mode.endsWith("3")) "3" else "2"
private fun rawModeFor(cls: String, factor: String): String = when (cls) {
    "bin" -> "bin$factor"
    "stack" -> "stack$factor"
    "hdr" -> "hdr$factor"
    else -> "off"
}

private fun focusBracketStateLabel(state: CameraState): String {
    val fb = state.focusBracket
    return when {
        fb.optBoolean("active") -> "运行中 ${fb.optInt("index") + 1}/${fb.optInt("plannedCount")}"
        fb.optBoolean("armed") -> "ARMED · 待命"
        else -> "OFF · 未武装"
    }
}

private fun focusBracketPlanText(state: CameraState): String {
    val fb = state.focusBracket
    if (fb.optBoolean("active")) return "运行中 · ${fb.optString("phase")} · ${fb.optInt("index") + 1}/${fb.optInt("plannedCount")} 张"
    val n = fb.optInt("plannedCount", 0)
    if (!fb.optBoolean("anchorAvailable", false) || n <= 0) return "起点：等待手动 MF 或 AF 有效预览结果…"
    val arr: JSONArray = fb.optJSONArray("plannedTargets") ?: JSONArray()
    val first = if (arr.length() > 0) arr.optDouble(0) else 0.0
    val last = if (arr.length() > 0) arr.optDouble(arr.length() - 1) else 0.0
    return "起点 ${"%.3f".format(fb.optDouble("anchorDiopter", 0.0))} D · ${n} 张 · ${"%.3f".format(first)} → ${"%.3f".format(last)} D · 步长 ${"%.2f".format(fb.optDouble("stepDiopter", 0.25))} D"
}

@Composable
fun ProSettingsPage(activity: ComposeCameraActivity, state: CameraState, onChoice: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 8.dp)) {
            SettingsKicker("PRO CONTROLS · ${displayVersionName(state.versionName)}")
            Text("专业控制", fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
            Text(
                "曝光监看、预览 Look、快门/ETTR 闭环、多帧灰卡、包围对焦、计算 RAW（Pixel Binning / 静态堆栈）与系统预设备份。临时 AE-L/AWB-L、武装/运行态与隐私 EXIF 不进预设。",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }
        MonitorCard(activity, state)
        Spacer(Modifier.height(12.dp))
        LookCard(activity, state)
        Spacer(Modifier.height(12.dp))
        WbCard(activity, state)
        Spacer(Modifier.height(12.dp))
        AeCard(activity, state)
        Spacer(Modifier.height(12.dp))
        ExposureCard(activity, state)
        Spacer(Modifier.height(12.dp))
        FocusBracketCard(activity, state)
        Spacer(Modifier.height(12.dp))
        RawComputeCard(activity, state)
        Spacer(Modifier.height(12.dp))
        PresetCard(activity, state)
        SettingsFooter(state.versionName)
    }
}

@Composable
private fun ProCard(title: String, stateText: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 19.dp).clip(RoundedCornerShape(26.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.86f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f), RoundedCornerShape(26.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            ProStatePill(stateText)
        }
        content()
    }
}

@Composable
private fun ProHint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp, lineHeight = 16.sp)
}

@Composable
private fun ProToggleRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(desc, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.5.sp, lineHeight = 15.sp)
        }
        Spacer(Modifier.width(8.dp))
        ThymeSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ProButton(text: String, primary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "proButtonBg")
    val fg by animateColorAsState(if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "proButtonFg")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .96f else 1f, animationSpec = ThymeSlowSpatialSpring, label = "proButtonPress")
    Box(
        modifier.graphicsLayer { scaleX = press; scaleY = press }.clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = fg)
    }
}

@Composable
private fun ProFieldHead(left: String, right: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(left, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(right, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary)
    }
}

// 1 — 监看与画幅 -----------------------------------------------------------------------------
@Composable
private fun MonitorCard(activity: ComposeCameraActivity, state: CameraState) {
    ProCard("监看与画幅", "${cropAspectLabel(state.cropAspect)} · 标准") {
        ProHint("画幅只写入 DNG DefaultUserCrop，不裁 RAW、内嵌预览或配对 JPEG；默认 4:3 不写裁切标签。")
        ThymeSegment(listOf("4:3", "3:2", "16:9", "65:24", "1:1").map { SegmentOption(it, it) }, cropAspectLabel(state.cropAspect)) { activity.setting("cropAspect", it) }
        ProToggleRow("假色曝光", "同一 288×384 帧的 Rec.709 亮度分区；开启时斑马纹暂时让位，峰值对焦仍绘制在顶层。", state.falseColorEnabled) { activity.setting("falseColorEnabled", if (it) "1" else "0") }
        ProToggleRow("亮度波形图", "按竖屏所见从左到右聚合，带 0/25/50/75/100% IRE 刻度；开启时显示在顶部卡片，关闭后原直方图模式继续。", state.waveformMode == "on") { activity.setting("waveformMode", if (it) "on" else "off") }
        ProReadout("画幅 ${cropAspectLabel(state.cropAspect)} · ${if (cropAspectLabel(state.cropAspect) == "4:3") "全幅，不写 DefaultUserCrop" else "裁切标记 DefaultUserCrop"} · 假色 ${if (state.falseColorEnabled) "开" else "关"} · 波形 ${if (state.waveformMode == "on") "开" else "关"}")
    }
}

// 2 — 预览 Look · 复古色彩 --------------------------------------------------------------------
@Composable
private fun LookCard(activity: ComposeCameraActivity, state: CameraState) {
    val look = state.previewLook.ifEmpty { "off" }
    val options = listOf("off" to "OFF · 原图", "bw_hc" to "高反差黑白", "film_warm" to "胶片暖调", "film_cool" to "冷青负片", "fade_matte" to "哑光低反差", "custom" to "自定义 .cube")
    ProCard("预览 Look · 复古色彩", lookStateLabel(look)) {
        ProHint("仅作用于 TextureView 取景预览：API 31+ 颜色矩阵 RenderEffect，API 33+ 自定义 .cube 使用 AGSL RuntimeShader。直方图、波形、假色、ETTR、灰卡、DNG RAW 与配对 JPEG 均保持原色。")
        options.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { (v, label) ->
                    val on = look == v
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                            .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable { activity.setting("previewLook", v) }.padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("3D LUT 文件", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(if (state.lookCubeName.isNotEmpty()) "${state.lookCubeName} · ${state.lookCubeSize} B · 不写入预设 JSON" else "未导入 · max 33³ · ≤ 4 MB · 不写入预设 JSON", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.5.sp)
            }
            ProButton("导入 .cube…", primary = true) { activity.importLookCubeSaf() }
        }
        ProToggleRow("DNG 无损 Look 元数据", "默认关 · 仅开启且 Look 非 off 时，在根 IFD0 写入 ProfileName / ProfileLookTableDims / Data / Encoding；不修改 RAW Bayer 像素。自定义 .cube 暂仅预览。", state.dngLookMetadataEnabled) { activity.setting("dngLookMetadataEnabled", if (it) "1" else "0") }
        ProReadout(lookStateLabel(look) + " · 仅预览 · DNG / JPEG 像素始终原色")
    }
}

// 3 — 白平衡 · 标定插值 -----------------------------------------------------------------------
@Composable
private fun WbCard(activity: ComposeCameraActivity, state: CameraState) {
    val manual = state.wbMode == "manual" || state.wbMode == "locked"
    var temp by remember { mutableStateOf(state.wbTempK.coerceIn(2000, 10000).toFloat()) }
    var tint by remember { mutableStateOf(state.wbTint.coerceIn(-50, 50).toFloat()) }
    LaunchedEffect(state.wbTempK) { temp = state.wbTempK.coerceIn(2000, 10000).toFloat() }
    LaunchedEffect(state.wbTint) { tint = state.wbTint.coerceIn(-50, 50).toFloat() }
    ProCard("白平衡 · 标定插值", if (manual) "MANUAL · ${state.wbTempK}K" else "AUTO") {
        ThymeSegment(listOf(SegmentOption("auto", "自动"), SegmentOption("manual", "手动 K + 色调")), if (manual) "manual" else "auto") { m ->
            activity.wb(m, temp.toInt(), tint.toInt())
        }
        ProFieldHead("色温", "${temp.toInt()}K")
        Slider(value = temp, onValueChange = { temp = it }, onValueChangeFinished = { activity.wb("manual", temp.toInt(), tint.toInt()) }, valueRange = 2000f..10000f, modifier = Modifier.fillMaxWidth())
        ProFieldHead("色调", "${tint.toInt()}")
        Slider(value = tint, onValueChange = { tint = it }, onValueChangeFinished = { activity.wb("manual", temp.toInt(), tint.toInt()) }, valueRange = -50f..50f, modifier = Modifier.fillMaxWidth())
        ProHint("− 绿 ← 0 → 洋红 + · 由本机 ColorMatrix1(D65)/ColorMatrix2(Light A) 按 mired 插值，线性增益以 G=1 归一。")
        ProFieldHead("取样框 · 按预览短边", if (state.grayZonePct == 8) "小 8%" else "中 16%")
        ThymeSegment(listOf(SegmentOption("8", "小 8%"), SegmentOption("16", "中 16%")), state.grayZonePct.toString(), height = 38.dp) { activity.setting("grayZonePct", it) }
        ProFieldHead("多帧中值降噪", "${state.grayFrames} 帧")
        ThymeSegment(listOf(SegmentOption("1", "1 帧"), SegmentOption("3", "3 帧"), SegmentOption("5", "5 帧")), state.grayFrames.toString(), height = 38.dp) { activity.setting("grayFrames", it) }
        ProHint("每帧剔除 RGB 任一道 ≥245 或 <15 的像素，有效率不足 60% 拒绝；多帧先逐帧取 RGB 中值，再对帧中值取中值，未完成前不改动旧 WB。")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProButton("应用手动 WB", primary = true, modifier = Modifier.weight(1f)) { activity.wb("manual", temp.toInt(), tint.toInt()) }
            ProButton("灰卡点测锁定", modifier = Modifier.weight(1f)) { activity.wbGrayAt(0.5f, 0.5f) }
            ProButton(if (state.awbLocked) "AWB-L 已锁" else "AWB-L 锁定", primary = state.awbLocked, modifier = Modifier.weight(1f), enabled = !manual && state.awbLockAvailable) { activity.awbLock(!state.awbLocked) }
        }
        ProReadout("WB ${state.wbMode.ifEmpty { "auto" }} · ${state.wbTempK}K / tint ${state.wbTint} · 增益 R ${"%.3f".format(state.resultGainR)} B ${"%.3f".format(state.resultGainB)} · 灰卡 ${state.grayFrames} 帧 ${state.grayZonePct}%")
    }
}

// 4 — 曝光 · 独立测光与锁定 -------------------------------------------------------------------
@Composable
private fun AeCard(activity: ComposeCameraActivity, state: CameraState) {
    ProCard("曝光 · 独立测光与锁定", if (state.aeLocked) "AE-L 开" else "AE-L 关") {
        ProHint("独立测光仅在本机 MAX_REGIONS_AE ≥ 1 时启用；开启后点按或拖动取景画面只移动测光框，不动对焦框。全手动 AE 关闭时 AE-L 自动禁用。")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProButton(if (state.aeLocked) "AE-L 已锁" else "AE-L 锁曝", primary = state.aeLocked, modifier = Modifier.weight(1f), enabled = state.aeLockAvailable) { activity.aeLock(!state.aeLocked) }
            ProButton(if (state.independentAeEnabled) "独立测光已开" else "独立测光点", primary = state.independentAeEnabled, modifier = Modifier.weight(1f), enabled = state.maxRegionsAe >= 1) { activity.independentAe(!state.independentAeEnabled, state.independentAeNx, state.independentAeNy) }
        }
        ProReadout("AE-L ${if (state.aeLocked) "开" else "关"} · 独立测光 ${if (state.independentAeEnabled) "开" else "关"} · MAX_REGIONS_AE ${state.maxRegionsAe} · AE_LOCK_AVAILABLE ${state.aeLockAvailable}")
    }
}

// 5 — 曝光闭环 · 快门下限与 ETTR ----------------------------------------------------------------
@Composable
private fun ExposureCard(activity: ComposeCameraActivity, state: CameraState) {
    val minShutter = state.minShutter.ifEmpty { "off" }
    ProCard("曝光闭环 · 快门下限与 ETTR", "下限 ${minShutter.uppercase()} · ETTR ${if (state.ettrEnabled) "ON" else "OFF"}") {
        ProHint("软件伺服只在未 AE-L、非 AEB/闪光自动且至少一项曝光参数可调时接管。预览与 108MP 抓拍共用同一等效 ISO / 快门契约；用户手动锁优先，上限触顶才允许慢于下限并标记 ceiling_fallback。")
        ProFieldHead("最低快门下限 min_shutter", if (minShutter == "off") "OFF" else minShutter)
        // Phase 4.5 hotfix: six-way ThymeSegment truncated 1/125→1/12 etc. Use a compact
        // 2×3 grouped layout (same 38dp row height, same labels) so all six stay readable.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ThymeSegment(listOf("off", "1/30", "1/60").map { SegmentOption(it, if (it == "off") "OFF" else it) }, minShutter, height = 38.dp) { activity.setting("minShutter", it) }
            ThymeSegment(listOf("1/125", "1/250", "1/500").map { SegmentOption(it, if (it == "off") "OFF" else it) }, minShutter, height = 38.dp) { activity.setting("minShutter", it) }
        }
        ProToggleRow("半自动 ETTR · 高光保护", "复用同一 288×384 亮度帧的 p99.5 与 p99.0；默认目标带 228–242（中心 235 ± 死区 7），步进阻尼并限速。EV 作为目标带微调，每 EV 移动中心约 6 灰阶；全手动或 AE-L 时挂起。", state.ettrEnabled) { activity.setting("ettrEnabled", if (it) "1" else "0") }
        ProToggleRow("手持抖动提醒", "仅开启时在 onResume 注册 TYPE_GYROSCOPE（UI 延迟），onPause/onDestroy 强制注销；5 样本滑动平均，安全阈值 ω = 0.0002 / 快门秒（rad/s），回差 35%。无陀螺仪自动降级。", state.handshakeWarningEnabled) { activity.setting("handshakeWarningEnabled", if (it) "1" else "0") }
        ProToggleRow("三脚架稳态快门", "开启后先进入 waiting_stable：连续 400 ms gyroRate < gyroThreshold 才触发拍摄，6 s 超时取消；等待期间可点画面上的“取消”。无陀螺仪时自动禁用。", state.tripodStabilityTrigger) { activity.setting("tripodStabilityTrigger", if (it) "1" else "0") }
        ProReadout("曝光闭环默认关闭 · min_shutter=${state.minShutter} · ETTR=${if (state.ettrEnabled) "on" else "off"} · 握稳提醒=${if (state.handshakeWarningEnabled) "on" else "off"}")
    }
}

// 6 — 包围对焦 · Focus Bracket -----------------------------------------------------------------
@Composable
private fun FocusBracketCard(activity: ComposeCameraActivity, state: CameraState) {
    val fb = state.focusBracket
    val shots = fb.optInt("configuredShots", 3).let { if (it in listOf(3, 5, 7)) it else 3 }
    val step = fb.optDouble("stepDiopter", 0.25).let { s -> listOf(0.15, 0.25, 0.5, 1.0).minByOrNull { kotlin.math.abs(it - s) } ?: 0.25 }
    val dir = if (fb.optString("direction") == "far_to_near") "far_to_near" else "near_to_far"
    val armed = fb.optBoolean("armed", false)
    val active = fb.optBoolean("active", false)

    fun cfg(newShots: Int = shots, newStep: Double = step, newDir: String = dir, newArmed: Boolean = armed) {
        activity.focusBracketConfig(newShots, newStep, newDir, newArmed)
    }

    ProCard("包围对焦 · Focus Bracket", focusBracketStateLabel(state)) {
        ProHint("固定机位景深堆栈素材：逐帧在屈光度空间移动马达，等预览回读收敛并稳定后再 arm B2。序列内锁定 ISO、快门与 WB，完成后还原；默认未武装，武装/运行态不写入偏好或预设。")
        ProFieldHead("张数 · 3 / 5 / 7", "$shots 张")
        ThymeSegment(listOf(3, 5, 7).map { SegmentOption(it.toString(), "$it 张") }, shots.toString(), height = 38.dp) { cfg(newShots = it.toInt()) }
        ProFieldHead("方向 · 屈光度递减即近→远", if (dir == "far_to_near") "远 → 近" else "近 → 远")
        ThymeSegment(listOf(SegmentOption("near_to_far", "近 → 远 · D↓"), SegmentOption("far_to_near", "远 → 近 · D↑")), dir, height = 38.dp) { cfg(newDir = it) }
        ProFieldHead("步长 · Diopter 线性", "%.2f D".format(step))
        ThymeSegment(listOf(0.15, 0.25, 0.50, 1.00).map { SegmentOption(if (it == 1.0) "1.00" else "%.2f".format(it), "%.2f D".format(it)) }, if (step == 1.0) "1.00" else "%.2f".format(step), height = 38.dp) { cfg(newStep = it.toDouble()) }
        ProReadout(focusBracketPlanText(state))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProButton(if (active) "停止包围对焦" else if (armed) "解除待命" else "武装包围对焦", primary = true, modifier = Modifier.weight(1f)) {
                if (active) activity.focusBracketCancel() else cfg(newArmed = !armed)
            }
            ProButton("停止", modifier = Modifier.weight(1f), enabled = active) { activity.focusBracketCancel() }
        }
        ProHint("起点锚定：手动 MF 取当前屈光度；AF 取当前有效预览结果帧 LENS_FOCUS_DISTANCE。目标钳位到 [0, maxDiopter] 并去重，唯一焦面不足 2 张时拦截。马达超时即安全中止，不产出脏序列。")
    }
}

// 7 — 计算 RAW · Pixel Binning / 堆栈 / HDR -----------------------------------------------------
@Composable
private fun RawComputeCard(activity: ComposeCameraActivity, state: CameraState) {
    val available = state.dngFeaturesAvailable
    val mode = state.rawComputeMode.ifEmpty { "off" }
    val cls = rawClassOf(mode)
    val factor = rawFactorOf(mode)
    val frames = state.rawComputeStackFrames
    val sequential = cls == "stack" || cls == "hdr"
    ProCard("计算 RAW · Pixel Binning / 堆栈 / HDR", if (available) state.rawComputeLabel else "仅JPEG · 已旁路") {
        ProHint("后台 LinearRaw：2×2 四相位质心对齐 27MP / 3×3 重叠对称加权 12MP（右侧裁 2 列）。单帧分箱、多帧静态平均或三曝光 HDR 融合；输出未压缩 RGB16 Linear DNG，非 SOF3 压缩。默认 OFF，不改变普通 108MP DNG。")
        if (!available) ProHint("当前输出为「仅JPEG」：不会抓取 B2 RAW16，计算 RAW 已安全旁路并整卡置灰；切回仅DNG或双存后可选择。")
        if (sequential) Text("此模式请使用静止机位拍摄", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        ProFieldHead("模式 · raw_compute_mode", if (available) state.rawComputeLabel else "仅JPEG · 已旁路")
        ThymeSegment(listOf(SegmentOption("off", "OFF"), SegmentOption("bin", "BIN"), SegmentOption("stack", "STACK"), SegmentOption("hdr", "HDR")), cls, height = 38.dp, enabled = available) { c ->
            activity.rawComputeConfig(rawModeFor(c, factor), frames)
        }
        ThymeSegment(listOf(SegmentOption("2", "2×2 · 27MP"), SegmentOption("3", "3×3 · 12MP")), factor, height = 38.dp, enabled = available) { f ->
            if (cls != "off") activity.rawComputeConfig(rawModeFor(cls, f), frames)
        }
        if (sequential) {
            ProFieldHead("静态堆栈帧数 · raw_stack_frames", "$frames 帧")
            ThymeSegment(listOf("3" to "3 帧", "5" to "5 帧").map { SegmentOption(it.first, it.second) }, frames.toString(), height = 38.dp, enabled = available) { f ->
                activity.rawComputeConfig(mode, f.toInt())
            }
            ProButton(if (state.rawComputeActive) "停止静态堆栈" else "停止静态堆栈", modifier = Modifier.fillMaxWidth(), enabled = state.rawComputeActive) { activity.rawComputeCancel() }
        }
        ProReadout(if (!available) "仅JPEG · 计算 RAW 不适用（无 DNG/B2/RAW 统计）" else if (cls == "off") "OFF · 保留原 108MP CFA / SOF3 路径" else "${state.rawComputeLabel} · ${if (state.rawComputeActive) "运行中 ${state.rawComputePhase}" else "待命"}")
    }
}

// 8 — 参数预设 C1 / C2 / C3 -------------------------------------------------------------------
@Composable
private fun PresetCard(activity: ComposeCameraActivity, state: CameraState) {
    var json by remember { mutableStateOf("") }
    ProCard("参数预设 C1 / C2 / C3", "JSON v1") {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PresetSlotRow("C1", state.presetC1Name, state.presetC1Saved, activity)
            PresetSlotRow("C2", state.presetC2Name, state.presetC2Saved, activity)
            PresetSlotRow("C3", state.presetC3Name, state.presetC3Saved, activity)
        }
        ProHint("快照：ISO、快门、EV、对焦、WB K/色调、定时、AEB、LSC、SOF3、峰值、斑马、水平仪、直方图、触感、假色/波形/画幅、minShutter、ETTR、握稳提醒、灰卡、previewLook、dngLookMetadataEnabled、autoQuickReview、focusBracketShots/Step/Direction，以及 rawComputeMode、rawStackFrames。旧 schemaVersion=1 的 23/26/31/34/37 字段文件仍可导入；新字段缺失回退 off / 3；当前导出 39 字段。武装/运行态、自定义 .cube 数据、隐私 EXIF/GPS、动态抖动告警和临时锁定不写入。")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ProButton("导出预设到文件…", primary = true, modifier = Modifier.weight(1f)) { activity.exportPresetsSaf() }
            ProButton("从文件导入预设…", modifier = Modifier.weight(1f)) { activity.importPresetsSaf() }
        }
        ProHint("系统 SAF：导出建议到 Download/thyme108_presets.json；导入先完整校验，超限、非 JSON、非法或未知字段均拒绝，现有 C1–C3 保持不变。")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ProButton("导出 JSON", modifier = Modifier.weight(1f)) { json = activity.exportPresets() }
            ProButton("导入 JSON", modifier = Modifier.weight(1f)) { activity.importPresets(json) }
            ProButton("导出文件", modifier = Modifier.weight(1f)) { activity.exportPresetFile() }
            ProButton("导入文件", modifier = Modifier.weight(1f)) { activity.importPresetFile() }
        }
        OutlinedTextField(
            value = json, onValueChange = { json = it },
            placeholder = { Text("导出后在此显示 schemaVersion 1 JSON；导入时先完整校验，失败不会改动现有槽位。", fontSize = 10.5.sp) },
            modifier = Modifier.fillMaxWidth().height(92.dp), textStyle = MaterialTheme.typography.bodySmall,
        )
        ProReadout("空槽可保存当前参数；应用预设不会开启 GPS。")
    }
}

private enum class PresetActionStyle { PRIMARY, SECONDARY, OUTLINED }

@Composable
private fun PresetActionButton(text: String, style: PresetActionStyle, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = when (style) {
        PresetActionStyle.PRIMARY -> MaterialTheme.colorScheme.primary
        PresetActionStyle.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
        PresetActionStyle.OUTLINED -> Color.Transparent
    }
    val fg = when (style) {
        PresetActionStyle.PRIMARY -> MaterialTheme.colorScheme.onPrimary
        PresetActionStyle.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
        PresetActionStyle.OUTLINED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .96f else 1f, ThymeSlowSpatialSpring, label = "presetActionPress")
    val shape = RoundedCornerShape(18.dp)
    val m = modifier.height(36.dp).graphicsLayer { scaleX = press; scaleY = press }.clip(shape).background(bg)
    val outlined = if (style == PresetActionStyle.OUTLINED) m.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .72f), shape) else m
    Box(
        outlined
            .clickable(interactionSource = interaction, indication = null) { onClick() }.padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
    }
}

@Composable
private fun PresetSlotRow(slot: String, name: String, saved: Boolean, activity: ComposeCameraActivity) {
    var local by remember(slot) { mutableStateOf(name) }
    LaunchedEffect(name) { if (name != local) local = name }
    val shape = RoundedCornerShape(16.dp)
    val fieldShape = RoundedCornerShape(20.dp)
    val borderColor = if (local != name) MaterialTheme.colorScheme.primary.copy(alpha = .55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .60f)
    val statusText = if (saved) (if (name.isBlank()) "已保存" else "已保存 · $name") else "未保存"
    val statusBg = if (saved) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
    val statusFg = if (saved) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .24f), shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.height(26.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = .14f))
                    .padding(horizontal = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(slot, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.height(22.dp).clip(RoundedCornerShape(11.dp)).background(statusBg).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(statusText, fontSize = 10.5.sp, lineHeight = 13.sp, color = statusFg, maxLines = 1)
            }
        }
        Box(
            Modifier.fillMaxWidth().height(40.dp).clip(fieldShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(1.dp, borderColor, fieldShape)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = local,
                onValueChange = { if (it.length <= 24) local = it },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = FontFamily.Serif,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                        if (local.isEmpty()) {
                            Text(
                                "可选短名称",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = TextStyle(
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.sp,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                            )
                        }
                        inner()
                    }
                },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PresetActionButton("保存", PresetActionStyle.PRIMARY, Modifier.weight(1f)) { activity.savePreset(slot, local) }
            PresetActionButton("应用", PresetActionStyle.SECONDARY, Modifier.weight(1f)) { activity.applyPreset(slot) }
            PresetActionButton("重置", PresetActionStyle.OUTLINED, Modifier.weight(1f)) { activity.resetPreset(slot) }
        }
    }
}
