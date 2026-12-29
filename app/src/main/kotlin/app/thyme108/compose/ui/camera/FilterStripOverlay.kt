package app.thyme108.compose.ui.camera

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoFilter
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.bridge.CameraState
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.tabularNums
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject

/**
 * Batch B filter-strip geometry. Reviewer clarification: every snapshot rotation keeps this
 * ONE framebuffer layout, identical to the portrait reference — button in the viewfinder
 * bottom-right above EV, wide horizontal strip extending left, strength row floating above.
 * The layout box never moves or becomes vertical. Only the circular button glyph and each
 * square card's content rotate in place with rememberShortestRotation; the slider row stays
 * on the same horizontal footprint (180-degree poses may rotate the row in place).
 *
 * Coordinates are design units in the fixed 430 x 573.333u viewfinder framebuffer. Collision
 * handling for the rotated sibling overlays is intentionally state-aware in CameraMainScreen:
 * capture/outcome + handshake collapse the expanded strip; false-color in 90/180/270 collapses
 * it; RawStatsToast is suppressed in the 90-degree pose where its corner equals this button.
 */
internal data class FilterStripSeat(
    val readingW: Float,
    val readingH: Float,
    val buttonCx: Float,
    val buttonCy: Float,
    val stripLeft: Float,
    val stripWidth: Float,
    val sliderTop: Float,
    val cardsTop: Float,
    val groupBottom: Float,
    val buttonOnRight: Boolean,
    val compact: Boolean,
)

internal const val FILTER_BUTTON_DIAMETER_U = 40f
internal const val FILTER_CARD_SIZE_U = 58f
internal const val FILTER_CARD_GAP_U = 8f
internal const val FILTER_SLIDER_H_U = 25f
internal const val FILTER_SLIDER_GAP_U = 3f
internal const val FILTER_GROUP_H_U = 86f
internal const val FILTER_EDGE_FADE_U = 16f

private val FILTER_STRIP_FIXED_SEAT = FilterStripSeat(
    readingW = 430f, readingH = 573.333f,
    buttonCx = 396f, buttonCy = 542f,
    stripLeft = 14f, stripWidth = 354f,
    sliderTop = 476f, cardsTop = 504f, groupBottom = 562f,
    buttonOnRight = true, compact = false,
)

/** All four snapshot rotations deliberately share one identical framebuffer seat. */
internal fun filterStripSeat(rotation: Int): FilterStripSeat = FILTER_STRIP_FIXED_SEAT

internal data class StripLut(val id: String, val displayName: String)

/** mode: 0 = original/off, 1 = built-in ColorMatrix, 2 = library .cube by id. */
internal data class FilterStripItem(
    val key: String,
    val mode: Int,
    val value: String,
    val label: String,
    val fullName: String,
)

internal data class StripRenderSpec(val mode: Int, val value: String, val intensity: Int)

private val STRIP_BUILTINS: List<Pair<String, String>> = listOf(
    "vivid" to "生动",
    "bw_hc" to "高反差黑白",
    "bw_gold" to "黑金",
    "film_warm" to "胶片暖调",
    "film_cool" to "冷青负片",
    "fade_matte" to "哑光低反差",
    "jp_fresh" to "日系",
    "cinematic" to "青橙",
)

/**
 * Custom names may be up to 96 code points. The 58u card keeps only a true short label, never
 * an ellipsized one: short ASCII/CJK names are shown as-is; longer names get a compact
 * "LUT n" alias while their full display name remains in semantics and Settings.
 */
internal fun stripLutAlias(displayName: String, index: Int): String {
    val base = displayName.trim().removeSuffix(".cube").removeSuffix(".CUBE").trim()
    if (base.isEmpty()) return "LUT ${index + 1}"
    var units = 0
    var i = 0
    while (i < base.length) {
        val cp = base.codePointAt(i)
        i += Character.charCount(cp)
        units += if (cp < 128) 1 else 2
        if (units > 10) return "LUT ${index + 1}"
    }
    return base
}

internal fun buildFilterStripItems(luts: List<StripLut>): List<FilterStripItem> = buildList {
    add(FilterStripItem("look:off", 0, "off", "原图", "原图"))
    STRIP_BUILTINS.forEach { (id, label) ->
        add(FilterStripItem("look:$id", 1, id, label, label))
    }
    luts.forEachIndexed { i, lut ->
        add(FilterStripItem("lut:${lut.id}", 2, lut.id, stripLutAlias(lut.displayName, i), lut.displayName))
    }
}

