package ng.transporter.account

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.DriverPublishedTrip
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatRideWhen
import ng.transporter.network.CaseMessage
import ng.transporter.network.SupportCase
import ng.transporter.onboarding.Routes
import ng.transporter.rider.ProfileRow
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.AppIcon
import ng.transporter.ui.AppTextField
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

private class RecentTrip(val title: String, val at: String, val status: String, val route: String)

private const val RECENT = 3

private fun recentTrips(bookings: List<PassengerBooking>, drives: List<DriverPublishedTrip>): List<RecentTrip> =
    (bookings.map { RecentTrip("${it.board.place} to ${it.alight.place}", it.board.at, it.statusLabel, Routes.newCase(bookingId = it.id)) } +
        drives.map { RecentTrip(it.title, it.departureAt, "You drove", Routes.newCase(tripId = it.id)) })
        .sortedByDescending { it.at }.take(RECENT)

/** Our own team answers here, so writing to us comes before any other way. */
@Composable
fun SupportScreen(
    bookings: List<PassengerBooking>,
    drives: List<DriverPublishedTrip>,
    onBack: () -> Unit,
    onOpenRoute: (String) -> Unit,
    vm: SupportViewModel = hiltViewModel(),
) {
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val recent = recentTrips(bookings, drives)
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Support")
            Text("What can we help with?", style = TText.lead.copy(color = TColor.textMuted))
            if (recent.isNotEmpty()) {
                Section("A recent trip")
                recent.forEach { t ->
                    ProfileRow(AppIcon.Car, t.title, listOf(formatRideWhen(t.at), t.status).filter { it.isNotBlank() }.joinToString(", ")) { onOpenRoute(t.route) }
                }
            }
            Section("Something else")
            ProfileRow(AppIcon.Support, "Message us", "Our team reads every message") { onOpenRoute(Routes.newCase()) }
            ProfileRow(AppIcon.Mail, "Your messages", "What you sent and our answers") { onOpenRoute(Routes.CASES) }
            ProfileRow(AppIcon.Document, "Help articles", "Paying, cancelling, refunds and driving") { onOpenRoute(Routes.HELP) }
            if (contacts.whatsapp.isNotBlank()) {
                ProfileRow(AppIcon.WhatsApp, "WhatsApp", contacts.whatsapp) {
                    context.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + contacts.whatsapp.filter(Char::isDigit))))
                }
            }
            if (contacts.email.isNotBlank()) {
                ProfileRow(AppIcon.Mail, "Email", contacts.email) {
                    context.open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", contacts.email, null)))
                }
            }
        }
    }
}

@Composable
fun HelpScreen(onBack: () -> Unit) {
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Help articles")
            Section("Riding")
            Note("How do I book?", "Search your route, pick a ride and ask for a seat. When the driver says yes, pay by bank transfer before the time runs out.")
            Note("I paid but my seat isn't confirmed", "Bank transfers can take a few minutes. Send the exact amount to the account on your booking. If it arrives too late, the money is yours to withdraw.")
            Note("How do I cancel?", "Open the booking from Trips. It shows what you get back before you cancel.")
            Note("What is the boarding code?", "It proves you are in the right car. Give it to the driver when you get in, not before.")
            Section("Money")
            Note("How do I get my money?", "Open Payment, then Refunds and payouts. Tap Withdraw and we check it before it goes to your bank.")
            Section("Driving")
            Note("What do I need to drive?", "Your ID, driver's licence and vehicle papers. We check each one before your first trip.")
            Note("A rider didn't show up", "Wait at their pickup point, then report it from the trip.")
        }
    }
}

@Composable
fun CasesScreen(onBack: () -> Unit, onOpenRoute: (String) -> Unit, vm: CasesViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.load() } // also on the way back from a conversation
    val cases = s.cases
    ScreenColumn {
        BackButton(onBack)
        Title("Your messages")
        when {
            cases == null && s.error != null -> SoftPanel(Art.Quiet, "We couldn't open these", s.error.orEmpty(), "Try again", vm::load)
            cases == null -> repeat(3) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile)) }
            cases.isEmpty() -> SoftPanel(Art.Quiet, "No messages yet", "When you write to us, the conversation stays here.", "Message us", { onOpenRoute(Routes.newCase()) })
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
                items(cases, key = { it.id }) { c ->
                    ProfileRow(AppIcon.Mail, c.about ?: "Message to us", c.line()) { onOpenRoute(Routes.case(c.id)) }
                }
            }
        }
    }
}

private fun SupportCase.line(): String = when {
    status == "closed" -> "Closed"
    lastFromUs -> "We answered"
    else -> "Waiting for our answer"
}

/** [about] names the ride for a conversation that hasn't started. */
@Composable
fun CaseScreen(about: String?, onBack: () -> Unit, vm: CaseViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val thread = s.thread
    val scroll = rememberScrollState()
    LaunchedEffect(thread?.messages?.size) { scroll.scrollTo(scroll.maxValue) }
    ScreenColumn {
        BackButton(onBack)
        Title(thread?.case?.about ?: about ?: "Message us")
        Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            when {
                thread != null -> {
                    thread.messages.forEach { Bubble(it) }
                    if (!thread.case.lastFromUs) Text("We have your message. We'll notify you when we answer.", style = TText.caption)
                }
                vm.isNew -> Text("Tell us what happened. The more detail, the faster we can help.", style = TText.body.copy(color = TColor.textMuted))
                s.error == null -> repeat(2) { SkeletonBlock(Modifier.fillMaxWidth().height(TSize.stepButton), RoundedCornerShape(TRadius.tile)) }
            }
        }
        AppTextField("Your message", s.text, vm::setText, Modifier.fillMaxWidth(), enabled = !s.sending, long = true)
        ErrorText(s.error)
        RaisedButton("Send", vm::send, enabled = s.text.isNotBlank(), loading = s.sending)
    }
}

@Composable
private fun Bubble(m: CaseMessage) {
    Column(
        Modifier.fillMaxWidth().then(if (m.fromUs) Modifier.padding(end = TSpace.xl) else Modifier.padding(start = TSpace.xl))
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = if (m.fromUs) Alignment.Start else Alignment.End,
    ) {
        Text(
            m.body, style = TText.body,
            modifier = Modifier.background(if (m.fromUs) TColor.surface else TColor.primaryTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.sm),
        )
        Text((if (m.fromUs) "Transporter, " else "You, ") + formatRideWhen(m.createdAt), style = TText.caption)
    }
}
