package ng.transporter.onboarding

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.hilt.navigation.compose.hiltViewModel
import ng.transporter.ui.LocalReducedMotion
import ng.transporter.ui.LogoDisc
import ng.transporter.ui.Motion
import ng.transporter.ui.RoadBackdrop
import ng.transporter.ui.TArt
import ng.transporter.ui.TColor
import ng.transporter.ui.TMotion
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import kotlin.math.hypot

/**
 * Carries on from the system splash, with the logo in the same place, only
 * while the session is read. Someone who isn't signed in then sees the logo
 * open like a round window onto the road, which the next screen keeps.
 */
@Composable
fun SplashScreen(onFinished: (String) -> Unit, vm: SplashViewModel = hiltViewModel()) {
    val reduced = LocalReducedMotion.current
    val window = remember { Animatable(0f) }
    var road by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    LaunchedEffect(Unit) {
        vm.destination.collect { route ->
            road = roadBehind(route)
            if (road != null && !reduced) window.animateTo(1f, tween(TMotion.Duration.leave, easing = Motion.inOutCubic))
            onFinished(route)
        }
    }
    Box(Modifier.fillMaxSize().background(TColor.primary), contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { alpha = 1f - window.value }) { LogoDisc() }
        Text(
            "THE TRANSPORTER",
            style = TText.price.copy(color = TColor.onPrimary),
            modifier = Modifier.offset(y = TSize.logo / 2 + TSpace.xl).graphicsLayer { alpha = 1f - window.value },
        )
        road?.let { (position, share) ->
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    val from = TSize.logo.toPx() / 2
                    val radius = from + (hypot(size.width, size.height) / 2 - from) * window.value
                    val opening = Path().apply { addOval(Rect(Offset(size.width / 2, size.height / 2), radius)) }
                    if (window.value > 0f) clipPath(opening) { this@drawWithContent.drawContent() }
                },
            ) { RoadBackdrop({ position }, share) }
        }
    }
}

/** The part of the road the next screen shows, or null when it goes straight to Home. */
private fun roadBehind(route: String): Pair<Float, Float>? = when (route) {
    Routes.intro(0) -> 0f to TArt.roadTall
    Routes.LOGIN -> LOGIN_POSITION to TArt.roadLow
    else -> null
}
