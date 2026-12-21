package ng.transporter.account

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatRideWhen
import ng.transporter.onboarding.Routes
import ng.transporter.rider.ProfileRow
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** [next] is the ride they could tell someone about, if there is one. */
@Composable
fun SafetyScreen(next: PassengerBooking?, contacts: List<TrustedContact>, onBack: () -> Unit, onOpenRoute: (String) -> Unit) {
    val context = LocalContext.current
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Safety")
            Column(
                Modifier.fillMaxWidth().background(TColor.coralTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Text("In danger right now?", style = TText.bodyStrong.copy(color = TColor.coralInk))
                Text("112 is Nigeria's free emergency number for police, ambulance and fire.", style = TText.body.copy(color = TColor.coralInk))
                RaisedButton("Call 112", { context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) })
                if (contacts.isNotEmpty()) {
                    SecondaryButton("Text my trusted contacts", { context.textContacts(contacts, helpMessage(next)) })
                }
            }
            ProfileRow(AppIcon.Phone, "Road Safety (FRSC)", "Call 122 for a crash or a road hazard") {
                context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:122")))
            }
            ProfileRow(AppIcon.Pin, "Numbers by state", "Each state's own emergency line") { onOpenRoute(Routes.EMERGENCY_NUMBERS) }
            ProfileRow(AppIcon.Support, "Report a problem to us", "Something felt wrong on a ride? Tell our team") { onOpenRoute(Routes.newCase(bookingId = next?.id.orEmpty())) }
            ProfileRow(
                AppIcon.Profile, "Trusted contacts",
                when (contacts.size) {
                    0 -> "Choose who to tell about your rides"
                    1 -> contacts.first().name
                    else -> "${contacts.size} people"
                },
            ) { onOpenRoute(Routes.TRUSTED_CONTACTS) }
            if (next != null) {
                ProfileRow(
                    AppIcon.CheckCircle, "Boarding code",
                    if (next.status == "confirmed") "Open your ticket to see it" else "You get it once your seat is paid for",
                ) { onOpenRoute(Routes.booking(next.id)) }
                if (contacts.isNotEmpty()) {
                    ProfileRow(AppIcon.Phone, "Text my ride to trusted contacts", "Your route, car and plate number") { context.textContacts(contacts, rideMessage(next)) }
                }
                ProfileRow(AppIcon.Megaphone, "Tell someone about your ride", "Send your route, driver and plate number") {
                    context.open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, rideMessage(next)), null))
                }
            }
            Section("Every ride")
            Note("Check the car first", "The plate number and driver should match your booking. If they don't, don't get in.")
            Note("Keep your boarding code", "Give it to the driver only when you are at the right car.")
            Note("Pay in the app's way", "Only send money to the account shown on your booking, never to a driver.")
        }
    }
}

internal fun helpMessage(b: PassengerBooking?): String = "I need help. Please call me now." + if (b == null) "" else " " + rideMessage(b)

internal fun rideMessage(b: PassengerBooking): String {
    val car = listOf(b.driver.vehicle, b.driver.plateNumber).filter { it.isNotBlank() }.joinToString(", ")
    return listOf(
        "I'm riding from ${b.board.name.ifBlank { b.board.city }} to ${b.alight.name.ifBlank { b.alight.city }} with Transporter.",
        "Pickup: ${formatRideWhen(b.board.at)}.",
        if (car.isBlank()) "" else "Car: $car.",
    ).filter { it.isNotBlank() }.joinToString(" ")
}

/** Phones without an app for it just do nothing. */
internal fun Context.open(intent: Intent) {
    runCatching { startActivity(intent) }
}

@Composable
internal fun Note(title: String, text: String) {
    Column(Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md)) {
        Text(title, style = TText.bodyStrong)
        Text(text, style = TText.body.copy(color = TColor.textMuted))
    }
}
