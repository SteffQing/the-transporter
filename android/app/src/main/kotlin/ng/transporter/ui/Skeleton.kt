package ng.transporter.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape

/**
 * Loading placeholder that matches the final layout (DESIGN.md §3.5): a
 * placeholder block that shimmers over `shimmer` with a linear loop, or stays
 * still when reduced motion is on.
 */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(TRadius.button)) {
    if (LocalReducedMotion.current) {
        Box(modifier.clip(shape).background(TColor.textMutedTint))
        return
    }
    val transition = rememberInfiniteTransition(label = "skeletonShimmer")
    val sweep by transition.animateFloat(
        initialValue = -SHIMMER_SPAN,
        targetValue = SHIMMER_SPAN * 2f,
        animationSpec = infiniteRepeatable(tween(TMotion.Duration.shimmer, easing = LinearEasing)),
        label = "skeletonSweep",
    )
    val brush = Brush.linearGradient(
        colors = listOf(TColor.textMutedTint, TColor.border, TColor.textMutedTint),
        start = Offset(sweep, 0f),
        end = Offset(sweep + SHIMMER_SPAN, 0f),
    )
    Box(modifier.clip(shape).background(brush))
}

// Width of the gradient sweep in pixels; not a layout measurement.
private const val SHIMMER_SPAN = 600f
