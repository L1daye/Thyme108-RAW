package app.thyme108.compose.ui.settings

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.camera.FILTER_CATEGORIES
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.tabularNums
import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONObject

/** Built-in order shown in the dedicated Look page and mirrored by the viewfinder strip. */
internal val LOOK_PRESET_ORDER: List<Pair<String, String>> = listOf(
    "off" to "原图",
    "vivid" to "生动",
    "bw_hc" to "高反差黑白",
    "bw_gold" to "黑金",
    "film_warm" to "胶片暖调",
    "film_cool" to "冷青负片",
    "fade_matte" to "哑光低反差",
    "jp_fresh" to "日系",
    "cinematic" to "青橙",
)

internal fun lookDisplayName(state: CameraState): String {
    val id = state.previewLook.ifEmpty { "off" }
    if (id == "off") return "原图"
    if (id == "custom") return state.lookCubeName.ifEmpty { "自定义 LUT" }
    return LOOK_PRESET_ORDER.firstOrNull { it.first == id }?.second
        ?: state.lookLabel.ifEmpty { id }
}

private data class LutListItem(
    val id: String,
    val displayName: String,
    val shortName: String,
    val size: Int,
    val bytes: Long,
    val favorite: Boolean,
    val order: Int,
    val selected: Boolean,
    val migratedFrom: String,
    val builtIn: Boolean,
    val kind: String,
    val description: String,
    val source: String,
    val category: String,
    val filmProfile: String,
    val printProfile: String,
    val processMode: String,
    val hasHalationHint: Boolean,
)

private fun parseLutList(json: String): List<LutListItem> {
    val root = JSONObject(json)
    if (!root.optBoolean("ok", false)) throw IllegalStateException(root.optString("message", "读取 LUT 库失败"))
    val arr = root.optJSONArray("luts") ?: return emptyList()
    val out = ArrayList<LutListItem>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        out.add(
            LutListItem(
                id = o.optString("id"),
                displayName = o.optString("displayName"),
                shortName = o.optString("shortName", ""),
                size = o.optInt("size"),
                bytes = o.optLong("bytes"),
                favorite = o.optBoolean("favorite", false),
                order = o.optInt("order", i),
                selected = o.optBoolean("selected", false),
                migratedFrom = o.optString("migratedFrom", ""),
                builtIn = o.optBoolean("builtIn", false),
                kind = o.optString("kind", ""),
                description = o.optString("description", ""),
                source = o.optString("source", ""),
                category = o.optString("category", ""),
                filmProfile = o.optString("filmProfile", ""),
                printProfile = o.optString("printProfile", ""),
                processMode = o.optString("processMode", ""),
                hasHalationHint = o.optBoolean("hasHalationHint", false),
            )
        )
    }
    return out.sortedBy { it.order }
}

private fun lutBytesLabel(bytes: Long): String {
    val raw = String.format(Locale.US, "%,d B", bytes)
    return if (bytes >= 1024L) raw + String.format(Locale.US, " · %.1f KB", bytes / 1024.0) else raw
}

private fun validateLutName(raw: String): String? {
    val s = raw.trim()
    if (s.isEmpty()) return "名称不能为空"
    if (s.length > 96) return "名称最多 96 个字符"
    for (ch in s) if (Character.isISOControl(ch)) return "名称不能包含控制字符或换行"
    return null
}

@Composable
private fun BuiltinPresetTile(
    id: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "lookPresetTileBg",
    )
    val fg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "lookPresetTileFg",
    )
    Column(
        modifier
            .height(64.dp)
            .clip(shape)
            .background(bg, shape)
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            color = fg,
            fontFamily = FontFamily.Serif,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
        if (selected) {
            Spacer(Modifier.height(4.dp))
            Text(
                "当前",
                color = MaterialTheme.colorScheme.onPrimary,
                fontFamily = FontFamily.Serif,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.onPrimary.copy(alpha = .16f))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
    }
}

