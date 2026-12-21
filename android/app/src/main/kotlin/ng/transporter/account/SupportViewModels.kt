package ng.transporter.account

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.ServerEvent
import ng.transporter.network.CaseMessageBody
import ng.transporter.network.CaseThread
import ng.transporter.network.OpenCaseBody
import ng.transporter.network.RealtimeClient
import ng.transporter.network.SupportCase
import ng.transporter.network.SupportContacts
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

@HiltViewModel
class SupportViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _contacts = MutableStateFlow(SupportContacts())
    val contacts: StateFlow<SupportContacts> = _contacts

    init {
        // Extras: messaging us from the app works without them.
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

data class CasesState(/** Null until loaded. */ val cases: List<SupportCase>? = null, val error: String? = null)

@HiltViewModel
class CasesViewModel @Inject constructor(private val api: TransporterApi) : ViewModel() {
    private val _state = MutableStateFlow(CasesState())
    val state: StateFlow<CasesState> = _state

    fun load() {
        viewModelScope.launch {
            try {
                val cases = api.cases().cases
                _state.value = CasesState(cases)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            }
        }
    }
}

data class CaseState(
    /** Null for one that hasn't been sent, or while loading. */
    val thread: CaseThread? = null,
    val text: String = "",
    val sending: Boolean = false,
    val error: String? = null,
)

/** One conversation: a new one until the first message is sent. */
@HiltViewModel
class CaseViewModel @Inject constructor(private val api: TransporterApi, realtime: RealtimeClient, saved: SavedStateHandle) : ViewModel() {
    private val bookingId = saved.get<String>("booking").orEmpty()
    private val tripId = saved.get<String>("trip").orEmpty()
    private val existing = saved.get<Long>("id")
    val isNew: Boolean = existing == null

    private val _state = MutableStateFlow(CaseState())
    val state: StateFlow<CaseState> = _state

    init {
        load()
        viewModelScope.launch { realtime.events.collect { if (it is ServerEvent.NotificationArrived) load() } }
    }

    fun load() {
        val id = _state.value.thread?.case?.id ?: existing ?: return
        viewModelScope.launch {
            try {
                val thread = api.case(id)
                _state.update { it.copy(thread = thread, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            }
        }
    }

    fun setText(value: String) = _state.update { it.copy(text = value.take(MAX_TEXT), error = null) }

    fun send() {
        val s = _state.value
        val text = s.text.trim()
        if (text.isEmpty() || s.sending) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val id = s.thread?.case?.id ?: existing
                val thread = if (id == null) api.openCase(OpenCaseBody(text, bookingId, tripId)) else api.writeToCase(id, CaseMessageBody(text))
                _state.update { it.copy(thread = thread, text = "", sending = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(sending = false, error = e.userMessage()) }
            }
        }
    }

    private companion object {
        const val MAX_TEXT = 2_000
    }
}
