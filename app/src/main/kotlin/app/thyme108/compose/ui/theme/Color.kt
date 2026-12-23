package app.thyme108.compose.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * The six legacy Thyme108 palette themes, copied exactly from assets/ui/index.html
 * (m3e-theme color=... variant=... contrast="standard" scheme="dark" motion="expressive").
 *
 * seed hex -> variant:
 *   iris      #6750a4 -> expressive
 *   lagoon    #00696d -> expressive
 *   graphite  #3f4750 -> monochrome
 *   pine      #386a20 -> tonal-spot
 *   ember     #b3261e -> tonal-spot
 *   blueprint #0b57d0 -> expressive
 */
enum class ThymePaletteVariant(val wireName: String) {
    EXPRESSIVE("expressive"),
    TONAL_SPOT("tonal-spot"),
    MONOCHROME("monochrome"),
}

data class ThymePalette(
    val id: String,
    val label: String,
    val seedHex: String,
    val seed: Color,
    val variant: ThymePaletteVariant,
    val contrast: String = "standard",
    val scheme: String = "dark",
    val motion: String = "expressive",
)

val ThymePalettes: List<ThymePalette> = listOf(
    ThymePalette("iris", "鸢尾", "#6750a4", Color(0xFF6750A4), ThymePaletteVariant.EXPRESSIVE),
    ThymePalette("lagoon", "潮汐", "#00696d", Color(0xFF00696D), ThymePaletteVariant.EXPRESSIVE),
    ThymePalette("graphite", "石墨", "#3f4750", Color(0xFF3F4750), ThymePaletteVariant.MONOCHROME),
    ThymePalette("pine", "松针", "#386a20", Color(0xFF386A20), ThymePaletteVariant.TONAL_SPOT),
    ThymePalette("ember", "赤陶", "#b3261e", Color(0xFFB3261E), ThymePaletteVariant.TONAL_SPOT),
    ThymePalette("blueprint", "蓝图", "#0b57d0", Color(0xFF0B57D0), ThymePaletteVariant.EXPRESSIVE),
)

/** Builds the dark Material 3 Expressive ColorScheme for this palette. */
fun ThymePalette.darkColorScheme(): ColorScheme = TonalMath.darkColorScheme(seed, variant)