private fun readStripLuts(activity: ComposeCameraActivity): List<StripLut> = runCatching {
    val root = JSONObject(activity.listLuts())
    if (!root.optBoolean("ok", false)) return@runCatching emptyList()
    val arr = root.optJSONArray("luts") ?: return@runCatching emptyList()
    buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "")
            if (id.isNotEmpty()) add(StripLut(id, o.optString("displayName", id)))
        }
    }
}.getOrDefault(emptyList())

/**
 * Bounded, visible-item-only renderer. Each composed thumbnail owns one cache entry; off-screen
 * items release theirs. Work runs on two daemon worker threads, stale generations are dropped
 * and recycled, and replaced bitmaps are retired after 360 ms so the 120 ms UI cross-dissolve
 * and RenderThread never touch a recycled bitmap. No camera, TextureView or getBitmap() access
 * happens here.
 */
private class FilterStripPreviewCache(private val activity: ComposeCameraActivity) {
    private class Entry(val key: String) {
        val state: androidx.compose.runtime.MutableState<Bitmap?> = mutableStateOf(null)
        var requestId = 0
        var pendingSig: String? = null
        var displayedSig: String? = null
        var disposed = false
    }

    private val lock = Any()
    private val entries = HashMap<String, Entry>()
    private val main = Handler(Looper.getMainLooper())
    private val executor: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "thyme-filter-strip-render").apply { isDaemon = true }
    }
    private var closed = false

    fun holder(key: String): State<Bitmap?> = synchronized(lock) {
        entries.getOrPut(key) { Entry(key) }.state
    }

    private fun isCurrent(e: Entry, rid: Int): Boolean = synchronized(lock) {
        !closed && !e.disposed && e.requestId == rid && entries[e.key] === e
    }

    private fun retireLater(old: Bitmap?) {
        if (old == null || old.isRecycled) return
        // Long enough for the 120 ms cross-dissolve plus a jank margin; callers never recycle.
        main.postDelayed({ runCatching { if (!old.isRecycled) old.recycle() } }, 360L)
    }

    fun request(key: String, seq: Int, spec: StripRenderSpec) {
        if (seq <= 0) return
        val sig = "$seq|${spec.mode}|${spec.value}|${spec.intensity}"
        val rid: Int
        val entry: Entry
        synchronized(lock) {
            if (closed) return
            entry = entries[key] ?: Entry(key).also { entries[key] = it }
            if (entry.disposed || sig == entry.pendingSig || sig == entry.displayedSig) return
            entry.requestId++
            rid = entry.requestId
            entry.pendingSig = sig
        }
        try {
            executor.execute task@{
                if (!isCurrent(entry, rid)) return@task
                val bmp: Bitmap? = try {
                    when (spec.mode) {
                        0 -> activity.renderFilterStripPreview("off", 0)
                        1 -> activity.renderFilterStripPreview(spec.value, spec.intensity)
                        else -> activity.renderLutStripPreview(spec.value, spec.intensity)
                    }
                } catch (_: Throwable) { null }
                if (bmp == null) {
                    synchronized(lock) { if (entry.requestId == rid) entry.pendingSig = null }
                    return@task
                }
                main.post publish@{
                    var old: Bitmap? = null
                    val accepted = synchronized(lock) {
                        if (!closed && !entry.disposed && entry.requestId == rid && entries[key] === entry) {
                            old = entry.state.value
                            entry.state.value = bmp
                            entry.displayedSig = sig
                            entry.pendingSig = null
                            true
                        } else false
                    }
                    if (accepted) retireLater(old) else runCatching { if (!bmp.isRecycled) bmp.recycle() }
                }
            }
        } catch (_: Throwable) {
            synchronized(lock) { if (entry.requestId == rid) entry.pendingSig = null }
        }
    }

    fun release(key: String) {
        val old: Bitmap?
        synchronized(lock) {
            val e = entries.remove(key) ?: return
            e.disposed = true
            e.requestId++
            e.pendingSig = null
            old = e.state.value
            e.state.value = null
        }
        retireLater(old)
    }

    fun close() {
        val old = ArrayList<Bitmap?>()
        synchronized(lock) {
            if (closed) return
            closed = true
            for (e in entries.values) {
                e.disposed = true
                e.requestId++
                e.pendingSig = null
                old.add(e.state.value)
                e.state.value = null
            }
            entries.clear()
        }
        runCatching { executor.shutdownNow() }
        old.forEach { retireLater(it) }
    }
}

