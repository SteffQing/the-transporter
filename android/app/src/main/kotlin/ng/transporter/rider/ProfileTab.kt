package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import ng.transporter.app.BuildConfig
import ng.transporter.ui.Avatar
import ng.transporter.ui.initialsOf
import ng.transporter.model.formatNaira
import ng.transporter.network.Impact
import ng.transporter.onboarding.Routes
import ng.transporter.ui.AppIcon
import ng.transporter.ui.GroupRow
import ng.transporter.ui.ListGroup
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType
import java.util.Locale

/**
 * Who they are, their money and settings, the same for everyone. Driving sits
 * below a thick break, because it is a second hat and not part of the account.
 * The photo is only shown here; it changes on Your details.
 */
@Composable
internal fun ProfileTab(
    s: DashboardState,
    onBecomeDriver: () -> Unit,
    onOpenRoute: (String) -> Unit,
    onSignOut: () -> Unit = {},
    // "0.1.0 (1)", from the build; a parameter so tests can fix it.
    version: String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
) {
    var co2Sheet by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = TSpace.md)
            .clearOfBottomBar(),
    ) {
        Column(Modifier.padding(horizontal = TSpace.screen), verticalArrangement = Arrangement.spacedBy(TSpace.md)) {
            Person(s, onCo2 = { co2Sheet = true })
            s.idStatus?.takeIf { it != PaperStatus.DONE }?.let { IdCard(it) { onOpenRoute(Routes.DRIVER_IDENTITY) } }
            ListGroup {
                GroupRow(AppIcon.Profile, "Your details", line = "Photo, name and phone", onClick = { onOpenRoute(Routes.ACCOUNT_DETAILS) })
                GroupRow(
                    AppIcon.Wallet, "Payment",
                    line = if (s.readyKobo > 0) "${formatNaira(s.readyKobo)} ready to withdraw" else "Payouts and bank account",
                    onClick = { onOpenRoute(Routes.ACCOUNT_PAYMENT) },
                )
                GroupRow(AppIcon.Support, "Support", line = "Answers, and our WhatsApp", onClick = { onOpenRoute(Routes.ACCOUNT_SUPPORT) })
                GroupRow(AppIcon.Shield, "Safety", line = "Emergency help and safe rides", onClick = { onOpenRoute(Routes.ACCOUNT_SAFETY) })
                GroupRow(AppIcon.Settings, "Settings", line = "Email, passkeys and privacy", onClick = { onOpenRoute(Routes.ACCOUNT_SETTINGS) })
            }
        }
        SectionBreak()
        Column(Modifier.padding(horizontal = TSpace.screen)) {
            if (s.isDriver) DrivingGroup(s, onOpenRoute) else {
                ListGroup {
                    GroupRow(AppIcon.SteeringWheel, "Become a driver", line = "Fill your empty seats and share the cost", onClick = onBecomeDriver)
                }
            }
        }
        SignOut(version, onSignOut)
    }
    val impact = s.impact
    if (co2Sheet && impact != null) Co2Sheet(impact) { co2Sheet = false }
}

/** A driver's own things: a problem with their account, the vehicle (its papers are on its page) and the licence. */
@Composable
private fun DrivingGroup(s: DashboardState, onOpenRoute: (String) -> Unit) {
    ListGroup {
        when (s.driverStatus) {
            "pending" -> GroupRow(
                AppIcon.Clock, "Waiting for approval",
                iconTint = TColor.noteTitle, iconBackground = TColor.sunTint,
            )
            "suspended" -> GroupRow(
                AppIcon.Shield, "Suspended, contact support",
                onClick = { onOpenRoute(Routes.ACCOUNT_SUPPORT) },
                iconTint = TColor.danger, iconBackground = TColor.dangerTint,
            )
        }
        GroupRow(
            AppIcon.Car, VEHICLE_AND_LICENCE,
            // The car, unless the licence needs something: then that, so it isn't missed.
            line = s.papers?.firstOrNull { it.kind == Paper.Kind.LICENCE }?.takeIf { it.status != PaperStatus.DONE }
                ?.let { "Licence: " + it.words("add a photo").replaceFirstChar { c -> c.lowercase() } }
                ?: s.vehicleLine.ifBlank { "Add the vehicle you drive" },
            onClick = { onOpenRoute(Routes.ACCOUNT_VEHICLE) },
        )
    }
}

/** The picture, then the name with the badge straight after it, then small facts about them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Person(s: DashboardState, onCo2: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
        // Only shown here: the photo changes on Your details.
        Avatar(s.photo, initialsOf(s.userName), TColor.primaryTint, TColor.primary, Modifier.size(TSize.avatarHero), initialsStyle = TText.price)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                Text(
                    s.userName.ifBlank { "Your profile" }, style = TText.heading,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                )
                if (s.idStatus == PaperStatus.DONE) {
                    AppIcon(AppIcon.Verified, tint = TColor.success, modifier = Modifier.size(TSize.navIcon).semantics { contentDescription = "ID verified" })
                }
            }
            val impact = s.impact
            val driver = if (s.isDriver) driverBadge(s.driverStatus) else null
            if (impact != null || driver != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(TSpace.xs), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                    if (impact != null) {
                        StatChip(
                            AppIcon.Leaf, co2Badge(impact), TColor.leafInk, TColor.leafTint,
                            description = "CO₂ saved, ${co2Badge(impact)}. Tap to see how it is worked out.", onClick = onCo2,
                        )
                    }
                    if (driver != null) StatChip(AppIcon.SteeringWheel, driver.first, driver.second, driver.third)
                }
            }
        }
    }
}

/** A small pill with an icon and a few words. With [onClick] it is a button. */
@Composable
private fun StatChip(
    icon: AppIcon,
    text: String,
    ink: Color,
    background: Color,
    description: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.clip(RoundedCornerShape(TRadius.pill)).background(background)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) { if (description != null) contentDescription = description }
            .padding(horizontal = TSpace.sm, vertical = TSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.xxs),
    ) {
        AppIcon(icon, tint = ink, modifier = Modifier.size(TSize.iconSmall))
        Text(text, style = TText.caption.copy(color = ink, fontWeight = TType.bodyStrong.weight), maxLines = 1)
    }
}

