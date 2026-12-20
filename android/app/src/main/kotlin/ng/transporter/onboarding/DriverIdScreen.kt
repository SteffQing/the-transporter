package ng.transporter.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.CheckCircleArt
import ng.transporter.ui.ErrorText
import ng.transporter.ui.IdCardArt
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.StepProgress
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/**
 * Driver identity check (design export 22): explain the NIN + selfie check,
 * then hand off to the hosted identity page in the browser. "Do it later"
 * skips. In the signup flow this is step 3/4; when an existing rider starts
 * driving from the dashboard (`setup = true`) it is step 1/2.
 */
@Composable
fun DriverIdScreen(
    onContinue: () -> Unit,
    onDoLater: () -> Unit,
    onOpenUrl: (String) -> Unit,
    setup: Boolean = false,
    vm: DriverIdViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.openUrl.collect(onOpenUrl) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val consent = s.consent
    if (s.step == IdCheckStep.CONSENT && consent != null) {
        AlertDialog(
            onDismissRequest = vm::cancelConsent,
            title = { Text(consent.title, style = TText.bodyStrong) },
            text = {
                Text(consent.text, style = TText.caption, modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = vm::acceptConsentAndStart) { Text("Agree and continue") }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelConsent) { Text("Cancel") }
            },
        )
    }

    ScreenColumn {
        StepProgress(current = if (setup) 1 else 3, total = if (setup) 2 else 4)
        Spacer(Modifier.height(TSpace.sm))
        when (s.step) {
            IdCheckStep.APPROVED -> {
                Spacer(Modifier.height(TSpace.lg))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CheckCircleArt() }
                Text("ID verified", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text(
                    "Your identity check is approved.",
                    style = TText.body.copy(color = TColor.textMuted),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.weight(1f))
                PrimaryButton("Continue", onContinue)
            }
            IdCheckStep.REJECTED -> {
                Spacer(Modifier.height(TSpace.lg))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { IdCardArt() }
                Text("We couldn't verify your ID", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text(
                    s.note.ifBlank { "Try again in good light, facing the camera." },
                    style = TText.body.copy(color = TColor.textMuted),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorText(s.error)
                Spacer(Modifier.weight(1f))
                PrimaryButton("Try again", vm::tryAgain)
                TextButton(onClick = onDoLater, modifier = Modifier.fillMaxWidth()) {
                    Text("Do it later", style = TText.bodyStrong.copy(color = TColor.primary))
                }
            }
            IdCheckStep.WAITING -> {
                Spacer(Modifier.height(TSpace.lg))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { IdCardArt() }
                Text("Check your ID in the browser", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text(
                    "We opened a secure page for your NIN and selfie. Come back here when you're done.",
                    style = TText.body.copy(color = TColor.textMuted),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorText(s.error)
                Spacer(Modifier.weight(1f))
                PrimaryButton("Check status", vm::checkStatus, loading = s.loading)
                TextButton(onClick = onDoLater, modifier = Modifier.fillMaxWidth()) {
                    Text("Do it later", style = TText.bodyStrong.copy(color = TColor.primary))
                }
            }
            else -> {
                Spacer(Modifier.height(TSpace.sm))
                Text("One Step Before You Drive", style = TText.heading)
                Text(
                    "We check every driver's ID before their first trip. Have your NIN ready. You'll also take a quick selfie.",
                    style = TText.body.copy(color = TColor.textMuted),
                )
                Spacer(Modifier.height(TSpace.lg))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { IdCardArt() }
                ErrorText(s.error)
                Spacer(Modifier.weight(1f))
                PrimaryButton("Verify my ID", vm::verify, loading = s.loading)
                TextButton(onClick = onDoLater, enabled = !s.loading, modifier = Modifier.fillMaxWidth()) {
                    Text("Do it later", style = TText.bodyStrong.copy(color = TColor.primary))
                }
            }
        }
    }
}
