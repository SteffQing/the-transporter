package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import ng.transporter.model.formatNaira
import ng.transporter.network.Impact
import ng.transporter.onboarding.Routes
import ng.transporter.ui.AppIcon
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType
import java.util.Locale

/**
 * Who they are, their money and settings, the same for everyone. Driving sits
 * below a thick break, because it is a second hat and not part of the account.
 */
@Composable
internal fun ProfileTab(s: DashboardState, onBecomeDriver: () -> Unit, onOpenRoute: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(top = TSpace.md)
            .clearOfBottomBar(),
        verticalArrangement = Arrangement.spacedBy(TSpace.lg),
    ) {
        Column(Modifier.padding(horizontal = TSpace.screen), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Person(s)
            s.idStatus?.takeIf { it != PaperStatus.DONE }?.let { IdCard(it) { onOpenRoute(Routes.DRIVER_IDENTITY) } }
            s.impact?.let { Savings(it) }
            ProfileRow(AppIcon.Profile, "Your details", "Name, phone and email") { onOpenRoute(Routes.ACCOUNT_DETAILS) }
            ProfileRow(
                AppIcon.Wallet, "Payment",
                if (s.readyKobo > 0) "${formatNaira(s.readyKobo)} ready to withdraw" else "Bank account, refunds and payouts",
            ) { onOpenRoute(Routes.ACCOUNT_PAYMENT) }
            ProfileRow(AppIcon.Support, "Support", "Answers, and how to reach us") { onOpenRoute(Routes.ACCOUNT_SUPPORT) }
            ProfileRow(AppIcon.Shield, "Safety", "Emergency help and safe rides") { onOpenRoute(Routes.ACCOUNT_SAFETY) }
            ProfileRow(AppIcon.Settings, "Settings", "Passkeys, notifications and privacy") { onOpenRoute(Routes.ACCOUNT_SETTINGS) }
        }
        Box(Modifier.fillMaxWidth().height(TSpace.sm).background(TColor.surface))
        Column(Modifier.padding(horizontal = TSpace.screen), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Text("Driving", style = TText.lead.copy(fontWeight = TType.price.weight), modifier = Modifier.semantics { heading() })
            if (s.isDriver) {
                fun status(kind: Paper.Kind, otherwise: String) = s.papers?.firstOrNull { it.kind == kind }?.words(otherwise) ?: otherwise
                ProfileRow(AppIcon.SteeringWheel, "Driver's licence", status(Paper.Kind.LICENCE, "A clear photo")) { onOpenRoute(Routes.DRIVER_LICENCE) }
                ProfileRow(AppIcon.Car, "Vehicle papers", status(Paper.Kind.VEHICLE, "Photos, insurance and ownership")) { onOpenRoute(Routes.DRIVER_VEHICLE_PAPERS) }
            } else {
                ProfileRow(AppIcon.SteeringWheel, "Become a driver", "Fill your empty seats and share the cost", onBecomeDriver)
            }
        }
    }
}

@Composable
private fun Person(s: DashboardState) {
    val initials = s.userName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.md)) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
                Text(s.userName.ifBlank { "Your profile" }, style = TText.heading, modifier = Modifier.weight(1f, fill = false).semantics { heading() })
                if (s.idStatus == PaperStatus.DONE) {
                    AppIcon(AppIcon.Verified, tint = TColor.success, modifier = Modifier.size(TSize.iconMedium).semantics { contentDescription = "ID verified" })
                }
            }
            if (s.userEmail.isNotBlank()) Text(s.userEmail, style = TText.body.copy(color = TColor.textMuted))
            if (s.userPhone.isNotBlank()) Text(s.userPhone, style = TText.body.copy(color = TColor.textMuted))
        }
        Box(Modifier.size(TSize.stepButton).background(TColor.primaryTint, CircleShape), contentAlignment = Alignment.Center) {
            Text(initials.ifBlank { "?" }, style = TText.price.copy(color = TColor.primary))
        }
    }
}

/** An estimate, and it says so. */
@Composable
private fun Savings(impact: Impact) {
    Row(
        Modifier.fillMaxWidth().background(TColor.leafSurface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        AppIcon(AppIcon.Leaf, tint = TColor.leafInk, modifier = Modifier.size(TSize.iconMedium))
        Column(Modifier.weight(1f)) {
            if (impact.sharedRides == 0) {
                Text("Your CO₂ savings", style = TText.bodyStrong.copy(color = TColor.leafInk))
                Text("Finish a shared ride and see what you saved.", style = TText.caption.copy(color = TColor.leafInk))
            } else {
                Text("About ${formatCo2(impact.co2SavedGrams)} of CO₂ saved", style = TText.bodyStrong.copy(color = TColor.leafInk))
                val rides = if (impact.sharedRides == 1) "1 shared ride" else "${impact.sharedRides} shared rides"
                Text("From $rides, compared with taking separate cars.", style = TText.caption.copy(color = TColor.leafInk))
            }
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

private fun Paper.words(toAdd: String): String = when (status) {
    PaperStatus.DONE -> "Approved"
    PaperStatus.CHECKING -> "Being checked"
    PaperStatus.FIX -> "Needs fixing"
    PaperStatus.ADD -> toAdd
}

/** One tappable line: icon, title, a short line under it, and a chevron. The whole row is the target. */
@Composable
internal fun ProfileRow(icon: AppIcon, title: String, line: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TSize.avatarLarge + TSpace.lg)
            .clip(RoundedCornerShape(TRadius.tile)).background(TColor.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = TSpace.md, vertical = TSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(Modifier.size(TSize.avatarLarge).background(TColor.skyTint, RoundedCornerShape(TRadius.card)), contentAlignment = Alignment.Center) {
            AppIcon(icon, tint = TColor.primary, modifier = Modifier.size(TSize.iconMedium))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TText.bodyStrong)
            Text(line, style = TText.caption)
        }
        AppIcon(AppIcon.ChevronRight, tint = TColor.textMuted, modifier = Modifier.size(TSize.iconMedium))
    }
}
