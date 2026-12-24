package ng.transporter.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.OtpInput
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/**
 * Change the address they sign in with, in two steps: type the new one, then
 * the code we send there. Nothing changes until the code is right.
 */
@Composable
fun EmailScreen(onBack: () -> Unit, vm: EmailViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Email address")
            when {
                s.changedTo != null -> {
                    Text(
                        "Your email is now ${s.changedTo}",
                        style = TText.bodyStrong.copy(color = TColor.leafInk),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Text("Use it the next time you sign in with a code.", style = TText.caption)
                }
                s.step == EmailStep.ENTER -> {
                    s.current?.let { Text("Your email now is $it", style = TText.body.copy(color = TColor.textMuted)) }
                    AppTextField(
                        "New email address", s.newEmail, vm::onEmail, Modifier.fillMaxWidth(),
                        placeholder = "tunde@example.com", keyboardType = KeyboardType.Email,
                        hint = "We will send a code to this address.", problem = s.problem,
                    )
                }
                else -> {
                    Text("We sent a code to ${s.sentTo}", style = TText.lead)
                    OtpInput(s.code, vm::onCode, error = s.wrongCode)
                    ErrorText(s.error)
                    Column(horizontalAlignment = Alignment.Start) {
                        TextAction(
                            if (s.secondsLeft > 0) "Send again in ${s.secondsLeft}s" else "Send again",
                            vm::resend, enabled = s.canResend,
                        )
                        TextAction("Use a different email", vm::useDifferentEmail)
                    }
                }
            }
        }
        when {
            s.changedTo != null -> RaisedButton("Done", onBack)
            s.step == EmailStep.ENTER -> RaisedButton("Send code", vm::sendCode, enabled = s.canSend || s.sending, loading = s.sending)
            else -> RaisedButton("Confirm", vm::confirm, enabled = s.canConfirm || s.confirming, loading = s.confirming)
        }
    }
}
