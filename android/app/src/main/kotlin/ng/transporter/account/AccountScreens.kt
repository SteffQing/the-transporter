package ng.transporter.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.formatNaira
import ng.transporter.onboarding.Routes
import ng.transporter.push.AskToNotify
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.AppTextField
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.GroupRow
import ng.transporter.ui.GroupTitle
import ng.transporter.ui.ListGroup
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType

@Composable
internal fun Title(text: String) = Text(text, style = TText.heading, modifier = Modifier.semantics { heading() })

@Composable
internal fun Section(text: String) = Text(
    text, style = TText.lead.copy(fontWeight = TType.price.weight),
    modifier = Modifier.padding(top = TSpace.xs).semantics { heading() },
)

/**
 * Name and phone can change. The photo changes from the picture, and the email
 * is only shown: it is how they sign in, so it changes in Settings.
 */
@Composable
fun AccountDetailsScreen(onBack: () -> Unit, vm: AccountDetailsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val saved = s.saved
    var photoSheet by remember { mutableStateOf(false) }
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Your details")
            when {
                saved != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
                        PhotoAvatar(saved.photo, saved.fullName, { photoSheet = true })
                        Text(
                            "Tap your picture to add or change your photo. When you drive, riders see it so they know who is picking them up.",
                            style = TText.caption, modifier = Modifier.weight(1f),
                        )
                    }
                    AppTextField("Full name", s.name, vm::setName, Modifier.fillMaxWidth(), enabled = !s.saving && !s.nameLocked)
                    Text(
                        if (s.nameLocked) "This is the name on your ID, so it can't be changed here."
                        else "Use your name as it is on your NIN and bank account.",
                        style = TText.caption,
                    )
                    AppTextField("Phone number", s.phone, vm::setPhone, Modifier.fillMaxWidth(), enabled = !s.saving, keyboardType = KeyboardType.Phone)
                    // Shown, never edited here: it is how they sign in.
                    Column(verticalArrangement = Arrangement.spacedBy(TSpace.hair)) {
                        Text("Email address", style = TText.bodyStrong)
                        Text(saved.email, style = TText.body)
                        Text("Change it in Settings", style = TText.caption)
                    }
                }
                s.loadError != null -> SoftPanel(Art.Quiet, "We couldn't open your details", s.loadError.orEmpty(), "Try again", vm::load)
                else -> repeat(3) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.raised)) }
            }
        }
        ErrorText(s.error)
        if (s.done) Text("Saved.", style = TText.bodyStrong.copy(color = TColor.leafInk), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (saved != null) RaisedButton("Save", vm::save, enabled = s.canSave || s.saving, loading = s.saving)
    }
    if (photoSheet && saved != null) {
        PhotoSheet(
            hasPhoto = saved.photo != null,
            photo = PhotoActions(s.photoBusy, s.error, vm::setPhoto, vm::removePhoto, vm::clearError),
            onClose = { photoSheet = false },
        )
    }
}

/** Only where the money goes and comes from: the rest is on the booking itself. */
@Composable
fun PaymentScreen(readyKobo: Long, onBack: () -> Unit, onOpenRoute: (String) -> Unit) {
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Payment")
            ListGroup {
                GroupRow(
                    AppIcon.Swap, "Refunds and payouts",
                    line = if (readyKobo > 0) "${formatNaira(readyKobo)} ready to withdraw" else "See and withdraw your money",
                    onClick = { onOpenRoute(Routes.MONEY_HISTORY) },
                )
                GroupRow(AppIcon.Wallet, "Bank account", line = "Where we send your money", onClick = { onOpenRoute(Routes.BANK_ACCOUNT) })
            }
        }
    }
}

/** A list in groups; each row that has more to it opens its own page. */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onEmail: () -> Unit,
    onPasskeys: () -> Unit,
    onNotifications: () -> Unit,
    onPrivacy: () -> Unit,
    onSignOut: () -> Unit,
    onDeleted: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    var testing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(s.deleted) { if (s.deleted) onDeleted() }
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            Title("Settings")
            GroupTitle("Account")
            ListGroup {
                GroupRow(AppIcon.Mail, "Email address", line = s.email ?: "The address you sign in with", onClick = onEmail)
            }
            GroupTitle("Signing in")
            ListGroup {
                GroupRow(AppIcon.Fingerprint, "Passkeys", line = "Sign in with your fingerprint, face or screen lock", onClick = onPasskeys)
            }
            GroupTitle("On this phone")
            ListGroup {
                GroupRow(AppIcon.Bell, "Notifications", line = "Choose what this phone shows", onClick = onNotifications)
                GroupRow(
                    AppIcon.Megaphone, "Send a test notification", line = "Check that this phone shows them",
                    onClick = { if (!s.busy) { testing = true; vm.testNotification() } },
                )
            }
            if (testing) AskToNotify()
            if (s.testSent) {
                Text(
                    "On its way. Leave the app now: it should show in about 5 seconds.",
                    style = TText.body.copy(color = TColor.leafInk), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            GroupTitle("Your data")
            ListGroup {
                GroupRow(AppIcon.Document, "Privacy", line = "What we keep and why", onClick = onPrivacy)
            }
            ErrorText(s.error)
            ListGroup(Modifier.padding(top = TSpace.xs)) {
                GroupRow(
                    AppIcon.Close, "Delete my account", line = "Remove your details, photo and papers",
                    onClick = { if (!s.busy) deleting = true },
                    iconTint = TColor.danger, iconBackground = TColor.dangerTint, titleColor = TColor.danger,
                )
            }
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
}
