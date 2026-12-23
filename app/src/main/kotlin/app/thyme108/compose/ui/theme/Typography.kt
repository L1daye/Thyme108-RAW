package app.thyme108.compose.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Thyme108 type system: one family for everything — FontFamily.Serif — with per-tier
 * size / weight / line height. Use [tabularNums] on any style that shows changing numbers.
 *
 * Android's serif family on this device only ships NotoSerif 400/700 (see font audit);
 * requesting 500/600 makes the framework synthesize a fatter, blurrier face. These
 * typography tiers therefore use only the real 400 (Normal) weight; callers that need
 * emphasis use the real 700 (FontWeight.Bold). FontSynthesis.None forbids fake weights.
 */
private val Serif = FontFamily.Serif

private fun thymeStyle(
    size: Int,
    lineHeight: Int,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = Serif,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = letterSpacing,
    fontSynthesis = FontSynthesis.None,
)

val ThymeTypography: Typography = Typography(
    displayLarge = thymeStyle(57, 64, letterSpacing = (-0.25).sp),
    displayMedium = thymeStyle(45, 52),
    displaySmall = thymeStyle(36, 44),
    headlineLarge = thymeStyle(32, 40, letterSpacing = (-0.16).sp),
    headlineMedium = thymeStyle(28, 36, letterSpacing = (-0.14).sp),
    headlineSmall = thymeStyle(24, 32, letterSpacing = (-0.12).sp),
    titleLarge = thymeStyle(22, 28, letterSpacing = (-0.11).sp),
    titleMedium = thymeStyle(16, 24),
    titleSmall = thymeStyle(14, 20),
    bodyLarge = thymeStyle(16, 24),
    bodyMedium = thymeStyle(14, 20),
    bodySmall = thymeStyle(12, 16),
    labelLarge = thymeStyle(14, 20),
    labelMedium = thymeStyle(12, 16),
    labelSmall = thymeStyle(11, 16),
)

/**
 * Tabular numerals extension: sets fontFeatureSettings = "tnum" for aligned numeric readouts.
 */
fun TextStyle.tabularNums(): TextStyle {
    val existing = fontFeatureSettings
    return copy(fontFeatureSettings = if (existing.isNullOrBlank()) "tnum" else "$existing,tnum")
}
