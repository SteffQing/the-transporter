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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatRideWhen
import ng.transporter.network.SupportContacts
import ng.transporter.network.TransporterApi
import ng.transporter.onboarding.Routes
import ng.transporter.rider.ProfileRow
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import javax.inject.Inject

@HiltViewModel
class SupportViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _contacts = MutableStateFlow(SupportContacts())
    val contacts: StateFlow<SupportContacts> = _contacts

    init {
        // The answers on the page still help when this fails.
        viewModelScope.launch {
            try {
                _contacts.value = api.support()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }
}

@Composable
fun SupportScreen(onBack: () -> Unit, vm: SupportViewModel = hiltViewModel()) {
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Support")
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
            Section("Common questions")
            Note("I paid but my seat isn't confirmed", "Bank transfers can take a few minutes. Send the exact amount to the account on your booking. If it arrives too late, the money is yours to withdraw.")
            Note("How do I get my money back?", "Open Payment, then Refunds and payouts. Tap Withdraw and we check it before it goes to your bank.")
            Note("How do I cancel?", "Open the booking from Trips. It shows what you get back before you cancel.")
        }
    }
}

/** [next] is the ride they could tell someone about, if there is one. */
@Composable
fun SafetyScreen(next: PassengerBooking?, onBack: () -> Unit, onOpenRoute: (String) -> Unit) {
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
            }
            ProfileRow(AppIcon.Phone, "Road Safety (FRSC)", "Call 122 for a crash or a road hazard") {
                context.open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:122")))
            }
            ProfileRow(AppIcon.Pin, "Numbers by state", "Each state's own emergency line") { onOpenRoute(Routes.EMERGENCY_NUMBERS) }
            ProfileRow(AppIcon.Support, "Report a problem to us", "Something felt wrong on a ride? Tell our team") { onOpenRoute(Routes.ACCOUNT_SUPPORT) }
            if (next != null) {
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
private fun Note(title: String, text: String) {
    Column(Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md)) {
        Text(title, style = TText.bodyStrong)
        Text(text, style = TText.body.copy(color = TColor.textMuted))
    }
}
