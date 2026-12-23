@file:JvmName("CameraShellHostKt")

package app.thyme108.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.ComposeView
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.ui.camera.CameraMainScreen
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymePalettes
import app.thyme108.compose.ui.theme.ThymeTheme

private const val THYME_PREFS = "thyme108_prefs"
private const val KEY_THEME_PALETTE = "theme_palette"

private fun loadPalette(activity: ComposeCameraActivity): ThymePalette {
    val id = activity.getSharedPreferences(THYME_PREFS, android.content.Context.MODE_PRIVATE)
        .getString(KEY_THEME_PALETTE, null)
    return ThymePalettes.firstOrNull { it.id == id } ?: ThymePalettes.last()
}

private fun savePalette(activity: ComposeCameraActivity, palette: ThymePalette) {
    activity.getSharedPreferences(THYME_PREFS, android.content.Context.MODE_PRIVATE)
        .edit().putString(KEY_THEME_PALETTE, palette.id).apply()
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
        ThymeTheme(palette = palette) {
            CameraMainScreen(activity, palette) { p -> palette = p; savePalette(activity, p) }
        }
    }
}

/** Optional testing entry: palette selection is shared with the Phase 4 settings page. */
@Composable
fun CameraShellHost(activity: ComposeCameraActivity) {
    var palette by remember { mutableStateOf(loadPalette(activity)) }
    ThymeTheme(palette = palette) { CameraMainScreen(activity, palette) { p -> palette = p; savePalette(activity, p) } }
}
