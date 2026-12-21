package ng.transporter.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadScreen
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/**
 * The driver's identity check: explain it, take consent, then hand over to the
 * secure page in the browser. "Do it later" always works; the checklist on the
 * driver's Home brings them back.
 */
@Composable
fun DriverIdScreen(
    onContinue: () -> Unit,
    onDoLater: () -> Unit,
    onOpenUrl: (String) -> Unit,
    vm: DriverIdViewModel = hiltViewModel(),
    onUpload: () -> Unit = {},
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.openUpload.collect { onUpload() } }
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

    val (title, text) = when (s.step) {
        IdCheckStep.APPROVED -> "ID verified" to "That's the hard part done."
        IdCheckStep.REJECTED -> "We couldn't verify your ID" to s.note.ifBlank { "Try again in good light, facing the camera." }
        IdCheckStep.SUBMITTED -> "We're checking your ID" to "You can carry on. We'll show the answer on your Home."
        IdCheckStep.WAITING ->
            "Finish in your browser" to "We opened a secure page for your NIN and selfie. Come back here when you're done."
        else -> "Let's check your ID" to
            "We check every driver before their first trip. Have your NIN ready. You will also take a quick selfie."
    }
    RoadScreen(
        centred = true,
        footer = {
            when (s.step) {
                IdCheckStep.APPROVED, IdCheckStep.SUBMITTED -> RaisedButton("Continue", onContinue)
                IdCheckStep.REJECTED -> RaisedButton("Try again", vm::tryAgain, loading = s.loading)
                IdCheckStep.WAITING -> RaisedButton("Check status", { vm.checkStatus() }, loading = s.loading)
                else -> RaisedButton("Verify my ID", { vm.verify() }, loading = s.loading)
            }
            if (s.step != IdCheckStep.APPROVED && s.step != IdCheckStep.SUBMITTED) TextAction("Do it later", onDoLater, enabled = !s.loading)
        },
    ) {
        ArtImage(Art.IdCard, Modifier.width(TSize.launchArtWidth).height(TSize.launchArtHeight))
        Text(title, style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(text, style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center)
        if (s.step == IdCheckStep.APPROVED) {
            Row(
                Modifier.background(TColor.leafTint, RoundedCornerShape(TRadius.pill)).padding(horizontal = TSpace.md, vertical = TSpace.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                AppIcon(AppIcon.Verified, tint = TColor.leafInk, modifier = Modifier.size(TSize.iconMedium))
                Text("Your badge now shows to riders", style = TText.bodyStrong.copy(color = TColor.leafInk))
            }
        }
        ErrorText(s.error)
    }
}