/** Read-only spectral film tile with SPK/FOTU provenance and a preference-backed favorite star. */
@Composable
private fun SpectralLutTile(
    item: LutListItem,
    selected: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "spectralTileBg",
    )
    val fg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "spectralTileFg",
    )
    val badge = item.source.ifEmpty { "SPK" }
    Box(
        modifier
            .height(86.dp)
            .clip(shape)
            .background(bg, shape)
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f),
                shape,
            )
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "光谱胶片 ${item.displayName}，来源 $badge，${if (item.favorite) "已收藏" else "未收藏"}，${if (selected) "已选中" else "点击选择"}"
            },
    ) {
        Text(
            badge,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
            fontFamily = FontFamily.Serif,
            fontSize = 8.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 6.dp, top = 6.dp)
                .clip(RoundedCornerShape(50))
                .background(if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = .15f) else MaterialTheme.colorScheme.primary.copy(alpha = .12f))
                .padding(horizontal = 5.dp, vertical = 1.dp),
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(30.dp)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onFavorite)
                .semantics {
                    role = Role.Button
                    contentDescription = if (item.favorite) "取消收藏 ${item.displayName}" else "收藏 ${item.displayName}"
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (item.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = null,
                tint = if (item.favorite) (if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
                else (if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = .72f) else MaterialTheme.colorScheme.onSurfaceVariant),
                modifier = Modifier.size(18.dp),
            )
        }
        Column(
            Modifier.align(Alignment.Center).fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 16.dp, bottom = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                item.shortName.ifEmpty { item.displayName },
                color = fg,
                fontFamily = FontFamily.Serif,
                fontSize = 10.8.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (selected) "当前 · ${item.kind.ifEmpty { item.category }}" else item.kind.ifEmpty { item.category },
                color = fg.copy(alpha = .72f),
                fontFamily = FontFamily.Serif,
                fontSize = 8.sp,
                lineHeight = 10.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SpectralCategoryChip(
    key: String,
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        "$label $count",
        color = fg,
        fontFamily = FontFamily.Serif,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f), shape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "光谱胶片分类 $label，$count 支"
                stateDescription = if (selected) "已选中" else "未选中"
            }
            .padding(horizontal = 11.dp, vertical = 8.dp),
    )
}

@Composable
private fun LutActionButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(13.dp)
    val bg = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .40f)
        danger -> MaterialTheme.colorScheme.errorContainer.copy(alpha = .72f)
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val fg = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .42f)
        danger -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Box(
        modifier
            .height(34.dp)
            .clip(shape)
            .background(bg, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = fg,
            fontFamily = FontFamily.Serif,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun LutLibraryRow(
    item: LutListItem,
    index: Int,
    count: Int,
    actuallySelected: Boolean,
    onSelect: () -> Unit,
    onFavorite: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val border = if (actuallySelected) MaterialTheme.colorScheme.primary.copy(alpha = .78f)
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .24f)
    val bg = if (actuallySelected) MaterialTheme.colorScheme.primary.copy(alpha = .085f)
    else MaterialTheme.colorScheme.surfaceContainer
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg, shape)
            .border(1.dp, border, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onSelect)
                    .padding(vertical = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.displayName,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = FontFamily.Serif,
                        fontSize = 15.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (actuallySelected) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "当前",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontFamily = FontFamily.Serif,
                            fontSize = 9.5.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    "${item.size}³ · ${lutBytesLabel(item.bytes)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Serif,
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    style = TextStyle().tabularNums(),
                )
                if (item.migratedFrom.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "已从旧版 ${item.migratedFrom} 迁移，原文件保留",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .80f),
                        fontFamily = FontFamily.Serif,
                        fontSize = 9.5.sp,
                        lineHeight = 13.sp,
                    )
                }
            }
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClick = onFavorite)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (item.favorite) "取消收藏 ${item.displayName}" else "收藏 ${item.displayName}"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (item.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = null,
                    tint = if (item.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(23.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            LutActionButton("上移", Modifier.weight(1f), enabled = index > 0, onClick = onMoveUp)
            LutActionButton("下移", Modifier.weight(1f), enabled = index < count - 1, onClick = onMoveDown)
            LutActionButton("重命名", Modifier.weight(1f), onClick = onRename)
            LutActionButton("删除", Modifier.weight(1f), danger = true, onClick = onDelete)
        }
    }
}

