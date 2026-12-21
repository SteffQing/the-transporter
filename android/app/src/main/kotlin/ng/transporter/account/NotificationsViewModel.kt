package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.model.ServerEvent
import ng.transporter.network.AppNotification
import ng.transporter.network.RealtimeClient
import ng.transporter.network.TransporterApi
import ng.transporter.network.userMessage
import javax.inject.Inject

data class NotificationsState(
    /** Null until loaded. */
    val list: List<AppNotification>? = null,
    val error: String? = null,
)

@HiltViewModel
class NotificationsViewModel @Inject constructor(private val api: TransporterApi, realtime: RealtimeClient) : ViewModel() {
    private val _state = MutableStateFlow(NotificationsState())
    val state: StateFlow<NotificationsState> = _state

    init {
        load()
        viewModelScope.launch { realtime.events.collect { if (it is ServerEvent.NotificationArrived) load() } }
    }

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(error = null) }
            try {
                val list = api.notifications().notifications
                // What was new stays marked until they leave this screen.
                val fresh = _state.value.list.orEmpty().filter { !it.read }.map { it.id }.toSet()
                _state.update { s -> s.copy(list = list.map { if (it.id in fresh) it.copy(read = false) else it }) }
                if (list.any { !it.read }) api.readNotifications()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            }
        }
    }
}
