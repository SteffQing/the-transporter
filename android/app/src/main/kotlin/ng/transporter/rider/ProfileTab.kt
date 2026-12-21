package ng.transporter.rider

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import ng.transporter.model.formatNaira
import ng.transporter.onboarding.Routes
import ng.transporter.ui.AppIcon
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TType

@Composable
internal fun ProfileTab(s: DashboardState, onSignOut: () -> Unit, onBecomeDriver: () -> Unit, onOpenRoute: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = TSpace.screen)
            .padding(top = TSpace.md)
            .clearOfBottomBar(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Text("Profile", style = TText.heading, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(TSpace.md))
        val initials = s.userName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            .take(2).joinToString("") { it.first().uppercase() }
        Box(
            Modifier.size(TSpace.xl * 2.5f).background(TColor.primaryTint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials.ifBlank { "?" }, style = TText.heading.copy(color = TColor.primary))
        }
        Text(s.userName.ifBlank { "Rider" }, style = TText.heading)
        if (s.userEmail.isNotBlank()) Text(s.userEmail, style = TText.body.copy(color = TColor.textMuted))
        if (s.userPhone.isNotBlank()) Text(s.userPhone, style = TText.body.copy(color = TColor.textMuted))
        Spacer(Modifier.height(TSpace.sm))
        // Everyone has the same profile; driving only adds to it.
        ProfileSection("Your money")
        ProfileRow(AppIcon.Verified, "Bank account", "For refunds and payouts") { onOpenRoute(Routes.BANK_ACCOUNT) }
        ProfileRow(
            AppIcon.Swap, "Refunds and payouts",
            if (s.readyKobo > 0) "${formatNaira(s.readyKobo)} ready to withdraw" else "See and withdraw your money",
        ) { onOpenRoute(Routes.MONEY_HISTORY) }
        ProfileSection("Driving")
        if (s.isDriver) {
            fun status(kind: Paper.Kind, otherwise: String) = s.papers?.firstOrNull { it.kind == kind }?.words(otherwise) ?: otherwise
            if (s.papers?.any { it.kind == Paper.Kind.ID && it.status != PaperStatus.DONE } == true) {
                ProfileRow(AppIcon.Profile, "Your ID", status(Paper.Kind.ID, "NIN and a selfie")) { onOpenRoute(Routes.DRIVER_IDENTITY) }
            }
            ProfileRow(AppIcon.SteeringWheel, "Driver's licence", status(Paper.Kind.LICENCE, "A clear photo")) { onOpenRoute(Routes.DRIVER_LICENCE) }
            ProfileRow(AppIcon.Car, "Vehicle papers", status(Paper.Kind.VEHICLE, "Photos, insurance and ownership")) { onOpenRoute(Routes.DRIVER_VEHICLE_PAPERS) }
        } else {
            ProfileRow(AppIcon.SteeringWheel, "Become a driver", "Fill your empty seats and share the cost", onBecomeDriver)
        }
        Spacer(Modifier.height(TSpace.sm))
        SecondaryButton("Sign out", onSignOut)
    }
}

@Composable
private fun ProfileSection(title: String) {
    Text(
        title, style = TText.lead.copy(fontWeight = TType.price.weight),
        modifier = Modifier.fillMaxWidth().padding(top = TSpace.xs).semantics { heading() },
    )
}

private fun Paper.words(toAdd: String): String = when (status) {
    PaperStatus.DONE -> "Approved"
    PaperStatus.CHECKING -> "Being checked"
    PaperStatus.FIX -> "Needs fixing"
    PaperStatus.ADD -> toAdd
}

/** One tappable line: icon, title, a short line under it, and a chevron. The whole row is the target. */
@Composable
private fun ProfileRow(icon: AppIcon, title: String, line: String, onClick: () -> Unit) {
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
