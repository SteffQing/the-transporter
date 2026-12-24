package ng.transporter.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import ng.transporter.model.FixState
import ng.transporter.network.WallClock

/** The time now, moving on every [everyMs], for words like "Updated 20 s ago". */
@Composable
fun rememberNow(clock: WallClock = WallClock.Device, everyMs: Long = TICK_MS): Long {
    var now by remember { mutableLongStateOf(clock.nowMs()) }
    LaunchedEffect(clock, everyMs) {
        while (true) {
            now = clock.nowMs()
            delay(everyMs)
        }
    }
    return now
}

private const val TICK_MS = 1_000L

/**
 * One line about a driver's position: a dot and [words]. The dot breathes only while the
 * position is live; once it is old the dot is faint and still, and with no position there
 * is no dot at all.
 */
@Composable
fun FixLine(state: FixState, words: String, modifier: Modifier = Modifier, onDark: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        if (state != FixState.NONE) FixDot(state == FixState.LIVE)
        Text(words, style = TText.caption.copy(color = if (onDark) TColor.roadMuted else TColor.textMuted))
    }
}

@Composable
private fun FixDot(live: Boolean) {
    val reduced = LocalReducedMotion.current
    Box(
        Modifier.size(TSize.dot).semantics { contentDescription = if (live) "Live location" else "Old location" },
        contentAlignment = Alignment.Center,
    ) {
        if (live && !reduced) {
            val breath by rememberInfiniteTransition(label = "fixPulse").animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(TMotion.Duration.pulse, easing = Motion.standard), RepeatMode.Restart),
                label = "fixPulseBreath",
            )
            Box(
                Modifier.size(TSize.dot).graphicsLayer {
                    val scale = 1f + (TArt.pulseScale - 1f) * breath
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - breath
                }.background(TColor.success, CircleShape),
            )
        }
        Box(
            Modifier.size(TSize.dot).graphicsLayer { alpha = if (live) 1f else TArt.staleAlpha }
                .background(if (live) TColor.success else TColor.textMuted, CircleShape),
        )
    }
}