@Composable
private fun StripThumbnailCard(
    item: FilterStripItem,
    selected: Boolean,
    cache: FilterStripPreviewCache,
    active: Boolean,
    seq: Int,
    spec: StripRenderSpec,
    unit: Dp,
    glyphRotation: Float,
    onClick: () -> Unit,
) {
    val u = unit.value
    val bitmap by cache.holder(item.key)
    LaunchedEffect(item.key, active, seq, spec) {
        if (active && seq > 0) cache.request(item.key, seq, spec)
    }
    val breath = remember { Animatable(1f) }
    LaunchedEffect(selected) {
        if (selected) {
            while (isActive) {
                breath.animateTo(.962f, tween(durationMillis = 1100))
                breath.animateTo(1f, tween(durationMillis = 1100))
            }
        } else {
            breath.snapTo(1f)
        }
    }
    val shape = RoundedCornerShape((11f * u).dp)
    val borderColor = if (selected) Color.White else Color.White.copy(alpha = .18f)
    val borderWidth = if (selected) 2.dp else (.8f * u).dp
    // Refined live-frame dissolve: the previous rendered frame stays as a full backdrop while
    // the new frame eases in over 120 ms with a tiny settle from 98.5% to 100%. No brightness
    // dip, no hard bitmap pop; cache retirement is delayed to 360 ms so both layers stay valid.
    var displayed by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    var outgoing by remember(item.key) { mutableStateOf<Bitmap?>(null) }
    val dissolve = remember(item.key) { Animatable(1f) }
    val dissolveEase = remember { CubicBezierEasing(.22f, .61f, .36f, 1f) }
    LaunchedEffect(bitmap) {
        val next = bitmap
        if (next == null || next.isRecycled || next === displayed) return@LaunchedEffect
        val prior = displayed
        // If a previous dissolve is still in flight, keep its opaque backdrop rather than
        // stacking a partially faded layer under the next frame.
        if (dissolve.value >= .999f || outgoing == null) outgoing = prior
        displayed = next
        dissolve.snapTo(0f)
        dissolve.animateTo(1f, tween(durationMillis = 120, easing = dissolveEase))
        outgoing = null
    }
    Box(
        Modifier
            .size((FILTER_CARD_SIZE_U * u).dp)
            .graphicsLayer { rotationZ = glyphRotation }
            .clip(shape)
            .background(Color(0xFF16171D), shape)
            .border(borderWidth, borderColor, shape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "滤镜 ${item.fullName}，${if (selected) "已选中" else "点击选择"}"
                stateDescription = if (selected) "已选中" else "未选中"
            },
    ) {
        val frame = displayed
        val backdrop = outgoing
        if (backdrop != null && !backdrop.isRecycled && backdrop !== frame) {
            Image(
                bitmap = backdrop.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = breath.value
                        scaleY = breath.value
                    },
            )
        }
        if (frame != null && !frame.isRecycled) {
            val p = dissolve.value
            Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = p
                        val settle = .985f + .015f * p
                        scaleX = breath.value * settle
                        scaleY = breath.value * settle
                    },
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(listOf(Color(0xFF30323E), Color(0xFF17181F)))
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PhotoFilter,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = .22f),
                    modifier = Modifier.size((19f * u).dp),
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height((26f * u).dp)
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))
                ),
        )
        Text(
            text = item.label,
            color = Color.White,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = (8.4f * u).sp,
            lineHeight = (10f * u).sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            style = TextStyle().tabularNums(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = (2f * u).dp, end = (2f * u).dp, bottom = (5f * u).dp),
        )
    }
}

