package ng.transporter.onboarding

import android.app.Activity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.ErrorText
import ng.transporter.ui.PasskeyArt
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Shown after an email-code sign-in when the account has no passkey yet. */
@Composable
fun PasskeyOfferScreen(onNavigate: (String) -> Unit, vm: PasskeyOfferViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    LaunchedEffect(Unit) { vm.navigate.collect(onNavigate) }

    ScreenColumn {
        Spacer(Modifier.height(TSpace.xl))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PasskeyArt() }
        Spacer(Modifier.height(TSpace.lg))
        Text("Sign in faster next time", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(
            "Use your fingerprint, face or screen lock with a passkey. No code to wait for.",
            style = TText.body.copy(color = TColor.textMuted),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        ErrorText(s.error)
        Spacer(Modifier.weight(1f))
        PrimaryButton("Add passkey", { vm.addPasskey(activity) }, loading = s.adding)
        // Disabled while the system sheet is open; the 30s timeout in Passkeys guarantees
        // a phone without a provider returns to the error + enabled buttons.
        SecondaryButton("Not now", vm::skip, enabled = !s.adding)
    }
}
