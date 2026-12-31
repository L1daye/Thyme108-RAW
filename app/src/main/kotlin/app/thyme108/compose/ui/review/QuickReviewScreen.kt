package app.thyme108.compose.ui.review

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.media.ExifInterface
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * v0.5.4 Quick Review bridge.  ComposeCameraActivity opens/dismisses this single source of
 * truth on the UI thread; QuickReviewHost renders it inside the live ThymeTheme so every
 * color comes from the current MaterialTheme.colorScheme (all six palettes).
 */
object QuickReviewUi {
    data class ThumbAnchor(val rect: ComposeRect, val cornerRadiusPx: Float)
    data class Session(
        val seq: Long,
        val recordJson: String,
        val auto: Boolean,
        val anchor: ThumbAnchor? = null,
    )
    var session by mutableStateOf<Session?>(null)
        private set
    var thumbAnchor by mutableStateOf<ThumbAnchor?>(null)
        private set
    var morphSplashBlocking by mutableStateOf(false)
        private set
    private var nextSeq = 0L
    @Volatile private var infoCache: String = "{\"open\":false,\"zoom100\":false}"
    @Volatile private var morphActive = false
    @Volatile private var morphProgress = 0f
    @Volatile private var morphRect: ComposeRect? = null
    @Volatile private var morphCornerPx = 0f
    @Volatile private var morphAnchored = false
    @Volatile private var morphContentAlpha = 0f

    /** Called from ThumbnailButton's onGloballyPositioned (before graphicsLayer), UI thread only. */
    fun updateThumbAnchor(rect: ComposeRect, cornerRadiusPx: Float) {
        if (rect.width <= 0f || rect.height <= 0f || cornerRadiusPx < 0f) return
        val cur = thumbAnchor
        if (cur != null && cur.rect == rect && cur.cornerRadiusPx == cornerRadiusPx) return
        thumbAnchor = ThumbAnchor(rect, cornerRadiusPx)
    }

    internal fun setMorphSplashBlocking(blocking: Boolean) {
        if (morphSplashBlocking != blocking) morphSplashBlocking = blocking
    }

    internal fun publishMorph(
        active: Boolean,
        progress: Float,
        rect: ComposeRect?,
        cornerPx: Float,
        anchored: Boolean,
        contentAlpha: Float,
    ) {
        morphActive = active
        morphProgress = progress
        morphRect = rect
        morphCornerPx = cornerPx
        morphAnchored = anchored
        morphContentAlpha = contentAlpha
    }

    @JvmStatic
    fun open(activity: ComposeCameraActivity, recordJson: String, auto: Boolean) {
        nextSeq++
        session = Session(nextSeq, recordJson, auto, thumbAnchor)
        activity.onQuickReviewOpened(auto)
    }

    @JvmStatic
    fun dismiss(activity: ComposeCameraActivity, reason: String) {
        val had = session != null
        session = null
        infoCache = JSONObject().put("open", false).put("zoom100", false).toString()
        if (had) activity.onQuickReviewClosed(reason)
    }

    @JvmStatic
    fun infoJson(): String = try {
        val o = JSONObject(infoCache)
        o.put("morphActive", morphActive)
        o.put("morphProgress", morphProgress.toDouble())
        val r = morphRect
        if (r != null) {
            o.put("morphRect", JSONArray().put(r.left.toDouble()).put(r.top.toDouble()).put(r.right.toDouble()).put(r.bottom.toDouble()))
        } else {
            o.put("morphRect", JSONObject.NULL)
        }
        o.put("morphCornerPx", morphCornerPx.toDouble())
        o.put("morphAnchored", morphAnchored)
        o.put("morphContentAlpha", morphContentAlpha.toDouble())
        o.put("morphSplashBlocked", morphSplashBlocking)
        o.toString()
    } catch (_: Throwable) { infoCache }

    internal fun publishSnapshot(json: String) { infoCache = json }
}

private data class QuickReviewRecord(
    val id: Long = 0L,
    val createdAt: Long = 0L,
    val sessionRecord: Boolean = false,
    val hasStats: Boolean = false,
    val jpegOnly: Boolean = false,
    val outputMode: String = "dng_jpeg",
    val jpegOrientation: Int = 0,
    val dngName: String = "",
    val dngUri: String = "",
    val jpegUri: String = "",
    val jpegPath: String = "",
    val iso: Int = 0,
    val exposureNs: Long = 0L,
    val ev: Double = 0.0,
    val wbMode: String = "auto",
    val wbKelvin: Int = 5500,
    val wbTint: Int = 0,
    val cropAspect: String = "4:3",
    val look: String = "off",
    val compression: Int = 1,
    val rawComputeMode: String = "off",
    val rawComputeLabel: String = "",
    val linearFactor: Int = 0,
    val linearOutW: Int = 0,
    val linearOutH: Int = 0,
    val stackFrames: Int = 1,
    val linearK: Int = 0,
    val fileBytes: Long = 0L,
    val payloadBytes: Long = 0L,
    val compressionRatio: Double = 1.0,
    val savingPct: Double = 0.0,
    val totalSaveMs: Long = 0L,
    val focusNx: Float = 0.5f,
    val focusNy: Float = 0.5f,
    val clippedPct: Double = 0.0,
    val belowBlackPct: Double = 0.0,
    val mean: Double = 0.0,
    val zeros: Long = 0L,
    val clipped: Long = 0L,
    val belowBlack: Long = 0L,
    val totalSamples: Long = 0L,
    val histLuma: IntArray? = null,
)

private fun parseRecord(json: String): QuickReviewRecord = runCatching {
    val o = JSONObject(json)
    val hist: IntArray? = if (o.optBoolean("hasStats", false)) {
        val a: JSONArray? = o.optJSONArray("histLuma")
        if (a != null) IntArray(a.length()) { a.optInt(it, 0) } else null
    } else null
    QuickReviewRecord(
        id = o.optLong("id", 0L), createdAt = o.optLong("createdAt", 0L),
        sessionRecord = o.optBoolean("sessionRecord", false), hasStats = o.optBoolean("hasStats", false),
        jpegOnly = o.optBoolean("jpegOnly", false), outputMode = o.optString("outputMode", "dng_jpeg"), jpegOrientation = o.optInt("jpegOrientation", 0),
        dngName = o.optString("dngName", ""), dngUri = o.optString("dngUri", ""),
        jpegUri = o.optString("jpegUri", ""), jpegPath = o.optString("jpegPath", ""),
        iso = o.optInt("iso", 0), exposureNs = o.optLong("exposureNs", 0L), ev = o.optDouble("ev", 0.0),
        wbMode = o.optString("wbMode", "auto"), wbKelvin = o.optInt("wbKelvin", 5500), wbTint = o.optInt("wbTint", 0),
        cropAspect = o.optString("cropAspect", "4:3"), look = o.optString("look", "off"), compression = o.optInt("compression", 1),
        rawComputeMode = o.optString("rawComputeMode", "off"), rawComputeLabel = o.optString("rawComputeLabel", ""),
        linearFactor = o.optInt("linearFactor", 0), linearOutW = o.optInt("linearOutW", 0), linearOutH = o.optInt("linearOutH", 0),
        stackFrames = o.optInt("stackFrames", 1), linearK = o.optInt("linearK", 0),
        fileBytes = o.optLong("fileBytes", 0L), payloadBytes = o.optLong("payloadBytes", 0L),
        compressionRatio = o.optDouble("compressionRatio", 1.0), savingPct = o.optDouble("savingPct", 0.0),
        totalSaveMs = o.optLong("totalSaveMs", 0L),
        focusNx = o.optDouble("focusNx", 0.5).toFloat(), focusNy = o.optDouble("focusNy", 0.5).toFloat(),
        clippedPct = o.optDouble("clippedPct", 0.0), belowBlackPct = o.optDouble("belowBlackPct", 0.0),
        mean = o.optDouble("mean", 0.0), zeros = o.optLong("zeros", 0L), clipped = o.optLong("clipped", 0L),
        belowBlack = o.optLong("belowBlack", 0L), totalSamples = o.optLong("totalSamples", 0L),
        histLuma = hist,
    )
}.getOrElse { QuickReviewRecord() }

private data class PreviewLoad(
    val bitmap: Bitmap? = null, val status: String = "error", val detail: String = "",
    val orientation: Int = 1, val width: Int = 0, val height: Int = 0, val ms: Long = 0L,
)
private data class RegionResult(val bitmap: Bitmap? = null, val error: String = "", val ms: Long = 0L)
private data class DeleteResult(
    val ok: Boolean, val deletedMedia: Int, val deletedPrivate: Int,
    val dngOk: Boolean, val jpgOk: Boolean, val privOk: Boolean,
)

