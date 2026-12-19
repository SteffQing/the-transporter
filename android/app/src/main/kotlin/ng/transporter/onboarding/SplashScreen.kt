package ng.transporter.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TransporterMark

/** Splash screen (design export 12): flat Trust Blue, mark + wordmark. */
@Composable
fun SplashScreen(onFinished: (String) -> Unit, vm: SplashViewModel = hiltViewModel()) {
    LaunchedEffect(Unit) { vm.destination.collect(onFinished) }
    Box(
        Modifier.fillMaxSize().background(TColor.primary),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(96.dp).background(TColor.onPrimary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                TransporterMark(Modifier.size(52.dp))
            }
            Spacer(Modifier.height(TSpace.lg))
            Text(
                "THE TRANSPORTER",
                style = TText.heading.copy(color = TColor.onPrimary, letterSpacing = 0.5.sp),
            )
        }
    }
}
