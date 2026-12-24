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
import ng.transporter.network.SupportContacts
import ng.transporter.network.TransporterApi
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.FaqRow
import ng.transporter.ui.GroupTitle
import ng.transporter.ui.ListGroup
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SoftButton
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

/** One question and what to tell them. Kept short, and true to how the app works. */
internal data class Faq(val question: String, val answer: String)

internal data class FaqGroup(val title: String, val items: List<Faq>)

internal val SUPPORT_FAQ = listOf(
    FaqGroup(
        "Paying and seats",
        listOf(
            Faq(
                "How do I pay for a ride?",
                "When the driver accepts your request, your booking shows a bank account number. Send the exact amount from any bank app. Your seat is confirmed when the money arrives.",
            ),
            Faq(
                "I paid but my seat isn't confirmed",
                "Bank transfers can take a few minutes. Send the exact amount to the account on your booking. If it arrives too late, the money is yours to withdraw.",
            ),
            Faq(
                "How many seats can I book?",
                "Choose the number of seats on Home. The trip's free seats decide how many you can have.",
            ),
        ),
    ),
    FaqGroup(
        "Refunds and payouts",
        listOf(
            Faq(
                "How do I get my money back?",
                "Open Profile, then Payment, then Refunds and payouts. Tap Withdraw and we check it before it goes to your bank.",
            ),
            Faq(
                "Why do I need a bank account?",
                "It is where we send refunds and driver payouts. Add it under Payment, then Bank account.",
            ),
        ),
    ),
    FaqGroup(
        "Cancelling",
        listOf(
            Faq(
                "How do I cancel?",
                "Open the booking from Trips. It shows what you get back before you cancel.",
            ),
            Faq(
                "Where do I see my refund?",
                "Open Profile, then Payment, then Refunds and payouts. Anything ready shows there to withdraw.",
            ),
        ),
    ),
    FaqGroup(
        "Driving with us",
        listOf(
            Faq(
                "How do I become a driver?",
                "Open Profile and tap Become a driver. Verify your ID if you haven't, then add your vehicle.",
            ),
            Faq(
                "What papers do I need?",
                "Your ID, your driver's licence and your vehicle papers. Send them from Driving in Profile.",
            ),
            Faq(
                "When do payouts arrive?",
                "After a rider has paid, your share shows under Refunds and payouts. Add your bank account, tap Withdraw, and we check it before it goes to your bank.",
            ),
        ),
    ),
)

/**
 * Writing to us happens on WhatsApp, not in the app. [nextRide] is the ride they
 * could ask about, if there is one.
 */
@Composable
fun SupportScreen(onBack: () -> Unit, vm: SupportViewModel = hiltViewModel(), nextRide: PassengerBooking? = null) {
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Support")
            Column(
                Modifier.fillMaxWidth().background(TColor.skyTint, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
                verticalArrangement = Arrangement.spacedBy(TSpace.xs),
            ) {
                Text("Talk to a person", style = TText.bodyStrong)
                Text("We reply on WhatsApp.", style = TText.body.copy(color = TColor.textMuted))
                if (contacts.whatsapp.isNotBlank()) {
                    RaisedButton("Chat with us on WhatsApp", { context.openWhatsApp(contacts.whatsapp) }, icon = AppIcon.WhatsApp)
                    if (nextRide != null) {
                        SoftButton(
                            "Get help with your next ride",
                            { context.openWhatsApp(contacts.whatsapp, "I need help with my ride. " + rideMessage(nextRide)) },
                        )
                    }
                }
                if (contacts.email.isNotBlank()) {
                    SoftButton("Email us", { context.open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", contacts.email, null))) })
                    Text(contacts.email, style = TText.caption)
                }
            }
            SUPPORT_FAQ.forEach { group ->
                GroupTitle(group.title)
                ListGroup {
                    group.items.forEach { FaqRow(it.question, it.answer) }
                }
            }
        }
    }
}

/** Opens the chat with [message] typed for them to send. */
internal fun Context.openWhatsApp(number: String, message: String = "") = open(Intent(Intent.ACTION_VIEW, whatsAppLink(number, message)))

internal fun whatsAppLink(number: String, message: String): Uri =
    Uri.parse("https://wa.me/" + number.filter(Char::isDigit) + if (message.isBlank()) "" else "?text=" + Uri.encode(message))