private const val SPEKTRA_LAB_PACKAGE = "app.spektralab"
private const val SPEKTRA_LAB_MIME_DNG = "image/x-adobe-dng"
private const val SPEKTRA_LAB_MIME_FALLBACK = "image/*"
private const val SPEKTRA_LAB_UNAVAILABLE =
    "请授权读取应用列表或安装 SpektraLab（包名 app.spektralab），完成后即可传送 DNG 进行物理光谱显影。"

/** Explicit external darkroom handoff: SpektraLab accepts only ACTION_VIEW + content:// + image MIME. */
private fun buildSpektraLabIntent(dngUri: String, mime: String): Intent =
    Intent(Intent.ACTION_VIEW)
        .setPackage(SPEKTRA_LAB_PACKAGE)
        .setDataAndType(Uri.parse(dngUri), mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

private fun rotateMatrix(ori: Int): android.graphics.Matrix? {
    val m = android.graphics.Matrix()
    when (ori) {
        6 -> m.postRotate(90f)
        8 -> m.postRotate(270f)
        3 -> m.postRotate(180f)
        else -> return null
    }
    return m
}

/**
 * Reads only IFD0 from the DNG header and decodes its embedded JPEG preview (reference parity).
 * A Linear DNG compressed with SOF3 reuses TIFF compression tag 7 but has no embedded JPEG; when
 * the session's local paired JPEG exists, decode a scaled copy as the FIT preview instead.
 */
private fun loadDngEmbeddedPreview(
    cr: android.content.ContentResolver,
    uri: Uri,
    pairedJpegPath: String = "",
): PreviewLoad {
    val t0 = SystemClock.elapsedRealtime()
    val out = PreviewLoad()
    var input: InputStream? = null
    fun pairedFallback(reason: String): PreviewLoad {
        if (pairedJpegPath.isEmpty() || !File(pairedJpegPath).isFile) return out
        val pj = loadIndependentJpegPreview(cr, pairedJpegPath, "")
        if (pj.bitmap != null) {
            return PreviewLoad(
                bitmap = pj.bitmap, status = "paired_jpeg_fallback",
                detail = "paired_jpeg_fallback · $reason · ${pj.detail}",
                orientation = pj.orientation, width = pj.width, height = pj.height,
                ms = SystemClock.elapsedRealtime() - t0,
            )
        }
        return PreviewLoad(
            status = "paired_jpeg_fallback_error",
            detail = "paired_jpeg_fallback · $reason · ${pj.detail}",
            orientation = pj.orientation, ms = SystemClock.elapsedRealtime() - t0,
        )
    }
    try {
        val first = cr.openInputStream(uri) ?: return out.copy(detail = "无法打开 DNG URI")
        input = first
        val head = ByteArray(65536)
        var n = 0
        while (n < head.size) {
            val r = first.read(head, n, head.size - n)
            if (r <= 0) break
            n += r
        }
        try { first.close() } catch (_: Throwable) {}
        input = null
        if (n < 10) return out.copy(detail = "DNG 头部过短")
        val little = head[0] == 'I'.code.toByte() && head[1] == 'I'.code.toByte()
        val big = head[0] == 'M'.code.toByte() && head[1] == 'M'.code.toByte()
        if (!little && !big) return out.copy(detail = "不是 TIFF/DNG")
        val bb = ByteBuffer.wrap(head, 0, n).order(if (little) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        if ((bb.getShort(2).toInt() and 0xffff) != 42) return out.copy(detail = "TIFF magic 非 42")
        val ifd = bb.getInt(4)
        if (ifd < 8 || ifd + 2 > n) return out.copy(detail = "IFD0 越界")
        val cnt = bb.getShort(ifd).toInt() and 0xffff
        var width = 0; var height = 0; var comp = 0; var ori = 1; var off = -1L; var len = -1L
        for (i in 0 until cnt) {
            val e = ifd + 2 + i * 12
            if (e + 12 > n) break
            val tag = bb.getShort(e).toInt() and 0xffff
            val type = bb.getShort(e + 2).toInt() and 0xffff
            val count = bb.getInt(e + 4)
            val value: Long = when {
                type == 3 && count == 1 -> (bb.getShort(e + 8).toInt() and 0xffff).toLong()
                type == 4 && count == 1 -> bb.getInt(e + 8).toLong() and 0xffffffffL
                else -> continue
            }
            when (tag) {
                256 -> width = value.toInt()
                257 -> height = value.toInt()
                259 -> comp = value.toInt()
                274 -> ori = value.toInt()
                273, 513 -> off = value
                279, 514 -> len = value
            }
        }
        out.copy(orientation = ori, width = width, height = height)
        val resolved = PreviewLoad(orientation = ori, width = width, height = height)
        if (comp == 1) {
            return resolved.copy(status = "single_ifd_no_embedded", width = 0, height = 0, ms = SystemClock.elapsedRealtime() - t0)
        }
        if (comp == 7 && (len > 8L * 1024 * 1024 || (width == 12032 && height == 9024))) {
            val fallback = pairedFallback("IFD0 comp=7 非 JPEG，SOF3 Linear DNG 无内嵌 JPEG")
            if (fallback.bitmap != null || fallback.status == "paired_jpeg_fallback_error") return fallback
            return resolved.copy(status = "single_ifd_no_embedded", width = 0, height = 0, ms = SystemClock.elapsedRealtime() - t0)
        }
        if (comp != 7 || off <= 0 || len <= 0 || len > 8L * 1024 * 1024) {
            if (comp == 7) {
                val fallback = pairedFallback("IFD0 comp=7 非 JPEG，SOF3 Linear DNG 无内嵌 JPEG")
                if (fallback.bitmap != null || fallback.status == "paired_jpeg_fallback_error") return fallback
            }
            return resolved.copy(detail = "IFD0 非 JPEG 内嵌预览 (comp=$comp)", ms = SystemClock.elapsedRealtime() - t0)
        }
        val second = cr.openInputStream(uri) ?: return resolved.copy(detail = "无法重新打开 DNG URI")
        input = second
        var skip = off
        while (skip > 0) {
            val s = second.skip(skip)
            if (s <= 0) {
                if (second.read() < 0) break
                skip -= 1
            } else skip -= s
        }
        val jpg = ByteArray(len.toInt())
        var got = 0
        while (got < jpg.size) {
            val r = second.read(jpg, got, jpg.size - got)
            if (r <= 0) break
            got += r
        }
        if (got != jpg.size) return resolved.copy(detail = "内嵌 JPEG 读取不完整 $got/$len")
        if (jpg.size < 2 || (jpg[0].toInt() and 0xff) != 0xff || (jpg[1].toInt() and 0xff) != 0xd8) {
            val fallback = pairedFallback("IFD0 comp=7 非 JPEG，SOF3 Linear DNG 无内嵌 JPEG")
            if (fallback.bitmap != null || fallback.status == "paired_jpeg_fallback_error") return fallback
            return resolved.copy(detail = "IFD0 非 JPEG 内嵌预览 (comp=$comp)", ms = SystemClock.elapsedRealtime() - t0)
        }
        var bm = BitmapFactory.decodeByteArray(jpg, 0, jpg.size) ?: return resolved.copy(detail = "内嵌 JPEG 解码失败")
        val m = rotateMatrix(ori)
        if (m != null) {
            val rot = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
            if (rot !== bm) bm.recycle()
            bm = rot
        }
        return resolved.copy(bitmap = bm, status = "ok", width = bm.width, height = bm.height, ms = SystemClock.elapsedRealtime() - t0)
    } catch (t: Throwable) {
        return out.copy(status = "error", detail = t.message ?: t.toString(), ms = SystemClock.elapsedRealtime() - t0)
    } finally {
        if (input != null) try { input.close() } catch (_: Throwable) {}
    }
}

/** v0.5.9: independent JPEG-only review — decode the full-res JPEG itself, never a DNG fallback. */
private fun loadIndependentJpegPreview(cr: android.content.ContentResolver, path: String, uri: String): PreviewLoad {
    val t0 = SystemClock.elapsedRealtime()
    var input: InputStream? = null
    try {
        val local = path.isNotEmpty() && File(path).isFile
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        if (local) {
            BitmapFactory.decodeFile(path, bounds)
        } else {
            if (uri.isEmpty()) return PreviewLoad(status = "no_uri", detail = "独立 JPEG 记录缺少 URI")
            input = cr.openInputStream(Uri.parse(uri)) ?: return PreviewLoad(status = "no_uri", detail = "无法打开 JPEG URI")
            BitmapFactory.decodeStream(input, null, bounds)
            try { input.close() } catch (_: Throwable) {}
            input = null
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return PreviewLoad(status = "error", detail = "独立 JPEG 边界解码失败", ms = SystemClock.elapsedRealtime() - t0)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 1600 && sample < 32) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        var bm: Bitmap? = if (local) BitmapFactory.decodeFile(path, opts) else {
            input = cr.openInputStream(Uri.parse(uri))
            BitmapFactory.decodeStream(input, null, opts)
        }
        if (bm == null) return PreviewLoad(status = "error", detail = "独立 JPEG 解码失败", ms = SystemClock.elapsedRealtime() - t0)
        var ori = 1
        var exifInput: InputStream? = null
        try {
            ori = if (local) ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
            else {
                exifInput = cr.openInputStream(Uri.parse(uri))
                if (exifInput != null) ExifInterface(exifInput).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) else 1
            }
        } catch (_: Throwable) { ori = 1 } finally { if (exifInput != null) try { exifInput.close() } catch (_: Throwable) {} }
        if (ori != 1 && ori != 3 && ori != 6 && ori != 8) ori = 1
        val m = rotateMatrix(ori)
        if (m != null) {
            val rot = Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, m, true)
            if (rot !== bm) bm.recycle()
            bm = rot
        }
        val ms = SystemClock.elapsedRealtime() - t0
        return PreviewLoad(bitmap = bm, status = "ok", detail = "independent_jpeg sample=$sample sourceWxH=${bounds.outWidth}x${bounds.outHeight} exifOrientation=$ori", orientation = ori, width = bm.width, height = bm.height, ms = ms)
    } catch (t: Throwable) {
        return PreviewLoad(status = "error", detail = t.message ?: t.toString(), ms = SystemClock.elapsedRealtime() - t0)
    } finally {
        if (input != null) try { input.close() } catch (_: Throwable) {}
    }
}

