package ng.transporter.money

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.Transfer
import ng.transporter.model.formatNaira
import ng.transporter.model.formatTripDay
import ng.transporter.rider.SoftBadge
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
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
import ng.transporter.ui.TextAction

/** Refunds and trip payouts, newest first, each with where it stands in words. */
@Composable
fun MoneyHistoryScreen(onBack: () -> Unit, onAddBank: () -> Unit, vm: MoneyHistoryViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    // Also runs when coming back from the bank screen, so the card and the badges are right.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.load() }

    ScreenColumn {
        BackButton(onBack)
        when {
            s.loading -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                Heading()
                Column(Modifier.testTag("money:loading"), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                    repeat(3) { SkeletonBlock(Modifier.fillMaxWidth().heightIn(min = TSize.rowMinHeight), RoundedCornerShape(TRadius.tile)) }
                }
            }
            s.error != null && s.transfers.isEmpty() -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                Heading()
                ErrorText(s.error)
                SecondaryButton("Try again", vm::load)
            }
            s.transfers.isEmpty() -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                Heading()
                SoftPanel(Art.Quiet, "Nothing here yet", "Refunds and trip payouts show up here.")
            }
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                item(key = "heading") { Heading() }
                if (s.needsBank) item(key = "bank-card") { AddBankCard(s.readyKobo, onAddBank) }
                if (s.canWithdraw || s.withdrawnKobo > 0 || s.withdrawError != null) item(key = "withdraw") { WithdrawCard(s, vm::withdraw, onAddBank) }
                items(s.transfers, key = { it.id }) { TransferRow(it) }
            }
        }
    }
}

@Composable
private fun Heading() {
    Text("Refunds and payouts", style = TText.heading, modifier = Modifier.semantics { heading() })
}

@Composable
private fun AddBankCard(waitingKobo: Long, onAddBank: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(TColor.coralTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Text("Add your bank details", style = TText.bodyStrong.copy(color = TColor.coralInk))
        Text("${formatNaira(waitingKobo)} is yours. We need an account to send it to.", style = TText.body.copy(color = TColor.coralInk))
        RaisedButton("Add bank account", onAddBank)
    }
}

/** Nothing is sent by itself: this button is the only way money leaves. */
@Composable
private fun WithdrawCard(s: MoneyHistoryState, onWithdraw: () -> Unit, onChangeBank: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(TColor.leafSurface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        if (s.withdrawnKobo > 0) {
            Text(
                if (s.beingChecked) "We're checking your ${formatNaira(s.withdrawnKobo)} withdrawal. Once it's approved, we send it to your bank."
                else "Your ${formatNaira(s.withdrawnKobo)} is on its way to your bank.",
                style = TText.bodyStrong.copy(color = TColor.leafInk),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (s.canWithdraw) {
            Text("Ready to withdraw", style = TText.caption)
            Text(formatNaira(s.readyKobo), style = TText.title)
            s.sentBack?.let { Text(it, style = TText.body.copy(color = TColor.noteTitle)) }
            s.bank?.let { Text("To ${it.bankName}, •••• ${it.last4}", style = TText.body.copy(color = TColor.textMuted)) }
        }
        ErrorText(s.withdrawError)
        if (s.canWithdraw) {
            RaisedButton("Withdraw", onWithdraw, loading = s.withdrawing)
            TextAction("Change account", onChangeBank, enabled = !s.withdrawing)
        }
    }
}

@Composable
private fun TransferRow(t: Transfer) {
    val refund = t.kind == "refund"
    val (badge, icon, background, ink) = badgeFor(t.status)
    Row(
        Modifier.fillMaxWidth().heightIn(min = TSize.rowMinHeight)
            .background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TSpace.sm),
    ) {
        Box(Modifier.size(TSize.avatarLarge).background(TColor.skyTint, RoundedCornerShape(TRadius.tile)), contentAlignment = Alignment.Center) {
            AppIcon(if (refund) AppIcon.Swap else AppIcon.Car, tint = TColor.primary, modifier = Modifier.size(TSize.iconMedium))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.xxs)) {
            Text(if (refund) "Refund" else "Trip payout", style = TText.bodyStrong)
            val day = formatTripDay(t.createdAt)
            if (day.isNotBlank()) Text(day, style = TText.caption)
            SoftBadge(badge, icon, background, ink)
        }
        Text(formatNaira(t.amountKobo), style = TText.lead.copy(fontWeight = TType.price.weight))
    }
}

private data class StatusBadge(val text: String, val icon: AppIcon?, val background: Color, val ink: Color)

private fun badgeFor(status: String): StatusBadge = when (status) {
    "sent" -> StatusBadge("Sent to your bank", AppIcon.Check, TColor.leafTint, TColor.leafInk)
    "requested" -> StatusBadge("Waiting for approval", null, TColor.skyTint, TColor.primaryDeep)
    "ready" -> StatusBadge("Ready to withdraw", null, TColor.sunTint, TColor.noteTitle)
    else -> StatusBadge("On its way", AppIcon.Clock, TColor.skyTint, TColor.primaryDeep)
}
