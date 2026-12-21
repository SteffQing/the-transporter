package ng.transporter.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.Motion
import ng.transporter.ui.ROAD_END
import ng.transporter.ui.RoadBackdrop
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion

/** Not a page: the car drives off the road that sign up left it on, and Home follows by itself. */
@Composable
fun WelcomeScreen(onHome: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val drive = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (!reduced) drive.animateTo(1f, tween(TMotion.Duration.leave, easing = Motion.exit))
        onHome()
    }
    Box(Modifier.fillMaxSize().background(TColor.background)) {
        RoadBackdrop({ ROAD_END }, TArt.roadLow, leaving = { drive.value })
    }
}
