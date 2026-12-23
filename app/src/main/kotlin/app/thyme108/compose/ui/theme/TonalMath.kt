package app.thyme108.compose.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tonal math for the six Thyme108 dark Material 3 Expressive schemes.
 *
 * Phase 1 keeps the dependency surface lean: no material-color-utilities artifact is pulled in.
 * The palette is generated in OKLCH from each legacy seed (tone ramps 0..100, hue-locked
 * chroma per variant) and follows the Material 3 tonal-palette role mapping. Phase 2 can swap
 * this file for the official material-color-utilities HCT engine without touching the tokens.
 */
internal object TonalMath {
    private data class Oklch(val l: Double, val c: Double, val h: Double)

    fun darkColorScheme(seed: Color, variant: ThymePaletteVariant): ColorScheme {
        val seedOklch = seed.toOklch()
        val hue = seedOklch.h
        val base = seedOklch.c.coerceAtLeast(0.035)

        val primaryChroma: Double
        val secondaryChroma: Double
        val tertiaryHue: Double
        when (variant) {
            ThymePaletteVariant.EXPRESSIVE -> {
                primaryChroma = (base * 1.45).coerceIn(0.10, 0.30)
                secondaryChroma = primaryChroma * 0.48
                tertiaryHue = hue + 58.0
            }
            ThymePaletteVariant.TONAL_SPOT -> {
                primaryChroma = base.coerceIn(0.055, 0.20)
                secondaryChroma = primaryChroma * 0.52
                tertiaryHue = hue + 52.0
            }
            ThymePaletteVariant.MONOCHROME -> {
                primaryChroma = 0.012
                secondaryChroma = 0.006
                tertiaryHue = hue
            }
        }
        val neutralChroma = if (variant == ThymePaletteVariant.MONOCHROME) 0.0 else (base * 0.075).coerceAtMost(0.018)
        val neutralVariantChroma = if (variant == ThymePaletteVariant.MONOCHROME) 0.004 else (base * 0.16).coerceAtMost(0.04)
        val tertiaryChroma = primaryChroma * 0.9

        fun tone(t: Int, chroma: Double, h: Double = hue): Color = colorAt(hue = h, chroma = chroma, tone = t)
        fun neutral(t: Int): Color = tone(t, neutralChroma)
        fun neutralVariant(t: Int): Color = tone(t, neutralVariantChroma)

        return darkColorScheme(
            primary = tone(80, primaryChroma),
            onPrimary = tone(20, primaryChroma),
            primaryContainer = tone(30, primaryChroma),
            onPrimaryContainer = tone(90, primaryChroma),
            inversePrimary = tone(40, primaryChroma),
            secondary = tone(80, secondaryChroma),
            onSecondary = tone(20, secondaryChroma),
            secondaryContainer = tone(30, secondaryChroma),
            onSecondaryContainer = tone(90, secondaryChroma),
            tertiary = tone(80, tertiaryChroma, tertiaryHue),
            onTertiary = tone(20, tertiaryChroma, tertiaryHue),
            tertiaryContainer = tone(30, tertiaryChroma, tertiaryHue),
            onTertiaryContainer = tone(90, tertiaryChroma, tertiaryHue),
            background = neutral(6),
            onBackground = neutral(90),
            surface = neutral(6),
            onSurface = neutral(90),
            surfaceVariant = neutralVariant(30),
            onSurfaceVariant = neutralVariant(80),
            surfaceTint = tone(80, primaryChroma),
            inverseSurface = neutral(90),
            inverseOnSurface = neutral(20),
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
            errorContainer = Color(0xFF93000A),
            onErrorContainer = Color(0xFFFFDAD6),
            outline = neutralVariant(60),
            outlineVariant = neutralVariant(30),
            scrim = Color(0xFF000000),
            surfaceBright = neutral(24),
            surfaceContainer = neutral(12),
            surfaceContainerHigh = neutral(17),
            surfaceContainerHighest = neutral(22),
            surfaceContainerLow = neutral(10),
            surfaceContainerLowest = neutral(4),
            surfaceDim = neutral(6),
            primaryFixed = tone(90, primaryChroma),
            primaryFixedDim = tone(80, primaryChroma),
            onPrimaryFixed = tone(10, primaryChroma),
            onPrimaryFixedVariant = tone(30, primaryChroma),
            secondaryFixed = tone(90, secondaryChroma),
            secondaryFixedDim = tone(80, secondaryChroma),
            onSecondaryFixed = tone(10, secondaryChroma),
            onSecondaryFixedVariant = tone(30, secondaryChroma),
            tertiaryFixed = tone(90, tertiaryChroma, tertiaryHue),
            tertiaryFixedDim = tone(80, tertiaryChroma, tertiaryHue),
            onTertiaryFixed = tone(10, tertiaryChroma, tertiaryHue),
            onTertiaryFixedVariant = tone(30, tertiaryChroma, tertiaryHue),
        )
    }

