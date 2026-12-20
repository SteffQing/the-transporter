package ng.transporter.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.BackButton
import ng.transporter.ui.EnvelopeArt
import ng.transporter.ui.ErrorText
import ng.transporter.ui.OtpInput
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.StepProgress
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Step 2 of signup (and the code step for login): design export 19 + Frame 159. */
@Composable
fun CodeScreen(
    mode: String,
    totalSteps: Int,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit,
    vm: CodeViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val email = vm.email
    LaunchedEffect(Unit) { vm.navigate.collect(onNavigate) }

    ScreenColumn(Modifier.verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
            BackButton(onBack)
            if (mode == Routes.MODE_SIGNUP && !s.signupRetryPending) {
                StepProgress(current = 2, total = totalSteps, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(TSpace.lg))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { EnvelopeArt() }
        Spacer(Modifier.height(TSpace.sm))
        Text(
            if (s.signupRetryPending) "Finish Setting Up" else "Check Your Email",
            style = TText.heading,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            buildAnnotatedString {
                if (s.signupRetryPending) {
                    append("Your email address is verified. We still need to save your profile and privacy consent.")
                } else {
                    append("Enter the 6-digit code we sent to ")
                    withStyle(SpanStyle(fontWeight = FontWeight(600), color = TColor.text)) { append(email) }
                }
            },
            style = TText.body.copy(color = TColor.textMuted),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(TSpace.sm))
        if (!s.signupRetryPending) {
            OtpInput(s.code, vm::onCode, error = s.wrongCode)
            Text(
                "Didn't receive the email? Check your spam folder",
                style = TText.caption,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (s.secondsLeft > 0) {
                    Text(
                        "Resend code in ${formatCountdown(s.secondsLeft)}",
                        style = TText.body.copy(color = TColor.textMuted),
                    )
                } else {
                    TextButton(onClick = vm::resend, enabled = s.canResend) {
                        Text("Resend code", style = TText.bodyStrong.copy(color = TColor.primary))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Wrong email address?", style = TText.caption)
                TextButton(onClick = onBack) {
                    Text("Change it", style = TText.bodyStrong.copy(color = TColor.primary))
                }
            }
        }
        ErrorText(s.error)
        Spacer(Modifier.height(TSpace.lg))
        if (s.signupRetryPending) {
            PrimaryButton("Retry account setup", vm::retrySignupSetup, loading = s.loading)
        } else {
            PrimaryButton("Verify your Email", vm::verify, loading = s.loading, enabled = s.canVerify)
        }
    }
}

/** 60 -> "1:00", 45 -> "0:45". */
fun formatCountdown(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
