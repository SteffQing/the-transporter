package ng.transporter.account

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.auth.PasskeyException
import ng.transporter.auth.Passkeys
import ng.transporter.network.PasskeyInfo
import ng.transporter.network.TransporterApi
import ng.transporter.network.orThrow
import ng.transporter.network.userMessage
import javax.inject.Inject

data class PasskeysState(
    /** Null until loaded. */
    val passkeys: List<PasskeyInfo>? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class PasskeysViewModel @Inject constructor(
    private val api: TransporterApi,
    private val passkeys: Passkeys,
) : ViewModel() {
    private val _state = MutableStateFlow(PasskeysState())
    val state: StateFlow<PasskeysState> = _state

    init { act {} }

    fun add(activity: Activity) = act { passkeys.create(activity) }

    fun remove(id: Long) = act { api.removePasskey(id).orThrow() }

    /** Does something to the passkeys, then shows what the server has. */
    private fun act(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                val list = api.passkeys().passkeys
                _state.update { it.copy(passkeys = list) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = if (e is PasskeyException) e.message else e.userMessage()) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
}
