package ng.transporter.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.network.orThrow
import ng.transporter.network.userMessage
import ng.transporter.push.PushRegistrar
import javax.inject.Inject

data class SettingsState(
    /** The address they sign in with; null until loaded. */
    val email: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val testSent: Boolean = false,
    val deleted: Boolean = false,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val api: TransporterApi,
    private val push: PushRegistrar,
    private val sessions: SessionStore,
    private val trusted: TrustedContacts,
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    init { loadEmail() }

    /** Only a line on the Email row, so a failure just leaves it blank. */
    fun loadEmail() {
        viewModelScope.launch {
            try {
                val me = api.me()
                _state.update { it.copy(email = me.email) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun testNotification() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null, testSent = false) }
        viewModelScope.launch {
            try {
                // In case signing in happened with no connection.
                push.register()
                api.testNotification().orThrow()
                _state.update { it.copy(testSent = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e.userMessage()) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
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
}