/** The words, ink and background of the driver's badge by the name; null when we don't know. */
private fun driverBadge(status: String?): Triple<String, Color, Color>? = when (status) {
    "pending" -> Triple("Driver pending", TColor.noteTitle, TColor.sunTint)
    "approved" -> Triple("Driver approved", TColor.success, TColor.successTint)
    "suspended" -> Triple("Driver suspended", TColor.danger, TColor.dangerTint)
    else -> null
}

/** "12 kg", and "0 kg" until the first shared ride. */
internal fun co2Badge(impact: Impact): String = if (impact.co2SavedGrams <= 0) "0 kg" else formatCo2(impact.co2SavedGrams)

/** An estimate, and it says so. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Co2Sheet(impact: Impact, onClose: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                AppIcon(AppIcon.Leaf, tint = TColor.leafInk, modifier = Modifier.size(TSize.navIcon))
                Text("Your CO₂ savings", style = TText.price, modifier = Modifier.semantics { heading() })
            }
            if (impact.sharedRides == 0) {
                Text("Finish a shared ride and see what you saved.", style = TText.body)
            } else {
                Text("About ${formatCo2(impact.co2SavedGrams)} of CO₂ saved", style = TText.bodyStrong.copy(color = TColor.leafInk))
                val rides = if (impact.sharedRides == 1) "1 shared ride" else "${impact.sharedRides} shared rides"
                Text("From $rides, compared with taking separate cars.", style = TText.body)
            }
            Text("This is an estimate, not a measurement.", style = TText.caption)
            RaisedButton("Got it", onClose)
        }
    }
}

internal fun formatCo2(grams: Long): String = if (grams < 1_000) "$grams g" else "%,d kg".format(Locale.ENGLISH, (grams + 500) / 1_000)

/** Gone once the ID is approved. */
@Composable
private fun IdCard(status: PaperStatus, onOpen: () -> Unit) {
    val (title, line) = when (status) {
        PaperStatus.CHECKING -> "We're checking your ID" to "We'll show the answer here."
        PaperStatus.FIX -> "Your ID needs fixing" to "See what to change"
        else -> "Verify your ID" to "People ride with people they can trust."
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(TRadius.tile)).background(TColor.leafSurface)
            .clickable(role = Role.Button, onClick = onOpen).padding(TSpace.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        AppIcon(AppIcon.Shield, tint = TColor.leafInk, modifier = Modifier.size(TSize.iconMedium))
        Column(Modifier.weight(1f)) {
            Text(title, style = TText.bodyStrong.copy(color = TColor.leafInk))
            Text(line, style = TText.caption.copy(color = TColor.leafInk))
        }
        AppIcon(AppIcon.ChevronRight, tint = TColor.leafInk, modifier = Modifier.size(TSize.iconMedium))
    }
}

internal fun Paper.words(toAdd: String): String = when (status) {
    PaperStatus.DONE -> "Approved"
    PaperStatus.CHECKING -> "Being checked"
    PaperStatus.FIX -> "Needs fixing"
    PaperStatus.ADD -> toAdd
}

/**
 * The break between the account and Driving: a band of surface colour whose
 * edges curve, as if the page above ends in rounded corners and the page
 * below starts with them.
 */
@Composable
private fun SectionBreak() {
    val curve = TRadius.tile
    Column(Modifier.fillMaxWidth().background(TColor.surface)) {
        Box(Modifier.fillMaxWidth().height(curve).background(TColor.background, RoundedCornerShape(bottomStart = curve, bottomEnd = curve)))
        Box(Modifier.fillMaxWidth().height(TSpace.sm))
        Box(Modifier.fillMaxWidth().height(curve).background(TColor.background, RoundedCornerShape(topStart = curve, topEnd = curve)))
    }
}

const val VEHICLE_AND_LICENCE = "Vehicle and licence"

/** The very bottom of Profile: which build this is, then Sign out in red. */
@Composable
private fun SignOut(version: String, onSignOut: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = TSpace.lg, bottom = TSpace.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Version $version", style = TText.caption)
        Box(
            Modifier.clip(RoundedCornerShape(TRadius.button)).clickable(role = Role.Button, onClick = onSignOut)
                .heightIn(min = TTouch.min).padding(horizontal = TSpace.md),
            contentAlignment = Alignment.Center,
        ) {
            Text("Sign out", style = TText.bodyStrong.copy(color = TColor.danger))
        }
    }
}
