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
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadScreen
import ng.transporter.ui.TColor
import ng.transporter.ui.TSize
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/** Shown after an email-code sign-in when the account has no passkey yet. */
@Composable
fun PasskeyOfferScreen(onNavigate: (String) -> Unit, vm: PasskeyOfferViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    LaunchedEffect(Unit) { vm.navigate.collect(onNavigate) }

    RoadScreen(
        centred = true,
        footer = {
            RaisedButton("Create a passkey", { vm.addPasskey(activity) }, loading = s.adding)
            // Disabled while the system sheet is open; the 30s timeout in Passkeys guarantees
            // a phone without a provider returns to the error + enabled buttons.
            TextAction("Not now", vm::skip, enabled = !s.adding)
        },
    ) {
        ArtImage(Art.Passkey, Modifier.width(TSize.launchArtWidth).height(TSize.launchArtHeight))
        Text("Sign in faster next time", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(
            "Use your fingerprint, face or screen lock instead of waiting for a code.",
            style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center,
        )
        ErrorText(s.error)
    }
}
