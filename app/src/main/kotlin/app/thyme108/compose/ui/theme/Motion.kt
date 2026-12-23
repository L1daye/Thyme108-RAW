package app.thyme108.compose.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

enum class ThymeMotionStyle(val prefValue: String) {
    EXPRESSIVE("expressive"),
    STANDARD("standard");

    companion object {
        fun fromPref(value: String?): ThymeMotionStyle =
            entries.firstOrNull { it.prefValue == value } ?: EXPRESSIVE
    }
}

enum class ThymeMotionSpeed(val prefValue: String, val stiffnessScale: Float) {
    FAST("fast", 1.8f),
    MEDIUM("medium", 1.0f),
    SLOW("slow", 0.55f);

    companion object {
        fun fromPref(value: String?): ThymeMotionSpeed =
            entries.firstOrNull { it.prefValue == value } ?: MEDIUM
    }
}

/** Session-wide motion settings persisted in thyme108_prefs (motion_style / motion_speed). */
@Immutable
data class ThymeMotionConfig(
    val style: ThymeMotionStyle = ThymeMotionStyle.EXPRESSIVE,
    val speed: ThymeMotionSpeed = ThymeMotionSpeed.MEDIUM,
)

/** Main composition local consumed by ThymeTheme and the ThymeMotionTokens factories. */
val LocalThymeMotionConfig = staticCompositionLocalOf { ThymeMotionConfig() }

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

    @Volatile
    private var activeConfig: ThymeMotionConfig = ThymeMotionConfig()

    /** ThymeTheme calls this before its content composes, so every factory below sees the live setting. */
    internal fun bind(config: ThymeMotionConfig) {
        activeConfig = config
    }

    internal fun currentConfig(): ThymeMotionConfig = activeConfig

    private fun spatialDamping(): Float =
        if (activeConfig.style == ThymeMotionStyle.EXPRESSIVE) SlowSpatialDampingRatio else 1.0f

    /** Generic form: supports Float (alpha/scale), IntOffset (slides), IntSize (expand), Color. */
    fun <T> slowSpatialSpring(): SpringSpec<T> =
        spring(
            dampingRatio = spatialDamping(),
            stiffness = SlowSpatialStiffness * activeConfig.speed.stiffnessScale,
        )

    fun <T> slowEffectsSpring(): SpringSpec<T> =
        spring(
            dampingRatio = SlowEffectsDampingRatio,
            stiffness = SlowEffectsStiffness * activeConfig.speed.stiffnessScale,
        )

    /**
     * Critical-damping spring for container motion (full-screen slides, edge-docked drawer /
     * ruler expand-shrink, page switches). Never overshoots in any motionStyle; the speed
     * setting still scales it so a slower global rhythm applies to the whole UI.
     */
    fun <T> noBounceSpatialSpring(): SpringSpec<T> =
        spring(
            dampingRatio = 1.0f,
            stiffness = SlowSpatialStiffness * activeConfig.speed.stiffnessScale,
        )
}

/** Reusable slow spatial spring token for custom components. */
val ThymeSlowSpatialSpring: SpringSpec<Float>
    get() = ThymeMotionTokens.slowSpatialSpring()

/** Reusable slow effects spring token for custom components. */
val ThymeSlowEffectsSpring: SpringSpec<Float>
    get() = ThymeMotionTokens.slowEffectsSpring()

/** Non-bouncing spatial token: use for anything that touches a screen edge or fills the screen. */
val ThymeNoBounceSpatialSpring: SpringSpec<Float>
    get() = ThymeMotionTokens.noBounceSpatialSpring()

/**
 * Per-session Material MotionScheme bridge. Defaults mirror the official M3E values; the
 * standard style makes every spatial spring critically damped (zero bounce). MotionSpeed
 * scales every stiffness uniformly (fast x1.8, medium x1.0, slow x0.55).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class ThymeMotionScheme(private val config: ThymeMotionConfig) : MotionScheme {
    private val scale: Float = config.speed.stiffnessScale
    private val expressive: Boolean = config.style == ThymeMotionStyle.EXPRESSIVE
    private fun damp(expressiveValue: Float): Float = if (expressive) expressiveValue else 1.0f

    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> =
        spring<T>(dampingRatio = damp(.8f), stiffness = (if (expressive) 380f else 700f) * scale)

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> =
        spring<T>(dampingRatio = damp(.6f), stiffness = (if (expressive) 800f else 1400f) * scale)

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> =
        spring<T>(dampingRatio = damp(.8f), stiffness = (if (expressive) 200f else 300f) * scale)

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> =
        spring<T>(dampingRatio = 1.0f, stiffness = 1600f * scale)

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> =
        spring<T>(dampingRatio = 1.0f, stiffness = 3800f * scale)

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> =
        spring<T>(dampingRatio = 1.0f, stiffness = 800f * scale)
}
