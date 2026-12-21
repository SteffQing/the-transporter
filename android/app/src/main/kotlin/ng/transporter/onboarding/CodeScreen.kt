package ng.transporter.onboarding

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.OtpInput
import ng.transporter.ui.ROAD_END
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadScreen
import ng.transporter.ui.TColor
import ng.transporter.ui.TSize
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import ng.transporter.ui.TextAction

/** The 6-digit code, for joining and for signing in. The sixth digit sends it. */
@Composable
fun CodeScreen(mode: String, onNavigate: (String) -> Unit, onBack: () -> Unit, vm: CodeViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.navigate.collect(onNavigate) }

    RoadScreen(
        onBack = onBack,
        position = if (mode == Routes.MODE_LOGIN) LOGIN_POSITION else ROAD_END,
        centred = true,
        footer = {
            when {
                s.signupRetryPending -> RaisedButton("Try again", { vm.retrySignupSetup() }, loading = s.loading)
                // Only a lost connection leaves a full code waiting.
                s.canVerify && s.error != null -> RaisedButton("Try again", { vm.verify() })
            }
        },
    ) {
        ArtImage(Art.Mail, Modifier.width(TSize.launchArtWidth).height(TSize.launchArtHeight))
        Text(
            if (s.signupRetryPending) "Nearly there" else "Check your email",
            style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
        )
        Text(
            buildAnnotatedString {
                if (s.signupRetryPending) {
                    append("Your email is confirmed. We still need to save your details.")
                } else {
                    append("Enter the 6 digits we sent to ")
                    withStyle(SpanStyle(fontWeight = TType.bodyStrong.weight, color = TColor.text)) { append(vm.email) }
                }
            },
            style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
        )
        if (!s.signupRetryPending) OtpInput(s.code, vm::onCode, error = s.wrongCode)
        s.error?.let {
            Text(
                it, style = TText.bodyStrong.copy(color = TColor.danger), textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (s.loading && !s.signupRetryPending) {
            CircularProgressIndicator(
                Modifier.size(TSize.navIcon).semantics { contentDescription = "Checking your code" },
                strokeWidth = TSize.outline, color = TColor.primary,
            )
        }
        if (!s.signupRetryPending) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.secondsLeft > 0) Text("Send again in ${formatCountdown(s.secondsLeft)}", style = TText.caption)
                else TextAction("Send again", { vm.resend() }, enabled = s.canResend)
                TextAction("Change email", onBack)
            }
            Text("Can't see it? Look in your spam folder.", style = TText.caption, textAlign = TextAlign.Center)
        }
    }
}

/** 60 -> "1:00", 45 -> "0:45". */
fun formatCountdown(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