    /** Converts an OKLCH triple to sRGB, returning null when it falls outside the gamut. */
    private fun oklchToSrgb(l: Double, c: Double, h: Double): DoubleArray? {
        val radians = Math.toRadians(h)
        val a = c * cos(radians)
        val b = c * sin(radians)
        val lPrime = l + 0.3963377774 * a + 0.2158037573 * b
        val mPrime = l - 0.1055613458 * a - 0.0638541728 * b
        val sPrime = l - 0.0894841775 * a - 1.2914855480 * b
        val lp = lPrime * lPrime * lPrime
        val mp = mPrime * mPrime * mPrime
        val sp = sPrime * sPrime * sPrime
        val r = 4.0767416621 * lp - 3.3077115913 * mp + 0.2309699292 * sp
        val g = -1.2684380046 * lp + 2.6097574011 * mp - 0.3413193965 * sp
        val bl = -0.0041960863 * lp - 0.7034186147 * mp + 1.7076147010 * sp
        if (r < -0.001 || g < -0.001 || bl < -0.001 || r > 1.001 || g > 1.001 || bl > 1.001) return null
        return doubleArrayOf(linearToSrgb(r.coerceIn(0.0, 1.0)), linearToSrgb(g.coerceIn(0.0, 1.0)), linearToSrgb(bl.coerceIn(0.0, 1.0)))
    }

    private fun linearToSrgb(v: Double): Double =
        if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055

    private fun srgbToLinear(v: Float): Double {
        val d = v.toDouble()
        return if (d <= 0.04045) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
    }

    private fun Color.toOklch(): Oklch {
        val r = srgbToLinear(red)
        val g = srgbToLinear(green)
        val b = srgbToLinear(blue)
        val l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b
        val m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b
        val s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b
        val lPrime = cbrt(l)
        val mPrime = cbrt(m)
        val sPrime = cbrt(s)
        val lightness = 0.2104542553 * lPrime + 0.7936177850 * mPrime - 0.0040720468 * sPrime
        val a = 1.9779984951 * lPrime - 2.4285922050 * mPrime + 0.4505937099 * sPrime
        val b2 = 0.0259040371 * lPrime + 0.7827717662 * mPrime - 0.8086757660 * sPrime
        return Oklch(lightness, sqrt(a * a + b2 * b2), Math.toDegrees(atan2(b2, a)))
    }

    private fun colorAt(hue: Double, chroma: Double, tone: Int): Color {
        val l = (tone / 100.0).coerceIn(0.0, 1.0)
        var c = chroma.coerceAtLeast(0.0)
        repeat(24) {
            val rgb = oklchToSrgb(l, c, hue)
            if (rgb != null) {
                val r = (rgb[0] * 255.0).roundToInt().coerceIn(0, 255)
                val g = (rgb[1] * 255.0).roundToInt().coerceIn(0, 255)
                val b = (rgb[2] * 255.0).roundToInt().coerceIn(0, 255)
                return Color(0xFF000000.toInt() or (r shl 16) or (g shl 8) or b)
            }
            c *= 0.90
        }
        return if (tone >= 50) Color(0xFFFFFFFF) else Color(0xFF000000)
    }
}
