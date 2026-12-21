package ng.transporter.account

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.network.SessionStore
import ng.transporter.rider.SoftPanel
import ng.transporter.ui.Art
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction
import javax.inject.Inject

data class TrustedContactsState(val contacts: List<TrustedContact> = emptyList(), val error: String? = null)

@HiltViewModel
class TrustedContactsViewModel @Inject constructor(private val sessions: SessionStore, private val store: TrustedContacts) : ViewModel() {
    private val _state = MutableStateFlow(TrustedContactsState())
    val state: StateFlow<TrustedContactsState> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            val list = sessions.current()?.let { store.load(it.userId) }.orEmpty()
            _state.update { it.copy(contacts = list) }
        }
    }

    fun add(name: String, phone: String) {
        val now = _state.value.contacts
        val clean = cleanPhone(phone)
        when {
            clean == null -> _state.update { it.copy(error = "That contact has no phone number we can text.") }
            now.any { it.phone == clean } -> _state.update { it.copy(error = "You already added this number.") }
            now.size < MAX_CONTACTS -> save(now + TrustedContact(name.ifBlank { clean }, clean))
        }
    }

    fun remove(contact: TrustedContact) = save(_state.value.contacts - contact)

    private fun save(contacts: List<TrustedContact>) {
        _state.update { TrustedContactsState(contacts) }
        viewModelScope.launch { sessions.current()?.let { store.save(it.userId, contacts) } }
    }
}

@Composable
fun TrustedContactsScreen(onBack: () -> Unit, vm: TrustedContactsViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The phone's own picker hands over the one number they choose, so we never ask to read contacts.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let { uri -> readPicked(context, uri)?.let { (name, phone) -> vm.add(name, phone) } }
    }
    ScreenColumn {
        BackButton(onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            Title("Trusted contacts")
            Text("Text them your ride details or ask for help from Safety. They stay on this phone, and we never see them.", style = TText.body.copy(color = TColor.textMuted))
            if (s.contacts.isEmpty()) SoftPanel(Art.Quiet, "No one yet", "Add up to $MAX_CONTACTS people you trust.")
            s.contacts.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(start = TSpace.md, top = TSpace.xs, bottom = TSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name, style = TText.bodyStrong)
                        Text(c.phone, style = TText.caption)
                    }
                    TextAction("Remove", { vm.remove(c) }, Modifier.semantics { contentDescription = "Remove ${c.name}" })
                }
            }
        }
        ErrorText(s.error)
        if (s.contacts.size < MAX_CONTACTS) {
            RaisedButton("Add a contact", { runCatching { pick.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) } })
        }
    }
}

private fun readPicked(context: Context, uri: Uri): Pair<String, String>? = runCatching {
    context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0).orEmpty() to it.getString(1).orEmpty() else null
    }
}.getOrNull()

/** Opens their messages app with the text ready; they press send. */
internal fun Context.textContacts(contacts: List<TrustedContact>, message: String) =
    open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + contacts.joinToString(";") { Uri.encode(it.phone, "+") })).putExtra("sms_body", message))
