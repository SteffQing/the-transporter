package ng.transporter.onboarding

import android.app.Activity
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.ErrorText
import ng.transporter.ui.OrDivider
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Returning-user sign-in: passkey first, email code as the fallback. */
@Composable
fun LoginScreen(
    onNavigate: (String) -> Unit,
    onCreateAccount: () -> Unit,
    vm: LoginViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    LaunchedEffect(Unit) { vm.navigate.collect(onNavigate) }

    ScreenColumn(Modifier.verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(TSpace.xl))
        Text("Welcome Back", style = TText.heading)
        Text("Sign in to continue", style = TText.body.copy(color = TColor.textMuted))
        Spacer(Modifier.height(TSpace.lg))
        PrimaryButton("Sign in with passkey", { vm.signInWithPasskey(activity) }, loading = s.passkeyLoading, enabled = !s.codeLoading)
        Spacer(Modifier.height(TSpace.xs))
        OrDivider()
        Spacer(Modifier.height(TSpace.xs))
        AppTextField(
            "Email address", s.email, vm::onEmail,
            placeholder = "name@example.com", keyboardType = KeyboardType.Email,
        )
        Spacer(Modifier.height(TSpace.xs))
        SecondaryButton("Email me a code", vm::sendCode, enabled = s.canSendCode, loading = s.codeLoading)
        ErrorText(s.error)
        Spacer(Modifier.height(TSpace.sm))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("New here?", style = TText.caption)
            TextButton(onClick = onCreateAccount) {
                Text("Create an account", style = TText.bodyStrong.copy(color = TColor.primary))
            }
        }
    }
}
