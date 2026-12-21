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
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.orThrow
import ng.transporter.network.userMessage
import ng.transporter.push.PushRegistrar
import javax.inject.Inject

data class SettingsState(
    /** Null until loaded. */
    val passkeys: List<PasskeyInfo>? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val testSent: Boolean = false,
    val deleted: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val api: TransporterApi,
    private val passkeys: Passkeys,
    private val push: PushRegistrar,
    private val sessions: SessionStore,
    private val trusted: TrustedContacts,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    init { act {} }

    fun add(activity: Activity) = act { passkeys.create(activity) }

    fun remove(id: Long) = act { api.removePasskey(id).orThrow() }

    fun testNotification() = act {
        // In case signing in happened with no connection.
        push.register()
        api.testNotification().orThrow()
        _state.update { it.copy(testSent = true) }
    }

    fun deleteAccount() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, testSent = false) }
        viewModelScope.launch {
            try {
                api.deleteAccount().orThrow()
                sessions.current()?.let { trusted.save(it.userId, emptyList()) }
                _state.update { it.copy(deleted = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** Does something to the passkeys, then shows what the server has. */
    private fun act(block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, testSent = false) }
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