/**
 * v1.3.0 film grain card: strength off/weak/strong, size fine/coarse, and an independent
 * bake-to-JPEG switch. Pure luma, zero chroma noise, DNG RAW16 and IFD0 previews stay clean.
 */
private fun grainPreviewStatusText(mode: String, active: Boolean): String = when {
    !active -> "关"
    mode == "agsl_grain_only" -> "仅颗粒实时预览"
    mode == "agsl_chain_color_grain" -> "已串联色彩与颗粒预览"
    mode == "agsl_chain_halation_grain" -> "已串联红色光晕与颗粒预览"
    mode == "agsl_chain_color_halation_grain" -> "已串联色彩/LUT → 光晕 → 颗粒预览"
    mode.startsWith("unsupported_api_") -> "当前系统不支持实时颗粒预览（仅 JPEG 写入）"
    mode == "fallback_none" -> "实时颗粒预览不可用（仅 JPEG 写入）"
    else -> "等待实时预览"
}

private fun halationPreviewStatusText(mode: String, active: Boolean): String = when {
    !active -> "关"
    mode == "agsl_halation_only" -> "仅红色光晕实时预览"
    mode == "agsl_chain_color_halation" -> "已串联色彩/LUT 与红色光晕预览"
    mode == "agsl_chain_halation_grain" -> "已串联红色光晕与颗粒预览"
    mode == "agsl_chain_color_halation_grain" -> "已串联色彩/LUT → 光晕 → 颗粒预览"
    mode == "suppressed_mono108" -> "mono108 黑白模式已抑制彩色光晕"
    mode.startsWith("unsupported_api_") -> "当前系统不支持实时光晕预览（仅 JPEG 写入）"
    mode == "fallback_none" -> "实时光晕预览不可用（仅 JPEG 写入）"
    else -> "等待实时预览"
}

/**
 * v1.4.0 Batch 2 halation: independent off/subtle/strong control and JPEG-only bake switch.
 * hasHalationHint remains a per-LUT manifest/JSON hint (all 20 SPK entries are false; future
 * licensed Fotufilm CineStill 800T/400D entries can opt into a UI hint without changing schema).
 */