@Composable
private fun SlimIntensitySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    unit: Dp,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val latest by rememberUpdatedState(onValueChange)
    val u = unit.value
    Canvas(
        modifier
            .fillMaxHeight()
            .semantics {
                contentDescription = "滤镜强度"
                stateDescription = "${value.roundToInt()}%"
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 100f), 0f..100f)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    latest(((down.position.x / w) * 100f).coerceIn(0f, 100f))
                    down.consume()
                    drag(down.id) { change ->
                        latest(((change.position.x / w) * 100f).coerceIn(0f, 100f))
                        change.consume()
                    }
                }
            },
    ) {
        val upx = u * density
        val cy = size.height / 2f
        val thumbR = 6.3f * upx
        val trackH = 2.5f * upx
        val x0 = thumbR
        val x1 = (size.width - thumbR).coerceAtLeast(x0 + 1f)
        val fraction = (value / 100f).coerceIn(0f, 1f)
        val thumbX = x0 + (x1 - x0) * fraction
        drawRoundRect(
            color = Color.White.copy(alpha = .20f),
            topLeft = Offset(x0, cy - trackH / 2f),
            size = Size(x1 - x0, trackH),
            cornerRadius = CornerRadius(trackH / 2f),
        )
        if (thumbX > x0) {
            drawRoundRect(
                color = accent,
                topLeft = Offset(x0, cy - trackH / 2f),
                size = Size(thumbX - x0, trackH),
                cornerRadius = CornerRadius(trackH / 2f),
            )
        }
        drawCircle(Color.Black.copy(alpha = .42f), radius = thumbR + 1.1f * upx, center = Offset(thumbX, cy))
        drawCircle(Color.White, radius = thumbR, center = Offset(thumbX, cy))
        drawCircle(accent, radius = 2.1f * upx, center = Offset(thumbX, cy))
        drawCircle(
            Color.White.copy(alpha = .30f),
            radius = thumbR,
            center = Offset(thumbX, cy),
            style = Stroke(width = .55f * upx),
        )
    }
}

@Composable
private fun BakeStateCapsule(
    on: Boolean,
    compact: Boolean,
    unit: Dp,
    onClick: () -> Unit,
) {
    val u = unit.value
    val shape = RoundedCornerShape(50)
    val bg by animateColorAsState(
        targetValue = if (on) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .08f),
        animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "bakeCapsuleBg",
    )
    val border by animateColorAsState(
        targetValue = if (on) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = .24f),
        animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "bakeCapsuleBorder",
    )
    val fg = if (on) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = .86f)
    val label = if (compact) "烘焙 ${if (on) "开" else "关"}" else "JPEG 烘焙 · ${if (on) "开" else "关"}"
    Row(
        Modifier
            .height((19f * u).dp)
            .clip(shape)
            .background(bg, shape)
            .border((.8f * u).dp, border, shape)
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "JPEG 烘焙${if (on) "已开启" else "已关闭"}，点击切换"
                stateDescription = if (on) "开" else "关"
            }
            .padding(horizontal = ((if (compact) 4f else 6f) * u).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy((3f * u).dp),
    ) {
        Box(
            Modifier
                .size((4.2f * u).dp)
                .clip(CircleShape)
                .background(if (on) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = .46f)),
        )
        Text(
            text = label,
            color = fg,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = (8.2f * u).sp,
            lineHeight = (10f * u).sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun LookIntensityControlRow(
    value: Float,
    onValueChange: (Float) -> Unit,
    bakeOn: Boolean,
    onToggleBake: () -> Unit,
    compact: Boolean,
    unit: Dp,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .clip(shape)
            .background(Color(0xC20C0E13), shape)
            .border((.8f * u).dp, Color.White.copy(alpha = .16f), shape)
            .padding(horizontal = ((if (compact) 4f else 7f) * u).dp, vertical = (2.5f * u).dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(((if (compact) 3f else 5f) * u).dp),
    ) {
        Text(
            text = "${value.roundToInt().coerceIn(0, 100)}%",
            color = Color.White,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            fontSize = (9f * u).sp,
            lineHeight = (11f * u).sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            style = TextStyle().tabularNums(),
            modifier = Modifier.width(((if (compact) 22f else 28f) * u).dp),
        )
        SlimIntensitySlider(
            value = value,
            onValueChange = onValueChange,
            unit = unit,
            accent = accent,
            modifier = Modifier.weight(1f).height((FILTER_SLIDER_H_U * u).dp),
        )
        BakeStateCapsule(on = bakeOn, compact = compact, unit = unit, onClick = onToggleBake)
    }
}

@Composable
private fun FilterCircleButton(
    expanded: Boolean,
    active: Boolean,
    unit: Dp,
    glyphRotation: Float,
    onClick: () -> Unit,
) {
    val u = unit.value
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) .93f else if (expanded) 1.045f else 1f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "filterButtonScale",
    )
    val border by animateColorAsState(
        targetValue = if (active || expanded) MaterialTheme.colorScheme.primary.copy(alpha = .96f)
        else Color.White.copy(alpha = .24f),
        animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(),
        label = "filterButtonBorder",
    )
    val shape = CircleShape
    Box(
        Modifier
            .size((FILTER_BUTTON_DIAMETER_U * u).dp)
            .graphicsLayer { rotationZ = glyphRotation; scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(Color(0xA6121319), shape)
            .border(((if (active || expanded) 1.6f else 1f) * u).dp, border, shape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = if (expanded) "收起滤镜条" else "展开滤镜条"
                stateDescription = when {
                    expanded -> "已展开"
                    active -> "已展开按钮，当前滤镜生效中"
                    else -> "收起，原图或强度为零"
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.PhotoFilter,
            contentDescription = null,
            tint = Color.White.copy(alpha = if (active || expanded) .98f else .90f),
            modifier = Modifier.size((21f * u).dp),
        )
        if (active) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-5.8f * u).dp, y = (5.8f * u).dp)
                    .size((6.4f * u).dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .border((.9f * u).dp, Color(0xCC0D0E12), CircleShape),
            )
        }
    }
}

