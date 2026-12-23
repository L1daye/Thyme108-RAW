package app.thyme108.compose.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Thyme108 Material 3 Expressive theme entry.
 *
 * Wires the official MaterialTheme to the chosen Thyme108 dark ColorScheme, the serif
 * Typography, and MotionScheme.expressive() (with the exported slow spring tokens available
 * to custom components through ThymeMotionTokens).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThymeTheme(
    palette: ThymePalette = ThymePalettes.last(),
    content: @Composable () -> Unit,
) {
    val colorScheme = remember(palette) { palette.darkColorScheme() }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ThymeTypography,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
