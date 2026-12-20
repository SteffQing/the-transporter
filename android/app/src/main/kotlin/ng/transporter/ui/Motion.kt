package ng.transporter.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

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
