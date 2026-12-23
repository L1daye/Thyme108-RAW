package app.thyme108.compose.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Thyme108 Material 3 Expressive theme entry.
 *
 * Wires the official MaterialTheme to the chosen Thyme108 dark ColorScheme, the serif
 * Typography, and the per-session ThymeMotionScheme driven by LocalThymeMotionConfig.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ThymeTheme(
    palette: ThymePalette = ThymePalettes.last(),
    content: @Composable () -> Unit,
) {
    val colorScheme = remember(palette) { palette.darkColorScheme() }
    val motionConfig = LocalThymeMotionConfig.current
    val motionScheme = remember(motionConfig) { ThymeMotionScheme(motionConfig) }
    // All ThymeMotionTokens factories are non-composable getters used from transitionSpec
    // lambdas too, so bind the same local value for this composition pass.
    ThymeMotionTokens.bind(motionConfig)
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ThymeTypography,
        motionScheme = motionScheme,
        content = content,
    )
}
