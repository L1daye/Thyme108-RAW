@file:JvmName("CameraShellHostKt")

package app.thyme108.compose

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.Modifier
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.ui.camera.CameraMainScreen
import app.thyme108.compose.ui.review.QuickReviewHost
import app.thyme108.compose.ui.theme.LocalThymeMotionConfig
import app.thyme108.compose.ui.theme.ThymeMotionConfig
import app.thyme108.compose.ui.theme.ThymeMotionSpeed
import app.thyme108.compose.ui.theme.ThymeMotionStyle
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymePalettes
import app.thyme108.compose.ui.theme.ThymeTheme

private const val THYME_PREFS = "thyme108_prefs"
private const val KEY_THEME_PALETTE = "theme_palette"
private const val KEY_MOTION_STYLE = "motion_style"
private const val KEY_MOTION_SPEED = "motion_speed"

private fun loadPalette(activity: ComposeCameraActivity): ThymePalette {
    val id = activity.getSharedPreferences(THYME_PREFS, android.content.Context.MODE_PRIVATE)
        .getString(KEY_THEME_PALETTE, null)
    return ThymePalettes.firstOrNull { it.id == id } ?: ThymePalettes.last()
}

private fun savePalette(activity: ComposeCameraActivity, palette: ThymePalette) {
    activity.getSharedPreferences(THYME_PREFS, android.content.Context.MODE_PRIVATE)
        .edit().putString(KEY_THEME_PALETTE, palette.id).apply()
}

private fun loadMotionConfig(activity: ComposeCameraActivity): ThymeMotionConfig {
    val p = activity.getSharedPreferences(THYME_PREFS, android.content.Context.MODE_PRIVATE)
    return ThymeMotionConfig(
        style = ThymeMotionStyle.fromPref(p.getString(KEY_MOTION_STYLE, null)),
        speed = ThymeMotionSpeed.fromPref(p.getString(KEY_MOTION_SPEED, null)),
    )
}

/**
 * Live preference listener so a ThymeSegment tap in settings re-themes the very next frame
 * (activity.setting writes async and SharedPreferences notifies listeners on the main thread).
 */
@Composable
private fun rememberMotionConfig(activity: ComposeCameraActivity): ThymeMotionConfig {
    var config by remember { mutableStateOf(loadMotionConfig(activity)) }
    DisposableEffect(activity) {
        val prefs = activity.getSharedPreferences(THYME_PREFS, android.content.Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_MOTION_STYLE || key == KEY_MOTION_SPEED) config = loadMotionConfig(activity)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return config
}

/** Java entry point called by ComposeCameraActivity after it sets view-tree owners. */
fun setCameraShell(view: ComposeView, activity: ComposeCameraActivity) {
    view.setContent {
        // Phase 4.5 Compose first-frame readiness signal — replaces the old page double-rAF.
        LaunchedEffect(Unit) {
            withFrameNanos { }
            activity.onComposeFirstFrame("CameraShellHost")
        }
        var palette by remember { mutableStateOf(loadPalette(activity)) }
        val motionConfig = rememberMotionConfig(activity)
        CompositionLocalProvider(LocalThymeMotionConfig provides motionConfig) {
            ThymeTheme(palette = palette) {
                Box(Modifier.fillMaxSize()) {
                    CameraMainScreen(activity, palette) { p -> palette = p; savePalette(activity, p) }
                    QuickReviewHost(activity)
                }
            }
        }
    }
}

/** Optional testing entry: palette selection is shared with the Phase 4 settings page. */
@Composable
fun CameraShellHost(activity: ComposeCameraActivity) {
    var palette by remember { mutableStateOf(loadPalette(activity)) }
    val motionConfig = rememberMotionConfig(activity)
    CompositionLocalProvider(LocalThymeMotionConfig provides motionConfig) {
        ThymeTheme(palette = palette) {
            Box(Modifier.fillMaxSize()) {
                CameraMainScreen(activity, palette) { p -> palette = p; savePalette(activity, p) }
                QuickReviewHost(activity)
            }
        }
    }
}
