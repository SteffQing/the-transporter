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
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.FaqRow
import ng.transporter.ui.GroupRow
import ng.transporter.ui.GroupTitle
import ng.transporter.ui.ListGroup
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/**
 * Emergency help first, then what to do on a ride, the help lines, who to
 * tell, and tips that open when tapped. [next] is the ride they could tell
 * someone about, if there is one.
 */
@Composable
fun SafetyScreen(next: PassengerBooking?, contacts: List<TrustedContact>, whatsapp: String, onBack: () -> Unit, onOpenRoute: (String) -> Unit) {
    val context = LocalContext.current
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
            Title("Safety")
            Column(
                Modifier.fillMaxWidth().background(TColor.coralTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Text("In danger right now?", style = TText.bodyStrong.copy(color = TColor.coralInk))
                Text("112 is Nigeria's free emergency number for police, ambulance and fire.", style = TText.body.copy(color = TColor.coralInk))
                RaisedButton("Call 112", { context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) })
                if (contacts.isNotEmpty()) {
                    SecondaryButton("Alert my trusted contacts", { context.textContacts(contacts, helpMessage(next)) })
                }
            }
            if (next != null) {
                GroupTitle("On a ride")
                ListGroup {
                    GroupRow(
                        AppIcon.Megaphone, "Share my ride", line = "Send your route, driver and plate number",
                        onClick = {
                            context.open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, rideMessage(next)), null))
                        },
                    )
                    if (contacts.isNotEmpty()) {
                        GroupRow(
                            AppIcon.Phone, "Text my ride to trusted contacts", line = "Your route, car and plate number",
                            onClick = { context.textContacts(contacts, rideMessage(next)) },
                        )
                    }
                }
            }
            GroupTitle("Help lines")
            ListGroup {
                GroupRow(
                    AppIcon.Phone, "Road Safety (FRSC)", line = "Call 122 for a crash or a road hazard",
                    onClick = { context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:122"))) },
                )
                GroupRow(AppIcon.Pin, "Numbers by state", line = "Each state's own emergency line", onClick = { onOpenRoute(Routes.EMERGENCY_NUMBERS) })
            }
            GroupTitle("Contacts")
            ListGroup {
                GroupRow(
                    AppIcon.Profile, "Trusted contacts",
                    line = when (contacts.size) {
                        0 -> "Choose who to tell about your rides"
                        1 -> contacts.first().name
                        else -> "${contacts.size} people"
                    },
                    onClick = { onOpenRoute(Routes.TRUSTED_CONTACTS) },
                )
                GroupRow(
                    AppIcon.Support, "Report a problem",
                    line = if (whatsapp.isBlank()) "How to reach our team" else "Chat with our team on WhatsApp",
                    onClick = {
                        if (whatsapp.isBlank()) onOpenRoute(Routes.ACCOUNT_SUPPORT)
                        else context.openWhatsApp(whatsapp, next?.let { "I want to report a problem. " + rideMessage(it) }.orEmpty())
                    },
                )
            }
            GroupTitle("Safety tips")
            ListGroup {
                FaqRow("Check the car first", "The plate number and driver should match your booking. If they don't, don't get in.")
                FaqRow("Pay in the app's way", "Only send money to the account shown on your booking, never to a driver.")
            }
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
