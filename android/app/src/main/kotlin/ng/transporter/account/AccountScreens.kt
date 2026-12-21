package ng.transporter.account

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.formatNaira
import ng.transporter.network.PasskeyInfo
import ng.transporter.onboarding.Routes
import ng.transporter.push.AskToNotify
import ng.transporter.rider.ProfileRow
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.AppTextField
import ng.transporter.ui.Art
import ng.transporter.ui.Avatar
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.SoftButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import ng.transporter.ui.TextAction
import ng.transporter.ui.initialsOf

@Composable
internal fun Title(text: String) = Text(text, style = TText.heading, modifier = Modifier.semantics { heading() })

@Composable
internal fun Section(text: String) = Text(
    text, style = TText.lead.copy(fontWeight = TType.price.weight),
    modifier = Modifier.padding(top = TSpace.xs).semantics { heading() },
)

/** Name and phone can change. The email is how they sign in, so it can't. */
@Composable
fun AccountDetailsScreen(onBack: () -> Unit, vm: AccountDetailsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val saved = s.saved
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), vm::setPhoto)
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Your details")
            when {
                saved != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                        Avatar(saved.photo, initialsOf(saved.fullName), TColor.primaryTint, TColor.primary, Modifier.size(TSize.stepButton))
                        TextAction(if (saved.photo == null) "Add a photo" else "Change photo", {
                            runCatching { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        }, enabled = !s.photoBusy)
                        if (saved.photo != null) TextAction("Remove photo", vm::removePhoto, enabled = !s.photoBusy)
                    }
                    Text("When you drive, riders see your photo so they know who is picking them up.", style = TText.caption)
                    AppTextField("Full name", s.name, vm::setName, Modifier.fillMaxWidth(), enabled = !s.saving && !s.nameLocked)
                    Text(
                        if (s.nameLocked) "This is the name on your ID, so it can't be changed here."
                        else "Use your name as it is on your NIN and bank account.",
                        style = TText.caption,
                    )
                    AppTextField("Phone number", s.phone, vm::setPhone, Modifier.fillMaxWidth(), enabled = !s.saving, keyboardType = KeyboardType.Phone)
                    AppTextField("Email address", saved.email, {}, Modifier.fillMaxWidth(), enabled = false)
                    Text("You sign in with this email.", style = TText.caption)
                }
                s.loadError != null -> SoftPanel(Art.Quiet, "We couldn't open your details", s.loadError.orEmpty(), "Try again", vm::load)
                else -> repeat(3) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.raised)) }
            }
        }
        ErrorText(s.error)
        if (s.done) Text("Saved.", style = TText.bodyStrong.copy(color = TColor.leafInk), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (saved != null) RaisedButton("Save", vm::save, enabled = s.canSave || s.saving, loading = s.saving)
    }
}

@Composable
fun PaymentScreen(readyKobo: Long, onBack: () -> Unit, onOpenRoute: (String) -> Unit) {
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Payment")
            Section("Paying for a ride")
            Column(Modifier.fillMaxWidth().background(TColor.skyTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.md)) {
                Text("Bank transfer", style = TText.bodyStrong)
                Text("Each booking gets its own account number. Send the exact amount from any bank app.", style = TText.caption.copy(color = TColor.text))
            }
            Section("Money you get back or earn")
            ProfileRow(
                AppIcon.Swap, "Refunds and payouts",
                if (readyKobo > 0) "${formatNaira(readyKobo)} ready to withdraw" else "See and withdraw your money",
            ) { onOpenRoute(Routes.MONEY_HISTORY) }
            ProfileRow(AppIcon.Wallet, "Bank account", "Where we send your money") { onOpenRoute(Routes.BANK_ACCOUNT) }
        }
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNotifications: () -> Unit,
    onPrivacy: () -> Unit,
    onSignOut: () -> Unit,
    onDeleted: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as Activity
    var testing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(s.deleted) { if (s.deleted) onDeleted() }
    var removing by remember { mutableStateOf<PasskeyInfo?>(null) }
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Settings")
            Section("Signing in")
            val keys = s.passkeys
            if (keys != null) {
                if (keys.isEmpty()) Text("Sign in with your fingerprint, face or screen lock instead of a code.", style = TText.body.copy(color = TColor.textMuted))
                keys.forEach { key ->
                    Row(
                        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(start = TSpace.md, top = TSpace.xs, bottom = TSpace.xs),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
                    ) {
                        AppIcon(AppIcon.Fingerprint, tint = TColor.primary, modifier = Modifier.size(TSize.iconMedium))
                        Text(key.name, style = TText.bodyStrong, modifier = Modifier.weight(1f))
                        TextAction("Remove", { removing = key }, enabled = !s.busy)
                    }
                }
                SoftButton("Add a passkey", { vm.add(activity) }, enabled = !s.busy, loading = s.busy)
            } else if (s.busy) {
                SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile))
            }
            ErrorText(s.error)
            Section("Phone and privacy")
            ProfileRow(AppIcon.Bell, "Notifications", "Choose what this phone shows", onNotifications)
            SoftButton("Send a test notification", { testing = true; vm.testNotification() }, enabled = !s.busy)
            if (testing) AskToNotify()
            if (s.testSent) {
                Text(
                    "On its way. Leave the app now: it should show in about 5 seconds.",
                    style = TText.body.copy(color = TColor.leafInk), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            ProfileRow(AppIcon.Document, "Privacy", "What we keep and why", onPrivacy)
            TextAction("Delete my account", { deleting = true }, enabled = !s.busy)
        }
        SecondaryButton("Sign out", onSignOut)
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete your account?", style = TText.bodyStrong) },
            text = {
                Text(
                    "This can't be undone. Your details, photo, papers and bank account are deleted now. Past trips and payments stay in our records without your name.",
                    style = TText.body,
                )
            },
            confirmButton = { TextButton(onClick = { deleting = false; vm.deleteAccount() }) { Text("Delete it", color = TColor.danger) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Keep it") } },
        )
    }
    removing?.let { key ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this passkey?", style = TText.bodyStrong) },
            text = { Text("${key.name} won't sign you in any more. You can still use a code by email.", style = TText.body) },
            confirmButton = { TextButton(onClick = { removing = null; vm.remove(key.id) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep it") } },
        )
    }
}
