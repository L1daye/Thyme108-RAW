@file:JvmName("CameraShellHostKt")

package app.thyme108.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import app.camprobe.ComposeCameraActivity
import app.thyme108.compose.ui.camera.CameraMainScreen
import app.thyme108.compose.ui.theme.ThymePalettes
import app.thyme108.compose.ui.theme.ThymeTheme

/** Java entry point called by ComposeCameraActivity after it sets view-tree owners. */
fun setCameraShell(view: ComposeView, activity: ComposeCameraActivity) {
    view.setContent {
        var palette by remember { mutableStateOf(ThymePalettes.last()) }
        ThymeTheme(palette = palette) {
            CameraMainScreen(activity, palette) { palette = it }
        }
    }
}

/** Optional testing entry: palette selection is shared with the Phase 4 placeholder sheet. */
@Composable
fun CameraShellHost(activity: ComposeCameraActivity) {
    var palette by remember { mutableStateOf(ThymePalettes.last()) }
    ThymeTheme(palette = palette) { CameraMainScreen(activity, palette) { palette = it } }
}