private fun decodeQuickRegion(path: String, rawRect: IntArray, ori: Int): RegionResult {
    val t0 = SystemClock.elapsedRealtime()
    var dec: BitmapRegionDecoder? = null
    var input: InputStream? = null
    try {
        input = FileInputStream(path)
        val decoder = BitmapRegionDecoder.newInstance(input, false)
            ?: return RegionResult(error = "BitmapRegionDecoder.newInstance returned null", ms = SystemClock.elapsedRealtime() - t0)
        dec = decoder
        val opts = BitmapFactory.Options()
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888
        opts.inMutable = false
        var raw = decoder.decodeRegion(Rect(rawRect[0], rawRect[1], rawRect[2], rawRect[3]), opts)
            ?: return RegionResult(error = "decodeRegion returned null", ms = SystemClock.elapsedRealtime() - t0)
        val m = rotateMatrix(ori)
        if (m != null) {
            val rot = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            if (rot !== raw) raw.recycle()
            raw = rot
        }
        return RegionResult(bitmap = raw, ms = SystemClock.elapsedRealtime() - t0)
    } catch (t: Throwable) {
        return RegionResult(error = t.message ?: t.toString(), ms = SystemClock.elapsedRealtime() - t0)
    } finally {
        if (dec != null) try { dec.recycle() } catch (_: Throwable) {}
        if (input != null) try { input.close() } catch (_: Throwable) {}
    }
}

private fun quickLookLabel(look: String): String = when (look) {
    "bw_hc" -> "高反差黑白"
    "film_warm" -> "胶片暖调"
    "film_cool" -> "冷青负片"
    "fade_matte" -> "低反差哑光"
    "custom" -> "自定义 .cube"
    else -> "纯净原图"
}

private fun quickSpektraFormatLabel(rec: QuickReviewRecord): String {
    val base = when (rec.rawComputeMode) {
        "off" -> "108MP CFA"
        "bin2" -> "BIN 2×2"
        "bin3" -> "BIN 3×3"
        "stack2" -> "STACK 2×2"
        "stack3" -> "STACK 3×3"
        "hdr2" -> "HDR 2×2"
        "hdr3" -> "HDR 3×3"
        "mono108" -> "mono108"
        else -> rec.rawComputeLabel.ifEmpty { rec.rawComputeMode.ifEmpty { "未知格式" } }
    }
    return if (rec.compression == 7) base else "$base（未开 SOF3）"
}

private fun quickShutterText(ns: Long): String {
    if (ns <= 0L) return "--"
    if (ns >= 1_000_000L) return String.format(Locale.US, "%.3f ms", ns / 1_000_000.0)
    val inv = 1_000_000_000.0 / ns
    return String.format(Locale.US, "1/%.0f s (%.3f ms)", inv, ns / 1_000_000.0)
}

private const val SINGLE_IFD_DETAIL = "当前输出为「仅DNG」：单 IFD RAW16 不并发 JPEG。切到「双存」后新拍可显示内嵌预览与配对 JPEG；「仅JPEG」为全分辨率独立直出。"

private fun formatQuickStats(rec: QuickReviewRecord): String {
    if (!rec.sessionRecord) {
        return "历史文件无本次统计\n本会话未缓存该照片的 RAW 采样；仅展示可读取的预览与文件信息。"
    }
    if (rec.jpegOnly) {
        return buildString {
            append("独立 JPEG · 12032×9024 · YUV_420_888 → JPEG quality 95\n")
            append("DNG / B2 RAW16 / RAW10 统计：均未生成（仅JPEG模式已旁路）\n")
            append("EXIF Orientation ").append(rec.jpegOrientation).append(" · SOF3/LSC/计算 RAW 不适用\n")
            append("ISO ").append(if (rec.iso > 0) rec.iso else "--").append("   SHUTTER ").append(quickShutterText(rec.exposureNs))
            append(String.format(Locale.US, "   EV %+.2f", rec.ev)).append('\n')
            append("WB ").append(rec.wbMode).append(' ').append(rec.wbKelvin).append("K / tint ")
            append(String.format(Locale.US, "%+d", rec.wbTint)).append("   CROP ").append(rec.cropAspect)
            append("   LOOK ").append(quickLookLabel(rec.look)).append('\n')
            append(String.format(Locale.US, "JPEG ONLY · %.2f MB · 全分辨率单文件 · totalSaveMs=%d", rec.fileBytes / 1_000_000.0, rec.totalSaveMs))
        }
    }
    if (rec.linearFactor > 0) {
        return buildString {
            append(rec.rawComputeLabel).append('\n')
            if (rec.compression == 7) {
                append(String.format(Locale.US, "RGB16 chunky · SOF3 ON · %.2f× · 省 %.1f%%\n", rec.compressionRatio, rec.savingPct))
            } else {
                append("RGB16 chunky · Compression 1 · 非 SOF3 压缩（无 SOF3 倍率）\n")
            }
            append("LinearRaw · ").append(rec.linearOutW).append('×').append(rec.linearOutH).append(" · ")
            append(if (rec.stackFrames > 1) "静态平均 ${rec.stackFrames} 帧" else "单帧 Pixel Binning").append('\n')
            append("ISO ").append(rec.iso).append("   SHUTTER ").append(quickShutterText(rec.exposureNs))
            append(String.format(Locale.US, "   EV %+.2f", rec.ev)).append('\n')
            append("WB ").append(rec.wbMode).append(' ').append(rec.wbKelvin).append("K / tint ")
            append(String.format(Locale.US, "%+d", rec.wbTint)).append("   CROP ").append(rec.cropAspect)
            append("   LOOK ").append(quickLookLabel(rec.look)).append('\n')
            if (rec.compression == 7) {
                append(String.format(Locale.US, "LINEAR DNG · %.2f MB · %.2f× storage · totalSaveMs=%d · LSC Bayer Opcode skipped", rec.fileBytes / 1_000_000.0, rec.compressionRatio, rec.totalSaveMs))
            } else {
                append(String.format(Locale.US, "LINEAR DNG · %.2f MB · 1.00× storage · totalSaveMs=%d · LSC Bayer Opcode skipped", rec.fileBytes / 1_000_000.0, rec.totalSaveMs))
            }
        }
    }
    if (!rec.hasStats) {
        return "历史文件无本次统计\n本会话未缓存该照片的 RAW 采样；仅展示可读取的预览与文件信息。"
    }
    return buildString {
        append("CLIP ≥1023  ").append(String.format(Locale.US, "%.6f%%", rec.clippedPct))
        append("   BELOW BLACK <64  ").append(String.format(Locale.US, "%.6f%%", rec.belowBlackPct)).append('\n')
        append("MEAN ").append(String.format(Locale.US, "%.4f", rec.mean)).append("   ZEROS ").append(rec.zeros).append("   RAW10 luma 64 bins\n")
        append("ISO ").append(rec.iso).append("   SHUTTER ").append(quickShutterText(rec.exposureNs))
        append(String.format(Locale.US, "   EV %+.2f", rec.ev)).append('\n')
        append("WB ").append(rec.wbMode).append(' ').append(rec.wbKelvin).append("K / tint ")
        append(String.format(Locale.US, "%+d", rec.wbTint)).append("   CROP ").append(rec.cropAspect)
        append("   LOOK ").append(quickLookLabel(rec.look)).append('\n')
        if (rec.compression == 7) append(String.format(Locale.US, "SOF3 ON · %.2f MB · %.2f× · 省 %.1f%% · totalSaveMs=%d", rec.fileBytes / 1_000_000.0, rec.compressionRatio, rec.savingPct, rec.totalSaveMs))
        else append(String.format(Locale.US, "SOF3 OFF · %.2f MB · 1.00× · totalSaveMs=%d", rec.fileBytes / 1_000_000.0, rec.totalSaveMs))
    }
}

