package ng.transporter.onboarding

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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
    private var addJob: Job? = null

    fun addPasskey(activity: Activity) {
        if (_state.value.adding) return
        _state.update { it.copy(adding = true, error = null) }
        addJob = viewModelScope.launch {
            try {
                if (passkeys.create(activity)) _navigate.trySend(Routes.destination(next))
            } catch (e: CancellationException) {
                throw e
            } catch (e: PasskeyException) {
                _state.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(adding = false) }
            }
        }
    }

    /** Always available, even while the system sheet is open: cancels it and moves on. */
    fun skip() {
        addJob?.cancel()
        _navigate.trySend(Routes.destination(next))
    }
}
