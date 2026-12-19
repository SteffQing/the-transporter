package ng.transporter.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.StepProgress
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Step 1 of signup (design export 18, without the password field). */
@Composable
fun CreateAccountScreen(
    totalSteps: Int,
    onBack: () -> Unit,
    onPrivacy: () -> Unit,
    onLogin: () -> Unit,
    onSent: () -> Unit,
    vm: CreateAccountViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.sent.collect { onSent() } }

    ScreenColumn(Modifier.verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
            BackButton(onBack)
            StepProgress(current = 1, total = totalSteps, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(TSpace.sm))
        Text("Create Your Account", style = TText.heading)
        Text(
            "It takes a minute. We'll email you a code to confirm it's you.",
            style = TText.body.copy(color = TColor.textMuted),
        )
        Spacer(Modifier.height(TSpace.xs))
        AppTextField("Full name", s.fullName, vm::onFullName, placeholder = "e.g Tunde Masoyinbo")
        AppTextField(
            "Email address", s.email, vm::onEmail,
            placeholder = "name@example.com", keyboardType = KeyboardType.Email,
        )
        Text("We'll send your code here", style = TText.caption)
        AppTextField(
            "Phone number (+234)", s.phone, vm::onPhone,
            placeholder = "0803 123 4567", keyboardType = KeyboardType.Phone,
        )
        Spacer(Modifier.height(TSpace.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("By continuing, you agree to our ", style = TText.caption)
            Text(
                "Privacy Policy",
                style = TText.caption.copy(color = TColor.primary, fontWeight = FontWeight(600)),
                modifier = Modifier.clickable(onClick = onPrivacy),
            )
            Text(".", style = TText.caption)
        }
        ErrorText(s.error)
        PrimaryButton("Continue", vm::continueWithEmail, loading = s.loading, enabled = s.canContinue)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Already have an account?", style = TText.caption)
            TextButton(onClick = onLogin) {
                Text("Login", style = TText.bodyStrong.copy(color = TColor.primary))
            }
        }
    }
}