private fun formatQuickPaths(rec: QuickReviewRecord): String {
    if (rec.jpegOnly) {
        return "DNG：未输出（仅JPEG输出模式）\n" +
            "全分辨率 JPEG 私有原件：${rec.jpegPath.ifEmpty { "—" }}\n" +
            "JPEG MediaStore URI：${rec.jpegUri.ifEmpty { "—" }}\n" +
            "耗时：totalSaveMs=${rec.totalSaveMs} ms · 独立 JPEG 输出（无配对 DNG）"
    }
    val dng = "DNG 文件名：${rec.dngName.ifEmpty { "—" }}\nDNG URI：${rec.dngUri.ifEmpty { "—" }}"
    val jpg = if (rec.jpegPath.isEmpty()) "配对 JPEG：无（单 IFD / 历史文件未关联）" else "私有 108MP JPEG：${rec.jpegPath}"
    val uri = if (rec.jpegUri.isEmpty()) "JPEG MediaStore URI：无" else "JPEG MediaStore URI：${rec.jpegUri}"
    val timing = if (rec.sessionRecord) "耗时：totalSaveMs=${rec.totalSaveMs} ms · 配对信息：${if (rec.jpegUri.isEmpty()) "单 IFD / 未配对" else "DNG + JPEG 双存"}"
    else "耗时：历史文件无本次耗时 · 配对信息：历史只读，未关联私有 JPEG"
    return "$dng\n$jpg\n$uri\n$timing"
}

private fun performQuickDelete(activity: ComposeCameraActivity, rec: QuickReviewRecord): DeleteResult {
    if (!rec.sessionRecord) return DeleteResult(false, 0, 0, false, true, true)
    var deletedMedia = 0
    var deletedPrivate = 0
    var dngOk = rec.dngUri.isEmpty()
    var jpgOk = !rec.jpegOnly
    var privOk = true
    try {
        if (rec.dngUri.isNotEmpty()) {
            val n = activity.contentResolver.delete(Uri.parse(rec.dngUri), null, null)
            dngOk = n > 0
            if (dngOk) deletedMedia++
        }
    } catch (_: Throwable) { dngOk = false }
    try {
        if (rec.jpegUri.isNotEmpty()) {
            jpgOk = activity.contentResolver.delete(Uri.parse(rec.jpegUri), null, null) > 0
            if (jpgOk) deletedMedia++
        }
    } catch (_: Throwable) { jpgOk = false }
    if (rec.jpegPath.isNotEmpty()) {
        val f = File(rec.jpegPath)
        if (f.exists()) {
            try {
                if (f.delete()) { deletedPrivate = 1; privOk = true } else privOk = false
            } catch (_: Throwable) { privOk = false }
        }
    }
    return DeleteResult(dngOk && jpgOk && privOk, deletedMedia, deletedPrivate, dngOk, jpgOk, privOk)
}

@Composable
fun QuickReviewHost(activity: ComposeCameraActivity) {
    val s = QuickReviewUi.session
    var shown by remember { mutableStateOf<QuickReviewUi.Session?>(null) }
    if (s != null) shown = s
    // One critically damped progress drives open (0→1) and close (1→0).  The session object
    // stays available as `shown` until the reverse morph settles, so the same container can
    // shrink back into the real thumbnail Rect while its content fades out.
    val progress by animateFloatAsState(
        targetValue = if (s != null) 1f else 0f,
        animationSpec = ThymeMotionTokens.noBounceSpatialSpring<Float>(),
        label = "quickReviewMorphProgress",
    )
    val p = progress.coerceIn(0f, 1f)
    val visible = shown != null && (s != null || p > .01f)
    val blocking = s != null || p > .01f
    val contentAlpha = remember { mutableFloatStateOf(1f) }
    val activeAnchor = shown?.anchor
    contentAlpha.floatValue = if (activeAnchor == null) 1f else quickReviewSmooth(.22f, .86f, p)
    SideEffect { QuickReviewUi.setMorphSplashBlocking(blocking) }
    LaunchedEffect(blocking, s != null, shown?.seq) {
        Log.i(
            "THYME108_COMPOSE",
            String.format(
                Locale.US,
                "QUICK_REVIEW_MORPH event=splashBlock blocking=%s session=%s seq=%s progress=%.4f anchored=%s",
                blocking, s != null, shown?.seq, p, activeAnchor != null,
            ),
        )
    }

    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(
        Modifier.fillMaxSize().onGloballyPositioned { coords ->
            val origin = coords.boundsInWindow().topLeft
            if (hostOrigin != origin) hostOrigin = origin
        },
    ) {
        val activeSession = shown
        if (!visible || activeSession == null || constraints.maxWidth <= 0 || constraints.maxHeight <= 0) {
            SideEffect { QuickReviewUi.publishMorph(false, 0f, null, 0f, false, 0f) }
            return@BoxWithConstraints
        }
        val density = LocalDensity.current
        val fullW = constraints.maxWidth.toFloat()
        val fullH = constraints.maxHeight.toFloat()
        val fullRect = ComposeRect(0f, 0f, fullW, fullH)
        val anchor = activeSession.anchor
        val anchored = anchor != null && anchor.rect.width > 0f && anchor.rect.height > 0f
        val start = if (anchored) {
            ComposeRect(
                anchor!!.rect.left - hostOrigin.x,
                anchor.rect.top - hostOrigin.y,
                anchor.rect.right - hostOrigin.x,
                anchor.rect.bottom - hostOrigin.y,
            )
        } else {
            fullRect
        }
        // Single-container transform: centre, width, height and corner radius interpolate
        // continuously between the real thumbnail tile and the full-screen Quick Review area.
        val startCx = (start.left + start.right) * .5f
        val startCy = (start.top + start.bottom) * .5f
        val cx = startCx + (fullRect.center.x - startCx) * p
        val cy = startCy + (fullRect.center.y - startCy) * p
        val w = start.width + (fullW - start.width) * p
        val h = start.height + (fullH - start.height) * p
        val rect = ComposeRect(cx - w * .5f, cy - h * .5f, cx + w * .5f, cy + h * .5f)
        val cornerPx = if (anchored) (anchor!!.cornerRadiusPx * (1f - p)).coerceIn(0f, min(w, h) * .5f) else 0f
        val shape = RoundedCornerShape(with(density) { cornerPx.toDp() })
        val wDp = with(density) { w.toDp() }
        val hDp = with(density) { h.toDp() }
        val fullWDp = with(density) { fullW.toDp() }
        val fullHDp = with(density) { fullH.toDp() }
        // Anchor unavailable at open: safe fade + .97→1.0 scale fallback (the old entrance).
        val fallbackAlpha = if (anchored) 1f else p
        val fallbackScale = if (anchored) 1f else .97f + .03f * p
        SideEffect {
            QuickReviewUi.publishMorph(true, p, rect, cornerPx, anchored, contentAlpha.floatValue)
        }
        Box(
            Modifier
                .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                .size(wDp, hDp)
                .graphicsLayer {
                    if (!anchored) {
                        alpha = fallbackAlpha
                        scaleX = fallbackScale
                        scaleY = fallbackScale
                        transformOrigin = TransformOrigin.Center
                    }
                }
                .clip(shape),
        ) {
            // Keep QuickReviewScreen laid out at the stable full-screen size and scale the
            // whole render into the animated container.  Content alpha is delayed separately,
            // so tiny intermediate sizes never reflow/overflow text or buttons.
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)) {
                Box(
                    Modifier
                        .requiredSize(fullWDp, fullHDp)
                        .graphicsLayer {
                            scaleX = w / fullW
                            scaleY = h / fullH
                            transformOrigin = TransformOrigin(0f, 0f)
                        },
                ) {
                    key(activeSession.seq) {
                        QuickReviewScreen(
                            activity, activeSession.recordJson, activeSession.auto,
                            onClose = { reason -> QuickReviewUi.dismiss(activity, reason) },
                            contentAlpha = contentAlpha,
                        )
                    }
                }
            }
        }
    }
}