@Composable
private fun HalationCard(activity: ComposeCameraActivity, state: CameraState) {
    val strength = state.halationStrength
    var bakeLocal by remember { mutableStateOf(state.halationBakeJpeg) }
    LaunchedEffect(state.halationBakeJpeg) { bakeLocal = state.halationBakeJpeg }
    val active = strength != "off"
    val strengthText = when (strength) {
        "subtle" -> "轻 · Subtle"
        "strong" -> "强 · Strong"
        else -> "关"
    }
    val previewStatus = halationPreviewStatusText(state.halationRenderMode, active)
    ProCard("红色光晕 · Halation", if (active) strengthText else "关") {
        ProHint("CineStill 800T 风格暖橙红扩散：在色彩/LUT 之后提取 BT.601 Y > 0.72 的柔膝高光，经高斯扩散后以 R 1.00 / G 0.22 / B 0.03 加性叠加，再施加颗粒。只改变实时预览与 JPEG，DNG RAW16 与 IFD0 始终保持纯净。")
        Text(
            "强度",
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = FontFamily.Serif,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        ThymeSegment(
            listOf(SegmentOption("off", "关"), SegmentOption("subtle", "轻"), SegmentOption("strong", "强")),
            strength,
            height = 40.dp,
        ) { activity.setting("halationStrength", it) }
        ProToggleRow(
            "直出 JPEG 写入红色光晕",
            "独立于「直出 JPEG 应用滤镜」与「直出 JPEG 写入颗粒」。开启后，即使未开启滤镜烘焙或颗粒，也可单独向 jpeg_only / dng_jpeg 配对 JPEG 写入光晕；有 LUT 时顺序固定为 色彩/LUT → 光晕 → 颗粒。mono108 黑白配对 JPEG 不叠加彩色光晕；DNG RAW16 与 IFD0 预览始终无光晕。",
            bakeLocal,
        ) {
            bakeLocal = it
            activity.setting("halationBakeJpeg", if (it) "1" else "0")
        }
        if (Build.VERSION.SDK_INT < 33) {
            ProHint("当前 Android ${Build.VERSION.SDK_INT}：不支持实时光晕预览，取景保持无光晕；JPEG-only 原生烘焙在 API 29+ 可用，开启上方开关后仍可写入 JPEG。")
        } else {
            ProHint("实时预览采用单 pass 双环 AGSL 近似可分离高斯，固定暖橙红染色并加性叠加；烘焙使用原生 C -O3 的 1/8 分辨率高光超额浮点图、双 pass 可分离高斯与双线性上采样。预览状态：$previewStatus。")
        }
        ProHint("hasHalationHint 提示位已预留：当前 20 支 spektrafilm 均为 false；Fotufilm 仍为 0/54，未烘焙的 CineStill 800T/400D 不会伪装为内置 LUT。光晕是独立的通用红色光晕效果，不改变所选 LUT 的色彩矩阵。")
        ProReadout(
            "光晕 $strengthText · 直出 JPEG 写入 ${if (bakeLocal) "开" else "关"} · 实时预览 $previewStatus · 仅 JPEG，DNG 无光晕",
            serifNum = true,
        )
    }
}

@Composable
private fun FilmGrainCard(activity: ComposeCameraActivity, state: CameraState) {
    val strength = state.grainStrength
    val size = state.grainSize
    var bakeLocal by remember { mutableStateOf(state.grainBakeJpeg) }
    LaunchedEffect(state.grainBakeJpeg) { bakeLocal = state.grainBakeJpeg }
    val active = strength != "off"
    val strengthText = when (strength) {
        "weak" -> "弱"
        "strong" -> "强"
        else -> "关"
    }
    val sizeText = if (size == "coarse") "粗" else "细"
    val previewStatus = grainPreviewStatusText(state.grainRenderMode, active)
    ProCard("胶片颗粒", if (active) "$strengthText · $sizeText" else "关") {
        ProHint("纯单色亮度颗粒（零彩噪）· 中调饱满、暗部与高光收敛 · Android 13+ 实时预览，全版本支持 JPEG 写入。")
        Text(
            "强度",
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = FontFamily.Serif,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        ThymeSegment(
            listOf(SegmentOption("off", "关"), SegmentOption("weak", "弱"), SegmentOption("strong", "强")),
            strength,
            height = 40.dp,
        ) { activity.setting("grainStrength", it) }
        Text(
            "大小 · ${if (size == "coarse") "粗 · Large Grain" else "细 · Small Grain"}",
            color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = .42f),
            fontFamily = FontFamily.Serif,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        ThymeSegment(
            listOf(SegmentOption("fine", "细"), SegmentOption("coarse", "粗")),
            size,
            height = 38.dp,
            enabled = active,
        ) { activity.setting("grainSize", it) }
        if (!active) ProHint("强度为「关」：大小选择柔和置灰，不参与预览或写入。")
        ProToggleRow(
            "直出 JPEG 写入颗粒",
            "独立于「直出 JPEG 应用滤镜」。开启后即使选择原图，也向 jpeg_only、dng_jpeg 配对 JPEG 与 mono108 黑白配对 JPEG 写入颗粒；DNG RAW16 与 IFD0 预览始终无颗粒。",
            bakeLocal,
        ) {
            bakeLocal = it
            activity.setting("grainBakeJpeg", if (it) "1" else "0")
        }
        if (Build.VERSION.SDK_INT < 33) {
            ProHint("当前 Android ${Build.VERSION.SDK_INT}：实时颗粒预览不可用，预览保持无颗粒；直出 JPEG 写入全版本可用。")
        } else {
            ProHint("实时预览使用固定 seed，画面不爬噪；每次快门使用独立随机 seed，连拍颗粒位置不重复。预览状态：$previewStatus。")
        }
        ProReadout(
            "颗粒 $strengthText · 大小 $sizeText · 直出 JPEG 写入 ${if (bakeLocal) "开" else "关"} · 实时预览 $previewStatus · 仅 JPEG，DNG 无颗粒",
            serifNum = true,
        )
    }
}

/**
 * Batch B third settings page: eight built-in film presets + original, full multi-.cube LUT
 * library management, and the two output/metadata switches. All copy uses real Serif; every
 * changing number uses tabularNums(); containers reuse ProCard/SettingsCommon.
 */
@Composable
fun SettingsLookPage(activity: ComposeCameraActivity, state: CameraState) {
    var luts by remember { mutableStateOf<List<LutListItem>>(emptyList()) }
    var listError by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var noticeError by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LutListItem?>(null) }
    var deleteTarget by remember { mutableStateOf<LutListItem?>(null) }

    fun reloadLuts() {
        try {
            luts = parseLutList(activity.listLuts())
            listError = ""
        } catch (t: Throwable) {
            luts = emptyList()
            listError = t.message ?: "读取 LUT 库失败"
        }
    }

    fun showOpResult(raw: String) {
        val o = runCatching { JSONObject(raw) }.getOrNull()
        val ok = o?.optBoolean("ok", false) == true
        notice = o?.optString("message", if (ok) "操作成功" else "操作失败") ?: "操作失败"
        noticeError = !ok
        reloadLuts()
    }

    LaunchedEffect(state.lutCount, state.activeLutId, state.previewLook, state.lookCubeName) {
        reloadLuts()
    }
    LaunchedEffect(state.safCubeSeq) {
        if (state.safCubeSeq > 0) {
            reloadLuts()
            notice = state.safCubeResult.ifEmpty { "SAF 导入结束" }
            noticeError = state.safCubeState != "ok"
        }
    }

    val previewLook = state.previewLook.ifEmpty { "off" }
    val builtinLuts = remember(luts) { luts.filter { it.builtIn } }
    val userLuts = remember(luts) { luts.filterNot { it.builtIn } }
    var spectralCategory by remember { mutableStateOf("all") }
    val visibleBuiltins = remember(builtinLuts, spectralCategory) {
        when (spectralCategory) {
            "all" -> builtinLuts
            "fav" -> builtinLuts.filter { it.favorite }
            "user" -> emptyList()
            else -> builtinLuts.filter { it.category == spectralCategory }
        }
    }
    fun spectralCount(key: String): Int = when (key) {
        "all" -> builtinLuts.size
        "fav" -> builtinLuts.count { it.favorite }
        "user" -> userLuts.size
        else -> builtinLuts.count { it.category == key }
    }
    val intensity = state.lookIntensity.coerceIn(0, 100)
    var sliderLocal by remember { mutableFloatStateOf(intensity.toFloat()) }
    var lastSentIntensity by remember { mutableIntStateOf(intensity) }
    var draggingIntensity by remember { mutableStateOf(false) }
    // Optimistic local switch state: rapid consecutive taps must each flip the control even
    // before the 500 ms snapshot poll catches up with the native preference.
    var bakeLocal by remember { mutableStateOf(state.lookBakeJpeg) }
    var dngMetaLocal by remember { mutableStateOf(state.dngLookMetadataEnabled) }
    LaunchedEffect(state.lookBakeJpeg) { bakeLocal = state.lookBakeJpeg }
    LaunchedEffect(state.dngLookMetadataEnabled) { dngMetaLocal = state.dngLookMetadataEnabled }
    LaunchedEffect(state.lookIntensity) {
        if (!draggingIntensity && state.lookIntensity != lastSentIntensity) {
            sliderLocal = state.lookIntensity.toFloat()
            lastSentIntensity = state.lookIntensity
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 8.dp)) {
            SettingsKicker("LOOK PRESETS · ${displayVersionName(state.versionName)}")
            Text("滤镜预设", fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.6).sp)
            Text(
                "取景预览、8 款内置胶片矩阵、${builtinLuts.size} 支只读 THYMELUT 光谱胶片、CineStill 800T 风格红色光晕、有机胶片颗粒与用户 3D LUT 库集中管理。支持分类筛选与内置收藏；JPEG 可按需直出烘焙，DNG RAW16 像素与内嵌预览始终保持原色无损、无光晕、无颗粒。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Serif,
                fontSize = 11.5.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // 1 — Built-in film presets + default strength -----------------------------------------
        ProCard("内置胶片预设", lookDisplayName(state)) {
            ProHint("原图 + 8 款内置风格，由同一组颜色矩阵驱动 GPU 取景预览与 JPEG 烘焙。强度 0% 严格等同原图，100% 为标定风格；滑杆实时联动取景预览。")
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LOOK_PRESET_ORDER.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (id, label) ->
                            BuiltinPresetTile(
                                id = id,
                                label = label,
                                selected = previewLook == id,
                                onClick = {
                                    activity.setting("previewLook", id)
                                    notice = ""
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "默认强度 · 0–100%",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontFamily.Serif,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${sliderLocal.roundToInt().coerceIn(0, 100)}%",
                    color = MaterialTheme.colorScheme.primary,
                    fontFamily = FontFamily.Serif,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle().tabularNums(),
                )
            }
            Slider(
                value = sliderLocal.coerceIn(0f, 100f),
                onValueChange = { raw ->
                    draggingIntensity = true
                    val v = raw.coerceIn(0f, 100f)
                    sliderLocal = v
                    val iv = v.roundToInt().coerceIn(0, 100)
                    if (iv != lastSentIntensity) {
                        lastSentIntensity = iv
                        activity.setting("lookIntensity", iv.toString())
                    }
                },
                onValueChangeFinished = {
                    draggingIntensity = false
                    val iv = sliderLocal.roundToInt().coerceIn(0, 100)
                    if (iv != lastSentIntensity) {
                        lastSentIntensity = iv
                        activity.setting("lookIntensity", iv.toString())
                    }
                },
                valueRange = 0f..100f,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProButton("恢复原图", primary = previewLook != "off", modifier = Modifier.weight(1f)) {
                    activity.setting("previewLook", "off")
                    notice = ""
                }
                Text(
                    "当前：${lookDisplayName(state)} · ${intensity}%",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Serif,
                    fontSize = 10.8.sp,
                    lineHeight = 15.sp,
                    style = TextStyle().tabularNums(),
                    modifier = Modifier.weight(1.6f),
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        // 1.2 — Read-only open spectral film library (THYMELUT, CC BY-SA 4.0) ------------------
        ProCard("光谱胶片预设", "${builtinLuts.size} 支 · THYMELUT · CC BY-SA 4.0") {
            ProHint("spektrafilm 光谱模型与派生 LUT：Andrea Volpato · https://github.com/andreavolpato/spektrafilm · CC BY-SA 4.0。本应用将光谱结果离线转换并编码为 25³ uint16 THYMELUT 二进制（固定小端、R→G→B 最快、[0,65535]→[0,1]），以同一 CC BY-SA 4.0 许可分发。内置项只读；点击即可选中，强度滑杆、O(1) 颗粒与 JPEG 烘焙照常联动，DNG 保持纯净。")
            ProHint("Fotufilm 署名：MUAStudio Inc. · Fotufilm · https://fotufilm.com · 上游 https://github.com/DhaliwalX/fotufilm-engine @ 39cdc688ab6864daeb7b58e902384a100b2ef9de · CC BY-SA 4.0。仅 licenses/FILM-PROFILES.json 的运行时胶片允许转换为 25³ uint16 THYMELUT 同许可分发；本批 Windows 工具链门禁阻断，实际内置 FOTU 0 支，未使用示例或第三方 APK 资源。")
            if (builtinLuts.isEmpty()) {
                ProHint("内置光谱包未加载，请检查 APK 的 assets/luts/ 清单与完整性。")
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(horizontal = 1.dp, vertical = 1.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(FILTER_CATEGORIES, key = { it.first }) { (key, label) ->
                        SpectralCategoryChip(
                            key = key, label = label, count = spectralCount(key),
                            selected = spectralCategory == key,
                            onClick = { spectralCategory = key },
                        )
                    }
                }
                if (visibleBuiltins.isEmpty()) {
                    ProHint(
                        when (spectralCategory) {
                            "fav" -> "暂无收藏。点击胶片卡片右上角星标即可收藏；星标只写入 thyme108_prefs，不修改只读资产。"
                            "user" -> "用户自定 .cube 在下方「3D LUT 预设库」管理；它们不计入只读内置光谱胶片。"
                            "bw" -> "当前内置 SPK 光谱包没有黑白胶片；Fotufilm 黑白项因 Windows 构建门禁未烘焙，本分类为空。"
                            "creative" -> "当前内置 SPK 光谱包没有创意/特技胶片；Fotufilm 创意项因 Windows 构建门禁未烘焙，本分类为空。"
                            else -> "此分类暂无已烘焙的内置光谱胶片。"
                        }
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        visibleBuiltins.chunked(4).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { item ->
                                    SpectralLutTile(
                                        item = item,
                                        selected = previewLook == "custom" && state.activeLutId == item.id,
                                        onClick = {
                                            notice = ""
                                            showOpResult(activity.selectLut(item.id))
                                        },
                                        onFavorite = { showOpResult(activity.toggleFavoriteLut(item.id)) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            ProHint("SPK 上游 3bb2c2d2801ff68b92019cf1dbcbb133d60832bc · 全 20 支 · 25³ · display-referred sRGB → sRGB [0,1] · cam16ucs · stops 3.0。反转片直接透射扫描，不套负片相纸；负片按各自官方相纸或上游 target_print 配对（Vision 2383、Crystal Archive Type II、Endura Premier、Portra Endura）。")
            ProReadout(
                "内置 THYMELUT ${builtinLuts.size} 支 · SPK ${builtinLuts.count { it.source == "SPK" }} · FOTU ${builtinLuts.count { it.source == "FOTU" }} · 收藏 ${builtinLuts.count { it.favorite }} · 只读 · CC BY-SA 4.0 · 不写入 files/luts/",
                serifNum = true,
            )
        }
        Spacer(Modifier.height(12.dp))

        // 1.4 — v1.4.0 red halation, then v1.3.0 organic film grain ---------------------------
        HalationCard(activity, state)
        Spacer(Modifier.height(12.dp))

        // 1.5 — v1.3.0 organic film grain -----------------------------------------------------
        FilmGrainCard(activity, state)
        Spacer(Modifier.height(12.dp))

        // 2 — Persistent 3D LUT library --------------------------------------------------------
        ProCard("3D LUT 预设库", "${userLuts.size} 个用户导入 · files/luts/") {
            ProHint("严格解析 Adobe .cube：2–33³、文件 ≤ 4 MB、有限十进制输出 [0,1]。支持一次多选与重复导入；用户库保存在应用私有 files/luts/，可增删改排与收藏；APK 内置的 ${builtinLuts.size} 支 THYMELUT 光谱胶片只读，不在此处改写。.cube 实体不写入预设 JSON。")
            ProButton("导入 .cube…", primary = true, modifier = Modifier.fillMaxWidth()) {
                notice = "已打开系统文件选择器：可单选、多选或重复导入 .cube…"
                noticeError = false
                activity.importLookCubeSaf()
            }
            if (notice.isNotEmpty()) {
                val shape = RoundedCornerShape(14.dp)
                val bg = if (noticeError) MaterialTheme.colorScheme.errorContainer.copy(alpha = .58f)
                else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .62f)
                val fg = if (noticeError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
                Text(
                    notice,
                    color = fg,
                    fontFamily = FontFamily.Serif,
                    fontSize = 10.8.sp,
                    lineHeight = 15.5.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(bg, shape)
                        .border(1.dp, fg.copy(alpha = .16f), shape)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            if (listError.isNotEmpty()) {
                Text(
                    "LUT 库读取失败：$listError",
                    color = MaterialTheme.colorScheme.error,
                    fontFamily = FontFamily.Serif,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            } else if (userLuts.isEmpty()) {
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .24f), shape)
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("还没有导入 3D LUT", fontFamily = FontFamily.Serif, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "点击上方「导入 .cube…」选择文件。最大 33³（33×33×33）、文件 ≤ 4 MB；支持重复导入与多文件，严格校验失败会在此显示拒绝原因。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = FontFamily.Serif,
                        fontSize = 10.8.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    userLuts.forEachIndexed { index, item ->
                        val actualSelected = previewLook == "custom" && item.id == state.activeLutId
                        LutLibraryRow(
                            item = item,
                            index = index,
                            count = userLuts.size,
                            actuallySelected = actualSelected,
                            onSelect = { showOpResult(activity.selectLut(item.id)) },
                            onFavorite = { showOpResult(activity.toggleFavoriteLut(item.id)) },
                            onMoveUp = { showOpResult(activity.moveLutOrder(item.id, index - 1)) },
                            onMoveDown = { showOpResult(activity.moveLutOrder(item.id, index + 1)) },
                            onRename = { renameTarget = item },
                            onDelete = { deleteTarget = item },
                        )
                    }
                }
            }
            ProHint("列表沿用 manifest 顺序；星标只切换收藏状态，不改变排序。选中项以主色描边与「当前」徽标标记；删除当前项会清除 active_lut_id 并自动回退原图。")
        }
        Spacer(Modifier.height(12.dp))

        // 3 — Output and metadata -------------------------------------------------------------
        ProCard("输出与元数据", "JPEG 烘焙 ${if (bakeLocal) "开" else "关"} · DNG ${if (dngMetaLocal) "开" else "关"}") {
            ProToggleRow(
                "直出 JPEG 应用滤镜",
                "默认关。开启后仅对 jpeg_only 与 dng_jpeg 的 JPEG 文件应用当前滤镜/强度；108MP 实测约 3–4 秒，Java 堆增量 5–9 MB。DNG RAW16 像素与内嵌预览始终保持原色无损。",
                bakeLocal,
            ) {
                bakeLocal = it
                activity.setting("lookBakeJpeg", if (it) "1" else "0")
            }
            ProToggleRow(
                "DNG 无损 Look 元数据",
                "保留既有语义：仅内置预设且开启时在根 IFD0 写入 ProfileName / ProfileLookTableDims / Data / Encoding 风格意图，不修改 RAW Bayer 像素。自定义 .cube 不写表；DNG 内嵌预览始终原色。",
                dngMetaLocal,
            ) {
                dngMetaLocal = it
                activity.setting("dngLookMetadataEnabled", if (it) "1" else "0")
            }
            ProReadout(
                "直出 JPEG 烘焙：${if (bakeLocal) "开" else "关"} · 仅作用于 jpeg_only / dng_jpeg 的 JPEG 文件 · 108MP 约 3–4 s · 堆增量 5–9 MB · DNG RAW16 与内嵌预览原色无损",
                serifNum = true,
            )
        }
        SettingsFooter(state.versionName)
    }

    val renaming = renameTarget
    if (renaming != null) {
        var text by remember(renaming.id) { mutableStateOf(renaming.displayName) }
        var error by remember(renaming.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text("重命名 LUT", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { value ->
                            text = value
                            error = if (value.length > 96) "名称最多 96 个字符" else null
                        },
                        label = { Text("显示名称", fontFamily = FontFamily.Serif) },
                        isError = error != null,
                        supportingText = {
                            Text(
                                error ?: "最多 96 个字符；禁止换行、制表符等控制字符。重名会自动追加 (2)。",
                                fontFamily = FontFamily.Serif,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val err = validateLutName(text)
                    if (err != null) {
                        error = err
                    } else {
                        showOpResult(activity.renameLut(renaming.id, text.trim()))
                        renameTarget = null
                    }
                }) { Text("保存", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("取消", fontFamily = FontFamily.Serif) }
            },
        )
    }

    val deleting = deleteTarget
    if (deleting != null) {
        val isCurrent = previewLook == "custom" && deleting.id == state.activeLutId
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(28.dp),
            title = { Text("删除 LUT？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "将删除「${deleting.displayName}」及其应用私有数据文件，此操作不可撤销。" +
                        if (isCurrent) "\n\n这是当前选中的 LUT：删除后会自动回退到原图，并清除 active_lut_id。" else "",
                    fontFamily = FontFamily.Serif,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showOpResult(activity.deleteLut(deleting.id))
                    deleteTarget = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消", fontFamily = FontFamily.Serif) }
            },
        )
    }
}
