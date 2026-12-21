package ng.transporter.account

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import ng.transporter.network.SupportContacts
import ng.transporter.network.TransporterApi
import ng.transporter.rider.ProfileRow
import ng.transporter.ui.AppIcon
import ng.transporter.ui.BackButton
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TSpace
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

/** Writing to us happens on WhatsApp, not in the app. */
@Composable
fun SupportScreen(onBack: () -> Unit, vm: SupportViewModel = hiltViewModel()) {
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val context = LocalContext.current
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Support")
            Section("Common questions")
            Note("I paid but my seat isn't confirmed", "Bank transfers can take a few minutes. Send the exact amount to the account on your booking. If it arrives too late, the money is yours to withdraw.")
            Note("How do I get my money back?", "Open Payment, then Refunds and payouts. Tap Withdraw and we check it before it goes to your bank.")
            Note("How do I cancel?", "Open the booking from Trips. It shows what you get back before you cancel.")
            if (contacts.email.isNotBlank()) {
                ProfileRow(AppIcon.Mail, "Email", contacts.email) {
                    context.open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", contacts.email, null)))
                }
            }
        }
        if (contacts.whatsapp.isNotBlank()) {
            RaisedButton("Chat with us on WhatsApp", { context.openWhatsApp(contacts.whatsapp) }, icon = AppIcon.WhatsApp)
        }
    }
}

/** Opens the chat with [message] typed for them to send. */
internal fun Context.openWhatsApp(number: String, message: String = "") = open(Intent(Intent.ACTION_VIEW, whatsAppLink(number, message)))

internal fun whatsAppLink(number: String, message: String): Uri =
    Uri.parse("https://wa.me/" + number.filter(Char::isDigit) + if (message.isBlank()) "" else "?text=" + Uri.encode(message))
