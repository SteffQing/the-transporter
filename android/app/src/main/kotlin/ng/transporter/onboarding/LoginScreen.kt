package ng.transporter.onboarding

import android.app.Activity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadScreen
import ng.transporter.ui.SoftButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TSize
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/** Signing in stops the road at its middle, so it doesn't look like joining again. */
const val LOGIN_POSITION = 1f

/** Welcome back: a passkey first, or a code by email. */
@Composable
fun LoginScreen(onNavigate: (String) -> Unit, onCreateAccount: () -> Unit, vm: LoginViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    LaunchedEffect(Unit) { vm.navigate.collect(onNavigate) }

    RoadScreen(position = LOGIN_POSITION, centred = true, footer = { TextAction("New here? Create an account", onCreateAccount, enabled = !s.loading) }) {
        ArtImage(Art.Passkey, Modifier.width(TSize.launchArtWidth).height(TSize.launchArtHeight))
        Text("Welcome back", style = TText.heading, modifier = Modifier.semantics { heading() })
        Text(
            "Use your fingerprint, face or screen lock.",
            style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
        )
        RaisedButton("Sign in with a passkey", { vm.signInWithPasskey(activity) }, loading = s.passkeyLoading, enabled = !s.codeLoading)
        ErrorText(s.error)
        Text("or get a code by email", style = TText.caption)
        AppTextField("Email address", s.email, vm::onEmail, placeholder = "tunde@example.com", keyboardType = KeyboardType.Email)
        SoftButton("Email me a code", { vm.sendCode() }, enabled = s.canSendCode || s.codeLoading, loading = s.codeLoading)
    }
}