/**
 * Right-bottom translucent filter button + on-demand rounded-square live thumbnail strip.
 * Collapsed: only the button exists; no thumbnails, cache entries or strip polling.
 */
@Composable
fun FilterStripOverlay(
    activity: ComposeCameraActivity,
    state: CameraState,
    unit: Dp,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val u = unit.value
    val density = LocalDensity.current.density
    val seat = FILTER_STRIP_FIXED_SEAT
    val glyphRot = rememberShortestRotation(state.rotation)
    val normalized = normalizedRotation(state.rotation)
    val progress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "filterStripExpand",
    )
    var luts by remember { mutableStateOf(emptyList<StripLut>()) }
    LaunchedEffect(expanded, state.lutCount, state.activeLutId, state.lookCubeName) {
        if (expanded) luts = readStripLuts(activity)
    }
    val items = remember(luts) { buildFilterStripItems(luts) }
    val previewLook = state.previewLook.ifEmpty { "off" }
    val selectedKey = when {
        previewLook == "custom" && state.activeLutId.isNotEmpty() -> "lut:${state.activeLutId}"
        previewLook == "custom" -> "look:off"
        else -> "look:$previewLook"
    }
    val selectedNonOff = selectedKey != "look:off"
    val active = previewLook != "off" && state.lookIntensity > 0
    var localIntensity by remember { mutableFloatStateOf(state.lookIntensity.toFloat()) }
    var lastSentIntensity by remember { mutableIntStateOf(state.lookIntensity) }
    LaunchedEffect(state.lookIntensity) {
        if (state.lookIntensity != lastSentIntensity) {
            localIntensity = state.lookIntensity.toFloat()
            lastSentIntensity = state.lookIntensity
        }
    }
    var bakeLocal by remember { mutableStateOf(state.lookBakeJpeg) }
    LaunchedEffect(state.lookBakeJpeg) { bakeLocal = state.lookBakeJpeg }

    var stripSeq by remember { mutableIntStateOf(0) }
    var stripActive by remember { mutableStateOf(false) }
    LaunchedEffect(expanded, activity) {
        if (!expanded) {
            stripActive = false
            return@LaunchedEffect
        }
        while (isActive) {
            try {
                val o = JSONObject(activity.filterStripState())
                stripActive = o.optBoolean("active", false)
                val s = o.optInt("seq", 0)
                if (s != stripSeq) stripSeq = s
            } catch (_: Throwable) {}
            delay(70L)
        }
    }
    val cache = remember(activity) { FilterStripPreviewCache(activity) }
    DisposableEffect(cache) { onDispose { cache.close() } }
    val listState = rememberLazyListState()
    LaunchedEffect(expanded, items.size) {
        if (expanded && items.isNotEmpty()) {
            val idx = items.indexOfFirst { it.key == selectedKey }
            if (idx > 0) listState.scrollToItem((idx - 1).coerceAtLeast(0))
        }
    }

    Box(modifier.fillMaxSize()) {
        if (expanded) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onExpandedChange(false) }
                    .semantics { contentDescription = "滤镜缩略图条外部空白，点击收起" },
            )
        }
        Box(
            Modifier
                .align(Alignment.Center)
                .requiredSize((seat.readingW * u).dp, (seat.readingH * u).dp)
        ) {
            val showPanel = expanded || progress > .001f
            if (showPanel) {
                val p = progress.coerceIn(0f, 1f)
                val groupH = seat.groupBottom - seat.sliderTop
                val slide = (1f - p) * 14f * u * density * (if (seat.buttonOnRight) 1f else -1f)
                Box(
                    Modifier
                        .offset(x = (seat.stripLeft * u).dp, y = (seat.sliderTop * u).dp)
                        .size((seat.stripWidth * u).dp, (groupH * u).dp)
                        .graphicsLayer {
                            alpha = p
                            translationX = slide
                            val s = .95f + .05f * p
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin(if (seat.buttonOnRight) 1f else 0f, .5f)
                        },
                ) {
                    if (selectedNonOff) {
                        LookIntensityControlRow(
                            value = localIntensity,
                            onValueChange = { raw ->
                                val v = raw.coerceIn(0f, 100f)
                                localIntensity = v
                                val iv = v.roundToInt().coerceIn(0, 100)
                                if (iv != lastSentIntensity) {
                                    lastSentIntensity = iv
                                    activity.setting("lookIntensity", iv.toString())
                                }
                            },
                            bakeOn = bakeLocal,
                            onToggleBake = {
                                val next = !bakeLocal
                                bakeLocal = next
                                activity.setting("lookBakeJpeg", if (next) "1" else "0")
                            },
                            compact = seat.compact,
                            unit = unit,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .fillMaxWidth()
                                .height((FILTER_SLIDER_H_U * u).dp)
                                .graphicsLayer { rotationZ = if (normalized == 180) glyphRot else 0f },
                        )
                    }
                    LazyRow(
                        state = listState,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height((FILTER_CARD_SIZE_U * u).dp)
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                val fadePx = (FILTER_EDGE_FADE_U * u * density).coerceAtMost(size.width / 2.1f)
                                val f = fadePx / size.width.coerceAtLeast(1f)
                                fun maskAt(a: Float) = Color.Black.copy(alpha = a.coerceIn(0f, 1f))
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colorStops = arrayOf(
                                            0f to Color.Transparent,
                                            f * .22f to maskAt(.05f),
                                            f * .45f to maskAt(.22f),
                                            f * .68f to maskAt(.56f),
                                            f * .86f to maskAt(.88f),
                                            f to Color.Black,
                                            1f - f to Color.Black,
                                            1f - f * .86f to maskAt(.88f),
                                            1f - f * .68f to maskAt(.56f),
                                            1f - f * .45f to maskAt(.22f),
                                            1f - f * .22f to maskAt(.05f),
                                            1f to Color.Transparent,
                                        ),
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                        horizontalArrangement = Arrangement.spacedBy((FILTER_CARD_GAP_U * u).dp),
                        contentPadding = PaddingValues(horizontal = (FILTER_EDGE_FADE_U * u).dp),
                    ) {
                        items(items, key = { it.key }) { item ->
                            val itemIntensity = when {
                                item.mode == 0 -> 0
                                item.key == selectedKey -> localIntensity.roundToInt().coerceIn(0, 100)
                                else -> 100
                            }
                            val spec = StripRenderSpec(item.mode, item.value, itemIntensity)
                            StripThumbnailCard(
                                item = item,
                                selected = item.key == selectedKey,
                                cache = cache,
                                active = expanded && stripActive,
                                seq = stripSeq,
                                spec = spec,
                                unit = unit,
                                glyphRotation = glyphRot,
                                onClick = {
                                    when (item.mode) {
                                        0 -> activity.setting("previewLook", "off")
                                        1 -> activity.setting("previewLook", item.value)
                                        else -> activity.selectLut(item.value)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .offset(
                        x = ((seat.buttonCx - FILTER_BUTTON_DIAMETER_U / 2f) * u).dp,
                        y = ((seat.buttonCy - FILTER_BUTTON_DIAMETER_U / 2f) * u).dp,
                    ),
            ) {
                FilterCircleButton(
                    expanded = expanded,
                    active = active,
                    unit = unit,
                    glyphRotation = glyphRot,
                    onClick = { onExpandedChange(!expanded) },
                )
            }
        }
    }
}
