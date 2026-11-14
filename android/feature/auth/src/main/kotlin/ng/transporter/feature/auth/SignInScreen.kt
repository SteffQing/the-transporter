package ng.transporter.feature.auth

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.core.designsystem.ErrorText
import ng.transporter.core.designsystem.PrimaryButton
import ng.transporter.core.designsystem.ScreenColumn

/** Two steps: enter email, then the 6-digit code from the email. */
@Composable
fun SignInScreen(title: String, onSignedIn: () -> Unit, vm: SignInViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(s.signedIn) { if (s.signedIn) onSignedIn() }

    ScreenColumn {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (!s.codeSent) {
            OutlinedTextField(
                value = s.email, onValueChange = vm::onEmail, label = { Text("Email") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(),
            )
            ErrorText(s.error)
            PrimaryButton("Send code", vm::sendCode, loading = s.loading, enabled = "@" in s.email)
        } else {
            Text("Enter the code sent to ${s.email}")
            OutlinedTextField(
                value = s.code, onValueChange = vm::onCode, label = { Text("6-digit code") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
            )
            ErrorText(s.error)
            PrimaryButton("Continue", vm::verify, loading = s.loading, enabled = s.code.length == 6)
            TextButton(onClick = vm::changeEmail) { Text("Use a different email") }
            TextButton(onClick = vm::sendCode, enabled = !s.loading) { Text("Resend code") }
        }
    }
}
