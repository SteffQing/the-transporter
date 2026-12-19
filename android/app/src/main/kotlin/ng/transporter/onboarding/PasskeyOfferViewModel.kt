package ng.transporter.onboarding

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.auth.PasskeyException
import ng.transporter.auth.Passkeys
import ng.transporter.network.userMessage
import javax.inject.Inject

data class PasskeyOfferState(val adding: Boolean = false, val error: String? = null)

@HiltViewModel
class PasskeyOfferViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val passkeys: Passkeys,
) : ViewModel() {
    private val next: String = savedState.get<String>("next") ?: Routes.NEXT_RIDER_HOME

    private val _state = MutableStateFlow(PasskeyOfferState())
    val state: StateFlow<PasskeyOfferState> = _state
    private val _navigate = Channel<String>(Channel.BUFFERED)
    val navigate = _navigate.receiveAsFlow()

    fun addPasskey(activity: Activity) = viewModelScope.launch {
        if (_state.value.adding) return@launch
        _state.update { it.copy(adding = true, error = null) }
        runCatching { passkeys.create(activity) }
            .onSuccess { created -> if (created) _navigate.trySend(Routes.destination(next)) }
            .onFailure { e ->
                _state.update { it.copy(error = if (e is PasskeyException) e.message else e.userMessage()) }
            }
        _state.update { it.copy(adding = false) }
    }

    fun skip() {
        _navigate.trySend(Routes.destination(next))
    }
}
