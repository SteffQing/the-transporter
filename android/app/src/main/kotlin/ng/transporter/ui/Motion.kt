package ng.transporter.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Motion helpers over the generated TMotion tokens (root DESIGN.md section 3).
 * Every duration, easing and distance used by an animation comes from TMotion;
 * nothing in Compose hard-codes a motion value.
 */
object Motion {
    fun ease(points: List<Float>): Easing = CubicBezierEasing(points[0], points[1], points[2], points[3])

    val standard: Easing get() = ease(TMotion.Ease.standard)
    val exit: Easing get() = ease(TMotion.Ease.exit)
    val emphasized: Easing get() = ease(TMotion.Ease.emphasized)
    val outExpo: Easing get() = ease(TMotion.Ease.outExpo)
    val inOutCubic: Easing get() = ease(TMotion.Ease.inOutCubic)
    val outQuad: Easing get() = ease(TMotion.Ease.outQuad)

    /** Damping ratio implied by the spring tokens (damping / (2 * sqrt(stiffness * mass))). */
    val springDampingRatio: Float
        get() = TMotion.Spring.damping / (2f * sqrt(TMotion.Spring.stiffness * TMotion.Spring.mass))

    /** The gesture/release spring built from the spring tokens. */
    fun springBack() = spring<Float>(dampingRatio = springDampingRatio, stiffness = TMotion.Spring.stiffness)

    /** A spring that overshoots a little, for taps and small toys. Never for screens or sheets. */
    fun <T> playful(): SpringSpec<T> = spring(
        dampingRatio = TMotion.Spring.playfulDamping / (2f * sqrt(TMotion.Spring.playfulStiffness * TMotion.Spring.mass)),
        stiffness = TMotion.Spring.playfulStiffness,
    )

    /**
     * True when the OS "Remove animations" setting is on, i.e. the animator
     * duration scale is 0. The reduced-motion variant of every animation applies
     * (DESIGN.md section 3.8).
     */
    fun isReducedMotion(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/** The reduce-motion flag from system settings, refreshed whenever the screen resumes. */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    var reduced by remember { mutableStateOf(Motion.isReducedMotion(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reduced = Motion.isReducedMotion(context) }
    return reduced
}

/** Provided once by TransporterTheme so every composable shares one reduced-motion read. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * DESIGN.md §3.6 press micro-interaction: scale to 0.98 and opacity 0.9 over
 * `instant` (outQuad), then spring back on release. With reduced motion the
 * transform is dropped — opacity only, at the `reduced` duration.
 */
@Composable
fun Modifier.pressFeedback(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
    reduced: Boolean = LocalReducedMotion.current,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleAnim = remember { Animatable(1f) }
    val alphaAnim = remember { Animatable(1f) }
    LaunchedEffect(pressed, enabled, reduced) {
        coroutineScope {
            launch {
                if (pressed && enabled) {
                    scaleAnim.animateTo(
                        targetValue = if (reduced) 1f else TMotion.Scale.press,
                        animationSpec = tween(
                            durationMillis = if (reduced) TMotion.Duration.reduced else TMotion.Duration.instant,
                            easing = Motion.outQuad,
                        ),
                    )
                } else if (reduced) {
                    scaleAnim.snapTo(1f)
                } else {
                    scaleAnim.animateTo(1f, Motion.springBack(), initialVelocity = scaleAnim.velocity)
                }
            }
            launch {
                if (pressed && enabled) {
                    alphaAnim.animateTo(
                        targetValue = 0.9f,
                        animationSpec = tween(
                            durationMillis = if (reduced) TMotion.Duration.reduced else TMotion.Duration.instant,
                        ),
                    )
                } else {
                    alphaAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = if (reduced) TMotion.Duration.reduced else TMotion.Duration.fast,
                            easing = Motion.standard,
                        ),
                    )
                }
            }
        }
    }
    return graphicsLayer {
        scaleX = scaleAnim.value
        scaleY = scaleAnim.value
        alpha = alphaAnim.value
    }
}