private fun quickReviewSmooth(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

@Composable
fun QuickReviewScreen(
    activity: ComposeCameraActivity,
    recordJson: String,
    auto: Boolean,
    onClose: (String) -> Unit,
    contentAlpha: State<Float>? = null,
) {
    val rec = remember(recordJson) { parseRecord(recordJson) }
    val independentJpeg = rec.jpegOnly || (rec.dngUri.isEmpty() && rec.jpegUri.isNotEmpty())
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<PreviewLoad?>(null) }
    var loading by remember { mutableStateOf(true) }
    var fitReadout by remember { mutableStateOf(if (independentJpeg) "正在读取独立全分辨率 JPEG…" else "正在解析 IFD0… · ${rec.dngName}") }
    var readout by remember { mutableStateOf(fitReadout) }
    var zoomBadge by remember { mutableStateOf("FIT · 快速预览 · 双击 100%") }
    var zoom100 by remember { mutableStateOf(false) }
    var regionBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var regionResult by remember { mutableStateOf("none") }
    var regionDecodeMs by remember { mutableLongStateOf(-1L) }
    var regionW by remember { mutableIntStateOf(0) }
    var regionH by remember { mutableIntStateOf(0) }
    var previewOrientation by remember { mutableIntStateOf(1) }
    var regionCenter by remember { mutableStateOf(Offset(Float.NaN, Float.NaN)) }
    var pinch by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var frameSize by remember { mutableStateOf(IntSize.Zero) }
    var confirmVisible by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var lastDeleteError by remember { mutableStateOf("") }
    var spektraNotice by remember { mutableStateOf<String?>(null) }
    var spektraFormatWarnVisible by remember { mutableStateOf(false) }
    var spektraLastResult by remember { mutableStateOf("idle") }
    var spektraLastType by remember { mutableStateOf("") }
    val rawW = 12032
    val rawH = 9024
    val hasRealDng = !rec.jpegOnly && rec.dngUri.isNotEmpty()
    val isSpektraCompactFormat = rec.sessionRecord &&
        (rec.rawComputeMode == "bin3" || rec.rawComputeMode == "stack3") &&
        rec.compression == 7
    val spektraFormatLabel = remember(rec) { quickSpektraFormatLabel(rec) }
    val spektraFormatBody = if (rec.sessionRecord) {
        "当前格式：$spektraFormatLabel。这不是推荐的 BIN 3×3 / STACK 3×3 + SOF3 组合：手机端 DNG 文件体积与显存开销较大，可能导致 SpektraLab 报 E-1009 显存不足。推荐拍摄时使用 BIN 3×3 或 STACK 3×3 并开启 SOF3 无损压缩，或导入电脑暗房处理。"
    } else {
        "历史文件缺少拍摄参数，无法确认是否为 BIN 3×3 / STACK 3×3 + SOF3。非该组合的 DNG 文件体积与显存开销较大（在部分机型上可能导致 SpektraLab 显存不足报错），推荐拍摄时使用 BIN 3×3 或 STACK 3×3 并开启 SOF3 无损压缩。"
    }

    fun spektraUnavailable(reason: String) {
        spektraLastResult = reason
        spektraNotice = SPEKTRA_LAB_UNAVAILABLE
        readout = "SpektraLab 不可用 · $reason · 未传送任何文件"
        Log.i("THYME108", "SPEKTRA_LAUNCH result=$reason package=$SPEKTRA_LAB_PACKAGE action=${Intent.ACTION_VIEW} dngUri=${rec.dngUri}")
    }

    fun launchSpektraLabWash() {
        if (!hasRealDng) {
            readout = "仅 DNG 支持外部暗房冲洗"
            return
        }
        val pm = activity.packageManager
        var mime = SPEKTRA_LAB_MIME_DNG
        var intent = buildSpektraLabIntent(rec.dngUri, mime)
        if (intent.resolveActivity(pm) == null) {
            mime = SPEKTRA_LAB_MIME_FALLBACK
            intent = buildSpektraLabIntent(rec.dngUri, mime)
        }
        spektraLastType = mime
        if (intent.resolveActivity(pm) == null) {
            spektraUnavailable("no_activity")
            return
        }
        try {
            activity.startActivity(intent)
            spektraLastResult = "launched"
            spektraNotice = null
            readout = "已请求 SpektraLab 冲洗 · ACTION_VIEW · $mime · 只读 URI 授权"
            Log.i(
                "THYME108",
                "SPEKTRA_LAUNCH result=launched action=${intent.action} package=${intent.`package`} " +
                    "type=${intent.type} data=${intent.data} flags=0x${Integer.toHexString(intent.flags)} " +
                    "grantRead=${(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0}"
            )
        } catch (e: ActivityNotFoundException) {
            spektraUnavailable("activity_not_found")
        } catch (e: SecurityException) {
            spektraUnavailable("security_exception")
        }
    }

    fun cancelSpektraFormatWarn() {
        spektraFormatWarnVisible = false
        readout = "已取消跳转到 SpektraLab · 推荐使用 BIN 3×3 / STACK 3×3 + SOF3"
    }

    fun requestSpektraLabWash() {
        if (!hasRealDng) {
            readout = "仅 DNG 支持外部暗房冲洗"
            return
        }
        if (isSpektraCompactFormat) {
            launchSpektraLabWash()
        } else {
            spektraFormatWarnVisible = true
        }
    }

    val statsText = remember(rec) { formatQuickStats(rec) }
    val pathsText = remember(rec) { formatQuickPaths(rec) }
    val placeholderText = when {
        loading -> if (independentJpeg) "正在读取独立全分辨率 JPEG…" else "正在读取 DNG IFD0 内嵌预览…"
        preview?.bitmap != null -> ""
        preview?.status == "single_ifd_no_embedded" -> "单 IFD 无内嵌预览"
        else -> "内嵌预览不可用\n${preview?.detail ?: ""}"
    }

    LaunchedEffect(recordJson) {
        loading = true
        val pl = withContext(Dispatchers.IO) {
            if (independentJpeg) loadIndependentJpegPreview(activity.contentResolver, rec.jpegPath, rec.jpegUri)
            else if (rec.dngUri.isEmpty()) PreviewLoad(status = "no_uri", detail = "无 DNG URI")
            else loadDngEmbeddedPreview(activity.contentResolver, Uri.parse(rec.dngUri), rec.jpegPath)
        }
        preview = pl
        loading = false
        if (pl.orientation > 0) previewOrientation = pl.orientation
        fitReadout = if (pl.bitmap != null && independentJpeg) {
            "独立 JPEG 全分辨率预览 ${pl.width}×${pl.height} · loadPreviewMs=${pl.ms} · 双击进入 100% 验焦"
        } else if (pl.bitmap != null && pl.status == "paired_jpeg_fallback") {
            "来源 paired_jpeg_fallback · 配对 JPEG 缩放预览 ${pl.width}×${pl.height} · loadPreviewMs=${pl.ms} · 双击进入 100% 验焦"
        } else if (pl.bitmap != null) {
            "IFD0 内嵌预览 ${pl.width}×${pl.height} · loadPreviewMs=${pl.ms} · 双击图像进入 100% 验焦"
        } else {
            "preview=${pl.status} · loadPreviewMs=${pl.ms} · ${if (independentJpeg) "独立 JPEG 预览不可用：${pl.detail}" else if (rec.hasStats) "参数卡来自本会话真 RAW 统计" else "历史文件无本次 10-bit 统计"}"
        }
        readout = fitReadout
    }

    fun exit100() {
        zoom100 = false; pinch = 1f; panX = 0f; panY = 0f; regionBitmap = null; regionResult = "fit"
        zoomBadge = "FIT · 快速预览 · 双击 100%"
        readout = fitReadout
    }

    fun enter100() {
        val path = rec.jpegPath
        if (path.isEmpty() || !File(path).isFile) {
            zoom100 = false
            regionResult = "no_paired_jpeg"
            zoomBadge = "单 IFD 模式下无配对 108MP JPEG，暂不支持 100% 解码"
            readout = "preview=${preview?.status ?: "unknown"} · 无配对 JPEG · 100% 验焦不可用"
            return
        }
        var ori = 1
        try { ori = ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } catch (_: Throwable) {}
        if (ori != 1 && ori != 3 && ori != 6 && ori != 8) ori = 1
        previewOrientation = ori
        val upW = if (ori == 6 || ori == 8) rawH else rawW
        val upH = if (ori == 6 || ori == 8) rawW else rawH
        var nx = rec.focusNx; var ny = rec.focusNy
        if (!nx.isFinite() || nx < 0f || nx > 1f) nx = .5f
        if (!ny.isFinite() || ny < 0f || ny > 1f) ny = .5f
        regionCenter = Offset(nx * (upW - 1), ny * (upH - 1))
        zoom100 = true; pinch = 1f; panX = 0f; panY = 0f
        regionResult = "pending"; regionBitmap = null
        zoomBadge = "100% · 1:1 原生像素 · 双指缩放/拖动"
        readout = "正在局部解码 100%…"
    }

    fun toggleZoom() { if (zoom100) exit100() else enter100() }

    // 100% region decode: only a viewport-sized crop is decoded, never the full 108MP JPEG.
    LaunchedEffect(zoom100, regionCenter, frameSize) {
        if (!zoom100 || frameSize.width <= 0 || frameSize.height <= 0) return@LaunchedEffect
        val center = regionCenter
        if (!center.x.isFinite() || !center.y.isFinite()) return@LaunchedEffect
        val path = rec.jpegPath
        if (path.isEmpty() || !File(path).isFile) return@LaunchedEffect
        delay(28L)
        val ori = previewOrientation
        val upW = if (ori == 6 || ori == 8) rawH else rawW
        val upH = if (ori == 6 || ori == 8) rawW else rawH
        val winW = min(frameSize.width, upW)
        val winH = min(frameSize.height, upH)
        var dx = (center.x - winW / 2f).roundToInt().coerceIn(0, max(0, upW - winW))
        var dy = (center.y - winH / 2f).roundToInt().coerceIn(0, max(0, upH - winH))
        val clamped = Offset(dx + winW / 2f, dy + winH / 2f)
        if (clamped.x != center.x || clamped.y != center.y) {
            regionCenter = clamped
            return@LaunchedEffect
        }
        val rawRect = when (ori) {
            6 -> intArrayOf(dy, rawH - dx - winW, dy + winH, rawH - dx)
            8 -> intArrayOf(rawW - dy - winH, dx, rawW - dy, dx + winW)
            3 -> intArrayOf(rawW - dx - winW, rawH - dy - winH, rawW - dx, rawH - dy)
            else -> intArrayOf(dx, dy, dx + winW, dy + winH)
        }
        val rr = withContext(Dispatchers.IO) { decodeQuickRegion(path, rawRect, ori) }
        regionDecodeMs = rr.ms
        regionResult = if (rr.bitmap != null) "ok" else "error"
        if (rr.bitmap != null) {
            regionBitmap = rr.bitmap
            regionW = rr.bitmap.width; regionH = rr.bitmap.height
            zoomBadge = String.format(Locale.US, "100%% · 1:1 · %d×%d px · %d ms", rr.bitmap.width, rr.bitmap.height, rr.ms)
            readout = "100% Region · regionDecodeMs=${rr.ms} · orientation=$ori · rawRect=[${rawRect.joinToString(",")}] · 仅局部解码"
        } else {
            zoomBadge = "100% 局部解码失败 · 可返回适应屏幕"
            readout = "100% Region 解码失败 · ${rr.error} · regionDecodeMs=${rr.ms}"
        }
    }

    // Publish live state for the Java quickReviewInfo() bridge and automated acceptance.
    SideEffect {
        val info = JSONObject()
            .put("open", QuickReviewUi.session != null).put("zoom100", zoom100).put("auto", auto)
            .put("jpegOnly", rec.jpegOnly).put("outputMode", rec.outputMode).put("independentJpeg", independentJpeg)
            .put("jpegUri", rec.jpegUri).put("jpegPath", rec.jpegPath).put("jpegOrientation", rec.jpegOrientation)
            .put("recordId", rec.id).put("session", rec.sessionRecord).put("hasStats", rec.hasStats)
            .put("dngName", rec.dngName).put("dngUri", rec.dngUri)
            .put("previewStatus", preview?.status ?: if (loading) "loading" else "none")
            .put("previewWidth", preview?.width ?: 0).put("previewHeight", preview?.height ?: 0)
            .put("loadPreviewMs", preview?.ms ?: -1L).put("previewOrientation", previewOrientation)
            .put("placeholder", placeholderText).put("statsText", statsText).put("pathsText", pathsText)
            .put("placeholderDetail", if (preview?.status == "single_ifd_no_embedded") SINGLE_IFD_DETAIL else "")
            .put("readout", readout).put("zoomBadge", zoomBadge)
            .put("regionResult", regionResult).put("regionDecodeMs", regionDecodeMs)
            .put("regionWidth", regionW).put("regionHeight", regionH)
            .put("pinch", pinch).put("confirmVisible", confirmVisible).put("deleting", deleting)
            .put("lastDeleteError", lastDeleteError)
            .put("spektraButtonVisible", true).put("spektraDngAvailable", hasRealDng)
            .put("spektraButtonEnabled", hasRealDng && !deleting)
            .put("spektraButtonText", if (hasRealDng) "用 SpektraLab 冲洗" else "仅 DNG 支持外部暗房冲洗")
            .put("spektraAction", Intent.ACTION_VIEW).put("spektraPackage", SPEKTRA_LAB_PACKAGE)
            .put("spektraMimePreferred", SPEKTRA_LAB_MIME_DNG).put("spektraMimeFallback", SPEKTRA_LAB_MIME_FALLBACK)
            .put("spektraFlagGrantReadUriPermission", Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .put("spektraLastType", spektraLastType).put("spektraLastResult", spektraLastResult)
            .put("spektraNotice", spektraNotice ?: "")
            .put("spektraCompactFormat", isSpektraCompactFormat)
            .put("spektraFormatWarnVisible", spektraFormatWarnVisible)
        QuickReviewUi.publishSnapshot(info.toString())
    }

    BackHandler(enabled = true) {
        when {
            spektraFormatWarnVisible -> cancelSpektraFormatWarn()
            spektraNotice != null -> spektraNotice = null
            confirmVisible -> confirmVisible = false
            else -> onClose("back")
        }
    }

    val u = 1f // replaced inside BoxWithConstraints
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(cs.surfaceContainerHigh, cs.surfaceContainerLow, cs.surfaceContainerLowest)))
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(cs.primary.copy(alpha = .26f), cs.primary.copy(alpha = .08f), Color.Transparent),
                        center = Offset(size.width * .82f, size.height * .02f),
                        radius = size.width * 1.0f,
                    )
                )
            }
            .semantics { contentDescription = "拍后快检，主题跟随当前配色" },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha?.value ?: 1f }) {
            val unit = maxWidth.value / 430f
            Column(
                Modifier.fillMaxSize().padding(horizontal = (16f * unit).dp, vertical = (12f * unit).dp),
            ) {
                // Header
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "QUICK REVIEW · THYME108",
                            color = cs.primary,
                            fontSize = (9.5f * unit).sp,
                            lineHeight = (11f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontStyle = FontStyle.Italic,
                            letterSpacing = (.12f * 9.5f * unit).sp,
                        )
                        Text(
                            "拍后快检",
                            color = cs.onSurface,
                            fontSize = (25f * unit).sp,
                            lineHeight = (28f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (auto) {
                        Text(
                            "新拍 · 自动弹出",
                            color = cs.onPrimaryContainer,
                            fontSize = (9.2f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(end = (6f * unit).dp)
                                .background(cs.primaryContainer, RoundedCornerShape((14f * unit).dp))
                                .padding(horizontal = (9f * unit).dp, vertical = (5f * unit).dp),
                        )
                    }
                    QuickReviewPillButton(
                        "返回取景", bg = cs.surfaceContainerHigh, fg = cs.onSurface,
                        fontSize = (12.5f * unit).sp, radius = (22f * unit).dp,
                        modifier = Modifier.height((42f * unit).dp).width((90f * unit).dp),
                        description = "关闭拍后快检返回取景",
                    ) { onClose("button") }
                }

                // Image frame (FIT preview / 100% region / placeholder)
                Box(
                    Modifier.fillMaxWidth().weight(1f)
                        .padding(top = (10f * unit).dp, bottom = (8f * unit).dp)
                        .clip(RoundedCornerShape((24f * unit).dp))
                        .background(cs.surfaceContainerLowest.copy(alpha = .88f))
                        .border(1.dp, cs.outlineVariant.copy(alpha = .42f), RoundedCornerShape((24f * unit).dp))
                        .onSizeChanged { frameSize = it }
                        .pointerInput(zoom100) { detectTapGestures(onDoubleTap = { toggleZoom() }) }
                        .pointerInput(zoom100) {
                            if (zoom100) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val oldPinch = pinch
                                    val newPinch = (pinch * zoom).coerceIn(1f, 4f)
                                    pinch = newPinch
                                    if (newPinch > 1.001f) {
                                        val maxPanX = (frameSize.width * (newPinch - 1f)) / 2f
                                        val maxPanY = (frameSize.height * (newPinch - 1f)) / 2f
                                        panX = (panX + pan.x).coerceIn(-maxPanX, maxPanX)
                                        panY = (panY + pan.y).coerceIn(-maxPanY, maxPanY)
                                    } else {
                                        panX = 0f; panY = 0f
                                        val ori = previewOrientation
                                        val upW = if (ori == 6 || ori == 8) rawH else rawW
                                        val upH = if (ori == 6 || ori == 8) rawW else rawH
                                        val c = regionCenter
                                        if (c.x.isFinite() && c.y.isFinite()) {
                                            regionCenter = Offset(
                                                (c.x - pan.x).coerceIn(1f, upW - 1f),
                                                (c.y - pan.y).coerceIn(1f, upH - 1f),
                                            )
                                        }
                                    }
                                    if (oldPinch != newPinch && newPinch <= 1.001f) { panX = 0f; panY = 0f }
                                }
                            }
                        }
                        .semantics { contentDescription = "拍后快检图像，双击切换100%验焦；100%支持双指缩放与拖拽" },
                    contentAlignment = Alignment.Center,
                ) {
                    val pv = preview?.bitmap
                    if (zoom100 && regionBitmap != null) {
                        Image(
                            bitmap = remember(regionBitmap) { regionBitmap!!.asImageBitmap() },
                            contentDescription = "100% 验焦局部图像",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = pinch; scaleY = pinch
                                translationX = panX; translationY = panY
                            },
                        )
                    } else if (!zoom100 && pv != null) {
                        Image(
                            bitmap = remember(pv) { pv.asImageBitmap() },
                            contentDescription = when {
                                independentJpeg -> "独立全分辨率 JPEG 预览"
                                preview?.status == "paired_jpeg_fallback" -> "配对 JPEG 缩放回退预览"
                                else -> "DNG IFD0 内嵌预览"
                            },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (zoom100) {
                        Text(
                            "正在局部解码 100%…",
                            color = cs.onSurfaceVariant,
                            fontSize = (16f * unit).sp,
                            lineHeight = (21f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = (22f * unit).dp),
                        )
                    } else if (preview?.status == "single_ifd_no_embedded") {
                        Column(
                            Modifier.padding(horizontal = (22f * unit).dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                "单 IFD 无内嵌预览",
                                color = cs.onSurface,
                                fontSize = (16f * unit).sp,
                                lineHeight = (21f * unit).sp,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height((10f * unit).dp))
                            Text(
                                SINGLE_IFD_DETAIL,
                                color = cs.onSurfaceVariant,
                                fontSize = (12.4f * unit).sp,
                                lineHeight = (17.5f * unit).sp,
                                fontFamily = FontFamily.Serif,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        Text(
                            placeholderText,
                            color = cs.onSurfaceVariant,
                            fontSize = (16f * unit).sp,
                            lineHeight = (21f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = (22f * unit).dp),
                        )
                    }
                    Text(
                        zoomBadge,
                        color = cs.primary,
                        fontSize = (10.5f * unit).sp,
                        lineHeight = (13f * unit).sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart)
                            .padding((10f * unit).dp)
                            .background(cs.surfaceContainerHighest.copy(alpha = .90f), RoundedCornerShape((14f * unit).dp))
                            .border(1.dp, cs.outlineVariant.copy(alpha = .35f), RoundedCornerShape((14f * unit).dp))
                            .padding(horizontal = (9f * unit).dp, vertical = (5f * unit).dp),
                    )
                }

                // Actions
                Row(
                    Modifier.fillMaxWidth().height((44f * unit).dp),
                    horizontalArrangement = Arrangement.spacedBy((6f * unit).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickReviewPillButton(
                        "在系统相册中打开", bg = cs.primary, fg = cs.onPrimary,
                        fontSize = (12.2f * unit).sp, radius = (18f * unit).dp,
                        modifier = Modifier.weight(1.45f).fillMaxHeight(),
                        description = "在系统相册中打开当前照片",
                    ) {
                        val uri = rec.dngUri.ifEmpty { rec.jpegUri }
                        onClose("gallery")
                        if (uri.isNotEmpty()) activity.openQuickReviewGallery(uri)
                    }
                    QuickReviewPillButton(
                        if (zoom100) "适应屏幕" else "100% 验焦",
                        bg = cs.secondaryContainer, fg = cs.onSecondaryContainer,
                        fontSize = (12.2f * unit).sp, radius = (18f * unit).dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        description = "切换适应屏幕与100%验焦",
                    ) { toggleZoom() }
                    QuickReviewPillButton(
                        "连带删除…",
                        bg = cs.errorContainer, fg = cs.onErrorContainer,
                        fontSize = (12.2f * unit).sp, radius = (18f * unit).dp,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        enabled = rec.sessionRecord && !deleting,
                        description = if (rec.sessionRecord) "连带删除当前DNG配对JPEG与私有副本" else "历史文件只读，不可连带删除",
                    ) {
                        if (rec.sessionRecord) {
                            lastDeleteError = ""
                            confirmVisible = true
                        } else {
                            readout = "历史文件只读，不执行连带删除"
                        }
                    }
                }

                Spacer(Modifier.height((6f * unit).dp))
                QuickReviewPillButton(
                    text = if (hasRealDng) "用 SpektraLab 冲洗" else "仅 DNG 支持外部暗房冲洗",
                    leadingIcon = if (hasRealDng) Icons.Filled.Science else null,
                    bg = if (hasRealDng) cs.tertiaryContainer else cs.surfaceContainerHighest.copy(alpha = .55f),
                    fg = if (hasRealDng) cs.onTertiaryContainer else cs.onSurfaceVariant.copy(alpha = .72f),
                    fontSize = (12.4f * unit).sp,
                    radius = (18f * unit).dp,
                    modifier = Modifier.fillMaxWidth().height((40f * unit).dp),
                    enabled = hasRealDng && !deleting,
                    description = if (hasRealDng) "用 SpektraLab 冲洗：以只读权限把真实 DNG 传送给 app.spektralab" else "仅 DNG 支持外部暗房冲洗",
                ) { requestSpektraLabWash() }

                // Parameter card
                Column(
                    Modifier.fillMaxWidth().padding(top = (9f * unit).dp)
                        .background(cs.surfaceContainerHigh.copy(alpha = .96f), RoundedCornerShape((24f * unit).dp))
                        .border(1.dp, cs.outlineVariant.copy(alpha = .42f), RoundedCornerShape((24f * unit).dp))
                        .padding(start = (13f * unit).dp, end = (13f * unit).dp, top = (11f * unit).dp, bottom = (10f * unit).dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (independentJpeg) "全分辨率 JPEG · 信息卡" else "真 10-bit RAW · 参数卡",
                            color = cs.onSurface,
                            fontSize = (16.5f * unit).sp,
                            lineHeight = (19f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        val badge = when {
                            !rec.sessionRecord -> "历史文件 · 无本次统计"
                            rec.jpegOnly -> "JPEG ONLY · 独立输出"
                            rec.linearFactor > 0 -> "${rec.rawComputeLabel} · ${if (rec.jpegUri.isEmpty()) "单 IFD" else "双存"}"
                            else -> "${if (rec.compression == 7) "SOF3 ON" else "SOF3 OFF"} · ${if (rec.jpegUri.isEmpty()) "单 IFD" else "双存"}"
                        }
                        Text(
                            badge,
                            color = cs.onSecondaryContainer,
                            fontSize = (10f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier.background(cs.secondaryContainer, RoundedCornerShape((12f * unit).dp))
                                .padding(horizontal = (8f * unit).dp, vertical = (4f * unit).dp),
                        )
                    }
                    if (!rec.jpegOnly) {
                        QuickReviewHistogram(
                            bins = if (rec.sessionRecord && rec.hasStats) rec.histLuma else null,
                            unit = unit,
                            modifier = Modifier.fillMaxWidth().height((58f * unit).dp).padding(top = (6f * unit).dp, bottom = (3f * unit).dp),
                        )
                    } else {
                        Spacer(Modifier.height((5f * unit).dp))
                        Text(
                            "JPEG 直出 · 无 DNG / B2 RAW16 / 10-bit RAW 统计 / SOF3 / LSC",
                            color = cs.tertiary,
                            fontSize = (10.4f * unit).sp,
                            lineHeight = (14f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape((10f * unit).dp))
                                .background(cs.secondaryContainer.copy(alpha = .55f)).padding(horizontal = (8f * unit).dp, vertical = (5f * unit).dp),
                        )
                    }
                    Text(
                        statsText,
                        color = cs.onSurface,
                        fontSize = (11.6f * unit).sp,
                        lineHeight = (15f * unit).sp,
                        fontFamily = FontFamily.Serif,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        pathsText,
                        color = cs.onSurfaceVariant,
                        fontSize = (9.2f * unit).sp,
                        lineHeight = (12f * unit).sp,
                        fontFamily = FontFamily.Serif,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(top = (4f * unit).dp),
                    )
                    Text(
                        if (lastDeleteError.isNotEmpty()) lastDeleteError else readout,
                        color = if (lastDeleteError.isNotEmpty()) cs.error else cs.tertiary,
                        fontSize = (9.8f * unit).sp,
                        lineHeight = (12.5f * unit).sp,
                        fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic,
                        modifier = Modifier.fillMaxWidth().padding(top = (4f * unit).dp),
                    )
                }
            }

            // Secondary confirmation for linked delete: scrim + dialog inside the themed overlay.
            AnimatedVisibility(
                visible = confirmVisible,
                enter = fadeIn(ThymeSlowEffectsSpring) + scaleIn(ThymeSlowSpatialSpring, initialScale = .93f),
                exit = fadeOut(ThymeSlowEffectsSpring) + scaleOut(ThymeSlowSpatialSpring, targetScale = .96f),
            ) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = .62f))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { if (!deleting) confirmVisible = false }
                        .padding(horizontal = (22f * unit).dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(cs.surfaceContainerHigh, RoundedCornerShape((28f * unit).dp))
                            .border(1.dp, cs.error.copy(alpha = .45f), RoundedCornerShape((28f * unit).dp))
                            .padding(start = (20f * unit).dp, end = (20f * unit).dp, top = (19f * unit).dp, bottom = (17f * unit).dp),
                    ) {
                        Text(
                            if (rec.jpegOnly) "删除这张独立 JPEG 照片？" else "连带删除这张照片？",
                            color = cs.onSurface,
                            fontSize = (22f * unit).sp,
                            lineHeight = (26f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (rec.jpegOnly) "仅JPEG模式无 DNG。将同步删除这张照片的 2 个对象：\n\n独立 JPEG MediaStore 行${if (rec.jpegUri.isEmpty()) "（无）" else " · 已关联"}\n私有全分辨率 JPEG 原件${if (rec.jpegPath.isEmpty()) "（无）" else ""}\n\n其他照片与历史文件不会被触碰。此操作不可撤销。"
                            else "将同步删除这张照片的 3 个对象：\n\nDNG MediaStore 行 · ${rec.dngName}\n配对 JPEG MediaStore 行${if (rec.jpegUri.isEmpty()) "（无）" else " · 已关联"}\n私有 108MP 配对 JPEG 副本${if (rec.jpegPath.isEmpty()) "（无）" else ""}\n\n其他照片与历史文件不会被触碰。此操作不可撤销。",
                            color = cs.onSurfaceVariant,
                            fontSize = (13.2f * unit).sp,
                            lineHeight = (19f * unit).sp,
                            fontFamily = FontFamily.Serif,
                            modifier = Modifier.padding(top = (11f * unit).dp),
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = (18f * unit).dp),
                            horizontalArrangement = Arrangement.spacedBy((8f * unit).dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            QuickReviewPillButton(
                                "保留照片", bg = cs.secondaryContainer, fg = cs.onSecondaryContainer,
                                fontSize = (13f * unit).sp, radius = (18f * unit).dp,
                                modifier = Modifier.height((44f * unit).dp).width((106f * unit).dp),
                                enabled = !deleting, description = "取消删除保留照片",
                            ) { confirmVisible = false }
                            QuickReviewPillButton(
                                if (deleting) "正在删除…" else "确认连带删除",
                                bg = cs.error, fg = cs.onError,
                                fontSize = (13f * unit).sp, radius = (18f * unit).dp,
                                modifier = Modifier.height((44f * unit).dp).width((146f * unit).dp),
                                enabled = !deleting, description = "二次确认连带删除",
                            ) {
                                if (deleting) return@QuickReviewPillButton
                                deleting = true
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { performQuickDelete(activity, rec) }
                                    deleting = false
                                    if (res.ok) {
                                        confirmVisible = false
                                        activity.onQuickReviewDeleted(if (rec.jpegOnly) "jpeg:${rec.id}" else rec.dngName)
                                        onClose("delete")
                                    } else {
                                        confirmVisible = false
                                        lastDeleteError = "删除未完整成功 · deletedMedia=${res.deletedMedia} deletedPrivate=${res.deletedPrivate} dngRow=${res.dngOk} jpgRow=${res.jpgOk} privateOk=${res.privOk} · 请查 QUICK_REVIEW 日志"
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val spektraDialog = spektraNotice
        if (spektraDialog != null) {
            AlertDialog(
                onDismissRequest = { spektraNotice = null },
                containerColor = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                title = {
                    Text(
                        "需要 SpektraLab",
                        color = cs.onSurface,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Text(
                        spektraDialog,
                        color = cs.onSurfaceVariant,
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.2.sp,
                        lineHeight = 19.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = { spektraNotice = null }) {
                        Text("知道了", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    }
                },
            )
        }
        if (spektraFormatWarnVisible) {
            AlertDialog(
                onDismissRequest = { cancelSpektraFormatWarn() },
                containerColor = cs.surfaceContainerHigh,
                shape = RoundedCornerShape(28.dp),
                title = {
                    Text(
                        if (rec.sessionRecord) "当前格式较大" else "无法确认当前 DNG 格式",
                        color = cs.onSurface,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                    )
                },
                text = {
                    Text(
                        spektraFormatBody,
                        color = cs.onSurfaceVariant,
                        fontFamily = FontFamily.Serif,
                        fontSize = 13.2.sp,
                        lineHeight = 19.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        spektraFormatWarnVisible = false
                        launchSpektraLabWash()
                    }) {
                        Text("仍要打开", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { cancelSpektraFormatWarn() }) {
                        Text("取消", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                    }
                },
            )
        }
    }
}

@Composable
private fun QuickReviewPillButton(
    text: String,
    bg: Color,
    fg: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    radius: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    description: String = text,
    onClick: () -> Unit,
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) .955f else 1f, ThymeSlowSpatialSpring, label = "quickButtonPress")
    Box(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else .45f; scaleX = scale; scaleY = scale }
            .background(bg, RoundedCornerShape(radius))
            .clickable(
                interactionSource = interaction, indication = null, enabled = enabled,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text, color = fg, fontSize = fontSize, lineHeight = fontSize * 1.12f,
                fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = if (leadingIcon == null) 4.dp else 0.dp),
            )
        }
    }
}

@Composable
private fun QuickReviewHistogram(bins: IntArray?, unit: Float, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val labelStyle = remember(unit) {
        TextStyle(fontFamily = FontFamily.Serif, fontSize = (8.5f * unit).sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum")
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val pxPerU = unit.dp.toPx()
        val labelH = 10f * pxPerU
        val bottom = h - labelH
        // Grid: theme outlineVariant at low alpha; baseline slightly stronger.
        for (i in 0..3) {
            val y = bottom * i / 3f
            drawLine(
                color = if (i == 3) cs.outlineVariant.copy(alpha = .55f) else cs.outlineVariant.copy(alpha = .22f),
                start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f,
            )
        }
        if (bins != null && bins.size == 64) {
            val mx = max(1, bins.maxOrNull() ?: 1)
            val bw = w / 64f
            val gap = 0.6f * pxPerU
            for (i in 0 until 64) {
                if (bins[i] <= 0) continue
                val bh = max(1f, (bottom - 3f * pxPerU) * (bins[i] / mx.toFloat()))
                val barColor = if (i >= 62) cs.error else cs.primary
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(i * bw + gap, bottom - bh),
                    size = androidx.compose.ui.geometry.Size(max(1f, bw - gap * 2f), bh),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * pxPerU),
                )
            }
        } else {
            val msg = measurer.measure("历史文件无本次统计", labelStyle.copy(fontSize = (11f * unit).sp))
            drawText(msg, color = cs.onSurfaceVariant.copy(alpha = .80f), topLeft = Offset((w - msg.size.width) / 2f, (bottom - msg.size.height) / 2f))
        }
        val labels = listOf("0" to 1f, "512" to (w / 2f), "1023" to w)
        for ((text, x) in labels) {
            val lay = measurer.measure(text, labelStyle)
            val tx = when (text) {
                "0" -> 1f
                "1023" -> w - lay.size.width - 1f
                else -> x - lay.size.width / 2f
            }
            drawText(lay, color = cs.onSurfaceVariant, topLeft = Offset(tx, h - lay.size.height))
        }
    }
}
