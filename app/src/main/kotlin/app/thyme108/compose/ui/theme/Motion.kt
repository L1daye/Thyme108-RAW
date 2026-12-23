package app.thyme108.compose.ui.theme

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * Thyme108 motion tokens — Material 3 Expressive.
 *
 * MaterialTheme is configured with MotionScheme.expressive() in Theme.kt, which powers all
 * official Material components. These exported slow spatial / effects spring tokens mirror
 * the expressive scheme's slow spring values so custom components can reuse the same feel.
 *
 * NOTE: the splash animation is a separate track and does NOT use these parameters.
 * （开屏动画为独立板块，不套用此参数。）
 */
object ThymeMotionTokens {
    const val SlowSpatialDampingRatio: Float = 0.8f
    const val SlowSpatialStiffness: Float = 200.0f
    const val SlowEffectsDampingRatio: Float = 1.0f
    const val SlowEffectsStiffness: Float = 800.0f

    /** Generic form: supports Float (alpha/scale), IntOffset (slides), IntSize (expand), Color. */
    fun <T> slowSpatialSpring(): SpringSpec<T> =
        spring(dampingRatio = SlowSpatialDampingRatio, stiffness = SlowSpatialStiffness)

    fun <T> slowEffectsSpring(): SpringSpec<T> =
        spring(dampingRatio = SlowEffectsDampingRatio, stiffness = SlowEffectsStiffness)
}

/** Reusable slow spatial spring token for custom components. */
val ThymeSlowSpatialSpring: SpringSpec<Float> = ThymeMotionTokens.slowSpatialSpring()

/** Reusable slow effects spring token for custom components. */
val ThymeSlowEffectsSpring: SpringSpec<Float> = ThymeMotionTokens.slowEffectsSpring()
