package app.thyme108.compose.ui.camera

import androidx.compose.foundation.background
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState

/**
 * Two-page pull-down tool drawer (常用 / 快捷). Closed state is not composed at all by the
 * caller, so there is no invisible layer to swallow touches (native fix for the old browser click-through).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsDrawer(visible: Boolean, state: CameraState, activity: ComposeCameraActivity, onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    if (!visible) return
    var page by remember { mutableIntStateOf(0) }
    var burstOpen by remember { mutableStateOf(false) }
    var burstAeb by remember { mutableStateOf(false) }
    var aebCount by remember { mutableIntStateOf(state.aebCount.coerceIn(3, 5)) }
    var aebStep by remember { mutableIntStateOf(if (state.aebStepTenths == 5) 5 else if (state.aebStepTenths == 20) 20 else 10) }
    LaunchedEffect(visible) { if (!visible) { page = 0; burstOpen = false } }
    Column(Modifier.fillMaxWidth().padding(top = 48.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).padding(14.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            SegmentedButton(selected = page == 0, onClick = { page = 0 }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("常用") }
            SegmentedButton(selected = page == 1, onClick = { page = 1 }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("快捷") }
        }
        if (page == 0) CommonPage(state, activity, burstOpen, { burstOpen = it }, burstAeb, { burstAeb = it }, aebCount, { aebCount = it }, aebStep, { aebStep = it }, onOpenSettings)
        else QuickPage(state, activity)
    }
}

@Composable
private fun CommonPage(state: CameraState, activity: ComposeCameraActivity, burstOpen: Boolean, onBurstOpen: (Boolean)->Unit, burstAeb: Boolean, onBurstAeb: (Boolean)->Unit, aebCount: Int, onAebCount: (Int)->Unit, aebStep: Int, onAebStep: (Int)->Unit, onOpenSettings: ()->Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0 to "关", 2 to "2S", 5 to "5S", 10 to "10S").forEach { (sec, label) ->
            val on = state.countdown == sec
            Text(label, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontSize = 12.sp, modifier = Modifier.weight(1f).background(if (on) MaterialTheme.colorScheme.primary else Color(0x33222222), RoundedCornerShape(50)).clickable { activity.setting("countdown", sec.toString()) }.padding(7.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
    Spacer(Modifier.height(10.dp))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            DrawerTile("设置", "⚙", false) { onOpenSettings() }
            DrawerTile("参考线", "#", state.grid != 0) { activity.setting("grid", when (state.grid) { 0 -> "thirds"; 1 -> "golden"; else -> "off" }) }
            DrawerTile("定时连拍◢", "⏱", burstOpen) { onBurstOpen(!burstOpen) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            DrawerTile(if (state.skipJpeg) "仅DNG" else "双存", "▣", state.skipJpeg) { activity.setting("skipJpeg", if (state.skipJpeg) "0" else "1") }
            DrawerTile("峰值对焦", "▲", state.peaking) { activity.setting("peaking", if (state.peaking) "0" else "1") }
            DrawerTile("过曝斑马纹", "▦", state.zebra) { activity.setting("zebra", if (state.zebra) "0" else "1") }
        }
    }
    if (burstOpen) {
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("定时连拍", Modifier.weight(1f).background(if (!burstAeb) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp)).clickable { onBurstAeb(false) }.padding(6.dp), fontSize = 12.sp)
            Text("包围曝光 AEB", Modifier.weight(1f).background(if (burstAeb) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(10.dp)).clickable { onBurstAeb(true) }.padding(6.dp), fontSize = 12.sp)
        }
        if (burstAeb) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf(3 to "3 张", 5 to "5 张").forEach { (v, l) -> Text(l, Modifier.clickable { onAebCount(v) }.padding(4.dp), fontSize = 11.sp, color = if (aebCount == v) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) } }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { listOf(5 to "±0.5 EV", 10 to "±1 EV", 20 to "±2 EV").forEach { (v, l) -> Text(l, Modifier.clickable { onAebStep(v) }.padding(4.dp), fontSize = 11.sp, color = if (aebStep == v) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) } }
            Text("固定机位 · $aebCount 张串行 −Δ / 0 / +Δ · 完成后还原参数", fontSize = 10.sp)
            Text(if (state.aebActive || state.aebArmed) "取消 AEB" else "开始 AEB", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, modifier = Modifier.clickable { if (state.aebActive || state.aebArmed) activity.aebCancel() else activity.aebConfig(aebCount, aebStep, true) }.padding(4.dp))
        } else {
            Text("张数 3 / 5 / 10 / ∞ · 间隔 0s / 3s / 5s / 10s / 30s · 定时连拍", fontSize = 10.sp)
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("PRO · 快捷控制", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        ProChip("AWB-L", state.awbLocked) { activity.awbLock(!state.awbLocked) }
        ProChip("AE-L", state.aeLocked) { activity.aeLock(!state.aeLocked) }
        ProChip("独立测光", state.independentAeEnabled) { activity.independentAe(!state.independentAeEnabled, state.independentAeNx.toFloat(), state.independentAeNy.toFloat()) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("预设", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ProChip("C1", state.presetC1Saved) { activity.applyPreset("C1") }
        ProChip("C2", state.presetC2Saved) { activity.applyPreset("C2") }
        ProChip("C3", state.presetC3Saved) { activity.applyPreset("C3") }
        ProChip("设置…", false) { onOpenSettings() }
    }
}

@Composable
private fun QuickPage(state: CameraState, activity: ComposeCameraActivity) {
    data class QuickEntry(val label: String, val glyph: String, val on: Boolean, val click: () -> Unit)
    val entries = listOf(
        QuickEntry("电子水平仪", "◉", state.levelEnabled) { activity.setting("levelEnabled", if (state.levelEnabled) "0" else "1") },
        QuickEntry("MF放大镜", "⊕", state.loupeEnabled) { activity.setting("loupeEnabled", if (state.loupeEnabled) "0" else "1") },
        QuickEntry("假色曝光", "▥", state.falseColorEnabled) { activity.setting("falseColorEnabled", if (state.falseColorEnabled) "0" else "1") },
        QuickEntry("波形图", "∿", state.waveformMode == "on") { activity.setting("waveformMode", if (state.waveformMode == "on") "off" else "on") },
        QuickEntry("SOF3无损", "◆", state.dngLosslessEnabled) { activity.setting("dngLosslessEnabled", if (state.dngLosslessEnabled) "0" else "1") },
        QuickEntry("LSC校正", "☀", state.lscEnabled) { activity.setting("lscEnabled", if (state.lscEnabled) "0" else "1") },
        QuickEntry("防抖提醒", "≈", state.handshakeWarningEnabled) { activity.setting("handshakeWarningEnabled", if (state.handshakeWarningEnabled) "0" else "1") },
        QuickEntry("关背光·Root", "◐", state.backlightOffCapture) { activity.setting("backlightOffCapture", if (state.backlightOffCapture) "0" else "1") },
        QuickEntry("限流充·Root", "═", state.lowTempChargeLimit) { activity.setting("lowTempChargeLimit", if (state.lowTempChargeLimit) "0" else "1") },
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { (label, glyph, on, click) -> DrawerTile(label, glyph, on) { click() } }
            }
        }
    }
}

@Composable
private fun DrawerTile(label: String, glyph: String, active: Boolean, onClick: () -> Unit) {
    Column(Modifier.width(112.dp).clickable { onClick() }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(58.dp).background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape), contentAlignment = Alignment.Center) {
            Text(glyph, color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontSize = 22.sp)
        }
        Text(label, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun ProChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(label, fontSize = 11.sp, color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(50)).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 5.dp))
}
