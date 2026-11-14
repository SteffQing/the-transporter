package ng.transporter.feature.auth

import android.app.Activity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.core.designsystem.ErrorText
import ng.transporter.core.designsystem.PrimaryButton
import ng.transporter.core.designsystem.ScreenColumn

@Composable
fun SignInScreen(title: String, onSignedIn: () -> Unit, vm: SignInViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    LaunchedEffect(s.step) { if (s.step == SignInStep.DONE) onSignedIn() }

    ScreenColumn {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        when (s.step) {
            SignInStep.EMAIL -> {
                PrimaryButton("Sign in with passkey", { vm.signInWithPasskey(activity) }, loading = s.loading)
                HorizontalDivider()
                Text("New here, or no passkey yet?")
                OutlinedTextField(
                    value = s.email, onValueChange = vm::onEmail, label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = vm::sendCode, enabled = "@" in s.email && !s.loading, modifier = Modifier.fillMaxWidth()) {
                    Text("Email me a code")
                }
            }
            SignInStep.CODE -> {
                Text("Enter the code sent to ${s.email}")
                OutlinedTextField(
                    value = s.code, onValueChange = vm::onCode, label = { Text("6-digit code") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
                )
                PrimaryButton("Continue", vm::verify, loading = s.loading, enabled = s.code.length == 6)
                TextButton(onClick = vm::changeEmail) { Text("Use a different email") }
                TextButton(onClick = vm::sendCode, enabled = !s.loading) { Text("Resend code") }
            }
            SignInStep.OFFER_PASSKEY -> {
                Text("Sign in with one tap next time?", style = MaterialTheme.typography.titleLarge)
                Text("A passkey uses your screen lock instead of an email code.")
                PrimaryButton("Add passkey", { vm.addPasskey(activity) }, loading = s.loading)
                TextButton(onClick = vm::skipPasskey) { Text("Not now") }
            }
            SignInStep.DONE -> Unit
        }
        ErrorText(s.error)
    }
}
